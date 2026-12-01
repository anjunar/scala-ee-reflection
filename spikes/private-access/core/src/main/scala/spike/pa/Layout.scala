package spike.pa

import scala.quoted.*

/** Which members a private accessor dispatches, and with which indices: one rule, written against `Quotes`, so that the
  * macro (at expansion time, inside the companion) and the generator (from TASTy, through the TASTy Inspector, which
  * also hands out a `Quotes`) run the same code and cannot disagree unless they see different symbols.
  *
  * Index spaces, as in the SPI: constructors, properties (getters; setters share the index of their property),
  * methods. Members in the order of `Symbol.declarations`.
  *
  * Strict rule (what `PrivateAccess.derived` uses): members declared by the class itself, `private` or `protected`,
  * except constructor parameters without `val`/`var` (flags `ParamAccessor` and `Local`), which the companion may not
  * reach. That is the set the language lets the companion object reach. The flag `Local` alone does not exclude a
  * member: Scala 3.9.0 sets it on every private `val` or `def` that is, so far, used only through `this`, ignores the
  * qualifier of `private[this]` (which then behaves the same), and clears the flag again as soon as an access through
  * another reference is type-checked, also one in macro output. So the flag depends on where in a compilation a
  * symbol is looked at; the rule must not.
  *
  * Unchecked rule (probe only): also constructor parameters without `val` and private members of superclasses.
  */
