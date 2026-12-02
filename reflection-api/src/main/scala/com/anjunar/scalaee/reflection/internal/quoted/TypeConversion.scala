package com.anjunar.scalaee.reflection.internal.quoted

import scala.quoted.*

import com.anjunar.scalaee.reflection.{SymbolId, Type as RType}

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
  *  1. Compiler-internal annotations are dropped; other annotated types are not supported in AP0.
  *  1. Type parameters become `Param(owner, index)`.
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
        case Some(_)                  => RType.Unsupported(s"annotated type ${tpe.show}")
    case _: OrType          => RType.union(orMembers(tpe).map(toType))
    case _: AndType         => RType.intersection(andMembers(tpe).map(toType))
    case ConstantType(c)    => constant(c)
    case ByNameType(u)      => RType.ByName(toType(u))
    case AppliedType(f, as) => applied(tpe, f, as)
    case tr: TypeRef        => typeRef(tr)
    case tr: TermRef        => RType.Singleton(symbolId(tr.termSymbol))
    case tt: ThisType =>
      val sym = tt.typeSymbol
      if sym.isClassDef && sym.flags.is(Flags.Module) then RType.Singleton(symbolId(sym))
      else RType.Unsupported(s"this-type ${tpe.show}")
    case _: TypeBounds    => RType.Unsupported(s"type bounds outside a type argument: ${tpe.show}")
    case lambda: TypeLambda =>
      etaReduced(lambda) match
        case Some(constructor) => toType(constructor)
        case None              => RType.Unsupported(s"type lambda ${tpe.show}")
    case _: Refinement    => RType.Unsupported(s"refinement ${tpe.show}")
    case _: MatchType     => RType.Unsupported(s"match type ${tpe.show}")
    case _: RecursiveType => RType.Unsupported(s"recursive type ${tpe.show}")
    case pr: ParamRef     => paramRef(pr.binder, pr.paramNum, tpe)
    case _                => RType.Unsupported(s"type form not handled: ${tpe.show}")

  /** A type argument: wildcards are allowed here and nowhere else. */
  final def argument(arg: TypeRepr): RType = arg match
    case TypeBounds(lo, hi) => RType.Wildcard(toType(lo), toType(hi))
    case _                  => toType(arg)

  private def typeRef(tr: TypeRef): RType =
    val sym = tr.typeSymbol
    if sym.isClassDef then
      if sym.flags.is(Flags.Module) then RType.Singleton(symbolId(sym)) else RType.Class(symbolId(sym))
    else if sym.flags.is(Flags.Opaque) then RType.Opaque(symbolId(sym), Seq.empty)
    else if sym.isAliasType then
      tr.qualifier match
        // An alias that is a member of the self type, not of the class (`trait TreeInfo[T] { self: Instance[T] => ...
        // Tree ... }`): dealiased, it loses the path the member's signature depends on (milestone 8).
        case tt: ThisType if !tt.typeSymbol.flags.is(Flags.Module) && !tt.typeSymbol.typeRef.baseClasses.contains(sym.owner) =>
          RType.Unsupported(s"type member of a self type: ${tr.show}")
        case _ =>
          val d = tr.dealias
          if d == tr then RType.Unsupported(s"alias ${tr.show} does not dealias") else toType(d)
    else abstractType(tr, sym)

  private def applied(tpe: TypeRepr, tycon: TypeRepr, args: List[TypeRepr]): RType =
    val sym = tycon.typeSymbol
    if sym == defn.RepeatedParamClass then RType.Repeated(toType(args.head))
    else if sym.flags.is(Flags.Opaque) then RType.Opaque(symbolId(sym), args.map(argument))
    else if sym.isClassDef then RType.Applied(RType.Class(symbolId(sym)), args.map(argument))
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
