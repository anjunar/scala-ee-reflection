package gen

import scala.collection.mutable
import scala.quoted.*
import scala.reflect.NameTransformer

/** Reads the compiled TASTy of one module through the public `Quotes` API and derives, for every executable member,
  * the JVM reference a caller needs. Nothing here reads class files: that is the verifier's job.
  */
final class Extractor(moduleId: String)(using val q: Quotes):
  import q.reflect.*

  private val erasureChecks = mutable.ListBuffer[String]()

  // ---------------------------------------------------------------------------------------------- classes and names

  def collect(trees: List[Tree]): List[Symbol] =
    val acc = mutable.ListBuffer[Symbol]()
    object T extends TreeTraverser:
      override def traverseTree(tree: Tree)(owner: Symbol): Unit = tree match
        case cd: ClassDef =>
          acc += cd.symbol
          cd.body.foreach(s => traverseTree(s)(cd.symbol))
        case _: DefDef | _: ValDef => () // classes inside terms are local (N4)
        case _                     => super.traverseTree(tree)(owner)
    trees.foreach(t => T.traverseTree(t)(Symbol.noSymbol))
    acc.toList.distinct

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
  def resolve(name: String): Symbol = sigCache.getOrElseUpdate(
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

  /** JVM descriptor of a signature name. */
  def sigDesc(s: String): String =
    if s.endsWith("[]") then "[" + sigDesc(s.dropRight(2))
    else
      primSig.get(s) match
        case Some(d) => d
        case None =>
          s match
            case "scala.Nothing" | "scala.runtime.Nothing$" => "Lscala/runtime/Nothing$;"
            case "scala.Null" | "scala.runtime.Null$"       => "Lscala/runtime/Null$;"
            case "scala.Any" | "scala.AnyRef" | "scala.AnyVal" | "scala.Matchable" => "Ljava/lang/Object;"
            case _ => "L" + internalOf(resolve(s)) + ";"

  // ------------------------------------------------------------------------------------------------- own erasure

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

  /** A Scala trait. Java interfaces do not count: the erasure cross-check against `Symbol.signature` showed that
    * Scala 3's erasedLub stops at the first Java interface (`String | StringBuilder` erases to `CharSequence`).
    */
  private def isScalaTrait(s: Symbol) = s.flags.is(Flags.Trait) && !s.flags.is(Flags.JavaDefined)

  /** Scala 3's erasedLub (TypeErasure.erasedLub), for two class types. */
  private def erasedLub(a: TypeRepr, b: TypeRepr): TypeRepr =
    if b.dealias.typeSymbol == defn.NullClass then a
    else if a.dealias.typeSymbol == defn.NullClass then b
    else
      val cls2 = classSymOf(b)
      val supers = classSymOf(a).typeRef.baseClasses.filter(c => cls2.typeRef.derivesFrom(c))
      val candidates = supers.takeWhile(isScalaTrait) ++ supers.dropWhile(isScalaTrait).take(1)
      val minimums = candidates.filter(c => candidates.forall(x => !x.typeRef.derivesFrom(c) || x == c))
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

  /** Descriptor of the erasure of `t`; `pos` is "result", "param" or "elem". */
  def erase(t0: TypeRepr, pos: String): String =
    val t = t0.dealias
    t match
      case ByNameType(_)          => "Lscala/Function0;"
      case AnnotatedType(u, _)    => erase(u, pos)
      case AndType(a, b)          => erase(erasedGlb(a, b), pos)
      case OrType(a, b)           => erase(erasedLub(a, b), pos)
      case ConstantType(_)        => erase(t.widen, pos)
      case tr: TermRef            => erase(tr.widen, pos)
      case Refinement(parent, _, _) => erase(parent, pos)
      case pt: PolyType           => erase(pt.resType, pos)
      case AppliedType(tycon, args) =>
        val ts = tycon.dealias.typeSymbol
        if ts == defn.ArrayClass then arrayOf(args.head)
        else if ts == defn.RepeatedParamClass then "Lscala/collection/immutable/Seq;"
        else if !ts.isClassDef then erase(upperBound(tycon.dealias) match { case tl: TypeLambda => TypeRepr.of[Any]; case u => u }, pos)
        else if isValueClass(ts) && pos != "elem" then vcUnderlying(t, ts, pos)
        else classDesc(ts, pos)
      case tr: TypeRef if tr.typeSymbol.isClassDef =>
        val s = tr.typeSymbol
        if isValueClass(s) && pos != "elem" then vcUnderlying(t, s, pos) else classDesc(s, pos)
      case _: TypeRef | _: ParamRef => erase(upperBound(t), pos)
      case _ => throw new IllegalStateException("cannot erase " + t.show)

  /** The erasure of a value class outside arrays is its underlying type. If the underlying type is a type parameter
    * of the value class, the argument erases boxed (`GenericVC[Int]` gives `java.lang.Integer`), as the cross-check
    * against `Symbol.signature` showed.
    */
  private def vcUnderlying(t: TypeRepr, vc: Symbol, pos: String): String =
    val acc = vcAccessorSym(vc)
    val declared = declaredType(acc)
    val generic = declared.dealias.typeSymbol.isTypeParam || !declared.dealias.typeSymbol.isClassDef
    erase(t.memberType(acc), if generic then "boxed" else pos)

  private def arrayOf(elem0: TypeRepr): String =
    val elem = elem0.dealias
    val classLike = elem match
      case AppliedType(tc, _) => tc.dealias.typeSymbol.isClassDef
      case _: AndType | _: OrType => true
      case _ => elem.typeSymbol.isClassDef
    if classLike then "[" + erase(elem, "elem")
    else
      val ub = upperBound(elem)
      if ub <:< TypeRepr.of[AnyRef] && !(ub =:= TypeRepr.of[Any]) then "[" + erase(ub, "elem") else "Ljava/lang/Object;"

  private val boxes = Map("Z" -> "Ljava/lang/Boolean;", "B" -> "Ljava/lang/Byte;", "C" -> "Ljava/lang/Character;",
    "S" -> "Ljava/lang/Short;", "I" -> "Ljava/lang/Integer;", "J" -> "Ljava/lang/Long;", "F" -> "Ljava/lang/Float;",
    "D" -> "Ljava/lang/Double;")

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

  // --------------------------------------------------------------------------------------------- annotations

  private def annotClassIsLocal(sym: Symbol, local: Set[Symbol]) = local.contains(sym)

  private def stripWrappers(t: Term): Term = t match
    case Typed(e, _)          => stripWrappers(e)
    case Inlined(_, Nil, e)   => stripWrappers(e)
    case Block(Nil, e)        => stripWrappers(e)
    case NamedArg(_, e)       => stripWrappers(e)
    case _                    => t

  private def jvmClassName(t: TypeRepr): String =
    val d = erase(t, "elem")
    descToClassName(d)

  def descToClassName(d: String): String = d match
    case "Z" => "boolean"; case "B" => "byte"; case "C" => "char"; case "S" => "short"
    case "I" => "int"; case "J" => "long"; case "F" => "float"; case "D" => "double"; case "V" => "void"
    case _ if d.startsWith("L") => d.substring(1, d.length - 1).replace('/', '.')
    case _ => d.replace('/', '.')

  def annotation(term: Term, local: Set[Symbol]): Option[AnnotM] =
    def splitApply(t: Term, acc: List[List[Term]]): (Term, List[List[Term]]) = t match
      case Apply(fn, args) => splitApply(fn, args :: acc)
      case TypeApply(fn, _) => splitApply(fn, acc)
      case _ => (t, acc)
    // Named arguments out of order arrive as a block that binds every argument to a local val first:
    // { val level$1 = Level.High; val table$1 = Entity.$lessinit$greater$default$1; new Entity(table$1, level = level$1, ...) }
    val (body, env) = stripWrappers(term) match
      case Block(stats, expr) =>
        (stripWrappers(expr), stats.collect { case vd: ValDef if vd.rhs.isDefined => vd.symbol -> vd.rhs.get }.toMap)
      case other => (other, Map.empty[Symbol, Term])
    def bound(a: Term): Term = stripWrappers(a) match
      case i: Ident if env.contains(i.symbol) => env(i.symbol)
      case NamedArg(_, x) => bound(x)
      case other => other
    val (fn, argss0) = splitApply(body, Nil)
    val argss = argss0.map(_.map(bound))
    fn match
      case Select(New(tpt), _) =>
        val cls = tpt.tpe.dealias.typeSymbol
        if !annotClassIsLocal(cls, local) then None
        else
          val names = cls.primaryConstructor.paramSymss.filterNot(_.headOption.exists(_.isTypeParam)).flatten.map(_.name)
          val args = argss.flatten
          val explicit = names.zip(args).flatMap { (n, a) =>
            if isDefaultGetterRef(a) then None else Some(n -> value(a, local))
          }
          Some(AnnotM(binaryOf(cls), explicit))
      case _ => None

  private def isDefaultGetterRef(t: Term): Boolean = stripWrappers(t) match
    case Apply(fn, _)  => isDefaultGetterRef(fn)
    case TypeApply(fn, _) => isDefaultGetterRef(fn)
    case s: Select     => s.symbol.name.contains("$default$")
    case i: Ident      => i.symbol.name.contains("$default$")
    case _             => false

  def value(t0: Term, local: Set[Symbol]): AValue =
    val t = stripWrappers(t0)
    t match
      case Literal(c) =>
        c match
          case StringConstant(s)  => AValue.Lit('s', s)
          case IntConstant(i)     => AValue.Lit('i', i.toString)
          case LongConstant(l)    => AValue.Lit('j', l.toString)
          case BooleanConstant(b) => AValue.Lit('z', b.toString)
          case DoubleConstant(d)  => AValue.Lit('d', d.toString)
          case FloatConstant(f)   => AValue.Lit('f', f.toString)
          case CharConstant(ch)   => AValue.Lit('c', ch.toInt.toString)
          case ByteConstant(b)    => AValue.Lit('b', b.toString)
          case ShortConstant(s)   => AValue.Lit('h', s.toString)
          case ClassOfConstant(tp) => AValue.Cls(jvmClassName(tp))
          case _                  => AValue.Uneval(t.show)
      case TypeApply(fn, List(tpt)) if fn.symbol.name == "classOf" => AValue.Cls(jvmClassName(tpt.tpe))
      case _ if t.symbol.exists && t.symbol.flags.is(Flags.Enum) && t.symbol.flags.is(Flags.Case) && t.symbol.isTerm =>
        AValue.EnumV(binaryOf(t.symbol.owner.companionClass), t.symbol.name)
      case Apply(Select(New(_), _), _) | Block(_, Apply(Select(New(_), _), _)) =>
        annotation(t, local).map(AValue.Nested(_)).getOrElse(AValue.Uneval(t.show))
      case _ if t.symbol.exists && t.symbol.owner.fullName == "scala.Array$" && (t.symbol.name == "apply" || t.symbol.name == "empty") =>
        val elemT = t.tpe.widen.dealias match
          case AppliedType(_, List(e)) => e
          case other                   => throw new IllegalStateException("array type " + other.show)
        def elems(x: Term): List[Term] = stripWrappers(x) match
          case Apply(fn, args) => elems(fn) ++ args.flatMap(a => elems(a))
          case TypeApply(fn, _) => elems(fn)
          case Repeated(es, _) => es
          case _: Select | _: Ident => Nil
          case other => List(other)
        val es = t match
          case Apply(fn, args) => (fn match { case Apply(_, inner) => inner; case _ => args }).flatMap(a => elems(a) match { case Nil => Nil; case l => l })
          case _               => Nil
        val clean = es.filterNot(e => stripWrappers(e).tpe.widen.typeSymbol.fullName == "scala.reflect.ClassTag")
        AValue.Arr(jvmClassName(elemT), clean.map(value(_, local)))
      case _ => AValue.Uneval(t.show)

  // ------------------------------------------------------------------------------------------------ members

  private def accessOf(s: Symbol): String =
    val f = s.flags
    if f.is(Flags.Private) then (if f.is(Flags.Local) then "private[this]" else "private")
    else if f.is(Flags.Protected) then s.privateWithin.map(t => "protected[" + t.typeSymbol.name + "]").getOrElse("protected")
    else s.privateWithin.map(t => "private[" + t.typeSymbol.name + "]").getOrElse("public")

  private def flagWords(s: Symbol): List[String] =
    val f = s.flags
    List(
      Flags.Synthetic -> "synthetic", Flags.Inline -> "inline", Flags.Deferred -> "abstract", Flags.Lazy -> "lazy",
      Flags.Mutable -> "mutable", Flags.ParamAccessor -> "paramaccessor", Flags.ExtensionMethod -> "extension",
      Flags.Given -> "given", Flags.Override -> "override", Flags.Final -> "final", Flags.Module -> "module",
      Flags.Case -> "case", Flags.Enum -> "enum", Flags.JavaStatic -> "javastatic", Flags.FieldAccessor -> "fieldaccessor",
      Flags.Transparent -> "transparent", Flags.Erased -> "erased", Flags.Implicit -> "implicit"
    ).collect { case (fl, w) if f.is(fl) => w }

  private def targetName(s: Symbol): Option[String] =
    s.annotations.collectFirst {
      case Apply(Select(New(tpt), _), List(Literal(StringConstant(n)))) if tpt.tpe.typeSymbol.fullName == "scala.annotation.targetName" => n
    }

  private def hasAnnot(s: Symbol, fullName: String) = s.annotations.exists(_.tpe.typeSymbol.fullName == fullName)

  private def declaredType(s: Symbol): TypeRepr = s.tree match
    case vd: ValDef => vd.tpt.tpe
    case dd: DefDef => dd.returnTpt.tpe
    case _          => throw new IllegalStateException("no tree for " + s.fullName)

  private def typeFlags(t: TypeRepr): Set[String] =
    val acc = mutable.Set[String]()
    def go(x: TypeRepr, inArg: Boolean, depth: Int): Unit = if depth < 12 then
      x match
        case OrType(a, b)  => acc += "union"; go(a, inArg, depth + 1); go(b, inArg, depth + 1)
        case AndType(a, b) => acc += "intersection"; go(a, inArg, depth + 1); go(b, inArg, depth + 1)
        case AppliedType(tc, args) =>
          val ts = tc.dealias.typeSymbol
          if ts == defn.ArrayClass then
            acc += "array"
            args.head.dealias match
              case AppliedType(tc2, _) if tc2.dealias.typeSymbol == defn.ArrayClass => acc += "array.nested"
              case e if isPrimitive(e.typeSymbol) => acc += "array.primitive"
              case e if e.typeSymbol.isClassDef && isValueClass(e.typeSymbol) => acc += "vc.array"
              case e if !e.typeSymbol.isClassDef => acc += "array.generic"
              case _ => acc += "array.reference"
          if isValueClass(ts) then acc += (if inArg then "vc.generic" else "vc")
          args.foreach(a => go(a, inArg || ts != defn.ArrayClass, depth + 1))
        case tr: TypeRef =>
          val s = tr.typeSymbol
          if s.flags.is(Flags.Opaque) then acc += "opaque"
          if s.isTypeParam then acc += "typeparam"
          if s.isClassDef && isValueClass(s) then acc += (if inArg then "vc.generic" else "vc")
          if !tr.dealias.equals(tr) then go(tr.dealias, inArg, depth + 1)
        case _: ParamRef => acc += "typeparam"
        case ByNameType(u) => go(u, inArg, depth + 1)
        case AnnotatedType(u, _) => go(u, inArg, depth + 1)
        case _ => ()
    go(t, false, 0)
    acc.toSet

  def run(trees: List[Tree]): ModuleM =
    val classes = collect(trees)
    val local = classes.toSet
    val out = classes.map(c => describe(c, local))
    ModuleM(moduleId, out, erasureChecks.toList)

  def describe(cls: Symbol, local: Set[Symbol]): ClassM =
    val binary = binaryOf(cls)
    val internal = binary.replace('.', '/')
    val isModule = cls.flags.is(Flags.Module)
    val isTrait = cls.flags.is(Flags.Trait)
    val vc = isValueClass(cls)
    val owner = cls.owner
    val ownerKind =
      if owner.isPackageDef then "package"
      else if owner.flags.is(Flags.Module) then "object"
      else "class"
    val kind =
      if isModule then (if cls.name.endsWith("$package$") then "toplevel" else "object")
      else if isTrait then "trait"
      else if cls.flags.is(Flags.Enum) && cls.flags.is(Flags.Case) then "enumcase"
      else if cls.flags.is(Flags.Enum) then "enum"
      else if vc then "valueclass"
      else if cls.typeRef.derivesFrom(Symbol.requiredClass("scala.annotation.StaticAnnotation")) then "annotation"
      else if cls.flags.is(Flags.Case) then "caseclass"
      else "class"
    val ownerCats = List(
      Option.when(ownerKind == "object" && !owner.name.endsWith("$package$"))("owner.nestedInObject"),
      Option.when(ownerKind == "class")("owner.innerClass"),
      Option.when(kind == "toplevel")("owner.topLevel"),
      Option.when(isModule && kind != "toplevel")("owner.object"),
      Option.when(isModule && cls.companionClass.exists)("owner.companion"),
      Option.when(isTrait)("owner.trait"),
      Option.when(kind == "enum")("owner.enum"),
      Option.when(kind == "enumcase")("owner.enumCase"),
      Option.when(cls.flags.is(Flags.Case) && !isModule)("owner.caseClass"),
      Option.when(vc)("owner.valueClass")
    ).flatten
    val privateAccess = cls.annotations.exists(_.tpe.typeSymbol.name == "privateAccess")
    val proxied = cls.annotations.exists(_.tpe.typeSymbol.name == "proxied")
    val decls = cls.declarations.filter(d => d.isTerm && !d.annotations.exists(_.tpe.typeSymbol.name == "ignore"))
    var counter = 0
    def nextId(): String = { counter += 1; binary + "#" + counter }
    val members = mutable.ListBuffer[MemberM]()
    val idOf = mutable.HashMap[Symbol, String]()
    decls.foreach(d => idOf(d) = nextId())
    val nameCounts = decls.filter(d => d.isDefDef && !d.isClassConstructor).groupBy(_.name).view.mapValues(_.size).toMap
    val classTypeParams = cls.declarations.count(_.isTypeParam)
    val classIsInner = ownerKind == "class"

    // default getters live next to the method, or in the companion for constructors
    // Default getters: `m$default$N` next to the method; for constructors `$lessinit$greater$default$N` (the encoded
    // form is also the TASTy name) in the companion. The synthetic `apply` of a case class has no getters of its own:
    // it reuses the constructor's, which live in the same companion (found by the verifier on the first run).
    def defaultGetterId(method: Symbol, index: Int): String =
      val ctorName = "$lessinit$greater$default$" + index
      def isCtorGetter(s: Symbol) = s.name == ctorName || s.name == "<init>$default$" + index
      if method.isClassConstructor then
        val comp = cls.companionModule
        if comp.exists then
          comp.moduleClass.declarations.find(isCtorGetter).map(s => binaryOf(comp.moduleClass) + "#" + idx(comp.moduleClass, s)).getOrElse("")
        else ""
      else
        decls.find(_.name == method.name + "$default$" + index).flatMap(idOf.get).orElse(
          if isModule && method.name == "apply" && method.flags.is(Flags.Synthetic) then decls.find(isCtorGetter).flatMap(idOf.get) else None
        ).getOrElse("")

    for d <- decls do
      val id = idOf(d)
      val f = d.flags
      val access = accessOf(d)
      val isCtor = d.isClassConstructor
      val isSetter = d.isDefDef && d.name.endsWith("_=") && f.is(Flags.FieldAccessor)
      val isEnumCase = f.is(Flags.Enum) && f.is(Flags.Case) && !d.isDefDef
      val isModuleVal = !d.isDefDef && f.is(Flags.Module)
      val isDefault = d.name.contains("$default$")
      val isValLike = !d.isDefDef
      val plainCtorParam = isValLike && f.is(Flags.ParamAccessor) && f.is(Flags.Local)
      val termLists = if d.isDefDef then d.paramSymss.filterNot(_.headOption.exists(_.isTypeParam)) else Nil
      val typeParams = if d.isDefDef then d.paramSymss.filter(_.headOption.exists(_.isTypeParam)).map(_.size).sum else 0
      val tn = targetName(d)
      val encoded = NameTransformer.encode(d.name)
      val cats = mutable.ListBuffer[String]()
      cats ++= ownerCats
      val notes = mutable.ListBuffer[String]()
      var derivation = "tasty"
      var notExec = ""

      // ---- parameters
      val params = termLists.zipWithIndex.flatMap { (ps, li) =>
        val lk = ps.headOption.map(p => if p.flags.is(Flags.Given) then "using" else if p.flags.is(Flags.Implicit) then "implicit" else "regular").getOrElse("regular")
        ps.map { p =>
          val pt = p.tree.asInstanceOf[ValDef].tpt.tpe
          val byName = pt match { case ByNameType(_) => true; case _ => false }
          val repeated = pt.dealias.typeSymbol == defn.RepeatedParamClass ||
            (pt match { case AnnotatedType(_, a) => a.tpe.typeSymbol.name == "Repeated"; case _ => false })
          val vcSym = pt.dealias match
            case ByNameType(_) => Symbol.noSymbol
            case x if x.typeSymbol.isClassDef && isValueClass(x.typeSymbol) => x.typeSymbol
            case _ => Symbol.noSymbol
          val flat = termLists.take(li).map(_.size).sum + ps.indexOf(p) + 1
          ParamM(p.name, pt.show, li, lk, if p.flags.is(Flags.HasDefault) then defaultGetterId(d, flat) else "", byName, repeated,
            if vcSym.exists then binaryOf(vcSym) else "")
        }
      }
      if termLists.size > 1 then cats += "params.multipleLists"
      if params.exists(p => p.listKind == "using" || p.listKind == "implicit") then cats += "params.using"
      if termLists.flatten.exists(p => p.flags.is(Flags.Synthetic) && (p.flags.is(Flags.Given) || p.flags.is(Flags.Implicit))) then cats += "params.contextBound"
      if params.exists(_.default.nonEmpty) then cats += (if isCtor then "default.ctorWithDefaults" else "default.methodWithDefaults")
      if params.exists(_.byName) then cats += "params.byName"
      if params.exists(_.repeated) then cats += "params.repeated"
      if hasAnnot(d, "scala.annotation.varargs") then cats += "params.varargs"
      if isDefault then
        cats += "default.getter"
        if params.nonEmpty then cats += "default.dependent"
        if d.name.startsWith("copy$default") then cats += "case.copyDefault"
      if typeParams > 0 then cats += "generic.methodTypeParams"

      // ---- types appearing in the signature
      val declTypes: List[TypeRepr] =
        (if d.isDefDef && !isCtor then List(declaredType(d)) else if isValLike then List(declaredType(d)) else Nil) ++
          termLists.flatten.map(_.tree.asInstanceOf[ValDef].tpt.tpe)
      val tf = declTypes.flatMap(typeFlags).toSet
      if tf("union") then cats += "sig.union"
      if tf("intersection") then cats += "sig.intersection"
      if tf("opaque") then cats += "opaque"
      if tf("array.primitive") then cats += "array.primitive"
      if tf("array.reference") then cats += "array.reference"
      if tf("array.nested") then cats += "array.nested"
      if tf("array.generic") then cats += "array.generic"
      if tf("vc.array") then cats += "vc.array"
      if tf("vc.generic") then cats += "vc.genericPosition"
      if tf("typeparam") || classTypeParams > 0 && tf.nonEmpty then cats += "generic.erasure"
      if d.isDefDef && d.paramSymss.flatten.exists(p => p.isTypeParam && (p.tree match
            case TypeDef(_, TypeBoundsTree(lo, hi)) => !(hi.tpe =:= TypeRepr.of[Any]) || !(lo.tpe =:= TypeRepr.of[Nothing])
            case _ => false)) then cats += "generic.bounded"
      val resultT: Option[TypeRepr] = if isCtor then None else Some(declaredType(d))
      val resultVcSym = resultT.map(_.dealias).filter(x => x.typeSymbol.isClassDef && isValueClass(x.typeSymbol)).map(_.typeSymbol)
      if params.exists(_.vc.nonEmpty) then cats += "vc.param"
      if resultVcSym.isDefined then cats += (if isValLike then "vc.property" else "vc.result")
      if vc && !isCtor then cats += "vc.member"
      val resultUnit = resultT.exists(_.dealias.typeSymbol == defn.UnitClass)
      resultT.map(_.dealias.typeSymbol).foreach { rs =>
        if rs == defn.UnitClass then cats += "result.unit"
        else if rs == defn.NothingClass then cats += "result.nothing"
        else if isPrimitive(rs) then cats += "result.primitive"
      }

      // ---- names
      if tn.isDefined then cats += "name.targetName"
      if encoded != d.name && !isCtor && !isDefault && !isSetter then cats += "name.symbolicOrEncoded"
      if nameCounts.getOrElse(d.name, 0) > 1 then cats += "overload"
      if f.is(Flags.ExtensionMethod) then cats += "extension"
      if f.is(Flags.Inline) then cats += "inline"
      if f.is(Flags.Synthetic) then cats += "synthetic"

      // ---- access
      access match
        case "private" =>
          cats += "access.private"
        case "private[this]" => cats += "access.privateThis"
        case a if a.startsWith("private[") => cats += "access.qualifiedPrivate"
        case a if a.startsWith("protected") => cats += "access.protected"
        case _ => ()

      // ---- role, reference
      val role =
        if isCtor then "ctor"
        else if isSetter then "setter"
        else if isDefault then "default"
        else if isEnumCase then "enumcase"
        else if isModuleVal then "objectval"
        else if plainCtorParam then "ctorparam"
        else if isValLike then "getter"
        else if d.isDefDef && termLists.isEmpty && !f.is(Flags.Synthetic) then "getter"
        else "method"
      val property =
        if role == "getter" then d.name
        else if role == "setter" then d.name.stripSuffix("_=")
        else if role == "ctorparam" then d.name
        else ""

      if isCtor then
        cats += (if d == cls.primaryConstructor then "ctor.primary" else "ctor.secondary")
        if access == "private" then cats += "ctor.private"
        if ownerKind == "object" then cats += "ctor.nested"
        if classIsInner then cats += "ctor.inner"
      if isModule then
        if d.name == "values" || d.name == "valueOf" || d.name == "fromOrdinal" then cats += "enum." + d.name
        if cls.companionClass.exists && cls.companionClass.flags.is(Flags.Case) && (d.name == "apply" || d.name == "unapply") then cats += "case." + d.name
      if !isModule && cls.flags.is(Flags.Case) && d.name == "copy" then cats += "case.copy"
      if isEnumCase then cats += "enum.case"
      if isTrait && !isCtor then
        if role == "getter" && isValLike then cats += (if f.is(Flags.Lazy) then "trait.lazyVal" else if f.is(Flags.Mutable) then "trait.var" else "trait.val")
        else if f.is(Flags.Deferred) then cats += "trait.abstractMethod"
        else cats += "trait.concreteMethod"
      if role == "getter" || role == "ctorparam" then
        if role == "ctorparam" then cats += "prop.ctorParamNoAccessor"
        else if isValLike && f.is(Flags.ParamAccessor) then cats += "prop.ctorParamAccessor"
        else if isValLike && f.is(Flags.Lazy) then cats += "prop.lazyVal"
        else if isValLike && f.is(Flags.Mutable) then cats += "prop.var"
        else if isValLike then cats += "prop.val"
        else cats += "prop.parameterlessDef"
        if resultUnit && isValLike then cats += "prop.unitVal"
      if role == "setter" then cats += "prop.setter"

      val sig = if d.isDefDef then Some(d.signature) else None
      val sigParams = sig.map(_.paramSigs.collect { case s: String => s }).getOrElse(Nil)
      val sigResult = sig.map(_.resultSig).getOrElse("")
      val paramDescs0 =
        try sigParams.map(sigDesc)
        catch case e: Throwable => { notExec = "signature: " + e.getMessage; Nil }
      // Rule found by the verifier: Symbol.signature erases Array[V] for a value class V to an array of V's underlying
      // type, while the back end keeps an array of boxed V. Such positions take the generator's own erasure.
      val paramDescs = if notExec.nonEmpty then paramDescs0 else
        termLists.flatten.zip(paramDescs0).map { (p, desc) =>
          val pt = p.tree.asInstanceOf[ValDef].tpt.tpe
          if typeFlags(pt)("vc.array") then
            notes += "Array[value class]: own erasure instead of Symbol.signature"
            derivation = "convention"
            erase(pt, "param")
          else desc
        }
      // cross-check of the own erasure against Symbol.signature wherever both exist
      if sig.isDefined && notExec.isEmpty then
        termLists.flatten.zip(paramDescs).foreach { (p, desc) =>
          val own = try erase(p.tree.asInstanceOf[ValDef].tpt.tpe, "param") catch case e: Throwable => "ERR " + e.getMessage
          erasureChecks += (if own == desc then "agree" else "DISAGREE") + "\t" + binary + "." + d.name + "(" + p.name + ")\tsignature=" + desc + "\town=" + own
        }
        if sigResult.nonEmpty && !isCtor then
          val own = try erase(declaredType(d) match { case pt: PolyType => pt.resType; case x => x }, "result") catch case e: Throwable => "ERR " + e.getMessage
          val desc = try sigDesc(sigResult) catch case e: Throwable => "ERR"
          erasureChecks += (if own == desc then "agree" else "DISAGREE") + "\t" + binary + "." + d.name + ":result\tsignature=" + desc + "\town=" + own
      val resultDesc: String =
        if isCtor then "V"
        else if sigResult.nonEmpty then
          if typeFlags(declaredType(d))("vc.array") then
            notes += "Array[value class]: own erasure instead of Symbol.signature"
            derivation = "convention"
            erase(declaredType(d) match { case pt: PolyType => pt.resType; case x => x }, "result")
          else try sigDesc(sigResult) catch case e: Throwable => { notExec = "signature result: " + e.getMessage; "" }
        else
          notes += "result from own erasure (no erased result in Symbol.signature)"
          if derivation == "tasty" then derivation = "erasure"
          // a val's type erases as a value (Unit becomes BoxedUnit), a parameterless def's as a method result
          try erase(declaredType(d), if isValLike then "param" else "result")
          catch case e: Throwable => { notExec = "erasure: " + e.getMessage; "" }

      // bridge / covariant override
      val overridden = d.allOverriddenSymbols.toList
      if overridden.nonEmpty && !isCtor then
        val mine = paramDescs.mkString("(", "", ")") + resultDesc
        val differs = overridden.exists { o =>
          val os = if o.isDefDef then Some(o.signature) else None
          val op = os.map(_.paramSigs.collect { case s: String => s }.map(x => try sigDesc(x) catch case _ => "?")).getOrElse(Nil)
          val or =
            if os.exists(_.resultSig.nonEmpty) then (try sigDesc(os.get.resultSig) catch case _ => "?")
            else try erase(declaredType(o), "result") catch case _ => "?"
          op.mkString("(", "", ")") + or != mine
        }
        if differs then cats += "bridge.overrideWithOtherErasure"

      val jvmName0 = tn.map(NameTransformer.encode).getOrElse(encoded)
      if tn.isDefined then { notes += "JVM name from @targetName"; derivation = "convention" }
      val kindOf = if isTrait then "interface" else "virtual"
      val expand = if access == "private" || access == "private[this]" then "expanded" else "exact"

      val isJavaEnum = !isTrait && !isModule && cls.typeRef.derivesFrom(Symbol.requiredClass("java.lang.Enum"))
      val ref: Option[JvmRef] =
        if notExec.nonEmpty then None
        else if isCtor && isModule then
          notExec = "constructor of an object: the instance is MODULE$"
          Some(JvmRef("ctor", internal, "<init>", paramDescs.mkString("(", "", ")V"), "exact"))
        else if isCtor && cls.flags.is(Flags.Abstract) && !isTrait then
          // a Java-style enum class is abstract too: its descriptor still gets (String, int), found by the verifier
          notExec = "constructor of an abstract class"
          if isJavaEnum then
            notes += "Java enum: the back end appends (String name, int ordinal) to the constructor"
            derivation = "convention"
          Some(JvmRef("ctor", internal, "<init>", paramDescs.mkString("(", "", if isJavaEnum then "Ljava/lang/String;I)V" else ")V"), "exact"))
        else if isCtor && isTrait then
          notExec = "trait: the interface has no constructor (initialisation is the static $init$)"
          derivation = "unsupported"
          Some(JvmRef("ctor", internal, "<init>", paramDescs.mkString("(", "", ")V"), "absent"))
        else if isCtor && isJavaEnum then
          notes += "Java enum: the back end appends (String name, int ordinal) to the constructor"
          derivation = "convention"
          Some(JvmRef("ctor", internal, "<init>", paramDescs.mkString("(", "", "Ljava/lang/String;I)V"), "exact"))
        else if isCtor then
          if classIsInner then
            notes += "inner class: outer instance prepended to the constructor parameters"
            notExec = "constructor of an inner class: takes the outer instance (inner classes are unsupported, architecture 16.6)"
            derivation = "convention"
            val outer = "L" + internalOf(owner) + ";"
            Some(JvmRef("ctor", internal, "<init>", ("(" + outer + paramDescs.mkString + ")V"), "altdesc", paramDescs.mkString("(", "", ")V")))
          else Some(JvmRef("ctor", internal, "<init>", paramDescs.mkString("(", "", ")V"), "exact"))
        else if f.is(Flags.Inline) then
          notExec = if f.is(Flags.Synthetic) then "constructor proxy (synthetic inline apply)" else "inline method"
          Some(JvmRef(kindOf, internal, jvmName0, paramDescs.mkString("(", "", ")") + resultDesc, "absent"))
        else if isEnumCase then
          notes += "enum case value: public static final field of the enum's module class"
          derivation = "convention"
          val enumCls = cls.companionClass
          Some(JvmRef("staticfield", internal, encoded, "L" + internalOf(enumCls) + ";", "exact"))
        else if role == "ctorparam" then
          notes += "constructor parameter without accessor: at most a private field"
          derivation = "classfile"
          notExec = "constructor parameter without accessor"
          Some(JvmRef("field", internal, encoded, erase(declaredType(d), "param"), "optional,expanded"))
        else if isModuleVal && !local.contains(d.moduleClass) then
          notExec = "constructor-proxy companion: synthetic, no class emitted"
          derivation = "unsupported"
          Some(JvmRef(kindOf, internal, jvmName0, "()" + resultDesc, "absent"))
        else if isModuleVal then
          if !isModule && !isTrait then
            notes += "object nested in a class instance: lazy accessor on the outer instance"
            Some(JvmRef(kindOf, internal, jvmName0, "()" + resultDesc, "exact"))
          else
            notes += "object member of an object: no accessor, reached through its own MODULE$"
            notExec = "object member of an object: use its MODULE$"
            derivation = "convention"
            Some(JvmRef(kindOf, internal, jvmName0, "()" + resultDesc, "absent"))
        else if isValLike && (access == "private" || access == "private[this]") && !f.is(Flags.ParamAccessor) then
          notes += "private val/var in a class body: no getter unless used outside the class, then name-expanded"
          Some(JvmRef(kindOf, internal, jvmName0, "()" + resultDesc, "expanded,optional"))
        else if isValLike then
          Some(JvmRef(kindOf, internal, jvmName0, "()" + resultDesc, expand))
        else if isSetter then
          // Rule found by the verifier: @targetName on a var renames getter and field, not the setter
          Some(JvmRef(kindOf, internal, jvmName0, paramDescs.mkString("(", "", ")") + resultDesc, expand))
        else Some(JvmRef(kindOf, internal, jvmName0, paramDescs.mkString("(", "", ")") + resultDesc, expand))

      if access == "private" || access == "private[this]" then notes += "private: may be name-expanded by the back end"

      val display = d.name + (if typeParams > 0 then "[" + typeParams + "]" else "") +
        termLists.map(_.map(p => p.name + ": " + p.tree.asInstanceOf[ValDef].tpt.tpe.show).mkString("(", ", ", ")")).mkString +
        resultT.map(t => ": " + t.show).getOrElse("")

      members += MemberM(id, binary, role, d.name, display, access, flagWords(d), cats.distinct.toList, derivation,
        notes.toList, ref, notExec, params, typeParams, resultT.map(_.show).getOrElse(""),
        resultVcSym.map(binaryOf).getOrElse(""), resultUnit, property)
    end for

    // ---- module instance and fields
    if isModule then
      val id = nextId()
      if ownerKind == "class" then
        members += MemberM(id, binary, "module", "MODULE$", "MODULE$", "public", Nil, ownerCats :+ "object.moduleInstance", "unsupported",
          List("object nested in a class instance: no static instance, reached through the outer instance's accessor"), None,
          "object nested in a class instance", Nil, 0, binary, "", false, "")
      else
        members += MemberM(id, binary, "module", "MODULE$", "MODULE$", "public", Nil, ownerCats :+ "object.moduleInstance", "convention",
          List("module instance in the static field MODULE$"), Some(JvmRef("module", internal, "MODULE$", "L" + internal + ";", "exact")), "",
          Nil, 0, binary, "", false, "")
    // a field reference for every stored val/var of a class (verification of the property mapping; used for opt-in access)
    if !isTrait then
      for d <- decls if !d.isDefDef && !d.flags.is(Flags.Module) && !d.flags.is(Flags.Lazy) && !(d.flags.is(Flags.Enum) && d.flags.is(Flags.Case)) &&
        !(d.flags.is(Flags.ParamAccessor) && d.flags.is(Flags.Local)) do
        val t = declaredType(d)
        val unit = t.dealias.typeSymbol == defn.UnitClass
        val constant = t match { case ConstantType(_) => true; case _ => false }
        val id = nextId()
        val strategy = (if unit || constant then List("optional") else Nil) ++ (if d.flags.is(Flags.Private) then List("expanded") else Nil)
        val desc = try erase(t, "param") catch case e: Throwable => ""
        val fname = targetName(d).map(NameTransformer.encode).getOrElse(NameTransformer.encode(d.name))
        members += MemberM(id, binary, "field", d.name, d.name + " (field)", accessOf(d), flagWords(d), ownerCats ++ List("field.stored") ++
          (if unit then List("prop.unitVal") else Nil) ++ (if targetName(d).isDefined then List("name.targetName") else Nil),
          "convention", List("backing field named like the val/var (@targetName applies)") ++ (if unit then List("Unit-typed: no storage expected") else Nil) ++
            (if isModule then List("fields of objects are static") else Nil),
          Some(JvmRef(if isModule then "staticfield" else "field", internal, fname, desc, if strategy.isEmpty then "exact" else strategy.mkString(","))), "",
          Nil, 0, t.show, "", unit, d.name)

    // ---- properties
    val byId = members.map(m => m.id -> m).toMap
    val props = members.filter(m => (m.role == "getter" || m.role == "ctorparam") && m.property.nonEmpty).map { g =>
      val setter = members.find(s => s.role == "setter" && s.property == g.property).map(_.id).getOrElse("")
      val field = members.find(s => s.role == "field" && s.property == g.property).map(_.id).getOrElse("")
      val copy = if cls.flags.is(Flags.Case) then
        decls.find(_.name == "copy").map(c => c.paramSymss.filterNot(_.headOption.exists(_.isTypeParam)).headOption.getOrElse(Nil).indexWhere(_.name == g.property)).getOrElse(-1)
      else -1
      val kind =
        if g.role == "ctorparam" then "ctorparam"
        else if g.flags.contains("lazy") then "lazy"
        else if setter.nonEmpty then "var"
        else if g.flags.contains("paramaccessor") || !decls.exists(d => d.name == g.scalaName && d.isDefDef) then "val"
        else "def"
      PropM(g.property, kind, if g.role == "getter" then g.id else "", setter, field, copy, g.resultScala)
    }.toList

    // ---- annotations: on the class and on its members
    // Symbol.annotations lists annotations in reverse source order; sort by source position
    def inSourceOrder(as: List[Term]) = as.sortBy(a => a.pos.start)
    val annots = inSourceOrder(cls.annotations).flatMap(a => annotation(a, local).map(SiteAnnot("class", _))) ++
      decls.flatMap(d => inSourceOrder(d.annotations).flatMap(a => annotation(a, local).map(SiteAnnot(idOf(d), _))))

    val vcAcc = if vc then members.find(m => m.role == "getter" && m.flags.contains("paramaccessor")).map(_.id).getOrElse("") else ""
    val vcCtor = if vc then members.find(m => m.role == "ctor" && m.categories.contains("ctor.primary")).map(_.id).getOrElse("") else ""
    val parents = cls.typeRef.baseClasses.drop(1).filter(local.contains).map(binaryOf)
    ClassM(binary, cls.fullName, kind, flagWords(cls), classTypeParams, if cls.companionModule.exists && !isModule then binaryOf(cls.companionModule.moduleClass) else "",
      isModule, isTrait, vc, vcAcc, vcCtor, privateAccess, proxied, parents, members.toList, props, annots)

  private val idxCache = mutable.HashMap[Symbol, Map[Symbol, Int]]()
  /** Position of `s` in the term declarations of `owner`, as `describe` numbers them. */
  private def idx(owner: Symbol, s: Symbol): Int =
    idxCache.getOrElseUpdate(owner, owner.declarations.filter(_.isTerm).zipWithIndex.map((d, i) => d -> (i + 1)).toMap)(s)
