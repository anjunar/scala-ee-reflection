package com.anjunar.scalaee.reflection.internal.quoted

import scala.quoted.*

/** Which private and protected members a [[com.anjunar.scalaee.reflection.PrivateAccess]] dispatches, and with which indices
  * (ADR-027): one function, written against `Quotes`, that the `derived` macro runs at expansion time inside the
  * companion and the generator runs on TASTy through the TASTy Inspector, which also hands out a `Quotes`. Both run the
  * same compiler version (ADR-002), so they see the same symbols and cannot disagree. Taken over from the Q-10 spike
  * (`spikes/private-access/core/src/main/scala/spike/pa/Layout.scala`, its strict rule).
  *
  * Index spaces, as in the SPI: constructors, properties (getters; setters share the index of their property),
  * methods. Members in the order of `Symbol.declarations`.
  *
  * Selected: members declared by the class itself, `private` or `protected`, except constructor parameters without
  * `val`/`var` (flags `ParamAccessor` and `Local`), which the companion may not reach. The flag `Local` alone does not
  * exclude a member: Scala 3.9.0 sets it on every private `val` or `def` that is, so far, used only through `this`, and
  * clears it again when an access through another reference is type-checked, also one in macro output; pickled TASTy
  * holds the flags from before macro expansion (docs/ap0r/q10-private-access.md, section 2). Excluded as well: synthetic,
  * deferred and artefact members, default getters, and setters (`_=`), which the property's index covers.
  *
  * Compile time only: the forbidden-API scan exempts this package.
  */
object PrivateLayout:

  /** The declared type of `sym` as a member of its owner. (`Symbol.info` is experimental in Scala 3.9.0.) */
  def info(using q: Quotes)(sym: q.reflect.Symbol): q.reflect.TypeRepr =
    sym.owner.typeRef.memberType(sym)

  /** Why a selected member gets no dispatch case in the accessor; `None` if it is invocable. */
  def notInvocable(using q: Quotes)(sym: q.reflect.Symbol): Option[String] =
    import q.reflect.*
    def params(t: TypeRepr): List[TypeRepr] = t match
      case MethodType(_, ps, res) => ps ++ params(res)
      case PolyType(_, _, res)    => params(res)
      case _                      => Nil
    val ps = params(info(sym))
    if sym.flags.is(Flags.Inline) then Some("inline method")
    else if ps.exists { case ByNameType(_) => true; case _ => false } then Some("by-name parameter")
    else if ps.exists(_.typeSymbol == defn.RepeatedParamClass) then Some("repeated parameter")
    else
      info(sym) match
        case pt @ PolyType(_, bounds, _) if sym.isDefDef && !sym.isClassConstructor =>
          // Type parameters are instantiated to their upper bounds (10.5); bounds that refer to type parameters
          // (F-bounded) or are type lambdas (higher-kinded) are not, as for public members (16.6).
          def refers(t: TypeRepr): Boolean = t match
            case ParamRef(binder, _)  => binder == pt
            case AppliedType(c, args) => refers(c) || args.exists(refers)
            case _: TypeLambda        => true
            case _                    => false
          if bounds.exists(b => refers(b.hi)) then Some("type parameter bound refers to a type parameter") else None
        case _ => None

  /** Whether the accessor reaches `sym`: declared `private` or `protected`, not a plain constructor parameter. */
  def selected(using q: Quotes)(sym: q.reflect.Symbol): Boolean =
    import q.reflect.*
    val f              = sym.flags
    val hidden         = f.is(Flags.Private) || f.is(Flags.Protected)
    val plainParameter = f.is(Flags.ParamAccessor) && f.is(Flags.Local)
    val excluded =
      f.is(Flags.Synthetic) || f.is(Flags.Module) || f.is(Flags.Deferred) || f.is(Flags.Artifact) ||
        sym.name.contains("$default$") || sym.name.endsWith("_=")
    hidden && !excluded && !plainParameter

  private def own(using q: Quotes)(cls: q.reflect.Symbol): List[q.reflect.Symbol] =
    cls.declarations.filter(s => s.isTerm && selected(s))

  def constructors(using q: Quotes)(cls: q.reflect.Symbol): List[q.reflect.Symbol] =
    import q.reflect.*
    if cls.flags.is(Flags.Abstract) || cls.flags.is(Flags.Trait) then Nil
    else cls.declarations.filter(s => s.isClassConstructor && selected(s))

  /** Stored values (`val`, `var`, `lazy val`, constructor `val`/`var`) and parameterless `def`s (7.4). */
  def properties(using q: Quotes)(cls: q.reflect.Symbol): List[q.reflect.Symbol] =
    import q.reflect.*
    own(cls).filter { s =>
      s.isValDef || (s.isDefDef && !s.isClassConstructor && !s.flags.is(Flags.FieldAccessor) && (info(s) match
        case _: MethodType | _: PolyType => false
        case _                           => true
      ))
    }

  /** A private `var`: written through the accessor. A private `val` is a final field and is never written. */
  def isWritable(using q: Quotes)(sym: q.reflect.Symbol): Boolean =
    import q.reflect.*
    sym.isValDef && sym.flags.is(Flags.Mutable)

  /** `def`s with at least one parameter clause or type parameter, other than constructors and accessors. */
  def methods(using q: Quotes)(cls: q.reflect.Symbol): List[q.reflect.Symbol] =
    import q.reflect.*
    own(cls).filter { s =>
      s.isDefDef && !s.isClassConstructor && !s.flags.is(Flags.FieldAccessor) && (info(s) match
        case _: MethodType | _: PolyType => true
        case _                           => false
      )
    }

  /** `private` or `protected`. */
  def visibility(using q: Quotes)(sym: q.reflect.Symbol): String =
    import q.reflect.*
    if sym.flags.is(Flags.Protected) then "protected" else "private"

  private def signature(using q: Quotes)(sym: q.reflect.Symbol): String =
    import q.reflect.*
    def tpe(t: TypeRepr): String = t.show(using Printer.TypeReprCode)
    def render(t: TypeRepr): String = t match
      case MethodType(_, ps, res) => ps.map(tpe).mkString("(", ", ", ")") + render(res)
      case PolyType(ns, _, res)   => ns.mkString("[", ", ", "]") + render(res)
      case ByNameType(res)        => ": " + tpe(res)
      case other                  => ": " + tpe(other)
    render(info(sym))

  /** The layout as one line: `c0 private <init>(): ...; p0 private id: scala.Long rw; m0 private reveal(...)`.
    * Deterministic for the same symbols; written by the macro into the accessor and by the generator into the
    * specification, and compared by the runtime and by [[com.anjunar.scalaee.reflection.PrivateAccess.checked]].
    */
  def render(using q: Quotes)(cls: q.reflect.Symbol): String =
    import q.reflect.*
    def reason(s: Symbol): String = notInvocable(s).fold("")(r => " (not invocable: " + r + ")")
    val cs = constructors(cls).zipWithIndex.map((s, i) => s"c$i ${visibility(s)} <init>${signature(s)}${reason(s)}")
    val ps = properties(cls).zipWithIndex.map((s, i) => s"p$i ${visibility(s)} ${s.name}${signature(s)} ${if isWritable(s) then "rw" else "r"}")
    val ms = methods(cls).zipWithIndex.map((s, i) => s"m$i ${visibility(s)} ${s.name}${signature(s)}${reason(s)}")
    (cs ++ ps ++ ms).mkString("; ")
