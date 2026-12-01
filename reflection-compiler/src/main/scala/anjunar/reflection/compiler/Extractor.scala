package anjunar.reflection.compiler

import java.nio.file.{Path, Paths}

import scala.collection.mutable.ArrayBuffer
import scala.quoted.*
import scala.tasty.inspector.*

import anjunar.reflection.{AnnotationValue, ClassKind, IntegralWidth, PropertyKind, Type, Variance}
import anjunar.reflection.spi.{AnnotationSpec, ClassSpec, ClauseKind, ConstructorSpec, IndexEntry, MethodSpec, ParameterClause, ParameterSpec, PropertySpec, TypeParameterSpec}
import anjunar.reflection.internal.quoted.TypeConversion

/** Stages 1 and 2 of the pipeline (architecture document 4.1, 4.2, 9.1): discovers the public top-level classes,
  * traits and objects of the inspected `.tasty` files and extracts them into the specification model of
  * `anjunar.reflection.spi` ([[Described]]: index entry, class specification, class tokens, positions).
  *
  * Discovery is tree traversal over the compilation units: package clauses are entered, class definitions are taken,
  * method and value bodies are never entered, so local and anonymous classes are never seen. Skipped: compiler
  * synthesised companions (`Synthetic | Module`), top-level definition wrappers (`<file>$package`), non-public classes.
  * Nested classes are reported and skipped (AP0 describes top-level classes only).
  *
  * Not thread-safe; one instance per inspector run.
  */
final class Extractor(classDirectory: Path, val dynamic: Boolean = false, val extensions: Boolean = false) extends Inspector:

  val classes: ArrayBuffer[Described]       = ArrayBuffer.empty
  val diagnostics: ArrayBuffer[Diagnostic] = ArrayBuffer.empty

  def inspect(using Quotes)(tastys: List[Tasty[quotes.type]]): Unit =
    val run = new ExtractionRun[quotes.type](quotes, classDirectory, this)
    tastys.foreach(t => run.unit(t.path, t.ast))

