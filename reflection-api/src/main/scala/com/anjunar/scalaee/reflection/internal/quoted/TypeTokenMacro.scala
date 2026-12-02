package com.anjunar.scalaee.reflection.internal.quoted

import scala.annotation.tailrec
import scala.collection.mutable.ArrayBuffer
import scala.quoted.*

import com.anjunar.scalaee.reflection.{ConstantKind, SymbolId, TypeToken, Type as RType}

/** Derives `TypeToken[T]` at the call site (architecture document 7.1, ADR-019). */
object TypeTokenMacro:

  /** Owner of the placeholder parameters that stand for abstract types inside one expansion. Never escapes the macro:
    * the lifter replaces every such parameter with the `tpe` of a `TypeToken` found in scope.
    */
  private[quoted] val HoleOwner: SymbolId = SymbolId("<scala-ee-reflection-hole>")

  def derive[T](using t: Type[T], q: Quotes): Expr[TypeToken[T]] =
    new TokenDerivation(q).derive[T]

/** One expansion of the macro: the shared conversion, with abstract types turned into holes. */
private final class TokenDerivation(q: Quotes) extends TypeConversion[Quotes](q):
  import quotes.reflect.*

  private given Quotes = q

  private val holes = ArrayBuffer.empty[TypeRepr]

  override protected def abstractType(tpe: TypeRepr, symbol: Symbol): RType =
    holes += tpe
    RType.Param(TypeTokenMacro.HoleOwner, holes.size - 1)

  def derive[T](using Type[T]): Expr[TypeToken[T]] =
    val root   = TypeRepr.of[T]
    val tpe    = toType(root)
    val tokens = holes.toVector.map(hole => tokenFromScope(root, hole))
    val lifted = TypeLifter(i => tokens(i)).apply(tpe)
    '{ new TypeToken[T]($lifted) }

  /** `token.tpe` of a `TypeToken` for an abstract type, found in the lexical scope. The companion's `derived` given is
    * also a candidate for every type; choosing it would expand this macro again for the same abstract type, so it is
    * rejected with an error instead.
    */
  private def tokenFromScope(root: TypeRepr, hole: TypeRepr): Expr[RType] =
    hole.asType match
      case '[a] =>
        Expr.summon[TypeToken[a]] match
          case Some(token) if !isDerivedCall(token.asTerm) => '{ $token.tpe }
          case _ =>
            report.errorAndAbort(
              s"Cannot derive TypeToken[${root.show}]: ${hole.show} is an abstract type and no TypeToken[${hole.show}] " +
                s"is in scope. Add a context bound `${hole.show}: TypeToken` or a `(using TypeToken[${hole.show}])` parameter."
            )

  private def isDerivedCall(term: Term): Boolean =
    val derived = Symbol.requiredModule("com.anjunar.scalaee.reflection.TypeToken").declaredMethod("derived")
    derived.contains(callee(term))

  @tailrec private def callee(term: Term): Symbol = term match
    case Inlined(Some(call), _, _) if call.symbol.exists && call.symbol.name == "derived" => call.symbol
    case Inlined(_, _, expansion) => callee(expansion)
    case Typed(e, _)              => callee(e)
    case Block(Nil, e)            => callee(e)
    case TypeApply(f, _)          => callee(f)
    case Apply(f, _)              => callee(f)
    case other                    => other.symbol

/** Lifts a canonical type into an expression that rebuilds it (`ToExpr`). Parameters owned by
  * [[TypeTokenMacro.HoleOwner]] are replaced with `hole(index)`. Unions and intersections are rebuilt through the
  * normalising smart constructors, because a hole may stand for a union itself.
  */
final class TypeLifter(hole: Int => Expr[RType]) extends ToExpr[RType]:

  def apply(t: RType)(using Quotes): Expr[RType] =
    import quotes.reflect.report
    t match
      case RType.Class(s)            => '{ RType.Class(SymbolId(${ Expr(s.value) })) }
      case RType.Applied(c, args)    => '{ RType.Applied(${ apply(c) }, RType.seq(${ all(args) }*)) }
      case RType.Param(o, i) if o == TypeTokenMacro.HoleOwner => hole(i)
      case RType.Param(o, i)         => '{ RType.Param(SymbolId(${ Expr(o.value) }), ${ Expr(i) }) }
      case RType.Wildcard(lo, hi)    => '{ RType.Wildcard(${ apply(lo) }, ${ apply(hi) }) }
      case RType.Union(ms)           => '{ RType.union(RType.seq(${ all(ms) }*)) }
      case RType.Intersection(ms)    => '{ RType.intersection(RType.seq(${ all(ms) }*)) }
      case RType.Singleton(p)        => '{ RType.Singleton(SymbolId(${ Expr(p.value) })) }
      case RType.Constant(v, k)      => constant(v, k)
      case RType.Opaque(s, args)     => '{ RType.Opaque(SymbolId(${ Expr(s.value) }), RType.seq(${ all(args) }*)) }
      case RType.Member(p, n)        => '{ RType.Member(${ apply(p) }, ${ Expr(n) }) }
      case RType.ByName(u)           => '{ RType.ByName(${ apply(u) }) }
      case RType.Repeated(e)         => '{ RType.Repeated(${ apply(e) }) }
      case RType.Unsupported(d)      => '{ RType.Unsupported(${ Expr(d) }) }
      case other                     => report.errorAndAbort(s"TypeToken: ${other.show} is not produced by the conversion")

  private def all(ts: Seq[RType])(using Quotes): Expr[Seq[RType]] = Varargs(ts.map(t => apply(t)))

  /** Rebuilds the constant through the overload of `Type.constant` for its kind, so that the expansion carries the kind
    * in its static types on every platform.
    */
  private def constant(v: Any, kind: ConstantKind)(using Quotes): Expr[RType] = kind match
    case ConstantKind.Boolean => '{ RType.constant(${ Expr(v.asInstanceOf[Boolean]) }) }
    case ConstantKind.Byte    => '{ RType.constant(${ Expr(v.asInstanceOf[Byte]) }) }
    case ConstantKind.Short   => '{ RType.constant(${ Expr(v.asInstanceOf[Short]) }) }
    case ConstantKind.Char    => '{ RType.constant(${ Expr(v.asInstanceOf[Char]) }) }
    case ConstantKind.Int     => '{ RType.constant(${ Expr(v.asInstanceOf[Int]) }) }
    case ConstantKind.Long    => '{ RType.constant(${ Expr(v.asInstanceOf[Long]) }) }
    case ConstantKind.Float   => '{ RType.constant(${ Expr(v.asInstanceOf[Float]) }) }
    case ConstantKind.Double  => '{ RType.constant(${ Expr(v.asInstanceOf[Double]) }) }
    case ConstantKind.String  => '{ RType.constant(${ Expr(v.asInstanceOf[String]) }) }

object TypeLifter:
  /** Lifts types without holes. */
  given ToExpr[RType] = TypeLifter(i => throw new IllegalStateException(s"unexpected hole $i"))
