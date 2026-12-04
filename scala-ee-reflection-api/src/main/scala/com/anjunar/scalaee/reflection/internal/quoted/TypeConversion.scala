package com.anjunar.scalaee.reflection.internal.quoted

import scala.quoted.*

import com.anjunar.scalaee.reflection.{AnnotationData, AnnotationValue, ClassKind, IntegralWidth, Modifiers, SymbolId, TypeInfo, TypeInfoLevel, TypeParameterInfo, Variance, Type as RType}

/** Converts compiler types (`scala.quoted` `TypeRepr`) to the canonical [[com.anjunar.scalaee.reflection.Type]] and compiler
  * symbols to [[SymbolId]]s (architecture document 4.2, 6.2, 6.6).
  *
  * Written once against `Quotes`, so that the `TypeToken` macro and the generator (through a TASTy `Inspector`) produce
  * equal values for the same source type. Compile-time code only: it is never called at run time.
  *
  * Normalisation applied (6.6):
  *  1. Transparent aliases are dealiased explicitly (the compiler reports `String` as `scala.Predef.String`).
  *  1. Opaque aliases are kept as [[RType.Opaque]].
  *  1. Unions and intersections are flattened, deduplicated and ordered canonically.
  *  1. Applications of type lambdas and of parameterised aliases are reduced by dealiasing.
  *  1. `ByName` and `Repeated` are produced only where the compiler reports them (top of a parameter type).
  *  1. Compiler-internal annotations are dropped; other annotations on types become [[RType.Annotated]] with their
  *     structural data (phase 4), several on one type in source order.
  *  1. Type parameters become `Param(owner, index)`; the parameters of a type lambda that is not an eta-expanded
  *     constructor become `Bound(level, index)` inside its [[RType.Lambda]] (phase 4).
  *
  * Every other form becomes [[RType.Unsupported]] with a description.
  *
  * Use from a TASTy `Inspector` (the generator): `val conversion = TypeConversion[quotes.type](quotes)`; the singleton
  * type parameter makes `conversion.toType` accept the inspector's `quotes.reflect.TypeRepr` without casts.
  *
  * The conversion converts what it is given; it does not choose the point of view. For member types as seen from a
  * class, pass `This(cls).tpe.memberType(member)`; for base types `This(cls).tpe.baseType(base)` (`Symbol.info` is
  * `@experimental` in Scala 3.9.0).
  */