private final class ExtractionRun[Q <: Quotes](val q: Q, classDirectory: Path, out: Extractor):
  import q.reflect.*

  /** JVM references for the dynamic backend (AP0-R prototype); used only when the generator runs for it. */
  private val jvm = new JvmDerivation[q.type](q)

  /** Annotation classes seen in this run, for the dynamic backend's typed annotation instances. */
  private val annotationClasses = scala.collection.mutable.HashMap.empty[String, Option[JvmAnnotationClass]]

  /** The shared conversion, with one addition: the primary constructor of a generic class has type parameters of its
    * own (distinct symbols, owned by the constructor); references to them are mapped to the class's parameters.
    */
  private object conversion extends TypeConversion[q.type](q):
    import quotes.reflect.*
    override protected def abstractType(tpe: TypeRepr, symbol: Symbol): Type =
      val owner = symbol.owner
      if symbol.isTypeParam && owner.isClassConstructor then
        val index = owner.paramSymss.flatten.filter(_.isTypeParam).indexOf(symbol)
        if index >= 0 then Type.Param(symbolId(owner.owner), index) else super.abstractType(tpe, symbol)
      else super.abstractType(tpe, symbol)

  private def toType(t: TypeRepr): Type = conversion.toType(t)
  private def id(s: Symbol): String     = conversion.symbolId(s).value

  def unit(tastyPath: String, ast: Tree): Unit =
    val rel  = relative(tastyPath)
    val stem = rel.substring(rel.lastIndexOf('/') + 1).stripSuffix(".tasty")
    def walk(tree: Tree): Unit = tree match
      case p: PackageClause => p.stats.foreach(walk)
      case cd: ClassDef     => topLevel(cd, rel, stem)
      case _                => ()
    walk(ast)

  private def relative(path: String): String =
    val p = Paths.get(path).toAbsolutePath.normalize
    val base = classDirectory.toAbsolutePath.normalize
    (if p.startsWith(base) then base.relativize(p) else p.getFileName).toString.replace('\\', '/')

  // ---------------------------------------------------------------------------------------------------------------
  // Discovery

  private def isPublic(s: Symbol): Boolean =
    val f = s.flags
    !f.is(Flags.Private) && !f.is(Flags.Protected) && !f.is(Flags.PrivateLocal) && !f.is(Flags.Local) &&
      s.privateWithin.isEmpty && s.protectedWithin.isEmpty

  private def topLevel(cd: ClassDef, tasty: String, stem: String): Unit =
    val s = cd.symbol
    val f = s.flags
    // Top-level definitions are described only for the dynamic backend with its opt-in (AP0-R prototype): the static
    // backend cannot name the wrapper in generated source.
    val topLevelWrapper = s.name.endsWith("$package$")
    val skip =
      (f.is(Flags.Synthetic) && !(topLevelWrapper && out.dynamic && out.extensions)) || // synthesised companions (Synthetic | Module); the wrapper is Synthetic too
        (topLevelWrapper && !(out.dynamic && out.extensions)) || // wrapper of top-level definitions
        !isPublic(s)
    if !skip then
      out.classes += describe(cd, tasty, stem)
      cd.body.foreach {
        case nested: ClassDef if isPublic(nested.symbol) && !nested.symbol.flags.is(Flags.Synthetic) =>
          report(Diagnostic.NestedClass, "info", nested.symbol, tasty, "nested class " + nested.symbol.fullName + " is not described (AP0 describes top-level classes only)")
        case _ => ()
      }

  // ---------------------------------------------------------------------------------------------------------------
  // Extraction

  private def describe(cd: ClassDef, tasty: String, stem: String): Described =
    val s     = cd.symbol
    val f     = s.flags
    val kind =
      if f.is(Flags.Module) then ClassKind.Object
      else if f.is(Flags.Trait) then ClassKind.Trait
      else if f.is(Flags.Enum) then ClassKind.Enum
      else ClassKind.Class
    val classId    = id(s)
    val pkg        = if s.owner.isPackageDef && s.owner.name != "<empty>" then s.owner.fullName else ""
    val simple     = s.name
    val binaryName = if pkg.isEmpty then simple else pkg + "." + simple
    val fullName   = if pkg.isEmpty then simple.stripSuffix("$") else pkg + "." + simple.stripSuffix("$")

    val typeParameters =
      if kind == ClassKind.Object then Nil
      else
        s.declaredTypes.filter(_.isTypeParam).map { tp =>
          val (lo, hi) = bounds(tp)
          val variance =
            if tp.flags.is(Flags.Covariant) then Variance.Covariant
            else if tp.flags.is(Flags.Contravariant) then Variance.Contravariant
            else Variance.Invariant
          TypeParameterSpec(tp.name, variance, lo, hi)
        }

    val parents = cd.parents.map {
      case t: TypeTree => toType(t.tpe)
      case t: Term     => toType(t.tpe)
      case other       => Type.Unsupported("parent " + other.show)
    }

    val self      = This(s).tpe
    val bases     = self.baseClasses
    val baseTypes = bases.map(b => toType(self.baseType(b)))
    val baseIds   = bases.drop(1).map(id)

    val annotations = annotationsOf(s, tasty)

    // Class tokens: position 0 is the described class itself; every other erased class gets the next position on
    // first use (10.3, 6.9). The environment replaces type parameters by their upper bounds (10.5).
    val tokens = new ClassTokens
    // A top-level definition wrapper (dynamic backend only) has no source path; its token is keyed by its JVM name.
    val selfToken =
      if s.name.endsWith("$package$") then "<jvm>" + binaryName
      else Renderer.describedClass(classId, kind == ClassKind.Object, typeParameters.size)
    tokens(selfToken, binaryName)
    val classEnv = Renderer.Env.empty.withOwner(classId, typeParameters.map(_.upperBound))

    val positions = Map.newBuilder[String, String]

    // The class author's opt-in to private and protected members: effective for the dynamic backend with extensions.
    val privateAccess =
      out.dynamic && out.extensions && s.annotations.exists(_.tpe.typeSymbol.fullName == "anjunar.reflection.annotation.privateAccess")
    // Public members first, in declaration order; with the opt-in the non-public ones follow, so that the dispatch
    // index of every public member is the same for both backends.
    def withOptIn[A](all: List[A], symbolOf: A => Symbol, public: Symbol => Boolean, nonPublic: Symbol => Boolean): List[A] =
      all.filter(a => public(symbolOf(a))) ++ (if privateAccess then all.filter(a => !public(symbolOf(a)) && nonPublic(symbolOf(a))) else Nil)

    val constructorDefs =
      if kind == ClassKind.Class || kind == ClassKind.Enum then
        val primary     = cd.constructor
        val secondaries = cd.body.collect { case d: DefDef if d.symbol.isClassConstructor && d.symbol != primary.symbol => d }
        withOptIn(primary :: secondaries, _.symbol, isPublic, _ => true)
      else Nil
    val constructors =
      constructorDefs.zipWithIndex.map { (d, i) =>
        positions += id(d.symbol) -> position(d.symbol, tasty)
        val reason = if f.is(Flags.Abstract) then Some("abstract class") else None
        ConstructorSpec(
          id = id(d.symbol),
          index = if reason.isDefined then -1 else i,
          primary = d.symbol == cd.constructor.symbol,
          clauses = clauses(d, tasty, classEnv, tokens),
          annotations = annotationsOf(d.symbol, tasty),
          notInvocable = reason
        )
      }

    val properties = ArrayBuffer.empty[RawProperty]
    val methods    = ArrayBuffer.empty[DefDef]
    val setters    = ArrayBuffer.empty[DefDef]
    val bodyMembers = withOptIn(cd.body, {
      case d: Definition => d.symbol
      case _            => Symbol.noSymbol
    }, sym => sym.exists && describable(sym), sym => sym.exists && optInDescribable(sym))
    bodyMembers.foreach {
      case v: ValDef =>
        val vf = v.symbol.flags
        val pkind =
          if vf.is(Flags.Mutable) then PropertyKind.Var
          else if vf.is(Flags.Lazy) then PropertyKind.LazyVal
          else PropertyKind.Val
        properties += RawProperty(v.symbol, v.name, pkind, toType(v.tpt.tpe), vf.is(Flags.Mutable))
      case d: DefDef if !d.symbol.isClassConstructor =>
        if d.name.endsWith("_=") then
          // Setters of vars (FieldAccessor) are folded into the property; user-written setters pair with a def.
          if !d.symbol.flags.is(Flags.FieldAccessor) then setters += d
        else if d.paramss.isEmpty then
          properties += RawProperty(d.symbol, d.name, PropertyKind.Def, toType(d.returnTpt.tpe), false)
        else methods += d
      case _ => ()
    }
    // A public `def x_=(v: T)` next to a parameterless `def x: T` makes `x` writable (7.4); other setters are methods.
    val pairedSetters = setters.filter { d =>
      val base   = d.name.stripSuffix("_=")
      val single = d.termParamss.size == 1 && d.termParamss.head.params.size == 1 && d.paramss.size == 1
      single && properties.exists(p => p.name == base && p.kind == PropertyKind.Def)
    }
    val writableDefs = pairedSetters.map(_.name.stripSuffix("_=")).toSet
    val propertySpecs = properties.toList.zipWithIndex.map { (p, i) =>
      val pid = id(p.symbol)
      positions += pid -> position(p.symbol, tasty)
      PropertySpec(
        id = pid,
        name = p.name,
        kind = p.kind,
        tpe = p.tpe,
        runtimeClass = tokens(Renderer.erasure(p.tpe, classEnv).getOrElse(Renderer.ObjectClass), JvmNames.erasure(p.tpe, classEnv).getOrElse("java.lang.Object")),
        getter = i,
        setter = if p.writable || writableDefs(p.name) then i else -1,
        annotations = annotationsOf(p.symbol, tasty)
      )
    }
    val methodDefs = withOptIn(
      cd.body.collect {
        case d: DefDef if methods.contains(d) || (setters.contains(d) && !pairedSetters.contains(d)) => d
      },
      _.symbol,
      describable,
      _ => true
    )
    val methodSpecs = methodDefs.zipWithIndex.map { (d, i) =>
      val mid = id(d.symbol)
      positions += mid -> position(d.symbol, tasty)
      val reason = if d.symbol.flags.is(Flags.Inline) then Some("inline method") else None
      val typeParams = d.paramss.collect { case c: TypeParamClause =>
        c.params.map { td =>
          val (lo, hi) = bounds(td.symbol)
          TypeParameterSpec(td.name, Variance.Invariant, lo, hi)
        }
      }.flatten
      MethodSpec(
        id = mid,
        name = d.name,
        index = if reason.isDefined then -1 else i,
        typeParameters = typeParams,
        clauses = clauses(d, tasty, classEnv.withOwner(mid, typeParams.map(_.upperBound)), tokens),
        returnType = toType(d.returnTpt.tpe),
        annotations = annotationsOf(d.symbol, tasty),
        notInvocable = reason
      )
    }

    val spec = ClassSpec(
      id = classId,
      fullName = fullName,
      binaryName = binaryName,
      kind = kind,
      runtimeClass = 0,
      typeParameters = typeParameters,
      parents = parents,
      baseTypes = baseTypes,
      annotations = annotations,
      constructors = constructors,
      properties = propertySpecs,
      methods = methodSpecs
    )
    val entry = IndexEntry(classId, fullName, binaryName, kind, annotations.map(_.annotationType), baseIds)
    val jvmClass =
      if !out.dynamic then None
      else
        val owner   = binaryName.replace('.', '/')
        val jkind   = if kind == ClassKind.Trait then "interface" else "virtual"
        val members = Map.newBuilder[String, JvmMember]
        val extra   = Set.newBuilder[String]
        constructorDefs.foreach { d =>
          members += ("k:" + id(d.symbol)) -> jvm.constructor(s, d.symbol, owner)
          if !isPublic(d.symbol) then extra += id(d.symbol)
        }
        val setterSymbols = cd.body.collect { case d: DefDef if d.name.endsWith("_=") => d.name.stripSuffix("_=") -> d.symbol }.toMap
        properties.foreach { p =>
          val pid = id(p.symbol)
          members += ("g:" + pid) -> jvm.getter(p.symbol, owner, jkind)
          if p.writable || writableDefs(p.name) then members += ("s:" + pid) -> jvm.setter(p.symbol, setterSymbols.get(p.name), owner, jkind)
          if !describable(p.symbol) then extra += pid
        }
        methodDefs.foreach { d =>
          members += ("m:" + id(d.symbol)) -> jvm.method(d.symbol, owner, jkind)
          if !describable(d.symbol) then extra += id(d.symbol)
        }
        val used = Emitter.annotationsInOrder(spec).filter(_.instance >= 0).map(_.annotationType).distinct
        val annotationClassesOfThis = used.flatMap(a => annotationClasses.get(a).flatten.map(a -> _)).toMap
        val instance = if kind == ClassKind.Object then Some(JvmRef("staticfield", owner, "MODULE$", "L" + owner + ";")) else None
        Some(JvmClass(binaryName, instance, members.result(), annotationClassesOfThis, tokens.jvmNames, extra.result(), s.name.endsWith("$package$")))
    Described(entry, spec, tokens.result, tasty, stem, positions.result(), jvmClass)

  /** A property as found in the class body, before setters are paired with parameterless defs. */
  private final case class RawProperty(symbol: Symbol, name: String, kind: PropertyKind, tpe: Type, writable: Boolean)

  /** Positions of class literals, in order of first use, with the JVM name of each (for the dynamic backend). */
  private final class ClassTokens:
    private val positions = scala.collection.mutable.LinkedHashMap.empty[String, (Int, String)]
    def apply(literal: String, jvmName: String): Int = positions.getOrElseUpdate(literal, (positions.size, jvmName))._1
    def result: Vector[String] = positions.keys.toVector
    def jvmNames: Vector[String] = positions.values.map(_._2).toVector

  /** Public, written by the user, not a compiler artefact (default getters and other `$` names). */
  private def describable(s: Symbol): Boolean =
    isPublic(s) && !s.flags.is(Flags.Synthetic) && !s.flags.is(Flags.Artifact) && !s.name.contains('$')

  /** A non-public member written by the user: described only with the class author's opt-in (dynamic backend). */
  private def optInDescribable(s: Symbol): Boolean =
    !isPublic(s) && !s.flags.is(Flags.Synthetic) && !s.flags.is(Flags.Artifact) && !s.name.contains('$') &&
      !(s.flags.is(Flags.ParamAccessor) && s.isDefDef)

  private def bounds(tp: Symbol): (Type, Type) =
    def of(t: TypeRepr): (Type, Type) = t match
      case TypeBounds(lo, hi) => (toType(lo), toType(hi))
      case other              => (Type.Unsupported("bounds " + other.show), Type.Unsupported("bounds " + other.show))
    tp.tree match
      case td: TypeDef =>
        td.rhs match
          case b: TypeBoundsTree => of(b.tpe)
          case t: TypeTree       => of(t.tpe)
          case other             => (Type.Unsupported("bounds " + other.show), Type.Unsupported("bounds " + other.show))
      case _ => (Type.Unsupported("type parameter without tree"), Type.Unsupported("type parameter without tree"))

  /** The term parameter clauses of a constructor or method; every parameter gets the class token of its erasure in
    * `env` (the class's type parameters and, for a method, its own).
    */
  private def clauses(d: DefDef, tasty: String, env: Renderer.Env, tokens: ClassTokens): List[ParameterClause] =
    d.paramss.collect { case c: TermParamClause =>
      val kind = if c.isGiven then ClauseKind.Using else if c.isImplicit then ClauseKind.Implicit else ClauseKind.Plain
      ParameterClause(
        kind,
        c.params.map { p =>
          val tpe = toType(p.tpt.tpe)
          ParameterSpec(p.name, tpe, tokens(Renderer.erasure(tpe, env).getOrElse(Renderer.ObjectClass), JvmNames.erasure(tpe, env).getOrElse("java.lang.Object")), annotationsOf(p.symbol, tasty))
        }
      )
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Annotations (8.1, 8.6, ADR-022)

  private def isInternalAnnotation(cls: Symbol): Boolean =
    val n = cls.fullName
    n.startsWith("scala.annotation.internal.") || n.startsWith("scala.annotation.unchecked.")

  private def annotationsOf(owner: Symbol, tasty: String): List[AnnotationSpec] =
    owner.annotations.flatMap { term =>
      val cls = term.tpe.typeSymbol
      if isInternalAnnotation(cls) then None
      else if cls.flags.is(Flags.JavaDefined) then
        report(Diagnostic.JavaAnnotation, "info", owner, tasty, "Java annotation @" + cls.fullName + " on " + owner.fullName + " is not modelled (ADR-022)")
        None
      else Some(annotation(term, cls, owner, tasty))
    }

  private def annotation(term: Term, cls: Symbol, owner: Symbol, tasty: String): AnnotationSpec =
    val (typeArgs, args) = callParts(term)
    val paramNames       = cls.primaryConstructor.paramSymss.flatten.filterNot(_.isTypeParam).map(_.name)
    // The typer fills omitted arguments with calls of the default getters (`Entity.$lessinit$greater$default$2`).
    // They were not written at the use site, so they are not part of the occurrence (8.1); the typed instance gets the
    // default from the compiler again.
    def isDefault(arg: Term): Boolean = arg match
      case NamedArg(_, v) => isDefault(v)
      case _              => arg.symbol.exists && arg.symbol.name.contains("$default$")
    val named = args.zipWithIndex.filterNot((a, _) => isDefault(a)).map {
      case (NamedArg(n, v), _) => (n, value(v))
      case (v, i)              => (paramNames.lift(i).getOrElse("arg" + i), value(v))
    }
    val values = named.map(_._2)
    val unevaluated = values.collect { case AnnotationValue.Unevaluated(src) => src }
    val instantiable =
      typeArgs.isEmpty && cls.declaredTypes.forall(!_.isTypeParam) && isPublic(cls) && !cls.flags.is(Flags.Abstract) &&
        isPublic(cls.primaryConstructor) && unevaluated.isEmpty && values.forall(Renderer.literal(_).isDefined)
    if !instantiable then
      val why =
        if unevaluated.nonEmpty then "argument outside the supported subset: " + unevaluated.mkString(", ")
        else "annotation class cannot be instantiated from generated code"
      report(Diagnostic.AnnotationNotEvaluable, "warning", owner, tasty, "@" + cls.fullName + " on " + owner.fullName + ": no typed instance, " + why)
    if out.dynamic && instantiable && !annotationClasses.contains(id(cls)) then annotationClasses(id(cls)) = jvm.annotationClass(cls)
    // The instance index is provisional (0: an instance can be generated); validation numbers the instances (10.1).
    AnnotationSpec(id(cls), named.map(_._1), values, if instantiable then 0 else -1)

  private def callParts(t: Term): (List[TypeTree], List[Term]) = t match
    case Apply(fn, args) =>
      val (ts, as) = callParts(fn)
      (ts, as ++ args)
    case TypeApply(fn, targs) =>
      val (ts, as) = callParts(fn)
      (ts ++ targs, as)
    case _ => (Nil, Nil)

  private def value(t: Term): AnnotationValue = t match
    case Literal(c)         => constant(c, t)
    case Typed(e, _)        => value(e)
    case NamedArg(_, e)     => value(e)
    case Inlined(_, Nil, e) => value(e)
    case TypeApply(fn, List(tpt)) if fn.symbol.name == "classOf" && fn.symbol.owner.fullName == "scala.Predef$" =>
      AnnotationValue.ClassRef(toType(tpt.tpe))
    case _ =>
      // A reference to a constant (`final val Max = 10`) has a constant type even where the tree was not folded.
      t.tpe.widenTermRefByName match
        case ConstantType(c) => constant(c, t)
        case _               => AnnotationValue.Unevaluated(t.show)

  private def constant(c: Constant, t: Term): AnnotationValue = c match
    case ClassOfConstant(tpe) => AnnotationValue.ClassRef(toType(tpe))
    case _ =>
      c.value match
        case v: Boolean => AnnotationValue.Bool(v)
        case v: Byte    => AnnotationValue.Integral(v.toLong, IntegralWidth.Byte)
        case v: Short   => AnnotationValue.Integral(v.toLong, IntegralWidth.Short)
        case v: Char    => AnnotationValue.Integral(v.toLong, IntegralWidth.Char)
        case v: Int     => AnnotationValue.Integral(v.toLong, IntegralWidth.Int)
        case v: Long    => AnnotationValue.Integral(v, IntegralWidth.Long)
        case v: Float   => AnnotationValue.Floating(v.toDouble, true)
        case v: Double  => AnnotationValue.Floating(v, false)
        case v: String  => AnnotationValue.Str(v)
        case _          => AnnotationValue.Unevaluated(t.show)

  // ---------------------------------------------------------------------------------------------------------------
  // Diagnostics

  private def position(s: Symbol, tasty: String): String =
    s.pos match
      case Some(p) => p.sourceFile.path.replace('\\', '/') + ":" + (p.startLine + 1) + ":" + (p.startColumn + 1)
      case None    => tasty

  private def report(code: String, severity: String, s: Symbol, tasty: String, message: String): Unit =
    out.diagnostics += Diagnostic(code, severity, position(s, tasty), message)
