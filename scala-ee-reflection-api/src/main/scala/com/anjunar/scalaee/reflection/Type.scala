package com.anjunar.scalaee.reflection

import scala.util.hashing.MurmurHash3

/** Canonical, symbolic description of a use of a type (architecture document 6.3).
  *
  * Values are immutable and compare structurally. The hash code is computed once and cached. Sequences inside a
  * `Type` are immutable sequences (array-backed when built through [[Type.seq]], a varargs call or a `TypeFactory`);
  * equality does not depend on the sequence implementation.
  *
  * Normalisation (6.6) is the job of the producer: the shared `TypeRepr` conversion, the `TypeToken` macro and the
  * generator. The smart constructors [[Type.union]] and [[Type.intersection]] apply rule 3 (flatten, deduplicate,
  * canonical order).
  */
enum Type:

  /** Class, trait, enum, primitive; also an unapplied type constructor. */
  case Class(symbol: SymbolId)

  /** `Map[String, Option[List[User]]]` */
  case Applied(constructor: Type, arguments: Seq[Type])

  /** Type parameter of a class or method, referenced by owner and position, never by name (6.6 rule 7). */
  case Param(owner: SymbolId, index: Int)

  /** `? >: lower <: upper`, only as a type argument. */
  case Wildcard(lower: Type, upper: Type)

  /** Flattened, deduplicated, canonical order. */
  case Union(members: Seq[Type])

  /** Flattened, deduplicated, canonical order. */
  case Intersection(members: Seq[Type])

  /** `Foo.type` for objects and stable values. */
  case Singleton(path: SymbolId)

  /** A constant (literal) type: `1`, `1L`, `2.5f`, `'a'`, `"a"`, `true`.
    *
    * `kind` is the constant's type and is authoritative, as [[AnnotationValue.Integral]] carries its width: equality,
    * interning, [[show]], the canonical order and the codec use it, never the run-time class of the boxed `value`. On
    * Scala.js `1`, `1.toByte`, `1.0` and `1.0f` are one JavaScript number, so a kind taken from the boxed value would make
    * them equal (docs/platforms/spike.md, P14 to P20). On the JVM `value` is boxed as the kind's class; build constants
    * through [[Type.constant]], which takes the kind from the static type of its argument.
    */
  case Constant(value: Boolean | Byte | Short | Char | Int | Long | Float | Double | String, kind: ConstantKind)

  /** Nominal reference to an opaque type alias; never dealiased (6.6 rule 2). */
  case Opaque(symbol: SymbolId, arguments: Seq[Type])

  /** Path-dependent type or type projection. */
  case Member(prefix: Type, name: String)

  /** Higher-kinded type. */
  case Lambda(parameters: Seq[TypeParameterInfo], body: Type)

  /** Only at the top of a parameter type. */
  case ByName(underlying: Type)

  /** Only at the top of a parameter type. */
  case Repeated(element: Type)

  case Annotated(underlying: Type, annotations: Seq[AnnotationData])

  /** Match types, refinements, recursive types and every other form the conversion does not handle. */
  case Unsupported(description: String)

  // Cached hash code; 0 means "not computed yet". A benign data race, as in java.lang.String.
  private var cachedHash: Int = 0

  override def hashCode(): Int =
    var h = cachedHash
    if h == 0 then
      h = MurmurHash3.caseClassHash(this)
      if h == 0 then h = 1
      cachedHash = h
    h

  override def equals(that: Any): Boolean = that match
    case other: Type =>
      (this eq other) || (ordinal == other.ordinal && hashCode() == other.hashCode() && Type.sameElements(this, other))
    case _ => false

  /** The case-class rendering, except that a constant's value is written by its kind, as [[show]] does (6.3): a `Float`
    * or `Double` with an integral value keeps its `.0`, so `Constant(1.0,Double)` reads the same on every platform,
    * where Scala.js would print the boxed number as `1` (docs/platforms/scalajs-core.md, milestone 4). On the JVM the
    * text is unchanged for every constant whose value is boxed as its kind's class.
    */
  override def toString: String = this match
    case Constant(v, k) => "Constant(" + Type.valueText(v, k) + "," + k + ")"
    case _              => scala.runtime.ScalaRunTime._toString(this)

  /** Human-readable rendering with simple names, for messages and logs. Not an identity. */
  def show: String = Type.show(this)

  /** The class symbol of a class, applied class or singleton type. */
  def classSymbol: Option[SymbolId] = this match
    case Class(s)             => Some(s)
    case Applied(Class(s), _) => Some(s)
    case Singleton(s)         => Some(s)
    case _                    => None

  /** Type arguments of an applied type, empty otherwise. */
  def typeArguments: Seq[Type] = this match
    case Applied(_, args) => args
    case Opaque(_, args)  => args
    case _                => Seq.empty

  /** This type with every `Param(owner, i)` replaced by `arguments(i)` (6.8 `substitute`; docs/phase1/completion.md,
    * milestone 3b: member types of a base class as seen from a subclass). Parameters of other owners stay.
    */
  def substitute(owner: SymbolId, arguments: Seq[Type]): Type =
    def go(t: Type): Type = t match
      case Param(o, i) if o == owner && i < arguments.length => arguments(i)
      case Applied(c, as)       => Applied(go(c), as.map(go))
      case Wildcard(lo, hi)     => Wildcard(go(lo), go(hi))
      case Union(ms)            => Type.union(ms.map(go))
      case Intersection(ms)     => Type.intersection(ms.map(go))
      case Opaque(s, as)        => Opaque(s, as.map(go))
      case Member(p, n)         => Member(go(p), n)
      case Lambda(ps, body)     => Lambda(ps, go(body))
      case ByName(u)            => ByName(go(u))
      case Repeated(e)          => Repeated(go(e))
      case Annotated(u, as)     => Annotated(go(u), as)
      case other                => other
    if arguments.isEmpty then this else go(this)

  /** Structural equality after normalisation (6.8). */
  def =:=(other: Type): Boolean = this == other

  /** Three-valued conformance (6.8, ADR-009; [[TypeAlgebra.conforms]]). A [[ClassRegistry]] is a [[TypeLookup]]. */
  def conformsTo(other: Type)(using lookup: TypeLookup): Conformance = TypeAlgebra.conforms(this, other, lookup)

  /** `conformsTo(other) == Conformance.Yes`. */
  def <:<(other: Type)(using lookup: TypeLookup): Boolean = conformsTo(other).isYes

  /** This type with every type parameter in `bindings` replaced (6.8). */
  def substitute(bindings: Map[Param, Type]): Type = TypeAlgebra.substitute(this, bindings)

  /** The base type of this type for class `base` (6.8; [[TypeAlgebra.baseType]]). */
  def baseType(base: SymbolId)(using lookup: TypeLookup): Option[Type] = TypeAlgebra.baseType(this, base, lookup)