class TypeConversion[Q <: Quotes](val quotes: Q):
  import quotes.reflect.*

  /** Called for a reference to an abstract type: a type parameter or an abstract type member. The default names class
    * and method type parameters by owner and index; the `TypeToken` macro overrides it to use a token from scope.
    */
  protected def abstractType(tpe: TypeRepr, symbol: Symbol): RType =
    typeParamRef(symbol).getOrElse(RType.Unsupported(s"abstract type ${tpe.show}"))

  /** Called for a reference to a parameter of a method or poly type that is not a symbol: the generator maps the type
    * parameters of a member seen through `memberType` (milestone 3b) to the member's own; unsupported otherwise.
    */
  protected def paramRef(binder: TypeRepr, index: Int, tpe: TypeRepr): RType =
    RType.Unsupported(s"type form not handled: ${tpe.show}")

  /** Called for every reference the conversion turns into a class, object, opaque type or stable value (phase 4): the
    * generator collects from it the declarations its type information describes (6.5, [[TypeInfo]]). `ref` is the
    * `TypeRef` of a class, object or opaque type (its qualifier is the prefix) or the `TermRef` of a value. Does
    * nothing by default.
    */
  protected def referenced(ref: TypeRepr, symbol: Symbol): Unit = ()

  final def toType(tpe: TypeRepr): RType = tpe match
    case at: AnnotatedType =>
      val underlying = at.underlying
      // Capture-checking annotations (`retains`, `retainsCap`, `retainsByName`; the capture sets `T^{x}` of the Scala 3.9
      // standard library) are type trees, not terms: the `annotation` accessor throws for them. Like every
      // compiler-internal annotation they are dropped (6.6 rule 6; docs/phase1/completion.md, milestone 8).
      val annotation = try Some(at.annotation) catch case _: MatchError => None
      annotation match
        case None => toType(underlying)
        // In typed trees a repeated parameter `xs: T*` has the type `Seq[T] @internal.Repeated` (`Array[T]` for Java).
        case Some(a) if a.tpe.typeSymbol.fullName == "scala.annotation.internal.Repeated" =>
          underlying match
            case AppliedType(_, List(element)) => RType.Repeated(toType(element))
            case _                             => RType.Unsupported(s"repeated parameter ${tpe.show}")
        case Some(a) if isInternal(a) => toType(underlying)
        case Some(a) =>
          val data = annotationData(a)
          toType(underlying) match
            case RType.Annotated(u, as) => RType.Annotated(u, as :+ data)
            case u                      => RType.Annotated(u, Seq(data))
    case _: OrType          => RType.union(orMembers(tpe).map(toType))
    case _: AndType         => RType.intersection(andMembers(tpe).map(toType))
    case ConstantType(c)    => constant(c)
    case ByNameType(u)      => RType.ByName(toType(u))
    case AppliedType(f, as) => applied(tpe, f, as)
    case tr: TypeRef        => typeRef(tr)
    case tr: TermRef =>
      referenced(tr, tr.termSymbol)
      RType.Singleton(symbolId(tr.termSymbol))
    case tt: ThisType =>
      val sym = tt.typeSymbol
      if sym.isClassDef && sym.flags.is(Flags.Module) then RType.Singleton(symbolId(sym))
      else RType.Unsupported(s"this-type ${tpe.show}")
    case _: TypeBounds    => RType.Unsupported(s"type bounds outside a type argument: ${tpe.show}")
    case lambda: TypeLambda =>
      etaReduced(lambda) match
        case Some(constructor) => toType(constructor)
        case None              => typeLambda(lambda)
    case _: Refinement    => RType.Unsupported(s"refinement ${tpe.show}")
    case _: MatchType     => RType.Unsupported(s"match type ${tpe.show}")
    case _: RecursiveType => RType.Unsupported(s"recursive type ${tpe.show}")
    case pr: ParamRef =>
      binders.collectFirst { case (b, owner) if b == pr.binder => RType.Param(owner, pr.paramNum) } match
        case Some(p) => p
        case None =>
          val level = lambdas.indexWhere(_ == pr.binder)
          if level >= 0 then RType.Bound(level, pr.paramNum) else paramRef(pr.binder, pr.paramNum, tpe)
    case _ =>
      // A compiler-internal form without an extractor (`LazyRef`, the reference that closes the cycle of an F-bound
      // such as `T <: Fb[T]`) dealiases to what it stands for.
      val d = tpe.dealias
      if d != tpe then toType(d) else RType.Unsupported(s"type form not handled: ${tpe.show}")

  /** The type lambdas being converted, innermost first: a reference to a parameter of the `n`-th is `Bound(n, index)`. */
  private var lambdas: List[TypeRepr] = Nil

  /** `[X] =>> F[X, Int]` as [[RType.Lambda]] (6.3; phase 4): the parameters' bounds and the body are converted inside
    * the lambda, so that they may refer to its parameters (`[X <: Ordered[X]] =>> ...`).
    */
  private def typeLambda(lambda: TypeLambda): RType =
    val saved = lambdas
    lambdas = lambda :: lambdas
    try
      val ps = lambdaParameters(lambda)
      RType.Lambda(ps, toType(lambda.resType))
    finally lambdas = saved

  /** Type lambdas whose parameters stand for the parameters of a declaration while its info is converted. */
  private var binders: List[(TypeRepr, SymbolId)] = Nil

  private def withBinder[A](binder: TypeRepr, owner: SymbolId)(body: => A): A =
    val saved = binders
    binders = (binder, owner) :: binders
    try body
    finally binders = saved

  /** The [[TypeParameterInfo]]s of a class or method (phase 4, 6.5): name, declared variance and bounds, the bounds
    * mentioning the owner's parameters as `Param(owner, index)`. The bounds of a class's parameters come from the
    * class's this-type (`This(cls).tpe.memberType(tp)`, no tree needed); those of a method's from its tree.
    */
  final def typeParameterInfos(owner: Symbol): List[TypeParameterInfo] =
    val params =
      if owner.isClassDef then owner.declaredTypes.filter(_.isTypeParam)
      else owner.paramSymss.flatten.filter(_.isTypeParam)
    params.map { tp =>
      val info =
        if owner.isClassDef then Some(This(owner).tpe.memberType(tp))
        else
          tp.tree match
            case td: TypeDef =>
              td.rhs match
                case b: TypeBoundsTree => Some(b.tpe)
                case t: TypeTree       => Some(t.tpe)
                case _                 => None
            case _           => None
      val (lo, hi) = boundsOf(info)
      TypeParameterInfo(tp.name, varianceOf(tp.flags), lo, hi)
    }

  private def varianceOf(flags: Flags): Variance =
    if flags.is(Flags.Covariant) then Variance.Covariant
    else if flags.is(Flags.Contravariant) then Variance.Contravariant
    else Variance.Invariant

  private def boundsOf(info: Option[TypeRepr]): (RType, RType) = info match
    case Some(TypeBounds(lo, hi)) => (toType(lo), toType(hi))
    case Some(other)              => (RType.Unsupported("bounds " + other.show), RType.Unsupported("bounds " + other.show))
    case None                     => (RType.Unsupported("bounds without tree"), RType.Unsupported("bounds without tree"))

  /** The [[TypeInfo.ClassInfo]] of a class, trait or object (phase 4, 6.5): kind, type parameters and every base type
    * as the compiler computes it (`This(cls).tpe.baseType(b)`), as the generator stores them in a class spec.
    */
  final def classInfo(cls: Symbol, level: TypeInfoLevel): TypeInfo.ClassInfo =
    val f = cls.flags
    val kind =
      if f.is(Flags.Module) then ClassKind.Object
      else if f.is(Flags.JavaDefined) && f.is(Flags.Trait) then ClassKind.JavaInterface
      else if f.is(Flags.JavaDefined) && f.is(Flags.Enum) then ClassKind.JavaEnum
      else if f.is(Flags.JavaDefined) then ClassKind.JavaClass
      else if f.is(Flags.Trait) then ClassKind.Trait
      else if f.is(Flags.Enum) && f.is(Flags.Case) then ClassKind.EnumCase
      else if f.is(Flags.Enum) then ClassKind.Enum
      else ClassKind.Class
    val self    = This(cls).tpe
    val parents = Nil
    val bases   = self.baseClasses.map(b => toType(self.baseType(b)))
    val tps     = if kind == ClassKind.Object then Nil else typeParameterInfos(cls)
    val modifiers = Modifiers.of(
      isAbstract = f.is(Flags.Abstract) || f.is(Flags.Trait),
      isFinal = f.is(Flags.Final),
      isSealed = f.is(Flags.Sealed),
      isCase = f.is(Flags.Case),
      isOpen = f.is(Flags.Open),
      isValueClass = cls.typeRef.baseClasses.contains(defn.AnyValClass) && !defn.ScalaPrimitiveValueClasses.contains(cls)
    )
    new TypeInfo.ClassInfo(symbolId(cls), kind, level, tps, parents, bases, modifiers)

  /** The [[TypeInfo.OpaqueInfo]] of an opaque type alias (phase 4, 6.5), seen from `prefix` (the type of the
    * enclosing object or package object): its type parameters, declared upper bound and underlying type. The
    * underlying type comes from `translucentSuperType`, which looks through the alias from anywhere.
    */
  final def opaqueInfo(sym: Symbol, prefix: TypeRepr): TypeInfo.OpaqueInfo =
    val id  = symbolId(sym)
    val ref = prefix.select(sym)
    // The info of a parameterised opaque type is a lambda over bounds, or bounds over lambdas (`>: [A] =>> Nothing
    // <: [A] =>> A`); the parameters of the lambda stand for the opaque type's own.
    def parameterised(lambda: TypeLambda, hi: TypeRepr): TypeInfo.OpaqueInfo =
      withBinder(lambda, id) {
        val applied = ref.appliedTo(lambda.paramNames.indices.map(lambda.param).toList)
        TypeInfo.OpaqueInfo(id, lambdaParameters(lambda), toType(hi), translucent(applied))
      }
    prefix.memberType(sym) match
      case lambda: TypeLambda =>
        lambda.resType match
          case TypeBounds(_, hi) => parameterised(lambda, hi)
          case other             => parameterised(lambda, other)
      case TypeBounds(_, hi: TypeLambda) => parameterised(hi, hi.resType)
      case TypeBounds(_, hi)             => TypeInfo.OpaqueInfo(id, Nil, toType(hi), translucent(ref))
      case other                         => TypeInfo.OpaqueInfo(id, Nil, RType.Unsupported("bounds " + other.show), translucent(ref))

  private def translucent(t: TypeRepr): RType = t match
    case tr: TypeRef      => toType(tr.translucentSuperType)
    case AppliedType(f: TypeRef, args) =>
      f.translucentSuperType match
        case lambda: TypeLambda => toType(lambda.appliedTo(args))
        case other              => RType.Unsupported("underlying " + other.show)
    case other => RType.Unsupported("underlying " + other.show)

  /** The [[TypeInfo.AliasInfo]] of a transparent type alias (phase 4, 6.5), seen from `prefix`. */
  final def aliasInfo(sym: Symbol, prefix: TypeRepr): TypeInfo.AliasInfo =
    val id = symbolId(sym)
    // A parameterised alias is a lambda, or an alias of a lambda (`type Pair[A] = (A, A)` has the info `= [A] =>> (A,
    // A)`); the parameters of the lambda stand for the alias's own.
    def parameterised(lambda: TypeLambda): TypeInfo.AliasInfo =
      withBinder(lambda, id) {
        val alias = lambda.resType match
          case TypeBounds(lo, hi) if lo == hi => toType(hi)
          case other                          => toType(other)
        TypeInfo.AliasInfo(id, lambdaParameters(lambda), alias)
      }
    prefix.memberType(sym) match
      case lambda: TypeLambda                                 => parameterised(lambda)
      case TypeBounds(lo, hi: TypeLambda) if lo == hi         => parameterised(hi)
      case TypeBounds(lo, hi) if lo == hi                     => TypeInfo.AliasInfo(id, Nil, toType(hi))
      case other                                              => TypeInfo.AliasInfo(id, Nil, toType(other))

  private def lambdaParameters(lambda: TypeLambda): List[TypeParameterInfo] =
    lambda.paramNames.indices.toList.map { i =>
      val TypeBounds(lo, hi) = lambda.paramBounds(i): @unchecked
      TypeParameterInfo(lambda.paramNames(i), varianceOf(lambda.paramVariances(i)), toType(lo), toType(hi))
    }

  /** A type argument: wildcards are allowed here and nowhere else. */
  final def argument(arg: TypeRepr): RType = arg match
    case TypeBounds(lo, hi) => RType.Wildcard(toType(lo), toType(hi))
    case _                  => toType(arg)

  private def typeRef(tr: TypeRef): RType =
    val sym = tr.typeSymbol
    if sym.isClassDef then
      referenced(tr, sym)
      if sym.flags.is(Flags.Module) then RType.Singleton(symbolId(sym)) else RType.Class(symbolId(sym))
    else if sym.flags.is(Flags.Opaque) then
      referenced(tr, sym)
      RType.Opaque(symbolId(sym), Seq.empty)
    else if sym.isAliasType then
      tr.qualifier match
        // An alias that is a member of the self type, not of the class (`trait TreeInfo[T] { self: Instance[T] => ...
        // Tree ... }`): dealiased, it loses the path the member's signature depends on (milestone 8).
        case tt: ThisType if !tt.typeSymbol.flags.is(Flags.Module) && !tt.typeSymbol.typeRef.baseClasses.contains(sym.owner) =>
          RType.Unsupported(s"type member of a self type: ${tr.show}")
        case _ =>
          val d = tr.dealias
          if d == tr then RType.Unsupported(s"alias ${tr.show} does not dealias") else toType(d)
    else if !sym.isTypeParam && memberPrefix(tr.qualifier) then RType.Member(toType(tr.qualifier), sym.name)
    else abstractType(tr, sym)

  /** The prefix of an abstract type member that the conversion keeps as [[RType.Member]] (6.3, 6.10; phase 4): a stable
    * path of vals and objects (`Paths.o.T`) or a class (the projection `Outer#T`). A member of `this` and a reference
    * through a method's parameter go to [[abstractType]] as before.
    */
  private def memberPrefix(q: TypeRepr): Boolean = q match
    case tr: TermRef => tr.termSymbol.exists && !tr.termSymbol.flags.is(Flags.Param)
    case tr: TypeRef => tr.typeSymbol.isClassDef && !tr.typeSymbol.flags.is(Flags.Module)
    case _           => false

  private def applied(tpe: TypeRepr, tycon: TypeRepr, args: List[TypeRepr]): RType =
    val sym = tycon.typeSymbol
    if sym == defn.RepeatedParamClass then RType.Repeated(toType(args.head))
    else if sym.flags.is(Flags.Opaque) then
      referenced(tycon, sym)
      RType.Opaque(symbolId(sym), args.map(argument))
    else if sym.isClassDef then
      referenced(tycon, sym)
      RType.Applied(RType.Class(symbolId(sym)), args.map(argument))
    else
      val d = tpe.dealias
      if d != tpe then toType(d)
      else if sym.isTypeDef && !sym.isAliasType then RType.Applied(abstractType(tycon, sym), args.map(argument))
      else RType.Unsupported(s"application ${tpe.show}")

  /** `[A, B] =>> F[A, B]` is the unapplied constructor `F` (6.3: `Class` is also an unapplied type constructor). The
    * compiler reports an unapplied constructor argument such as `List` in `Box[List]` in this eta-expanded form.
    */
  private def etaReduced(lambda: TypeLambda): Option[TypeRepr] = lambda.resType match
    case AppliedType(constructor, args)
        if args.size == lambda.paramNames.size && args.indices.forall(i => args(i) == lambda.param(i)) =>
      Some(constructor)
    case _ => None

  /** The kind comes from the compiler's constant tag, through the static type of each extractor's value. */
  private def constant(c: Constant): RType = c match
    case BooleanConstant(v) => RType.constant(v)
    case ByteConstant(v)    => RType.constant(v)
    case ShortConstant(v)   => RType.constant(v)
    case CharConstant(v)    => RType.constant(v)
    case IntConstant(v)     => RType.constant(v)
    case LongConstant(v)    => RType.constant(v)
    case FloatConstant(v)   => RType.constant(v)
    case DoubleConstant(v)  => RType.constant(v)
    case StringConstant(v)  => RType.constant(v)
    case _                  => RType.Unsupported(s"constant type ${c.show}")

  private def orMembers(t: TypeRepr): List[TypeRepr] = t match
    case OrType(l, r) => orMembers(l) ++ orMembers(r)
    case other        => List(other)

  private def andMembers(t: TypeRepr): List[TypeRepr] = t match
    case AndType(l, r) => andMembers(l) ++ andMembers(r)
    case other         => List(other)

  private def isInternal(annotation: Term): Boolean =
    val name = annotation.tpe.typeSymbol.fullName
    name.startsWith("scala.annotation.internal.") || name == "scala.annotation.unchecked.uncheckedVariance" ||
      name.startsWith("scala.annotation.retains") || name.startsWith("scala.caps.")

  // ---------------------------------------------------------------------------------------------------------------
  // Annotations on types (phase 4)

  /** The structural data of an annotation written on a type, `T @a(...)` (6.3 [[RType.Annotated]], 8.1): the annotation
    * class and the arguments written at the use site, by the name of the parameter of the constructor the use site
    * calls, as [[AnnotationValue]]s by the subset of 8.6: literals and constants, `classOf`, enum cases and stable
    * objects (as `EnumCase`), arrays and varargs of these, nested annotations; anything else is `Unevaluated` with its
    * source text. Omitted arguments (calls of default getters) are not part of the occurrence.
    *
    * The generator converts the annotations of declarations by the same rules in its own code, which also decides
    * whether a typed instance can be generated (phase 2); the two agree on the structural data.
    */
  final def annotationData(term: Term): AnnotationData =
    val cls                = term.tpe.typeSymbol
    val (args, bindings)   = annotationCall(term)
    val names = calledConstructor(term)
      .map(c => c.paramSymss.filterNot(ps => ps.nonEmpty && ps.head.isTypeParam).flatten)
      .getOrElse(cls.primaryConstructor.paramSymss.flatten.filterNot(_.isTypeParam))
      .map(_.name)
    val named = args.zipWithIndex.flatMap { (a, i) =>
      a match
        case NamedArg(n, v) => if isDefaultArgument(v, bindings) then None else Some(n -> annotationValue(v, bindings))
        case v              => if isDefaultArgument(v, bindings) then None else Some(names.lift(i).getOrElse("arg" + i) -> annotationValue(v, bindings))
    }
    AnnotationData(symbolId(cls), named.map(_._1), named.map(_._2))

  private def annotationCall(t: Term): (List[Term], Map[Symbol, Term]) = t match
    case Block(stats, e) =>
      val (as, b) = annotationCall(e)
      (as, valBindings(stats) ++ b)
    case Inlined(_, Nil, e) => annotationCall(e)
    case Typed(e, _)        => annotationCall(e)
    case Apply(fn, args) =>
      val (as, b) = annotationCall(fn)
      (as ++ args, b)
    case TypeApply(fn, _) => annotationCall(fn)
    case _                => (Nil, Map.empty)

  private def calledConstructor(t: Term): Option[Symbol] = t match
    case Block(_, e)           => calledConstructor(e)
    case Inlined(_, Nil, e)    => calledConstructor(e)
    case Typed(e, _)           => calledConstructor(e)
    case Apply(fn, _)          => calledConstructor(fn)
    case TypeApply(fn, _)      => calledConstructor(fn)
    case s @ Select(New(_), _) => Some(s.symbol).filter(c => c.exists && c.isClassConstructor)
    case _                     => None

  private def newClass(t: Term): Option[Symbol] = t match
    case Block(_, e)        => newClass(e)
    case Inlined(_, Nil, e) => newClass(e)
    case Typed(e, _)        => newClass(e)
    case Apply(fn, _)       => newClass(fn)
    case TypeApply(fn, _)   => newClass(fn)
    case Select(q, _)       => newClass(q)
    case New(tpt)           => Some(tpt.tpe.typeSymbol)
    case _                  => None

  private def valBindings(stats: List[Statement]): Map[Symbol, Term] =
    stats.collect { case v: ValDef if v.rhs.isDefined => v.symbol -> v.rhs.get }.toMap

  private def isDefaultArgument(arg: Term, bindings: Map[Symbol, Term]): Boolean = arg match
    case NamedArg(_, v)                          => isDefaultArgument(v, bindings)
    case Typed(e, _)                             => isDefaultArgument(e, bindings)
    case i: Ident if bindings.contains(i.symbol) => isDefaultArgument(bindings(i.symbol), bindings)
    case _                                       => arg.symbol.exists && arg.symbol.name.contains("$default$")

  private def isAnnotationClass(cls: Symbol): Boolean =
    cls.isClassDef && cls.typeRef.baseClasses.exists(_.fullName == "scala.annotation.Annotation")

  private def annotationValue(t: Term, bindings: Map[Symbol, Term]): AnnotationValue = t match
    case Literal(c)                              => constantValue(c, t)
    case Typed(Repeated(es, _), _)               => AnnotationValue.Arr(es.map(annotationValue(_, bindings)))
    case Repeated(es, _)                         => AnnotationValue.Arr(es.map(annotationValue(_, bindings)))
    case Typed(e, _)                             => annotationValue(e, bindings)
    case NamedArg(_, e)                          => annotationValue(e, bindings)
    case Inlined(_, Nil, e)                      => annotationValue(e, bindings)
    case Block(stats, e)                         => annotationValue(e, valBindings(stats) ++ bindings)
    case i: Ident if bindings.contains(i.symbol) => annotationValue(bindings(i.symbol), bindings)
    case TypeApply(fn, List(tpt)) if fn.symbol.name == "classOf" && fn.symbol.owner.fullName == "scala.Predef$" =>
      AnnotationValue.ClassRef(toType(tpt.tpe))
    case _ if arrayElements(t).isDefined         => AnnotationValue.Arr(arrayElements(t).get.map(annotationValue(_, bindings)))
    case _ if newClass(t).exists(isAnnotationClass) =>
      AnnotationValue.Nested(annotationData(t))
    case _ =>
      referenceValue(t).getOrElse {
        // A reference to a constant (`final val Max = 10`) has a constant type even where the tree was not folded.
        t.tpe.widenTermRefByName match
          case ConstantType(c) => constantValue(c, t)
          case _               => AnnotationValue.Unevaluated(t.show)
      }

  // The elements of an `Array(...)` or `Array.empty` argument. A method, not an extractor object: an object nested in
  // this class compiles to a lazy val, which the forbidden-API scan lists (13.1 rule 2).
  private def arrayElements(t: Term): Option[List[Term]] =
    def isArray(s: Term): Boolean = s.symbol.exists && s.symbol.owner.fullName == "scala.Array$"
    def expand(args: List[Term]): List[Term] = args.flatMap {
      case Typed(Repeated(es, _), _) => es
      case Repeated(es, _)           => es
      case a                         => List(a)
    }
    t match
      case Apply(Apply(TypeApply(sel @ Select(_, "apply"), _), args), _) if isArray(sel) => Some(expand(args))
      case Apply(sel @ Select(_, "apply"), args) if isArray(sel)                         => Some(expand(args))
      case Apply(TypeApply(sel @ Select(_, "empty"), _), _) if isArray(sel)              => Some(Nil)
      case TypeApply(sel @ Select(_, "empty"), _) if isArray(sel)                        => Some(Nil)
      case _                                                                            => None

  /** An enum case (Scala or Java) or a stable object: `EnumCase(enum class or object, name)` (8.6, phase 2's P1). */
  private def referenceValue(t: Term): Option[AnnotationValue] = t match
    case _: Ident | _: Select =>
      val s = t.symbol
      if s.isNoSymbol || !s.isTerm then None
      else if s.flags.is(Flags.Module) then Some(AnnotationValue.EnumCase(symbolId(s), s.name))
      else if s.flags.is(Flags.Enum) && !s.isDefDef && !s.isClassDef then
        val companion = s.owner
        val enumClass =
          if companion.flags.is(Flags.Module) && !companion.companionClass.isNoSymbol then companion.companionClass
          else t.tpe.widen.typeSymbol
        Some(AnnotationValue.EnumCase(symbolId(enumClass), s.name))
      else None
    case _ => None

  private def constantValue(c: Constant, t: Term): AnnotationValue = c match
    case ClassOfConstant(tpe) => AnnotationValue.ClassRef(toType(tpe))
    case BooleanConstant(v)   => AnnotationValue.Bool(v)
    case ByteConstant(v)      => AnnotationValue.Integral(v.toLong, IntegralWidth.Byte)
    case ShortConstant(v)     => AnnotationValue.Integral(v.toLong, IntegralWidth.Short)
    case CharConstant(v)      => AnnotationValue.Integral(v.toLong, IntegralWidth.Char)
    case IntConstant(v)       => AnnotationValue.Integral(v.toLong, IntegralWidth.Int)
    case LongConstant(v)      => AnnotationValue.Integral(v, IntegralWidth.Long)
    case FloatConstant(v)     => AnnotationValue.Floating(v.toDouble, true)
    case DoubleConstant(v)    => AnnotationValue.Floating(v, false)
    case StringConstant(v)    => AnnotationValue.Str(v)
    case _                    => AnnotationValue.Unevaluated(t.show)

  /** `Param(owner, index)` for a type parameter of a class or method, `None` for any other symbol. */
  final def typeParamRef(symbol: Symbol): Option[RType] =
    if !symbol.isTypeParam then None
    else
      val owner = symbol.owner
      val params =
        if owner.isClassDef then owner.declaredTypes.filter(_.isTypeParam)
        else owner.paramSymss.flatten.filter(_.isTypeParam)
      val index = params.indexOf(symbol)
      if index < 0 then None else Some(RType.Param(symbolId(owner), index))

  /** The SemanticDB symbol of a declaration (6.2, ADR-010). */
  final def symbolId(symbol: Symbol): SymbolId = SymbolId(render(symbol))

  private def render(sym: Symbol): String =
    if sym.isNoSymbol || sym == defn.RootClass || sym == defn.RootPackage then ""
    else if sym.isPackageDef then
      if sym.name == "<empty>" then "_empty_/" else render(sym.owner) + escape(sym.name) + "/"
    else
      val owner = render(sym.owner)
      if sym.isClassDef then
        if sym.flags.is(Flags.Module) then owner + escape(sym.name.stripSuffix("$")) + "."
        else owner + escape(sym.name) + "#"
      else if sym.isTypeParam then owner + "[" + escape(sym.name) + "]"
      else if sym.isTypeDef then owner + escape(sym.name) + "#"
      else if sym.isDefDef then owner + escape(sym.name) + "(" + disambiguator(sym) + ")."
      else if sym.flags.is(Flags.Param) then owner + "(" + escape(sym.name) + ")"
      else owner + escape(sym.name) + "."

  /** Overloads are numbered in declaration order: `()`, `(+1)`, `(+2)`. */
  private def disambiguator(sym: Symbol): String =
    val overloads = sym.owner.declarations.filter(d => d.isDefDef && d.name == sym.name)
    val index     = overloads.indexOf(sym)
    if index <= 0 then "" else "+" + index

  private def escape(name: String): String =
    val plain = name.nonEmpty && Character.isJavaIdentifierStart(name.charAt(0)) && name.forall(Character.isJavaIdentifierPart)
    if plain then name else "`" + name + "`"