object Layout:

  enum Rule:
    case Strict, Unchecked

  /** The declared type of `sym` as a member of its owner. (`Symbol.info` is experimental in Scala 3.9.0.) */
  def info(using q: Quotes)(sym: q.reflect.Symbol): q.reflect.TypeRepr =
    sym.owner.typeRef.memberType(sym)

  /** Why a selected member gets no dispatch case; `None` if it is invocable. */
  def notInvocable(using q: Quotes)(sym: q.reflect.Symbol): Option[String] =
    import q.reflect.*
    def params(t: TypeRepr): List[TypeRepr] = t match
      case MethodType(_, ps, res) => ps ++ params(res)
      case PolyType(_, _, res)    => params(res)
      case _                      => Nil
    val ps = params(info(sym))
    if sym.flags.is(Flags.Inline) then Some("inline")
    else if ps.exists { case ByNameType(_) => true; case _ => false } then Some("by-name parameter")
    else if ps.exists(_.typeSymbol == defn.RepeatedParamClass) then Some("repeated parameter")
    else
      info(sym) match
        case pt @ PolyType(_, bounds, _) if sym.isDefDef && !sym.isClassConstructor =>
          // type parameters are instantiated to their upper bounds (architecture 10.5); bounds that refer to type
          // parameters (F-bounded) or are type lambdas (higher-kinded) are not
          def refers(t: TypeRepr): Boolean = t match
            case ParamRef(binder, _)  => binder == pt
            case AppliedType(c, args) => refers(c) || args.exists(refers)
            case _: TypeLambda        => true
            case _                    => false
          if bounds.exists(b => refers(b.hi)) then Some("bound refers to a type parameter") else None
        case _ => None

  private def selected(using q: Quotes)(sym: q.reflect.Symbol, rule: Rule): Boolean =
    import q.reflect.*
    val f        = sym.flags
    val hidden   = f.is(Flags.Private) || f.is(Flags.Protected)
    val plainParameter = f.is(Flags.ParamAccessor) && f.is(Flags.Local)
    val excluded = f.is(Flags.Synthetic) || f.is(Flags.Module) || f.is(Flags.Deferred) || f.is(Flags.Artifact) ||
      sym.name.contains("$default$")
    hidden && !excluded && (rule == Rule.Unchecked || !plainParameter)

  private def own(using q: Quotes)(cls: q.reflect.Symbol, rule: Rule): List[q.reflect.Symbol] =
    import q.reflect.*
    val inherited =
      if rule == Rule.Unchecked then
        cls.typeRef.baseClasses.drop(1).filterNot(b => b == defn.AnyClass || b == defn.ObjectClass || b.fullName.startsWith("scala.")).flatMap(_.declarations)
      else Nil
    (cls.declarations ++ inherited).filter(s => s.isTerm && selected(s, rule))

  def constructors(using q: Quotes)(cls: q.reflect.Symbol, rule: Rule): List[q.reflect.Symbol] =
    import q.reflect.*
    if cls.flags.is(Flags.Abstract) || cls.flags.is(Flags.Trait) then Nil
    else cls.declarations.filter(s => s.isClassConstructor && selected(s, rule))

  /** Stored values (`val`, `var`, `lazy val`, constructor `val`/`var`) and parameterless `def`s (7.4). */
  def properties(using q: Quotes)(cls: q.reflect.Symbol, rule: Rule): List[q.reflect.Symbol] =
    import q.reflect.*
    own(cls, rule).filter { s =>
      s.isValDef || (s.isDefDef && !s.isClassConstructor && !s.flags.is(Flags.FieldAccessor) && (info(s) match
        case _: MethodType | _: PolyType => false
        case _                           => true
      ))
    }

  def isWritable(using q: Quotes)(sym: q.reflect.Symbol): Boolean =
    import q.reflect.*
    sym.isValDef && sym.flags.is(Flags.Mutable)

  /** `def`s with at least one parameter clause, other than constructors and accessors. */
  def methods(using q: Quotes)(cls: q.reflect.Symbol, rule: Rule): List[q.reflect.Symbol] =
    import q.reflect.*
    own(cls, rule).filter { s =>
      s.isDefDef && !s.isClassConstructor && !s.flags.is(Flags.FieldAccessor) && !s.name.endsWith("_=") && (info(s) match
        case _: MethodType | _: PolyType => true
        case _                           => false
      )
    }

  private def visibility(using q: Quotes)(sym: q.reflect.Symbol): String =
    import q.reflect.*
    val f = sym.flags
    (if f.is(Flags.Protected) then "protected" else "private") + (if f.is(Flags.ParamAccessor) && f.is(Flags.Local) then "[this]" else "")

  private def signature(using q: Quotes)(sym: q.reflect.Symbol): String =
    import q.reflect.*
    def tpe(t: TypeRepr): String = t.show(using Printer.TypeReprCode)
    def render(t: TypeRepr): String = t match
      case MethodType(_, ps, res) => ps.map(tpe).mkString("(", ", ", ")") + render(res)
      case PolyType(ns, _, res)   => ns.mkString("[", ", ", "]") + render(res)
      case ByNameType(res)        => ": " + tpe(res)
      case other                  => ": " + tpe(other)
    render(info(sym))

  /** The layout as one line: `c0 private <init>(...): ...; p0 private id: scala.Long rw; m0 ...`. Deterministic for
    * the same symbols; written by the macro into the accessor and by the generator into the specification.
    */
  def render(using q: Quotes)(cls: q.reflect.Symbol, rule: Rule): String =
    import q.reflect.*
    def reason(s: Symbol): String = notInvocable(s).fold("")(r => " (not invocable: " + r + ")")
    val cs = constructors(cls, rule).zipWithIndex.map((s, i) => s"c$i ${visibility(s)} <init>${signature(s)}${reason(s)}")
    val ps = properties(cls, rule).zipWithIndex.map((s, i) =>
      s"p$i ${visibility(s)} ${s.name}${signature(s)} ${if isWritable(s) then "rw" else "r"}" +
        (if s.owner != cls then " (inherited from " + s.owner.fullName + ")" else "")
    )
    val ms = methods(cls, rule).zipWithIndex.map((s, i) =>
      s"m$i ${visibility(s)} ${s.name}${signature(s)}${reason(s)}" +
        (if s.owner != cls then " (inherited from " + s.owner.fullName + ")" else "")
    )
    (cs ++ ps ++ ms).mkString("; ")