object Type:

  val AnySymbol: SymbolId     = SymbolId("scala/Any#")
  val NothingSymbol: SymbolId = SymbolId("scala/Nothing#")

  /** `?` without bounds. */
  def unbounded: Type = Wildcard(Class(NothingSymbol), Class(AnySymbol))

  /** An immutable, array-backed sequence of types. A varargs call already produces one. */
  def seq(types: Type*): Seq[Type] = types

  /** Constant types, with the kind taken from the static type of the argument (resolved at compile time on every
    * platform): `constant(1)` is an `Int` constant, `constant(1.toByte)` a `Byte` constant, `constant(1.0f)` a `Float`.
    */
  def constant(value: Boolean): Type = Constant(value, ConstantKind.Boolean)
  def constant(value: Byte): Type    = Constant(value, ConstantKind.Byte)
  def constant(value: Short): Type   = Constant(value, ConstantKind.Short)
  def constant(value: Char): Type    = Constant(value, ConstantKind.Char)
  def constant(value: Int): Type     = Constant(value, ConstantKind.Int)
  def constant(value: Long): Type    = Constant(value, ConstantKind.Long)
  def constant(value: Float): Type   = Constant(value, ConstantKind.Float)
  def constant(value: Double): Type  = Constant(value, ConstantKind.Double)
  def constant(value: String): Type  = Constant(value, ConstantKind.String)

  /** Union with normalisation rule 3 of section 6.6. */
  def union(members: Seq[Type]): Type =
    val flat = flatten(members, isUnion = true)
    if flat.size == 1 then flat.head else Union(flat)

  /** Intersection with normalisation rule 3 of section 6.6. */
  def intersection(members: Seq[Type]): Type =
    val flat = flatten(members, isUnion = false)
    if flat.size == 1 then flat.head else Intersection(flat)

  private def flatten(members: Seq[Type], isUnion: Boolean): Seq[Type] =
    val out = Vector.newBuilder[Type]
    def add(t: Type): Unit = t match
      case Union(ms) if isUnion         => ms.foreach(add)
      case Intersection(ms) if !isUnion => ms.foreach(add)
      case other                        => out += other
    members.foreach(add)
    out.result().distinct.sortBy(canonicalKey)

  /** Total order used for unions and intersections: the full rendering with symbol identities. */
  def canonicalKey(t: Type): String = t match
    case Class(s)            => s.value
    case Applied(c, args)    => canonicalKey(c) + args.map(canonicalKey).mkString("[", ",", "]")
    case Param(o, i)         => s"${o.value}{$i}"
    case Wildcard(lo, hi)    => s"?>:${canonicalKey(lo)}<:${canonicalKey(hi)}"
    case Union(ms)           => ms.map(canonicalKey).mkString("(", "|", ")")
    case Intersection(ms)    => ms.map(canonicalKey).mkString("(", "&", ")")
    case Singleton(p)        => p.value + "type"
    case Constant(v, k)      => "const:" + constantText(v, k) + kindSuffix(k)
    case Opaque(s, args)     => s.value + args.map(canonicalKey).mkString("[", ",", "]")
    case Member(p, n)        => canonicalKey(p) + "#" + n
    case Lambda(ps, body)    => ps.map(p => p.name).mkString("[", ",", "]=>>") + canonicalKey(body)
    case ByName(u)           => "=>" + canonicalKey(u)
    case Repeated(e)         => canonicalKey(e) + "*"
    case Annotated(u, as)    => canonicalKey(u) + as.map(a => "@" + a.annotationType.value).mkString
    case Unsupported(d)      => "unsupported:" + d

  def show(t: Type): String = t match
    case Class(s)         => s.simpleName
    case Applied(c, args) => show(c) + args.map(show).mkString("[", ", ", "]")
    case Param(o, i)      => s"${o.simpleName}#$i"
    case Wildcard(lo, hi) =>
      val lower = if lo == Class(NothingSymbol) then "" else s" >: ${show(lo)}"
      val upper = if hi == Class(AnySymbol) then "" else s" <: ${show(hi)}"
      "?" + lower + upper
    case Union(ms)        => ms.map(show).mkString(" | ")
    case Intersection(ms) => ms.map(show).mkString(" & ")
    case Singleton(p)     => p.simpleName + ".type"
    case Constant(v, k)   => constantText(v, k)
    case Opaque(s, args)  => s.simpleName + (if args.isEmpty then "" else args.map(show).mkString("[", ", ", "]"))
    case Member(p, n)     => show(p) + "#" + n
    case Lambda(ps, body) => ps.map(_.name).mkString("[", ", ", "] =>> ") + show(body)
    case ByName(u)        => "=> " + show(u)
    case Repeated(e)      => show(e) + "*"
    case Annotated(u, as) => show(u) + as.map(a => " @" + a.annotationType.simpleName).mkString
    case Unsupported(d)   => s"<unsupported: $d>"

  /** The text of a constant, chosen by its kind (the JVM's text of draft 0.7 for every kind). Unboxing by kind fails
    * with a `ClassCastException` on the JVM if `value` is not boxed as its kind's class.
    */
  private def constantText(v: Any, kind: ConstantKind): String = kind match
    case ConstantKind.String  => "\"" + v.asInstanceOf[String] + "\""
    case ConstantKind.Char    => "'" + v.asInstanceOf[Char] + "'"
    case ConstantKind.Long    => java.lang.Long.toString(v.asInstanceOf[Long]) + "L"
    case ConstantKind.Float   => decimal(java.lang.Float.toString(v.asInstanceOf[Float])) + "f"
    case ConstantKind.Double  => decimal(java.lang.Double.toString(v.asInstanceOf[Double]))
    case ConstantKind.Boolean => java.lang.Boolean.toString(v.asInstanceOf[Boolean])
    case ConstantKind.Byte    => java.lang.Byte.toString(v.asInstanceOf[Byte])
    case ConstantKind.Short   => java.lang.Short.toString(v.asInstanceOf[Short])
    case ConstantKind.Int     => Integer.toString(v.asInstanceOf[Int])

  /** The value of a constant as `toString` writes it: the platform's text, with `.0` added to an integral `Float` or
    * `Double` where the platform printed none (Scala.js). Never fails, whatever the value's run-time class.
    */
  private def valueText(v: Any, kind: ConstantKind): String =
    val text = String.valueOf(v)
    if kind == ConstantKind.Float || kind == ConstantKind.Double then decimal(text) else text

  /** Distinguishes the kinds whose text is the same as an `Int`'s in the canonical key, so that the order is total:
    * `Byte` and `Short` constants have no literal syntax and occur only through constant folding.
    */
  private def kindSuffix(kind: ConstantKind): String = kind match
    case ConstantKind.Byte  => ":byte"
    case ConstantKind.Short => ":short"
    case _                  => ""

  /** A floating-point text with a decimal point where the platform printed an integral value without one: the JVM
    * prints `1.0`, Scala.js `1` (docs/platforms/spike.md, P12). Other differences of number formatting between the
    * platforms (`1.0E21` against `1e+21`, the digits of a `Float`) are platform semantics and stay.
    */
  private def decimal(text: String): String =
    var i        = if text.startsWith("-") then 1 else 0
    var integral = i < text.length
    while integral && i < text.length do
      val c = text.charAt(i)
      integral = c >= '0' && c <= '9'
      i += 1
    if integral then text + ".0" else text

  /** Element-wise comparison of two cases with the same ordinal. `java.util.Objects.equals` compares boxed numbers by
    * class and bits (`NaN` equals `NaN`, `0.0` differs from `-0.0`), which Scala's cooperative `==` would not; constants
    * of different kinds also differ by their [[ConstantKind]].
    */
  private def sameElements(a: Product, b: Product): Boolean =
    val n = a.productArity
    var i = 0
    var same = true
    while same && i < n do
      same = java.util.Objects.equals(a.productElement(i), b.productElement(i))
      i += 1
    same

/** The type of a [[Type.Constant]]: one case per kind of Scala literal type. */
enum ConstantKind:
  case Boolean, Byte, Short, Char, Int, Long, Float, Double, String

/** Type parameter of a [[Type.Lambda]]. */
final case class TypeParameterInfo(name: String, variance: Variance, lowerBound: Type, upperBound: Type)

enum Variance:
  case Invariant, Covariant, Contravariant
