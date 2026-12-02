package com.anjunar.scalaee.reflection.compiler

import java.nio.file.{Files, Path, Paths}

import scala.collection.mutable
import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.quoted.*
import scala.tasty.inspector.*
import scala.util.Using

import com.anjunar.scalaee.reflection.{AnnotationValue, ClassKind, IntegralWidth, MethodModifiers, Modifiers, PropertyKind, Type, Variance, Visibility}
import com.anjunar.scalaee.reflection.spi.{AnnotationSpec, ClassSpec, ClauseKind, ConstructorSpec, FieldSpec, IndexEntry, MethodSpec, ParameterClause, ParameterSpec, PropertySpec, TypeParameterSpec}
import com.anjunar.scalaee.reflection.internal.quoted.{PrivateLayout, TypeConversion}

/** Stages 1 and 2 of the pipeline (architecture document 4.1, 4.2, 9.1): discovers the public classes,
  * traits and objects of the inspected `.tasty` files and extracts them into the specification model of
  * `com.anjunar.scalaee.reflection.spi` ([[Described]]: index entry, class specification, class tokens, positions).
  *
  * Discovery is tree traversal over the compilation units: package clauses are entered, class definitions are taken,
  * method and value bodies are never entered, so local and anonymous classes are never seen. Skipped: compiler
  * synthesised companions (`Synthetic | Module`), top-level definition wrappers (`<file>$package`), non-public classes.
  * Classes nested in objects are described (milestone 3c); inner classes of classes and traits are reported (R104).
  *
  * Annotations (8.7, ADR-025): the declared annotations of every element in source order (`Symbol.annotations` lists
  * them in reverse), compiler-internal ones (`scala.annotation.internal`) and Java ones left out; per property and
  * method the members it overrides (`Symbol.allOverriddenSymbols`); and the annotations of ancestors that have no
  * descriptor, copied with their source. An ancestor has a descriptor if this run describes it or if its module put a
  * generated `$$Reflection` class next to it on the dependency classpath ([[MetadataLookup]]).
  *
  * Not thread-safe; one instance per inspector run.
  */
final class Extractor(classDirectory: Path, classpath: List[String] = Nil, val selection: Selection = Selection.All, val adoptedRoot: Option[Path] = None) extends Inspector:

  val classes: ArrayBuffer[Described]       = ArrayBuffer.empty
  val diagnostics: ArrayBuffer[Diagnostic] = ArrayBuffer.empty

  /** `SymbolId`s of the annotation classes marked `@notInherited` that the declared annotations of this module use. */
  val notInherited: mutable.TreeSet[String] = mutable.TreeSet.empty

  /** Phase 3 (Q-24, 8.7): the hash of the inheritable annotations of every ancestor without descriptor whose
    * annotations this module copied, by the ancestor's Scala full name; recorded in the module's build manifest.
    */
  val ancestorHashes: mutable.TreeMap[String, String] = mutable.TreeMap.empty

  /** The manifests of the dependency classpath, read once. */
  lazy val lookup: MetadataLookup = new MetadataLookup(classpath)

  def inspect(using Quotes)(tastys: List[Tasty[quotes.type]]): Unit =
    val run   = new ExtractionRun[quotes.type](quotes, classDirectory, lookup, this)
    // R4: a compilation unit whose trees cannot be traversed is reported and left out (milestone 7).
    val found = tastys.flatMap { t =>
      try run.discover(t.path, t.ast)
      catch
        case e: VirtualMachineError => throw e
        case e: Throwable =>
          diagnostics += Diagnostic(Diagnostic.Unreadable, "warning", run.relativePath(t.path), "the classes of this TASTy file are not described: the generator could not read it: " + run.describeError(e))
          Nil
    }
    run.describeAll(found)
    run.recordAncestorHashes()
    run.compareManifestHashes()

/** Whether a class on the dependency classpath has a descriptor: a build manifest on the dependency classpath lists it
  * (9.1, 9.2; phase 3). Until phase 3 the test was a generated `<binary name>$$Reflection.class` next to the class
  * (E-31). Build-time code; reads every directory and JAR of the classpath once.
  */
final class MetadataLookup(classpath: List[String]):
  lazy val read: BuildManifest.Read = BuildManifest.readAll(classpath)
  private lazy val describedClasses: Set[String] = read.manifests.iterator.flatMap(_.manifest.described).toSet

  /** `binaryName` is the JVM binary name of a class, `com.acme.User` or `com.acme.Outer$Inner`. */
  def described(binaryName: String): Boolean = describedClasses(binaryName)

