package anjunar.reflection.compiler

import scala.collection.mutable
import scala.quoted.*
import scala.reflect.NameTransformer

/** Derives the JVM reference of a Scala member from TASTy (AP0-R prototype; ported from the pre-study's generator,
  * `spikes/java-reflection/generator/extract.scala`, whose rules were checked against 1,061 fixture members and 20,518
  * synthetic ones). Owner chain, encoded name or `@targetName`, parameter descriptors from `Symbol.signature`; the
  * result descriptor from `Symbol.signature` where it has one and from the generator's own erasure otherwise
  * (parameterless members); arrays of value classes always from the own erasure (`Symbol.signature` erases them to
  * the underlying type, the back end does not).
  *
  * Nothing here reads class files: every reference is checked by [[ClassFileCheck]] before it is used.
  */
final class JvmDerivation[Q <: Quotes](val q: Q):
  import q.reflect.*

  private given Quotes = q

  /** Binary name with dots: `fx.nesting.Outer$Inner`, `fx.nesting.Outer$`. */
  def binaryOf(sym: Symbol): String =
    val owner = sym.owner
    if owner.isPackageDef then
      val pkg = owner.fullName
      (if pkg == "<empty>" || pkg == "<root>" then "" else pkg + ".") + sym.name
    else
      val outer = binaryOf(owner)
      outer + (if outer.endsWith("$") then "" else "$") + sym.name

  def internalOf(sym: Symbol): String = binaryOf(sym).replace('.', '/')

  private val sigCache = mutable.HashMap[String, Symbol]()

  /** Resolves a signature class name such as `fx.nesting.Outer$.Deep$.Deeper` (docs/ap0/proxy-poc.md 4.2). */
  private def resolve(name: String): Symbol = sigCache.getOrElseUpdate(
    name, {
      val segs = name.split('.').toList
      def classes(owner: Symbol, rest: List[String]): Option[Symbol] = rest match
        case Nil => Some(owner)
        case s :: tail =>
          val m =
            if s.endsWith("$") then
              val module = owner.fieldMember(s.dropRight(1))
              if module.exists then module.moduleClass else Symbol.noSymbol
            else owner.typeMember(s)
          if m.exists && m.isClassDef then classes(m, tail) else None
      def pkg(k: Int): Symbol =
        if k == 0 then defn.RootPackage
        else
          try Symbol.requiredPackage(segs.take(k).mkString("."))
          catch case _: Throwable => Symbol.noSymbol
      (segs.length - 1 to 0 by -1).iterator
        .flatMap(k => if pkg(k).exists then classes(pkg(k), segs.drop(k)) else None)
        .nextOption()
        .getOrElse(throw new IllegalStateException("cannot resolve signature class " + name))
    }
  )

  private val primSig = Map(
    "scala.Boolean" -> "Z", "scala.Byte" -> "B", "scala.Char" -> "C", "scala.Short" -> "S", "scala.Int" -> "I",
    "scala.Long" -> "J", "scala.Float" -> "F", "scala.Double" -> "D", "scala.Unit" -> "V"
  )

  /** JVM descriptor of a `Symbol.signature` name. */
  def sigDesc(s: String): String =
    if s.endsWith("[]") then "[" + sigDesc(s.dropRight(2))
    else
      primSig.get(s) match
        case Some(d) => d
        case None =>
          s match
            case "scala.Nothing" | "scala.runtime.Nothing$"                        => "Lscala/runtime/Nothing$;"
            case "scala.Null" | "scala.runtime.Null$"                              => "Lscala/runtime/Null$;"
            case "scala.Any" | "scala.AnyRef" | "scala.AnyVal" | "scala.Matchable" => "Ljava/lang/Object;"
            case _                                                                 => "L" + internalOf(resolve(s)) + ";"

  // ---------------------------------------------------------------------------------------------- own erasure

  private def isPrimitive(sym: Symbol) = defn.ScalaPrimitiveValueClasses.contains(sym)

  def isValueClass(sym: Symbol): Boolean =
    sym.isClassDef && !isPrimitive(sym) && !sym.flags.is(Flags.Module) && !sym.flags.is(Flags.Trait) &&
      sym != defn.AnyValClass && sym.typeRef.baseClasses.contains(defn.AnyValClass)

  def vcAccessorSym(vc: Symbol): Symbol =
    vc.declarations.find(d => d.flags.is(Flags.ParamAccessor) && d.isTerm && !d.isDefDef).get

  private val primDesc = Map(
    "Boolean" -> "Z", "Byte" -> "B", "Char" -> "C", "Short" -> "S", "Int" -> "I", "Long" -> "J", "Float" -> "F",
    "Double" -> "D"
  )

  private def upperBound(t: TypeRepr): TypeRepr = t match
    case pr: ParamRef =>
      pr.binder match
        case pt: PolyType => pt.paramBounds(pr.paramNum).hi
        case _            => TypeRepr.of[Any]
    case tr: TypeRef =>
      tr.typeSymbol.tree match
        case TypeDef(_, rhs) =>
          rhs match
            case TypeBoundsTree(_, hi) => hi.tpe
            case tt: TypeTree =>
              tt.tpe match
                case TypeBounds(_, hi) => hi
                case other             => other
            case _ => TypeRepr.of[Any]
        case _ => TypeRepr.of[Any]
    case _ => TypeRepr.of[Any]

  private def classSymOf(t: TypeRepr): Symbol =
    val s = t.dealias.typeSymbol
    if s.isClassDef then s else classSymOf(upperBound(t.dealias))

  private def isScalaTrait(s: Symbol) = s.flags.is(Flags.Trait) && !s.flags.is(Flags.JavaDefined)

  /** Scala 3's erasedLub (TypeErasure.erasedLub), for two class types. */
  private def erasedLub(a: TypeRepr, b: TypeRepr): TypeRepr =
    if b.dealias.typeSymbol == defn.NullClass then a
    else if a.dealias.typeSymbol == defn.NullClass then b
    else
      val cls2       = classSymOf(b)
      val supers     = classSymOf(a).typeRef.baseClasses.filter(c => cls2.typeRef.derivesFrom(c))
      val candidates = supers.takeWhile(isScalaTrait) ++ supers.dropWhile(isScalaTrait).take(1)
      val minimums   = candidates.filter(c => candidates.forall(x => !x.typeRef.derivesFrom(c) || x == c))
      minimums.lastOption.map(_.typeRef).getOrElse(TypeRepr.of[Object])

  /** Scala 3's erasedGlb: classes before traits, subclasses before superclasses, then the smaller full name. */
  private def erasedGlb(a: TypeRepr, b: TypeRepr): TypeRepr =
    val c1 = classSymOf(a); val c2 = classSymOf(b)
    val t1 = c1.flags.is(Flags.Trait); val t2 = c2.flags.is(Flags.Trait)
    if !t1 && t2 then a
    else if t1 && !t2 then b
    else if c1.typeRef.derivesFrom(c2) then a
    else if c2.typeRef.derivesFrom(c1) then b
    else if c1.fullName <= c2.fullName then a
    else b

  /** Descriptor of the erasure of `t`; `pos` is `result`, `param`, `elem` or `boxed`. */
  def erase(t0: TypeRepr, pos: String): String =
    val t = t0.dealias
    t match
      case ByNameType(_)            => "Lscala/Function0;"
      case AnnotatedType(u, _)      => erase(u, pos)
      case AndType(a, b)            => erase(erasedGlb(a, b), pos)
      case OrType(a, b)             => erase(erasedLub(a, b), pos)
      case ConstantType(_)          => erase(t.widen, pos)
      case tr: TermRef              => erase(tr.widen, pos)
      case Refinement(parent, _, _) => erase(parent, pos)
      case pt: PolyType             => erase(pt.resType, pos)
      case AppliedType(tycon, args) =>
        val ts = tycon.dealias.typeSymbol
        if ts == defn.ArrayClass then arrayOf(args.head)
        else if ts == defn.RepeatedParamClass then "Lscala/collection/immutable/Seq;"
        else if !ts.isClassDef then erase(upperBound(tycon.dealias) match { case _: TypeLambda => TypeRepr.of[Any]; case u => u }, pos)
        else if isValueClass(ts) && pos != "elem" then vcUnderlying(t, ts, pos)
        else classDesc(ts, pos)
      case tr: TypeRef if tr.typeSymbol.isClassDef =>
        val s = tr.typeSymbol
        if isValueClass(s) && pos != "elem" then vcUnderlying(t, s, pos) else classDesc(s, pos)
      // type parameters, abstract types and opaque types (whose right-hand side `upperBound` returns)
      case _: TypeRef | _: ParamRef => erase(upperBound(t), pos)
      case _                        => throw new IllegalStateException("cannot erase " + t.show)

  /** The underlying descriptor of a value class (boxed when the underlying type is a type parameter). */
  private def vcUnderlying(t: TypeRepr, vc: Symbol, pos: String): String =
    val acc      = vcAccessorSym(vc)
    val declared = declaredType(acc)
    val generic  = declared.dealias.typeSymbol.isTypeParam || !declared.dealias.typeSymbol.isClassDef
    erase(t.memberType(acc), if generic then "boxed" else pos)

  private def arrayOf(elem0: TypeRepr): String =
    val elem = elem0.dealias
    val classLike = elem match
      case AppliedType(tc, _)     => tc.dealias.typeSymbol.isClassDef
      case _: AndType | _: OrType => true
      case _                      => elem.typeSymbol.isClassDef
    if classLike then "[" + erase(elem, "elem")
    else
      val ub = upperBound(elem)
      if ub <:< TypeRepr.of[AnyRef] && !(ub =:= TypeRepr.of[Any]) then "[" + erase(ub, "elem") else "Ljava/lang/Object;"

  private val boxes = Map(
    "Z" -> "Ljava/lang/Boolean;", "B" -> "Ljava/lang/Byte;", "C" -> "Ljava/lang/Character;", "S" -> "Ljava/lang/Short;",
    "I" -> "Ljava/lang/Integer;", "J" -> "Ljava/lang/Long;", "F" -> "Ljava/lang/Float;", "D" -> "Ljava/lang/Double;"
  )

  private def classDesc(s: Symbol, pos: String): String =
    if isPrimitive(s) then
      if s == defn.UnitClass then (if pos == "result" then "V" else "Lscala/runtime/BoxedUnit;")
      else if pos == "boxed" then boxes(primDesc(s.name))
      else primDesc(s.name)
    else if s == defn.AnyClass || s == defn.AnyValClass || s == defn.MatchableClass || s.fullName == "scala.Singleton" then
      "Ljava/lang/Object;"
    else if s == defn.NothingClass then "Lscala/runtime/Nothing$;"
    else if s == defn.NullClass then "Lscala/runtime/Null$;"
    else if s.fullName.startsWith("scala.ContextFunction") then "Lscala/Function" + s.name.stripPrefix("ContextFunction") + ";"
    else "L" + internalOf(s) + ";"

  // ------------------------------------------------------------------------------------------------ members

  def declaredType(s: Symbol): TypeRepr = s.tree match
    case vd: ValDef => vd.tpt.tpe
    case dd: DefDef => dd.returnTpt.tpe
    case _          => throw new IllegalStateException("no tree for " + s.fullName)

  def targetName(s: Symbol): Option[String] =
    s.annotations.collectFirst {
      case Apply(Select(New(tpt), _), List(Literal(StringConstant(n)))) if tpt.tpe.typeSymbol.fullName == "scala.annotation.targetName" => n
    }

  /** JVM name: the `@targetName` argument or the encoded Scala name. */
  def jvmName(s: Symbol): String = targetName(s).map(NameTransformer.encode).getOrElse(NameTransformer.encode(s.name))

  /** Contains an `Array[V]` for a value class `V`, where `Symbol.signature` and the back end disagree. */
  private def hasValueClassArray(t: TypeRepr): Boolean =
    def go(x: TypeRepr, depth: Int): Boolean = depth < 12 && (x.dealias match
      case AppliedType(tc, args) =>
        (tc.dealias.typeSymbol == defn.ArrayClass && args.headOption.exists(a => a.dealias.typeSymbol.isClassDef && isValueClass(a.dealias.typeSymbol))) ||
          args.exists(go(_, depth + 1))
      case AnnotatedType(u, _) => go(u, depth + 1)
      case _                   => false)
    go(t, 0)

  private def termParams(d: Symbol): List[Symbol] =
    d.paramSymss.filterNot(_.headOption.exists(_.isTypeParam)).flatten

  private def paramType(p: Symbol): TypeRepr = p.tree.asInstanceOf[ValDef].tpt.tpe

  /** Parameter descriptors of a method or constructor. */
  def parameterDescriptors(d: Symbol): Vector[String] =
    val sig = d.signature
    val fromSig = sig.paramSigs.collect { case s: String => s }.map(sigDesc)
    val ps      = termParams(d)
    if fromSig.size != ps.size then throw new IllegalStateException("signature of " + d.fullName + " has " + fromSig.size + " parameters, TASTy " + ps.size)
    ps.zip(fromSig).map((p, s) => if hasValueClassArray(paramType(p)) then erase(paramType(p), "param") else s).toVector

  /** Result descriptor of a method: from the signature, or from the own erasure for parameterless members and arrays
    * of value classes.
    */
  def resultDescriptor(d: Symbol): String =
    val declared = declaredType(d) match
      case pt: PolyType => pt.resType
      case x            => x
    if !d.isDefDef then erase(declared, "param") // a val's type erases as a value: Unit becomes BoxedUnit
    else if hasValueClassArray(declared) then erase(declared, "result")
    else
      val r = d.signature.resultSig
      if r.nonEmpty then sigDesc(r) else erase(declared, "result")

  /** The value class of a declared type, unless it is by-name or inside another type. */
  def valueClassOf(t: TypeRepr): Option[JvmValueClass] =
    t match
      case ByNameType(_) => None
      case _ =>
        val d = t.dealias
        val s = d.typeSymbol
        if s.isClassDef && isValueClass(s) then
          val acc        = vcAccessorSym(s)
          val underlying = vcUnderlying(d, s, "param")
          Some(JvmValueClass(binaryOf(s), JvmRef("virtual", internalOf(s), jvmName(acc), "()" + underlying, "exact,expanded"), underlying))
        else None

  def isNonPublic(s: Symbol): Boolean =
    val f = s.flags
    f.is(Flags.Private) || f.is(Flags.Protected) || f.is(Flags.PrivateLocal) || f.is(Flags.Local) || s.privateWithin.nonEmpty || s.protectedWithin.nonEmpty

  /** Constructor `d` of class `cls` (`owner` internal name). */
  def constructor(cls: Symbol, d: Symbol, owner: String): JvmMember =
    try
      val params = parameterDescriptors(d)
      val isJavaEnum = !cls.flags.is(Flags.Trait) && cls.typeRef.derivesFrom(Symbol.requiredClass("java.lang.Enum"))
      val desc = params.mkString("(", "", if isJavaEnum then "Ljava/lang/String;I)V" else ")V")
      JvmMember(Vector(JvmRef("ctor", owner, "<init>", desc)), None, unboxes(d), None, isNonPublic(d), params)
    catch case e: Exception => JvmMember.unsupported("cannot derive the JVM constructor: " + e.getMessage)

  private def unboxes(d: Symbol): Vector[(Int, JvmValueClass)] =
    termParams(d).zipWithIndex.flatMap((p, i) => valueClassOf(paramType(p)).map(i -> _)).toVector

  /** A method: `kind` is `interface` for trait members, `virtual` otherwise. */
  def method(d: Symbol, owner: String, kind: String): JvmMember =
    try
      val params = parameterDescriptors(d)
      val desc   = params.mkString("(", "", ")") + resultDescriptor(d)
      val strategy = if isNonPublic(d) then "exact,expanded" else "exact"
      JvmMember(Vector(JvmRef(kind, owner, jvmName(d), desc, strategy)), None, unboxes(d), valueClassOf(declaredType(d) match { case pt: PolyType => pt.resType; case x => x }),
        isNonPublic(d), params)
    catch case e: Exception => JvmMember.unsupported("cannot derive the JVM method: " + e.getMessage)

  /** The getter of a property (a `val`, `var`, `lazy val` or parameterless `def`). A non-public stored `val` or `var`
    * may have no getter at all (the back end elides it unless code outside the class body reads it) or an expanded
    * one; its field is the fallback.
    */
  def getter(s: Symbol, owner: String, kind: String): JvmMember =
    // An object nested in an object has no accessor: it is the static field MODULE$ of its own class (pre-study 3.3).
    if !s.isDefDef && s.flags.is(Flags.Module) && s.owner.flags.is(Flags.Module) then
      val module = internalOf(s.moduleClass)
      return JvmMember(Vector(JvmRef("staticfield", module, "MODULE$", "L" + module + ";")), None, Vector.empty, None, isNonPublic(s), Vector.empty)
    try
      val result = resultDescriptor(s)
      val nonPublic = isNonPublic(s)
      val getterRef = JvmRef(kind, owner, jvmName(s), "()" + result, if nonPublic then "exact,expanded,optional" else "exact")
      val stored    = !s.isDefDef && !s.flags.is(Flags.Lazy) && kind != "interface"
      val fieldRef  = if nonPublic && stored then Vector(JvmRef("field", owner, jvmName(s), erase(declaredType(s), "param"), "exact,expanded,optional")) else Vector.empty
      // A non-public stored property is read through its field first: a getter, where the back end emits one at all,
      // is an implementation detail of code outside the class body.
      val refs = if fieldRef.nonEmpty then fieldRef :+ getterRef else Vector(getterRef)
      JvmMember(refs, None, Vector.empty, valueClassOf(declaredType(s)), nonPublic, Vector.empty)
    catch case e: Exception => JvmMember.unsupported("cannot derive the JVM getter: " + e.getMessage)

  /** The setter of a property: `setter` is the `x_=` symbol if one exists (vars, user-defined setters); a non-public
    * `var` is written through its field (never a final one).
    */
  def setter(s: Symbol, setterSym: Option[Symbol], owner: String, kind: String): JvmMember =
    try
      val nonPublic = isNonPublic(s)
      val valueDesc = erase(declaredType(s), "param")
      val methodRef = setterSym.map { st =>
        val params = parameterDescriptors(st)
        JvmRef(kind, owner, NameTransformer.encode(st.name), params.mkString("(", "", ")V"), if nonPublic then "exact,expanded,optional" else "exact")
      }
      val stored   = !s.isDefDef && s.flags.is(Flags.Mutable) && kind != "interface"
      val fieldRef = if nonPublic && stored then Vector(JvmRef("field", owner, jvmName(s), valueDesc, "exact,expanded,optional")) else Vector.empty
      val refs     = fieldRef ++ methodRef.toVector
      if refs.isEmpty then JvmMember.unsupported("no setter")
      else JvmMember(refs, None, valueClassOf(declaredType(s)).map(0 -> _).toVector, None, nonPublic, Vector(valueDesc))
    catch case e: Exception => JvmMember.unsupported("cannot derive the JVM setter: " + e.getMessage)

  /** The constructor and default getters of an annotation class. */
  def annotationClass(cls: Symbol): Option[JvmAnnotationClass] =
    try
      val ctor   = cls.primaryConstructor
      val params = parameterDescriptors(ctor)
      val owner  = internalOf(cls)
      val companion = if cls.companionModule.exists then Some(internalOf(cls.companionModule.moduleClass)) else None
      val ps = termParams(ctor).zipWithIndex.map { (p, i) =>
        val getter =
          if p.flags.is(Flags.HasDefault) then
            companion.map(c => JvmRef("virtual", c, "$lessinit$greater$default$" + (i + 1), "()" + erase(paramType(p), "result")))
          else None
        (p.name, getter)
      }.toVector
      Some(JvmAnnotationClass(binaryOf(cls), JvmRef("ctor", owner, "<init>", params.mkString("(", "", ")V")), ps))
    catch case _: Exception => None