private final class ExtractionRun[Q <: Quotes](val q: Q, classDirectory: Path, lookup: MetadataLookup, out: Extractor):
  import q.reflect.*

  /** The shared conversion, with one addition: the primary constructor of a generic class has type parameters of its
    * own (distinct symbols, owned by the constructor); references to them are mapped to the class's parameters.
    */
  private object conversion extends TypeConversion[q.type](q):
    import quotes.reflect.*
    override protected def abstractType(tpe: TypeRepr, symbol: Symbol): Type =
      // A reference whose symbol has no denotation (seen in the standard library's TASTy, milestone 8).
      if symbol.isNoSymbol then return Type.Unsupported("unresolved type " + tpe.show)
      val owner = symbol.owner
      if symbol.isTypeParam && owner.isClassConstructor then
        val index = owner.paramSymss.flatten.filter(_.isTypeParam).indexOf(symbol)
        if index >= 0 then Type.Param(symbolId(owner.owner), index) else super.abstractType(tpe, symbol)
      else super.abstractType(tpe, symbol)

    /** The poly type of the generic member being flattened and its id (milestone 3b): its parameters are the member's. */
    var polyOwner: Option[(TypeRepr, String)] = None
    override protected def paramRef(binder: TypeRepr, index: Int, tpe: TypeRepr): Type =
      polyOwner match
        case Some((pt, owner)) if pt.asInstanceOf[AnyRef] eq binder.asInstanceOf[AnyRef] => Type.Param(com.anjunar.scalaee.reflection.SymbolId(owner), index)
        case _ => super.paramRef(binder, index, tpe)

  private def toType(t: TypeRepr): Type = conversion.toType(t)
  private def id(s: Symbol): String     = conversion.symbolId(s).value

  /** A class this run describes, with the `.tasty` file it comes from. */
  final case class Found(cd: ClassDef, tasty: String, stem: String)

  /** `SymbolId`s of the classes this run describes; set by [[describeAll]] before any class is extracted. */
  private var describedHere: Set[String] = Set.empty

  /** Stage 1: the describable top-level classes of one compilation unit. */
  def discover(tastyPath: String, ast: Tree): List[Found] =
    val rel  = relative(tastyPath)
    val stem = rel.substring(rel.lastIndexOf('/') + 1).stripSuffix(".tasty")
    val found = ArrayBuffer.empty[Found]
    def walk(tree: Tree): Unit = tree match
      case p: PackageClause => p.stats.foreach(walk)
      case cd: ClassDef     => found ++= topLevel(cd, rel, stem)
      case _                => ()
    walk(ast)
    found.toList

  /** Stage 2, after discovery of the whole module: which ancestors have a descriptor depends on all of it.
    *
    * Error isolation per class (R4, docs/phase1/completion.md, milestone 7): a class whose extraction fails (a symbol
    * TASTy refers to is missing from the class path, a tree the extractor does not expect) is reported as R111 with its
    * position and left out; the other classes are described. Fatal errors (out of memory) are not caught.
    */
  def describeAll(allFound: List[Found]): Unit =
    val found = select(allFound)
    describedHere = found.iterator.map(f => id(f.cd.symbol)).toSet
    found.foreach { f =>
      try
        fBoundedHigherKinded(f.cd.symbol) match
          case Some(tp) =>
            // Not even `classOf[C[?, ...]]` type-checks for such a class (the compiler's recursion limit; milestone 8,
            // `scala.collection.IterableFactoryDefaults`): it cannot have a metadata class.
            report(Diagnostic.NoClassLiteral, "warning", f.cd.symbol, f.tasty,
              "class " + f.cd.symbol.fullName + " is not described: its higher-kinded type parameter " + tp + " has a bound that refers to the class's type parameters, so no class literal of it can be written")
          case None if isExperimental(f.cd.symbol) || f.cd.symbol.fullName == "scala.Unit$" =>
            // Experimental definitions can be referenced only from experimental code (milestone 8, scala.CanThrow).
            // scala.Unit: "the Unit companion object is not allowed in source" (Scala 3).
            report(Diagnostic.Experimental, "info", f.cd.symbol, f.tasty, "class " + f.cd.symbol.fullName + " is not described: generated code cannot reference it (experimental, compile-time only, or the Unit companion)")
          case None => out.classes += describe(f.cd, f.tasty, f.stem)
      catch
        case e: VirtualMachineError => throw e
        case e: Throwable =>
          val name = try f.cd.symbol.fullName catch case _: Throwable => f.tasty
          val where = try position(f.cd.symbol, f.tasty) catch case _: Throwable => f.tasty
          out.diagnostics += Diagnostic(Diagnostic.Unreadable, "warning", where, "class " + name + " is not described: the generator could not read it: " + describeError(e))
    }

  /** The exception in one line; with the system property `com.anjunar.scalaee.reflection.debug` set, its stack trace on stderr. */
  /** The name of a higher-kinded type parameter of `cls` whose bounds refer to a type parameter of `cls`, if any. */
  // Experimental definitions (milestone 8): referenced from generated code, which is not experimental, they fail its
  // compilation; `@compileTimeOnly` ones as well. A symbol is restricted if it or an owner carries either annotation.
  private val experimentalCache = mutable.HashMap.empty[Symbol, Boolean]
  private def isExperimental(s: Symbol): Boolean =
    if s.isNoSymbol || s.isPackageDef then false
    else
      experimentalCache.getOrElseUpdate(
        s,
        s.annotations.exists { a =>
          val n = a.tpe.typeSymbol.fullName
          n == "scala.annotation.experimental" || n == "scala.annotation.compileTimeOnly"
        } || isExperimental(s.maybeOwner)
      )

  /** The package of the class being described: the package of its generated metadata class. */
  private var generatedPackage: String = ""

  /** A class or object that code in [[generatedPackage]] cannot name (found by the final corpus run, milestone 3e): it
    * or an enclosing class is private or protected, or qualified-private to a package that does not contain the
    * generated code (`private[reflect] class ManifestFactory.BooleanManifest`, the inferred type of a public member of
    * `scala.collection.mutable.ArraySeq.ofBoolean`). Such a type is treated like an experimental one.
    */
  private val inaccessibleCache = mutable.HashMap.empty[(Symbol, String), Boolean]
  private def inaccessible(s: Symbol): Boolean =
    if s.isNoSymbol || !(s.isClassDef || s.flags.is(Flags.Module)) then false
    else
      inaccessibleCache.getOrElseUpdate(
        (s, generatedPackage), {
          def blocked(x: Symbol): Boolean =
            val f = x.flags
            f.is(Flags.Private) || f.is(Flags.PrivateLocal) || f.is(Flags.Protected) || x.protectedWithin.isDefined ||
              x.privateWithin.exists { w =>
                val scope = w.typeSymbol
                !(scope.isPackageDef && (generatedPackage == scope.fullName || generatedPackage.startsWith(scope.fullName + ".")))
              }
          var x     = s
          var found = false
          while !found && !x.isNoSymbol && !x.isPackageDef do
            found = blocked(x)
            x = x.owner
          found
        }
      )

  private def mentionsExperimental(t: TypeRepr, depth: Int = 0): Boolean =
    depth < 40 && (t match
      case tr: TypeRef          => isExperimental(tr.typeSymbol) || inaccessible(tr.typeSymbol) || mentionsExperimental(tr.qualifier, depth + 1)
      case tr: TermRef          => isExperimental(tr.termSymbol) || inaccessible(tr.termSymbol) || mentionsExperimental(tr.qualifier, depth + 1)
      case AppliedType(c, as)   => mentionsExperimental(c, depth + 1) || as.exists(mentionsExperimental(_, depth + 1))
      case at: AnnotatedType    => mentionsExperimental(at.underlying, depth + 1)
      case AndType(l, r)        => mentionsExperimental(l, depth + 1) || mentionsExperimental(r, depth + 1)
      case OrType(l, r)         => mentionsExperimental(l, depth + 1) || mentionsExperimental(r, depth + 1)
      case ByNameType(u)        => mentionsExperimental(u, depth + 1)
      case TypeBounds(lo, hi)   => mentionsExperimental(lo, depth + 1) || mentionsExperimental(hi, depth + 1)
      case tl: TypeLambda       => mentionsExperimental(tl.resType, depth + 1)
      case _                    => false
    )

  /** The executable is experimental or mentions an experimental definition in a parameter or its result type. */
  private def usesExperimental(d: DefDef): Boolean =
    isExperimental(d.symbol) || d.termParamss.flatMap(_.params).exists(p => mentionsExperimental(p.tpt.tpe)) ||
      (!d.symbol.isClassConstructor && mentionsExperimental(d.returnTpt.tpe))

  private def isLambda(t: TypeRepr): Boolean = t match
    case _: TypeLambda => true
    case _             => false

  private def fBoundedHigherKinded(cls: Symbol): Option[String] =
    val params = cls.declaredTypes.filter(_.isTypeParam)
    def refers(t: TypeRepr, depth: Int): Boolean =
      depth < 40 && (t match
        case tr: TypeRef               => params.contains(tr.typeSymbol) || refers(tr.qualifier, depth + 1)
        case AppliedType(c, as)        => refers(c, depth + 1) || as.exists(refers(_, depth + 1))
        case tl: TypeLambda            => refers(tl.resType, depth + 1)
        case TypeBounds(lo, hi)        => refers(lo, depth + 1) || refers(hi, depth + 1)
        case AndType(l, r)             => refers(l, depth + 1) || refers(r, depth + 1)
        case OrType(l, r)              => refers(l, depth + 1) || refers(r, depth + 1)
        case Refinement(parent, _, info) => refers(parent, depth + 1) || refers(info, depth + 1)
        case _                         => false
      )
    params.collectFirst {
      case tp if (tp.tree match
            case td: TypeDef =>
              td.rhs match
                case lt: LambdaTypeTree => refers(lt.tpe, 0)
                case b: TypeBoundsTree  => (isLambda(b.low.tpe) || isLambda(b.hi.tpe)) && refers(b.tpe, 0)
                case t: TypeTree =>
                  t.tpe match
                    case TypeBounds(lo, hi) => (isLambda(lo) || isLambda(hi)) && refers(t.tpe, 0)
                    case _                  => false
                case _ => false
            case _ => false) => tp.name
    }

  def describeError(e: Throwable): String =
    if System.getProperty("com.anjunar.scalaee.reflection.debug") != null then e.printStackTrace()
    val first = e.getClass.getName + (if e.getMessage == null then "" else ": " + e.getMessage)
    first.linesIterator.take(3).mkString(" ")

  def relativePath(path: String): String = relative(path)

  private def relative(path: String): String =
    val p = Paths.get(path).toAbsolutePath.normalize
    val base = classDirectory.toAbsolutePath.normalize
    // Phase 3: an adopted class's TASTy file lies in the adoption directory, under its path in the dependency.
    val adopted = out.adoptedRoot.map(_.toAbsolutePath.normalize).filter(p.startsWith)
    (if p.startsWith(base) then base.relativize(p) else adopted.fold(p.getFileName)(_.relativize(p))).toString.replace('\\', '/')

  // ---------------------------------------------------------------------------------------------------------------
  // Discovery

  private def isPublic(s: Symbol): Boolean =
    val f = s.flags
    !f.is(Flags.Private) && !f.is(Flags.Protected) && !f.is(Flags.PrivateLocal) && !f.is(Flags.Local) &&
      s.privateWithin.isEmpty && s.protectedWithin.isEmpty

  /** A describable class and the classes nested in it (7.4, milestone 3c): public classes, traits and objects nested in
    * an object are described, at any depth of objects; those nested in a class or trait are inner classes of class
    * instances and are reported (R104).
    */
  private def topLevel(cd: ClassDef, tasty: String, stem: String): List[Found] =
    val s = cd.symbol
    val f = s.flags
    val skip =
      f.is(Flags.Synthetic) || // includes synthesised companions (Synthetic | Module)
        s.name.endsWith("$package$") || // wrapper of top-level definitions
        !isPublic(s)
    if f.is(Flags.Synthetic) && isEnumCompanion(s) && isPublic(s) then
      // Milestone 3d: the compiler-generated companion of an enum is not described; its cases with parameters (case
      // classes flagged `Enum`) are, as classes nested in it.
      cd.body.collect { case c: ClassDef if isEnumCaseClass(c.symbol) && isPublic(c.symbol) => Found(c, tasty, stem) }
    else if skip then Nil
    else
      val inner = cd.body.flatMap {
        case nested: ClassDef if isPublic(nested.symbol) && !nested.symbol.flags.is(Flags.Synthetic) =>
          if f.is(Flags.Module) then topLevel(nested, tasty, stem)
          else
            report(Diagnostic.NestedClass, "info", nested.symbol, tasty,
              "class " + fullNameOf(nested.symbol) + " is not described: an inner class of instances of " + fullNameOf(s) + " (7.4)")
            Nil
        case _ => Nil
      }
      Found(cd, tasty, stem) :: inner

  /** The module class of an enum's companion (compiler-generated unless the author wrote one). */
  private def isEnumCompanion(s: Symbol): Boolean =
    s.flags.is(Flags.Module) && {
      val c = s.companionClass
      !c.isNoSymbol && c.flags.is(Flags.Enum) && !c.flags.is(Flags.Case)
    }

  /** A case of an enum that has parameters: a case class flagged `Enum`. */
  private def isEnumCaseClass(s: Symbol): Boolean =
    s.isClassDef && s.flags.is(Flags.Enum) && s.flags.is(Flags.Case) && !s.flags.is(Flags.Module)

  /** The cases of enum `cls` in declaration order (7.4, milestone 3d), from the body of its companion: singleton cases
    * are values flagged `Enum` (numbered for `enumCase`), cases with parameters are case classes flagged `Enum`.
    */
  private def enumCasesOf(cls: Symbol): List[com.anjunar.scalaee.reflection.spi.EnumCaseSpec] =
    val companion = cls.companionModule
    if companion.isNoSymbol then Nil
    else
      companion.moduleClass.tree match
        case body: ClassDef =>
          var singleton = 0
          body.body.collect {
            case v: ValDef if v.symbol.flags.is(Flags.Enum) && !v.symbol.flags.is(Flags.Module) =>
              singleton += 1
              com.anjunar.scalaee.reflection.spi.EnumCaseSpec(v.name, singleton - 1, None)
            case c: ClassDef if isEnumCaseClass(c.symbol) =>
              com.anjunar.scalaee.reflection.spi.EnumCaseSpec(c.name, -1, Some(id(c.symbol)))
          }
        case _ => Nil

  /** The JVM binary name of a class or object that is top-level or nested in objects: `p.O$N` for class `N` in object
    * `p.O`, `p.O$P$` for object `P` in it (the owner's module class name `O$` followed by the name).
    */
  private def binaryNameOf(s: Symbol): String =
    val o = s.owner
    if o.isPackageDef then (if o.name == "<empty>" then "" else o.fullName + ".") + s.name
    else binaryNameOf(o) + s.name

  /** The Scala full name: `p.O.N`. */
  private def fullNameOf(s: Symbol): String =
    val o = s.owner
    if o.isPackageDef then (if o.name == "<empty>" then "" else o.fullName + ".") + s.name.stripSuffix("$")
    else fullNameOf(o) + "." + s.name.stripSuffix("$")

  /** Top-level, or nested in public objects only (the classes [[topLevel]] describes); the compiler-generated companion
    * of an enum counts as an object here, for the enum's cases with parameters.
    */
  private def staticallyNested(s: Symbol): Boolean =
    val o = s.owner
    o.isPackageDef || (o.flags.is(Flags.Module) && (!o.flags.is(Flags.Synthetic) || isEnumCompanion(o)) && isPublic(o) && staticallyNested(o))

  /** Whether `cls` has a descriptor at run time: described by this run, or a class (top-level or nested in objects)
    * whose module generated its metadata class (9.2). Inner, local and non-public classes are never described.
    */
  private val hasDescriptorCache = mutable.HashMap.empty[String, Boolean]
  private def hasDescriptor(cls: Symbol): Boolean =
    val cid = id(cls)
    if describedHere(cid) then true
    else
      hasDescriptorCache.getOrElseUpdate(
        cid,
        isPublic(cls) && !cls.flags.is(Flags.JavaDefined) && staticallyNested(cls) && lookup.described(binaryNameOf(cls))
      )

  // ---------------------------------------------------------------------------------------------------------------
  // Extraction

  private def describe(cd: ClassDef, tasty: String, stem: String): Described =
    val s     = cd.symbol
    val f     = s.flags
    val kind =
      if f.is(Flags.Module) then ClassKind.Object
      else if f.is(Flags.Trait) then ClassKind.Trait
      else if f.is(Flags.Enum) && f.is(Flags.Case) then ClassKind.EnumCase // a case with parameters (milestone 3d)
      else if f.is(Flags.Enum) then ClassKind.Enum
      else ClassKind.Class
    val classId    = id(s)
    val binaryName = binaryNameOf(s)
    val fullName   = fullNameOf(s)
    generatedPackage = binaryName.lastIndexOf('.') match
      case -1 => ""
      case i  => binaryName.substring(0, i)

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

    val annotations = annotationsOf(List(s), tasty)
    // 8.7: the annotations of base classes without a descriptor, copied in linearisation order.
    val classCopies = bases.drop(1).filterNot(hasDescriptor).flatMap(b => copiesOf(b, s, tasty))

    // ADR-027: the class author's private accessor in the companion, and what it reaches (PrivateLayout, the function
    // the macro used).
    val accessor =
      if kind != ClassKind.Object && kind != ClassKind.Trait then accessorOf(s, classId, typeParameters, tasty) else None
    val privateConstructors = accessor.fold(List.empty[Symbol])(_ => PrivateLayout.constructors(using q)(s))
    val privateProperties   = accessor.fold(List.empty[Symbol])(_ => PrivateLayout.properties(using q)(s))
    val privateMethods      = accessor.fold(List.empty[Symbol])(_ => PrivateLayout.methods(using q)(s))
    val privateIndex        = Map.newBuilder[String, Int]
    Seq(privateConstructors, privateProperties, privateMethods).foreach(_.zipWithIndex.foreach((m, i) => privateIndex += id(m) -> i))
    val privateMembers = (privateConstructors ++ privateProperties ++ privateMethods).toSet
    def reached(m: Symbol): Boolean = privateMembers.contains(m)
    def visibilityOf(m: Symbol): Visibility =
      if isPublic(m) then Visibility.Public else if m.flags.is(Flags.Protected) then Visibility.Protected else Visibility.Private
    def privateReason(m: Symbol): Option[String] = if isPublic(m) then None else PrivateLayout.notInvocable(using q)(m)

    // Class tokens: position 0 is the described class itself; every other erased class gets the next position on
    // first use (10.3, 6.9). The environment replaces type parameters by their upper bounds (10.5).
    val tokens = new ClassTokens
    tokens(Renderer.describedClass(classId, kind == ClassKind.Object, typeParameters.size))
    val classEnv = Renderer.Env.empty.withOwner(classId, typeParameters.map(_.upperBound))

    val positions = Map.newBuilder[String, String]

    // 10.3: the compiler's default getters of the public executables that declare defaults. Those of constructors live
    // in the companion object, those of methods in the class.
    val companion = s.companionModule
    val defaults  = Map.newBuilder[String, Either[String, Map[Int, String]]]
    def recordDefaults(d: DefDef): Unit =
      if isPublic(d.symbol) && termParamss(d.symbol).flatten.exists(_.flags.is(Flags.HasDefault)) then
        val owner = if d.symbol.isClassConstructor then (if companion.isNoSymbol then Symbol.noSymbol else companion.moduleClass) else s
        defaults += id(d.symbol) -> defaultGetters(d, owner)

    val constructors =
      if kind != ClassKind.Object && kind != ClassKind.Trait then
        val primary     = cd.constructor
        val secondaries = cd.body.collect { case d: DefDef if d.symbol.isClassConstructor && d.symbol != primary.symbol => d }
        (primary :: secondaries).filter(d => isPublic(d.symbol) || reached(d.symbol)).zipWithIndex.map { (d, i) =>
          positions += id(d.symbol) -> position(d.symbol, tasty)
          recordDefaults(d)
          // A self type that asks for more than the class (`class Namer { this: Typer => }`): only a subclass can be
          // instantiated (milestone 8).
          val selfTyped = cd.self.exists(v => !v.tpt.tpe.baseClasses.toSet.subsetOf(s.typeRef.baseClasses.toSet))
          val reason =
            if f.is(Flags.Abstract) then Some("abstract class")
            else if selfTyped then Some("the class has a self type that it does not conform to: only a subclass can be instantiated")
            else if usesExperimental(d) then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
            else privateReason(d.symbol)
          ConstructorSpec(
            id = id(d.symbol),
            index = if reason.isDefined then -1 else i,
            primary = d.symbol == primary.symbol,
            clauses = clauses(d, tasty, classEnv, tokens, None),
            annotations = annotationsOf(List(d.symbol), tasty),
            notInvocable = reason,
            visibility = visibilityOf(d.symbol)
          )
        }
      else Nil

    val properties = ArrayBuffer.empty[RawProperty]
    val methods    = ArrayBuffer.empty[DefDef]
    val setters    = ArrayBuffer.empty[DefDef]
    val varSetters = mutable.HashMap.empty[String, Symbol]
    cd.body.foreach {
      // The value of a nested object is not a property: the object is a declaration of its own (`nested`, milestone 3c).
      case v: ValDef if (describable(v.symbol) || reached(v.symbol)) && !v.symbol.flags.is(Flags.Module) =>
        val vf = v.symbol.flags
        val pkind =
          if vf.is(Flags.Mutable) then PropertyKind.Var
          else if vf.is(Flags.Lazy) then PropertyKind.LazyVal
          else PropertyKind.Val
        properties += RawProperty(v.symbol, v.name, pkind, toType(v.tpt.tpe), vf.is(Flags.Mutable), tokenType(v.tpt.tpe), isExperimental(v.symbol) || mentionsExperimental(v.tpt.tpe))
      case d: DefDef if d.symbol.flags.is(Flags.FieldAccessor) && d.name.endsWith("_=") && reached(d.symbol.owner.fieldMember(d.name.stripSuffix("_="))) =>
        // The setter of a private var the accessor reaches: folded into its property, like a public var's.
        varSetters(d.name.stripSuffix("_=")) = d.symbol
      case d: DefDef if (describable(d.symbol) || reached(d.symbol)) && !d.symbol.isClassConstructor =>
        if d.name.endsWith("_=") then
          // Setters of vars (FieldAccessor) are folded into the property; user-written setters pair with a def.
          if !d.symbol.flags.is(Flags.FieldAccessor) then setters += d
          else varSetters(d.name.stripSuffix("_=")) = d.symbol
        else if d.paramss.isEmpty then
          properties += RawProperty(d.symbol, d.name, PropertyKind.Def, toType(d.returnTpt.tpe), false, tokenType(d.returnTpt.tpe), isExperimental(d.symbol) || mentionsExperimental(d.returnTpt.tpe))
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
    // 8.4: a constructor `val` or `var` keeps its annotations on the constructor parameter (E-2).
    val constructorParams: Map[String, Symbol] =
      if kind != ClassKind.Object && kind != ClassKind.Trait then cd.constructor.termParamss.flatMap(_.params).map(p => p.name -> p.symbol).toMap
      else Map.empty
    // 7.4: immutable update through `copy`. A concrete case class whose public `copy` has one parameter clause in which
    // every parameter has a default (the compiler's form: each defaults to the current value) can update each of its
    // constructor properties that is a parameter of `copy` with `t.copy(name = value)`.
    val copyParameters: Set[String] =
      if (kind == ClassKind.Class || kind == ClassKind.EnumCase) && f.is(Flags.Case) && !f.is(Flags.Abstract) then
        s.declaredMethod("copy").filter(isPublic) match
          case List(copy) =>
            termParamss(copy) match
              case List(ps) if ps.forall(_.flags.is(Flags.HasDefault)) => ps.map(_.name).toSet
              case _                                                   => Set.empty
          case _ => Set.empty
      else Set.empty
    // 7.3 `Property.constructorParameter` (phase 1b): a constructor val or var is the parameter of the primary
    // constructor with its name, where that constructor is described.
    val primaryParameters: List[String] = constructors.find(_.primary).fold(Nil)(_.parameters.map(_.name).toList)
    val propertySpecs = properties.toList.zipWithIndex.map { (p, i) =>
      val pid = id(p.symbol)
      positions += pid -> position(p.symbol, tasty)
      val sites =
        p.symbol ::
          (if p.symbol.flags.is(Flags.ParamAccessor) then constructorParams.get(p.name).toList else Nil) :::
          varSetters.get(p.name).toList :::
          pairedSetters.find(_.name == p.name + "_=").map(_.symbol).toList
      val (overrides, copies, _) = inheritance(p.symbol, None, tasty)
      PropertySpec(
        id = pid,
        name = p.name,
        kind = p.kind,
        tpe = p.tpe,
        runtimeClass = tokens(if p.experimental then Renderer.ObjectClass else Renderer.erasure(p.token, classEnv).getOrElse(Renderer.ObjectClass)),
        getter = i,
        // 7.4: an inline parameterless def is described, not readable (milestone 8: a deferred one cannot even be called).
        setter = if !p.symbol.flags.is(Flags.Inline) && !p.experimental && (p.writable || (isPublic(p.symbol) && writableDefs(p.name))) then i else -1,
        annotations = annotationsOf(sites, tasty),
        overrides = overrides,
        copiedAnnotations = copies,
        visibility = visibilityOf(p.symbol),
        updater = if !p.experimental && isPublic(p.symbol) && p.symbol.flags.is(Flags.ParamAccessor) && copyParameters(p.name) then i else -1,
        notReadable =
          if p.symbol.flags.is(Flags.Inline) then Some("inline method")
          else if p.experimental then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
          else None,
        field = fieldOf(p.symbol, p.kind, sites),
        constructorParameter = if p.symbol.flags.is(Flags.ParamAccessor) then primaryParameters.indexOf(p.name) else -1
      )
    }
    val methodDefs = cd.body.collect {
      case d: DefDef if methods.contains(d) || (setters.contains(d) && !pairedSetters.contains(d)) => d
    }
    val methodSpecs = methodDefs.zipWithIndex.map { (d, i) =>
      val mid = id(d.symbol)
      positions += mid -> position(d.symbol, tasty)
      recordDefaults(d)
      // Type parameters after a term clause (an extension method's own type parameters, or interleaved ones): the dispatch
      // call puts every type argument after the name, so such a method is not invocable (milestone 8).
      val isTypeClause: ParamClause => Boolean = { case _: TypeParamClause => true; case _ => false }
      val firstTerm   = d.paramss.indexWhere(c => !isTypeClause(c))
      val interleaved = firstTerm >= 0 && d.paramss.lastIndexWhere(isTypeClause) > firstTerm
      val reason =
        if d.symbol.flags.is(Flags.Inline) then Some("inline method")
        else if interleaved then Some("type parameters after a term parameter clause (extension or interleaved method)")
        else if usesExperimental(d) then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
        // Compiler intrinsics that accept only arguments known at compile time (milestone 8): Arrays.newArray crashes the
        // JVM backend with anything but class literals, StringContext.f needs a static string context.
        else if Intrinsics(d.symbol.fullName) then Some("compiler intrinsic that needs arguments known at compile time")
        else privateReason(d.symbol)
      val typeParams = d.paramss.collect { case c: TypeParamClause =>
        c.params.map { td =>
          val (lo, hi) = bounds(td.symbol)
          TypeParameterSpec(td.name, Variance.Invariant, lo, hi)
        }
      }.flatten
      val (overrides, copies, parameterCopies) = inheritance(d.symbol, Some(d), tasty)
      MethodSpec(
        id = mid,
        name = d.name,
        index = if reason.isDefined then -1 else i,
        typeParameters = typeParams,
        clauses = clauses(d, tasty, classEnv.withOwner(mid, typeParams.map(_.upperBound)), tokens, Some(parameterCopies)),
        returnType = toType(d.returnTpt.tpe),
        annotations = annotationsOf(List(d.symbol), tasty),
        notInvocable = reason,
        overrides = overrides,
        copiedAnnotations = copies,
        visibility = visibilityOf(d.symbol),
        // 7.3: modifiers from the symbol's flags (milestone 3a).
        modifiers = MethodModifiers(
          isAbstract = d.symbol.flags.is(Flags.Deferred),
          isFinal = d.symbol.flags.is(Flags.Final),
          isOverride = d.symbol.flags.is(Flags.Override),
          isInline = d.symbol.flags.is(Flags.Inline),
          isExtension = d.symbol.flags.is(Flags.ExtensionMethod),
          isInfix = d.symbol.flags.is(Flags.Infix)
        )
      )
    }

    // 7.4, ADR-012: members of ancestors without descriptor, flattened into the first described subclass (milestone 3b).
    val (flatProps, flatMethodsAll) =
      if kind == ClassKind.Object && f.is(Flags.Synthetic) then (Nil, Nil)
      else flattened(s, bases, classEnv, tokens, tasty, propertySpecs.size, methodSpecs.size, positions, defaults)
    // A flattened method overloaded with a method of another owner (declared here, or flattened from another ancestor)
    // with as many parameters in its first clause: the dispatch call `t.name(...)` passes no type arguments and can be
    // ambiguous (final corpus run: scalatest's TableFor1 declares `exists[A](fun)(implicit ...)` next to the flattened
    // `exists(p)` of the collections). Described, not invocable.
    def arity(m: MethodSpec): Int = m.clauses.headOption.fold(0)(_.parameters.size)
    val flatMethods = flatMethodsAll.map { m =>
      (methodSpecs ++ flatMethodsAll).find(o => (o ne m) && o.name == m.name && o.inheritedFrom != m.inheritedFrom && arity(o) == arity(m)) match
        case Some(other) if m.index >= 0 =>
          m.copy(index = -1, notInvocable = Some("overloaded with " + other.id + ", which has as many parameters: the call could be ambiguous"))
        case _ => m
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
      properties = propertySpecs ++ flatProps,
      methods = methodSpecs ++ flatMethods,
      copiedAnnotations = classCopies,
      accessorLayout = accessor.map(_._2),
      // 7.2, 10.1: array creation where needed. Here the opt-in; the generator adds the array element types of the
      // module's signatures once every class is extracted.
      newArray = kind != ClassKind.Object && s.annotations.exists(_.tpe.typeSymbol.fullName == ArraysDirective),
      // 7.2: modifiers from the flags; a trait is abstract, a value class extends AnyVal (milestone 3a).
      modifiers = Modifiers(
        isAbstract = f.is(Flags.Abstract) || f.is(Flags.Trait),
        isFinal = f.is(Flags.Final),
        isSealed = f.is(Flags.Sealed),
        isCase = f.is(Flags.Case),
        isOpen = f.is(Flags.Open),
        isValueClass = kind == ClassKind.Class && bases.exists(_.fullName == "scala.AnyVal")
      ),
      // 7.4, milestone 3d: the cases of an enum.
      enumCases = if kind == ClassKind.Enum then enumCasesOf(s) else Nil,
      // 7.2, phase 1b: the described children of a sealed class (all in this compilation unit, so in this run).
      sealedChildren = if f.is(Flags.Sealed) then sealedChildrenOf(s) else Nil
    )
    val entry = IndexEntry(classId, fullName, binaryName, kind, annotations.map(_.annotationType), baseIds, classCopies.map(_.annotationType))
    val companionPath = if companion.isNoSymbol then None else Renderer.path(id(companion))
    Described(entry, spec, tokens.result, tasty, stem, positions.result(), accessor.map(_._1), privateIndex.result(), defaults.result(), companionPath)

  /** The default getters of an executable (10.3): for every parameter with a default, by its flattened position, the
    * source name of the getter that computes it. The compiler numbers them from 1 over all clauses and gives the getter
    * of a parameter in clause `k` the type parameters of the executable (of the class, for a constructor) and the clauses
    * `0` to `k - 1` of the executable, so that a default may depend on earlier clauses. `Left` with the reason where a
    * getter cannot be called from generated code.
    */
  private def defaultGetters(d: DefDef, owner: Symbol): Either[String, Map[Int, String]] =
    val clausesOfD = termParamss(d.symbol)
    val flat       = clausesOfD.zipWithIndex.flatMap((c, ci) => c.map(p => (p, ci)))
    val typeParams = if d.symbol.isClassConstructor then d.symbol.owner.declaredTypes.count(_.isTypeParam) else d.symbol.paramSymss.flatten.count(_.isTypeParam)
    if owner.isNoSymbol then Left("no companion object holds the constructor's default getters")
    else if flat.size > com.anjunar.scalaee.reflection.spi.ClassMetadata.MaxDefaultParameters then
      Left("more than " + com.anjunar.scalaee.reflection.spi.ClassMetadata.MaxDefaultParameters + " parameters (10.3)")
    else
      val stem = if d.symbol.isClassConstructor then "$lessinit$greater" else d.name
      val found = flat.zipWithIndex.collect { case ((p, ci), i) if p.flags.is(Flags.HasDefault) =>
        val name   = stem + "$default$" + (i + 1)
        val getter = owner.declaredMethod(name).headOption.orElse(owner.declaredMethod("<init>$default$" + (i + 1)).headOption.filter(_ => d.symbol.isClassConstructor))
        val shape  = clausesOfD.take(ci).map(_.size)
        getter match
          case None => Left("no default getter " + name + " for parameter " + p.name)
          case Some(g) if !isPublic(g) => Left("the default getter of parameter " + p.name + " is not public")
          case Some(g) if termParamss(g).map(_.size) != shape || g.paramSymss.flatten.count(_.isTypeParam) != typeParams =>
            Left("the default getter of parameter " + p.name + " has an unexpected signature")
          case Some(g) if d.termParamss.take(ci).flatMap(_.params).exists(q => q.tpt.tpe match { case ByNameType(_) => true; case _ => false }) =>
            Left("the default of parameter " + p.name + " depends on a by-name parameter")
          case Some(g) if d.termParamss.take(ci).flatMap(_.params).exists(q => toType(q.tpt.tpe).isInstanceOf[Type.Repeated]) =>
            Left("the default of parameter " + p.name + " depends on a repeated parameter")
          case Some(g) => Right(i -> g.name)
      }
      found.collectFirst { case Left(why) => why } match
        case Some(why) => Left(why)
        case None      => Right(found.collect { case Right(e) => e }.toMap)

  /** The class author's `PrivateAccess` in the companion of `cls` (ADR-027), found by its type: a public `val`, `given`
    * or parameterless `def` of the companion whose type has the base type `PrivateAccess[C]`, `C` the class applied to
    * the upper bounds of its type parameters. Returns its source text and the layout `PrivateLayout` computes from
    * TASTy. A polymorphic given (`derives` on a generic class), an accessor of another type, or a second accessor is
    * reported (R108).
    */
  private def accessorOf(cls: Symbol, classId: String, typeParameters: List[TypeParameterSpec], tasty: String): Option[(String, String)] =
    val module = cls.companionModule
    if module.isNoSymbol then None
    else
      val expected =
        if typeParameters.isEmpty then Type.Class(com.anjunar.scalaee.reflection.SymbolId(classId))
        else Type.Applied(Type.Class(com.anjunar.scalaee.reflection.SymbolId(classId)), typeParameters.map(_.upperBound))
      def privateAccessArgument(t: TypeRepr): Option[TypeRepr] =
        val widened = t match
          case ByNameType(u) => u
          case other         => other
        widened.baseClasses.find(_.fullName == PrivateAccessClass).flatMap { pa =>
          widened.baseType(pa) match
            case AppliedType(_, List(arg)) => Some(arg)
            case _                         => None
        }
      val members = module.moduleClass.declarations.filter(m => m.isTerm && !m.isClassConstructor && isPublic(m))
      members.filter(m => m.isDefDef && m.paramSymss.nonEmpty && m.name == "derived$PrivateAccess").foreach { m =>
        report(Diagnostic.PrivateAccessUnusable, "warning", cls, tasty,
          cls.fullName + ": `derives PrivateAccess` on a generic class gives a polymorphic given that no accessor can be built from; " +
            "declare `val access: PrivateAccess[" + cls.name + typeParameters.map(_ => "Any").mkString("[", ", ", "]") + "] = PrivateAccess.derived` in its companion (ADR-027)")
      }
      val candidates = members.filter(m => m.isValDef || (m.isDefDef && m.paramSymss.isEmpty)).flatMap { m =>
        privateAccessArgument(module.termRef.memberType(m)).map(arg => (m, toType(arg)))
      }
      val (usable, other) = candidates.partition(_._2 == expected)
      other.foreach { (m, t) =>
        report(Diagnostic.PrivateAccessUnusable, "warning", m, tasty,
          m.fullName + " is a PrivateAccess[" + t.show + "]; the generated metadata of " + cls.fullName + " needs PrivateAccess[" + expected.show + "]")
      }
      if usable.size > 1 then
        report(Diagnostic.PrivateAccessUnusable, "warning", cls, tasty,
          cls.fullName + " has more than one PrivateAccess in its companion (" + usable.map(_._1.name).mkString(", ") + "); using " + usable.head._1.name)
      usable.headOption.map { (m, _) =>
        val path = Renderer.path(id(module)).getOrElse(throw new GeneratorException("no source path for " + module.fullName))
        (path + "." + Renderer.name(m.name), PrivateLayout.render(using q)(cls))
      }

  /** The storage behind a property (7.3; phase 1b): a `val`, `var` or `lazy val` that is neither abstract nor `inline`.
    * Its annotations are the occurrences of the property's annotations (on `sites`, 8.4) written on the symbol itself.
    */
  private def fieldOf(s: Symbol, kind: PropertyKind, sites: List[Symbol]): Option[FieldSpec] =
    val stored = kind == PropertyKind.Val || kind == PropertyKind.Var || kind == PropertyKind.LazyVal
    if !stored || s.flags.is(Flags.Deferred) || s.flags.is(Flags.Inline) then None
    else
      val own = sourceOrderedWithSite(sites).zipWithIndex.collect { case ((_, 0), i) => i }.toVector
      Some(FieldSpec(s.annotations.exists(_.tpe.typeSymbol.fullName == StaticAnnotationClass), own))

  private val StaticAnnotationClass = "scala.annotation.static"

  /** The described direct children of sealed `cls` (7.2; phase 1b), in the order of `Symbol.children`: a class or trait
    * itself, an object through its module class; a singleton enum case is a value and is left out, as is every child
    * this run does not describe. The compiler lists `cls` itself among its children when it has a local child (a marker
    * that a match on it cannot be exhaustive, seen in this work); that entry is left out too.
    */
  private def sealedChildrenOf(cls: Symbol): List[String] =
    cls.children.flatMap { c =>
      val cs = if c.isClassDef then c else if c.flags.is(Flags.Module) then c.moduleClass else Symbol.noSymbol
      if cs.isNoSymbol || cs == cls then None else Some(id(cs)).filter(describedHere)
    }

  private val PrivateAccessClass = "com.anjunar.scalaee.reflection.PrivateAccess"

  private val ArraysDirective = "com.anjunar.scalaee.reflection.annotation.arrays"

  private val Intrinsics = Set("scala.runtime.Arrays$.newArray", "scala.StringContext.f")

  /** A property as found in the class body, before setters are paired with parameterless defs. */
  private final case class RawProperty(symbol: Symbol, name: String, kind: PropertyKind, tpe: Type, writable: Boolean, token: Type, experimental: Boolean)

  /** The type whose erasure is the class token (6.9): the type itself, except the singleton type of a value that is no
    * object (`TimeUnit.DAYS.type`, an enum case), which erases to its widened type (milestone 8, found by the corpus run).
    * If the widened type names a class that generated code cannot access (`ClassTag.Boolean.type` widens to the
    * `private[reflect]` `ManifestFactory.BooleanManifest`; final corpus run), the token is `Object`.
    */
  private def tokenType(t: TypeRepr): Type = t.dealias match
    case tr: TermRef if !tr.termSymbol.flags.is(Flags.Module) =>
      val widened = tr.widen
      if mentionsExperimental(widened) then Type.Class(com.anjunar.scalaee.reflection.SymbolId("java/lang/Object#")) else toType(widened)
    case _ => toType(t)

  /** Positions of class literals, in order of first use. */
  private final class ClassTokens:
    private val positions = scala.collection.mutable.LinkedHashMap.empty[String, Int]
    def apply(literal: String): Int = positions.getOrElseUpdate(literal, positions.size)
    def result: Vector[String] = positions.keys.toVector

  /** Ancestors whose members are never flattened (7.4: members of `Any`, `AnyRef`, `Object` and `Product` are excluded;
    * likewise the other universal traits of case classes and enums). Java-defined ancestors wait for phase 2.
    */
  private val NotFlattened = Set(
    "scala.Any", "scala.AnyRef", "java.lang.Object", "scala.Matchable", "scala.Product", "scala.Equals", "java.io.Serializable",
    "scala.Serializable", "scala.AnyVal", "scala.reflect.Enum", "scala.runtime.EnumValue", "java.lang.Enum", "java.lang.Record"
  )

  /** The members of the ancestors of `cls` that have no descriptor, flattened into `cls` (7.4, ADR-012; milestone 3b): an
    * ancestor is flattened into `cls` unless a described base class of `cls` has it among its own base classes (then it
    * is flattened into that one, or described). Its public members that `cls` does not override, with types as seen
    * from `cls` (`memberType` of `cls`'s this-type), get positions after the declared ones; their id is the ancestor's
    * member id and `inheritedFrom` names the ancestor.
    */
  private def flattened(
      cls: Symbol,
      bases: List[Symbol],
      env: Renderer.Env,
      tokens: ClassTokens,
      tasty: String,
      firstProperty: Int,
      firstMethod: Int,
      positions: mutable.Builder[(String, String), Map[String, String]],
      defaults: mutable.Builder[(String, Either[String, Map[Int, String]]), Map[String, Either[String, Map[Int, String]]]]
  ): (List[PropertySpec], List[MethodSpec]) =
    val ancestors = bases.drop(1)
    val described = ancestors.filter(hasDescriptor)
    val flatten = ancestors.filter { b =>
      !hasDescriptor(b) && !NotFlattened(b.fullName) && !b.flags.is(Flags.JavaDefined) &&
        !described.exists(d => d.typeRef.baseClasses.contains(b))
    }
    if flatten.isEmpty then (Nil, Nil)
    else
      val self  = This(cls).tpe
      val props = ArrayBuffer.empty[PropertySpec]
      val meths = ArrayBuffer.empty[MethodSpec]
      val seen  = mutable.HashSet.empty[String]
      flatten.foreach { b =>
        b.declarations.filter(m => m.isTerm && !m.isClassConstructor && !m.flags.is(Flags.Module) && describable(m) && !m.name.endsWith("_=")).foreach { m =>
          // Scala's member lookup: `m` is the member of `cls` unless a class before `b` in the linearisation declares a
          // matching member (`overridingSymbol` looks at one class's declarations only, so every earlier class is asked;
          // final corpus run: `IterableOps#drop` hides `IterableOnceOps#drop`).
          val hidden = bases.iterator.takeWhile(_ != b).exists { d =>
            val o = m.overridingSymbol(d)
            !o.isNoSymbol && o != m
          }
          val mid        = id(m)
          if !hidden && seen.add(m.name + "/" + mid) then
            try
              positions += mid -> position(m, tasty)
              val (refs, copies, _) = inheritance(m, None, tasty)
              val memberType = self.memberType(m) match
                case ByNameType(u) => u
                case other         => other
              val restricted = isExperimental(m) || mentionsExperimental(memberType)
              val isProperty = m.isValDef || (m.isDefDef && m.paramSymss.isEmpty)
              if isProperty then
                val tpe     = toType(memberType)
                val i       = firstProperty + props.size
                val mutable = m.flags.is(Flags.Mutable)
                val pkind   = if mutable then PropertyKind.Var else if m.flags.is(Flags.Lazy) then PropertyKind.LazyVal else if m.isValDef then PropertyKind.Val else PropertyKind.Def
                props += PropertySpec(
                  id = mid,
                  name = m.name,
                  kind = pkind,
                  field = fieldOf(m, pkind, List(m)),
                  tpe = tpe,
                  runtimeClass = tokens(if restricted then Renderer.ObjectClass else Renderer.erasure(tokenType(memberType), env).getOrElse(Renderer.ObjectClass)),
                  getter = i,
                  setter = if mutable && !restricted then i else -1,
                  annotations = annotationsOf(List(m), tasty),
                  overrides = refs,
                  copiedAnnotations = copies,
                  notReadable =
                    if m.flags.is(Flags.Inline) then Some("inline method")
                    else if restricted then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
                    else None,
                  inheritedFrom = Some(id(b))
                )
              else
                // The signature as seen from `cls`: type parameters, clauses with their kinds, result.
                val typeParams = ArrayBuffer.empty[TypeParameterSpec]
                val clauses    = ArrayBuffer.empty[ParameterClause]
                var t          = memberType
                var syms       = m.paramSymss
                var generic    = false
                var done       = false
                while !done do
                  t match
                    case pt: PolyType =>
                      generic = true
                      conversion.polyOwner = Some((pt, mid))
                      typeParams ++= pt.paramNames.zip(pt.paramBounds).map((n, bd) => TypeParameterSpec(n, Variance.Invariant, toType(bd.low), toType(bd.hi)))
                      t = pt.resType
                      syms = syms.drop(1)
                    case mt: MethodType =>
                      val ps   = syms.headOption.getOrElse(Nil)
                      val kind =
                        if ps.exists(_.flags.is(Flags.Given)) then ClauseKind.Using
                        else if ps.exists(_.flags.is(Flags.Implicit)) then ClauseKind.Implicit
                        else ClauseKind.Plain
                      clauses += ParameterClause(
                        kind,
                        mt.paramNames.zip(mt.paramTypes).zipWithIndex.map { case ((n, pt0), k) =>
                          val ptpe = toType(pt0)
                          val sym  = ps.lift(k)
                          ParameterSpec(
                            n,
                            ptpe,
                            tokens(if mentionsExperimental(pt0) then Renderer.ObjectClass else Renderer.erasure(tokenType(pt0), env).getOrElse(Renderer.ObjectClass)),
                            sym.fold(List.empty[AnnotationSpec])(s => annotationsOf(List(s), tasty)),
                            Nil,
                            hasDefault = sym.exists(_.flags.is(Flags.HasDefault))
                          )
                        }
                      )
                      t = mt.resType
                      syms = syms.drop(1)
                    case _ => done = true
                val i = firstMethod + meths.size
                val reason =
                  if m.flags.is(Flags.Inline) then Some("inline method")
                  else if restricted then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
                  else if generic then Some("generic member of an ancestor without descriptor: described, not invoked in phase 1")
                  else None
                if clauses.exists(_.parameters.exists(_.hasDefault)) then defaults += mid -> Left("member of an ancestor without descriptor (its default getters are not called)")
                meths += MethodSpec(
                  id = mid,
                  name = m.name,
                  index = if reason.isDefined then -1 else i,
                  typeParameters = typeParams.toList,
                  clauses = clauses.toList,
                  returnType = toType(t),
                  annotations = annotationsOf(List(m), tasty),
                  notInvocable = reason,
                  overrides = refs,
                  copiedAnnotations = copies,
                  modifiers = MethodModifiers(
                    isAbstract = m.flags.is(Flags.Deferred),
                    isFinal = m.flags.is(Flags.Final),
                    isOverride = m.flags.is(Flags.Override),
                    isInline = m.flags.is(Flags.Inline),
                    isExtension = m.flags.is(Flags.ExtensionMethod),
                    isInfix = m.flags.is(Flags.Infix)
                  ),
                  inheritedFrom = Some(id(b))
                )
            catch
              case e: VirtualMachineError => throw e
              case e: Throwable =>
                report(Diagnostic.Unreadable, "warning", m, tasty,
                  "member " + mid + " of " + b.fullName + " is not flattened into " + cls.fullName + ": " + describeError(e))
            finally conversion.polyOwner = None
        }
      }
      (props.toList, meths.toList)

  /** Public, written by the user, not a compiler artefact (default getters and other `$` names). */
  private def describable(s: Symbol): Boolean =
    isPublic(s) && !s.flags.is(Flags.Synthetic) && !s.flags.is(Flags.Artifact) && !s.name.contains('$')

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
    * `env` (the class's type parameters and, for a method, its own). `copies` holds the annotations copied into
    * parameters by position (clause, index within the clause), for methods (8.7).
    */
  private def clauses(d: DefDef, tasty: String, env: Renderer.Env, tokens: ClassTokens, copies: Option[Map[(Int, Int), List[AnnotationSpec]]]): List[ParameterClause] =
    d.paramss.collect { case c: TermParamClause => c }.zipWithIndex.map { (c, ci) =>
      val kind = if c.isGiven then ClauseKind.Using else if c.isImplicit then ClauseKind.Implicit else ClauseKind.Plain
      ParameterClause(
        kind,
        c.params.zipWithIndex.map { (p, pi) =>
          val tpe = toType(p.tpt.tpe)
          ParameterSpec(
            p.name,
            tpe,
            tokens(if mentionsExperimental(p.tpt.tpe) then Renderer.ObjectClass else Renderer.erasure(tokenType(p.tpt.tpe), env).getOrElse(Renderer.ObjectClass)),
            annotationsOf(List(p.symbol), tasty),
            copies.flatMap(_.get((ci, pi))).getOrElse(Nil),
            hasDefault = p.symbol.flags.is(Flags.HasDefault)
          )
        }
      )
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Inheritance of annotations (8.7, ADR-025)

  /** The term parameter clauses of a method symbol, without type parameter clauses. */
  private def termParamss(m: Symbol): List[List[Symbol]] =
    m.paramSymss.filterNot(ps => ps.nonEmpty && ps.head.isTypeParam)

  /** For a property getter or a method: the members it overrides that the runtime can read (their owner has a
    * descriptor and describes them), plus those whose annotations were copied; the copied annotations of the member;
    * and those of its parameters by position.
    */
  private def inheritance(member: Symbol, method: Option[DefDef], tasty: String): (List[String], List[AnnotationSpec], Map[(Int, Int), List[AnnotationSpec]]) =
    val refs        = ArrayBuffer.empty[String]
    val copies      = ArrayBuffer.empty[AnnotationSpec]
    val paramCopies = mutable.LinkedHashMap.empty[(Int, Int), List[AnnotationSpec]]
    val shape       = method.map(d => termParamss(d.symbol).map(_.size)).getOrElse(Nil)
    member.allOverriddenSymbols.foreach { o =>
      if hasDescriptor(o.owner) && describable(o) then refs += id(o)
      else
        val own = copiesOf(o, member, tasty)
        val ps =
          for
            (clause, ci) <- termParamss(o).zipWithIndex
            (p, pi)      <- clause.zipWithIndex
            if ci < shape.size && pi < shape(ci)
            a            <- copiesOf(p, member, tasty, Some(id(o)))
          yield ((ci, pi), a)
        if own.nonEmpty || ps.nonEmpty then
          refs += id(o)
          copies ++= own
          ps.foreach((k, a) => paramCopies(k) = paramCopies.getOrElse(k, Nil) :+ a)
    }
    (refs.toList, copies.toList, paramCopies.toMap)

  /** The inheritable annotations declared on `ancestor` (a class, a member or a parameter), copied with their source:
    * `ancestor` itself, or `sourceOverride` (for a parameter, its method).
    */
  private def copiesOf(ancestor: Symbol, into: Symbol, tasty: String, sourceOverride: Option[String] = None): List[AnnotationSpec] =
    val source = sourceOverride.getOrElse(id(ancestor))
    val copies = sourceOrdered(List(ancestor)).collect {
      case term if !isNotInherited(term.tpe.typeSymbol) => annotation(term, term.tpe.typeSymbol, into, tasty).copy(source = source)
    }
    if copies.nonEmpty then copiedFrom += enclosingClass(ancestor)
    copies

  // ---------------------------------------------------------------------------------------------------------------
  // Annotations (8.1, 8.4, 8.6, ADR-022)

  private val NotInheritedClass = "com.anjunar.scalaee.reflection.annotation.notInherited"

  private def isNotInherited(cls: Symbol): Boolean =
    cls.annotations.exists(_.tpe.typeSymbol.fullName == NotInheritedClass)

  private def isInternalAnnotation(cls: Symbol): Boolean =
    val n = cls.fullName
    n.startsWith("scala.annotation.internal.") || n.startsWith("scala.annotation.unchecked.")

  /** The Scala annotations of `sites` (one element, or the sites of a property, 8.4), in source order: by the start of
    * the annotation tree, then by the element. `Symbol.annotations` lists them in reverse source order
    * (docs/ap0r/prestudy.md 8); the reverse is the fallback where a tree has no position. Compiler-internal and Java
    * annotations are left out; an occurrence that two sites share is kept once.
    */
  private def sourceOrdered(sites: List[Symbol]): List[Term] = sourceOrderedWithSite(sites).map(_._1)

  /** As [[sourceOrdered]], each occurrence with the index of the site it was taken from; an occurrence that two sites
    * share counts for the first of them.
    */
  private def sourceOrderedWithSite(sites: List[Symbol]): List[(Term, Int)] =
    val all = sites.zipWithIndex.flatMap { (s, si) =>
      val as = s.annotations
      as.zipWithIndex.map((t, i) => (t, si, as.size - 1 - i))
    }.filter((t, _, _) => !isInternalAnnotation(t.tpe.typeSymbol) && !t.tpe.typeSymbol.flags.is(Flags.JavaDefined))
    def start(t: Term): Int =
      try
        val p = t.pos
        if p.sourceFile.path.isEmpty then -1 else p.start
      catch case _: Throwable => -1
    val keyed = all.map((t, si, rev) => (t, start(t), si, rev))
    val sorted =
      if keyed.forall(_._2 >= 0) then keyed.sortBy(k => (k._2, k._3, k._4))
      else keyed.sortBy(k => (k._3, k._4))
    val seen = mutable.HashSet.empty[(Int, String)]
    sorted.collect { case (t, st, si, _) if st < 0 || seen.add((st, t.tpe.typeSymbol.fullName)) => (t, si) }

  /** The declared annotations of an element (`sites` as for [[sourceOrdered]]); Java annotations are reported. */
  private def annotationsOf(sites: List[Symbol], tasty: String): List[AnnotationSpec] =
    val owner = sites.head
    sites.foreach { s =>
      s.annotations.foreach { term =>
        val cls = term.tpe.typeSymbol
        if !isInternalAnnotation(cls) && cls.flags.is(Flags.JavaDefined) then
          report(Diagnostic.JavaAnnotation, "info", s, tasty, "Java annotation @" + cls.fullName + " on " + s.fullName + " is not modelled (ADR-022)")
      }
    }
    sourceOrdered(sites).map { term =>
      val cls = term.tpe.typeSymbol
      if isNotInherited(cls) then out.notInherited += id(cls)
      annotation(term, cls, owner, tasty)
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
        isPublic(cls.primaryConstructor) && unevaluated.isEmpty && values.forall(Renderer.literal(_).isDefined) && !isExperimental(cls)
    if !instantiable then
      val why =
        if unevaluated.nonEmpty then "argument outside the supported subset: " + unevaluated.mkString(", ")
        else "annotation class cannot be instantiated from generated code"
      report(Diagnostic.AnnotationNotEvaluable, "warning", owner, tasty, "@" + cls.fullName + " on " + owner.fullName + ": no typed instance, " + why)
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
    if !silent then out.diagnostics += Diagnostic(code, severity, position(s, tasty), message)

  // ---------------------------------------------------------------------------------------------------------------
  // Discovery scope (phase 3; 9.1, 12.2: reflectionScope, reflectionInclude, reflectionExclude; @reflect, @unreflected)

  private val ReflectClass     = "com.anjunar.scalaee.reflection.annotation.reflect"
  private val UnreflectedClass = "com.anjunar.scalaee.reflection.annotation.unreflected"

  private def carries(s: Symbol, annotationClass: String): Boolean =
    s.annotations.exists(_.tpe.typeSymbol.fullName == annotationClass)

  /** The classes the selection describes, in the order of `found`. Include and exclude globs and `@unreflected` admit
    * classes; with the `Annotated` scope the roots are the admitted classes that carry `@reflect`, or an annotation whose
    * class carries `@reflect`, written on them or inherited from a base class (8.7, without `@notInherited` ones); to them
    * come, transitively, the admitted classes of the module that their public members' signatures name. An enum brings
    * its cases with parameters. The classes left out are reported once, as R122.
    */
  private def select(found: List[Found]): List[Found] =
    val sel = out.selection
    if sel.isDefault && !found.exists(f => carries(f.cd.symbol, UnreflectedClass)) then found
    else
      val admitted = found.filter(f => sel.admits(fullNameOf(f.cd.symbol)) && !carries(f.cd.symbol, UnreflectedClass))
      val chosen =
        if !sel.annotated then admitted
        else
          val allowed = admitted.map(_.cd.symbol).toSet
          def isRoot(s: Symbol): Boolean =
            carries(s, ReflectClass) ||
              This(s).tpe.baseClasses.exists { b =>
                b.annotations.exists { a =>
                  val ac = a.tpe.typeSymbol
                  (b == s || !isNotInherited(ac)) && carries(ac, ReflectClass)
                }
              }
          val selected = mutable.LinkedHashSet.empty[Symbol]
          val queue    = mutable.Queue.empty[Symbol]
          admitted.map(_.cd.symbol).filter(s => try isRoot(s) catch { case e: VirtualMachineError => throw e; case _: Throwable => false }).foreach { s =>
            selected += s
            queue += s
          }
          while queue.nonEmpty do
            signatureClasses(queue.dequeue()).foreach { r =>
              if allowed(r) && !selected(r) then
                selected += r
                queue += r
            }
          admitted.filter { f =>
            val s = f.cd.symbol
            selected(s) || (isEnumCaseClass(s) && selected(s.owner.companionClass))
          }
      val left = found.filterNot(chosen.contains)
      if left.nonEmpty then
        val names = left.map(f => fullNameOf(f.cd.symbol))
        out.diagnostics += Diagnostic(
          Diagnostic.OutOfScope, "info", left.head.tasty,
          left.size.toString + " classes are outside the selection and not described (" +
            (if sel.annotated then "reflectionScope Annotated, " else "") + "reflectionInclude, reflectionExclude, @unreflected): " +
            names.take(20).mkString(", ") + (if names.size > 20 then ", ..." else "")
        )
      chosen

  /** The classes named in the signatures of the public constructors, properties and methods `cls` declares. */
  private def signatureClasses(cls: Symbol): Set[Symbol] =
    val acc  = mutable.LinkedHashSet.empty[Symbol]
    val self = This(cls).tpe
    def visit(t: TypeRepr, depth: Int): Unit =
      if depth < 40 then
        t match
          case MethodType(_, params, res) => params.foreach(visit(_, depth + 1)); visit(res, depth + 1)
          case PolyType(_, bounds, res)   => bounds.foreach(visit(_, depth + 1)); visit(res, depth + 1)
          case ByNameType(u)              => visit(u, depth + 1)
          case AppliedType(c, args)       => visit(c, depth + 1); args.foreach(visit(_, depth + 1))
          case AnnotatedType(u, _)        => visit(u, depth + 1)
          case AndType(l, r)              => visit(l, depth + 1); visit(r, depth + 1)
          case OrType(l, r)               => visit(l, depth + 1); visit(r, depth + 1)
          case TypeBounds(lo, hi)         => visit(lo, depth + 1); visit(hi, depth + 1)
          case Refinement(parent, _, info) => visit(parent, depth + 1); visit(info, depth + 1)
          case tr: TypeRef =>
            val s = tr.typeSymbol
            if s.isClassDef then acc += s
            else if s.isAliasType then visit(tr.dealias, depth + 1)
          case tr: TermRef =>
            val m = tr.termSymbol
            if !m.isNoSymbol && m.flags.is(Flags.Module) then acc += m.moduleClass
          case _ => ()
    val members = (cls.declaredMethods ++ cls.declaredFields).filter(isPublic)
    members.foreach { m =>
      try visit(self.memberType(m), 0)
      catch
        case e: VirtualMachineError => throw e
        case _: Throwable           => ()
    }
    acc.toSet

  // ---------------------------------------------------------------------------------------------------------------
  // Build manifest: hashes of copied annotations (phase 3; Q-24, R23, 8.7)

  /** While hashing an ancestor's annotations nothing is reported: the hash reads them, it describes nothing. */
  private var silent = false

  /** The ancestors without descriptor whose annotations [[copiesOf]] copied into a class of this module. */
  private val copiedFrom = mutable.LinkedHashSet.empty[Symbol]

  /** The class that declares `s`: `s` itself for a class, the owner for a member, the owner's owner for a parameter. */
  private def enclosingClass(s: Symbol): Symbol =
    var c = s
    while !c.isNoSymbol && !c.isClassDef do c = c.owner
    c

  /** A canonical text of every inheritable annotation of `cls` (8.7): those of the class, of its declared members and of
    * their parameters by position, as [[copiesOf]] would copy them, without `@notInherited` ones. It depends on the class
    * alone, not on the classes that inherit from it, so that a downstream generator computes the same text from the same
    * TASTy and a different one from another version of the class.
    */
  private def inheritableAnnotationText(cls: Symbol): String =
    val previous = silent
    silent = true
    try
      def render(a: AnnotationSpec): String =
        a.annotationType + a.names.zip(a.values).map((n, v) => n + "=" + v).mkString("(", ",", ")")
      def of(s: Symbol): List[String] =
        sourceOrdered(List(s)).collect { case t if !isNotInherited(t.tpe.typeSymbol) => render(annotation(t, t.tpe.typeSymbol, cls, "")) }
      val members = (cls.declaredMethods ++ cls.declaredFields).filter(m => isPublic(m) || m.flags.is(Flags.Protected)).sortBy(id)
      val lines = of(cls).map("c " + _) ++ members.flatMap { m =>
        of(m).map(a => "m " + id(m) + " " + a) ++
          termParamss(m).zipWithIndex.flatMap((clause, ci) => clause.zipWithIndex.flatMap((p, pi) => of(p).map(a => "p " + id(m) + " " + ci + " " + pi + " " + a)))
      }
      lines.mkString("", "\n", "\n")
    finally silent = previous

  private def annotationHash(cls: Symbol): String =
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(inheritableAnnotationText(cls).getBytes(java.nio.charset.StandardCharsets.UTF_8))
    digest.take(8).map(b => f"${b & 0xff}%02x").mkString

  /** Records the hash of every ancestor this module copied annotations from (Q-24). */
  def recordAncestorHashes(): Unit =
    copiedFrom.foreach { c =>
      try out.ancestorHashes(c.fullName) = annotationHash(c)
      catch
        case e: VirtualMachineError => throw e
        case e: Throwable           => out.diagnostics += Diagnostic(Diagnostic.ManifestHash, "warning", c.fullName, "the hash of the annotations of " + c.fullName + " could not be computed: " + describeError(e))
    }

  /** Q-24, R23: an upstream module copied the annotations of an ancestor without descriptor; if the ancestor on this
    * module's classpath has other inheritable annotations than the version the upstream module was generated against
    * (dependency eviction, or a build that skipped that module's generator), its copies are stale: warn, naming both.
    */
  def compareManifestHashes(): Unit =
    lookup.read.problems.foreach(p => out.diagnostics += p.diagnostic)
    for
      found      <- lookup.read.manifests
      (name, up) <- found.manifest.annotationHashes
    do
      val cls =
        try Some(Symbol.requiredClass(name)).filter(s => !s.isNoSymbol)
        catch
          case e: VirtualMachineError => throw e
          case _: Throwable           => None
      cls.foreach { c =>
        val here =
          try Some(annotationHash(c))
          catch
            case e: VirtualMachineError => throw e
            case _: Throwable           => None
        here.filter(_ != up).foreach { h =>
          out.diagnostics += Diagnostic(
            Diagnostic.ManifestHash, "warning", found.source,
            "module " + found.manifest.moduleId + " copied the annotations of " + name + " (8.7) from another version of it than the one on this classpath " +
              "(annotation hash " + up + " there, " + h + " here): its descriptors carry the annotations of that version. " +
              "Rebuild " + found.manifest.moduleId + " against this version of " + name + ", or align the versions (R23)."
          )
        }
      }
