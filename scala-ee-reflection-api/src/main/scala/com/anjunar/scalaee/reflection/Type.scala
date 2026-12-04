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

  /** A type lambda, `[X] =>> Either[String, X]` (6.3): the body and the parameters' bounds refer to the parameters as
    * [[Bound]]. Parameter names are not part of equality, so alpha-equivalent lambdas are equal. An eta-expanded
    * constructor (`[A] =>> List[A]`) is never a `Lambda`: the conversion reduces it to the constructor (6.6 rule 4).
    */
  case Lambda(parameters: Seq[TypeParameterInfo], body: Type)

  /** Parameter `index` of an enclosing [[Lambda]], `level` lambdas out: level 0 is the innermost (6.3; phase 4). */
  case Bound(level: Int, index: Int)

  /** Only at the top of a parameter type. */
  case ByName(underlying: Type)

  /** Only at the top of a parameter type. */
  case Repeated(element: Type)

  /** `underlying @a @b`: a type with annotations written on it, kept structurally (8.1). Conformance ignores them. */
  case Annotated(underlying: Type, annotations: Seq[AnnotationData])

  /** Match types, refinements, recursive types and every other form the conversion does not handle. */
  case Unsupported(description: String)

  // Cached hash code; 0 means "not computed yet". A benign data race, as in java.lang.String.
  private var cachedHash: Int = 0

  /** Structural hash, computed once and cached; alpha-equivalent lambdas hash alike. */
  override def hashCode(): Int =
    var h = cachedHash
    if h == 0 then
      h = this match
        case Lambda(ps, body) => Type.lambdaHash(ps, body)
        case _                => MurmurHash3.caseClassHash(this)
      if h == 0 then h = 1
      cachedHash = h
    h

  /** Structural equality (6.3): same case, equal elements; a constant's kind takes part, a lambda's parameter names do
    * not.
    */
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
    if arguments.isEmpty then this
    else Type.mapParams(this, p => if p.owner == owner && p.index < arguments.length then arguments(p.index) else p)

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

/** Constructors and operations of [[Type]]. */
object Type:

  /** `scala.Any`. */
  val AnySymbol: SymbolId     = SymbolId("scala/Any#")

  /** `scala.Nothing`. */
  val NothingSymbol: SymbolId = SymbolId("scala/Nothing#")

  /** `?` without bounds. */
  def unbounded: Type = Wildcard(Class(NothingSymbol), Class(AnySymbol))

  /** An immutable, array-backed sequence of types. A varargs call already produces one. */
  def seq(types: Type*): Seq[Type] = types

  /** Constant types, with the kind taken from the static type of the argument (resolved at compile time on every
    * platform): `constant(1)` is an `Int` constant, `constant(1.toByte)` a `Byte` constant, `constant(1.0f)` a `Float`.
    */
  def constant(value: Boolean): Type = Constant(value, ConstantKind.Boolean)

  /** A `Byte` constant type; see the `Boolean` overload. */
  def constant(value: Byte): Type    = Constant(value, ConstantKind.Byte)

  /** A `Short` constant type; see the `Boolean` overload. */
  def constant(value: Short): Type   = Constant(value, ConstantKind.Short)

  /** A `Char` constant type; see the `Boolean` overload. */
  def constant(value: Char): Type    = Constant(value, ConstantKind.Char)

  /** An `Int` constant type; see the `Boolean` overload. */
  def constant(value: Int): Type     = Constant(value, ConstantKind.Int)

  /** A `Long` constant type; see the `Boolean` overload. */
  def constant(value: Long): Type    = Constant(value, ConstantKind.Long)

  /** A `Float` constant type; see the `Boolean` overload. */
  def constant(value: Float): Type   = Constant(value, ConstantKind.Float)

  /** A `Double` constant type; see the `Boolean` overload. */
  def constant(value: Double): Type  = Constant(value, ConstantKind.Double)

  /** A `String` constant type; see the `Boolean` overload. */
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
    // Duplicates dropped by a loop, not `distinct` (`at` says why); the first of equal members stays.
    val all    = out.result()
    val unique = Vector.newBuilder[Type]
    var i      = 0
    while i < all.length do
      val t = all(i)
      var j = 0
      while j < i && all(j) != t do j += 1
      if j == i then unique += t
      i += 1
    unique.result().sortBy(canonicalKey)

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
    case Lambda(ps, body)    =>
      ps.map(p => varianceMark(p.variance) + ">:" + canonicalKey(p.lowerBound) + "<:" + canonicalKey(p.upperBound)).mkString("[", ",", "]=>>") +
        canonicalKey(body)
    case Bound(l, i)         => s"^$l.$i"
    case ByName(u)           => "=>" + canonicalKey(u)
    case Repeated(e)         => canonicalKey(e) + "*"
    case Annotated(u, as)    => canonicalKey(u) + as.map(a => "@" + a.annotationType.value).mkString
    case Unsupported(d)      => "unsupported:" + d

  /** Human-readable rendering with simple names, for messages and logs (`t.show`). Not an identity: two different
    * types can show alike; [[canonicalKey]] is the identity.
    */
  def show(t: Type): String = showIn(t, Nil)

  /** `env`: the parameters of the enclosing lambdas, innermost first, which name the [[Bound]]s. */
  private def showIn(t: Type, env: List[Seq[TypeParameterInfo]]): String =
    def show(t: Type): String = showIn(t, env)
    t match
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
      case Lambda(ps, body) =>
        val inner = ps :: env
        ps.map { p =>
          val lower = if p.lowerBound == Class(NothingSymbol) then "" else " >: " + showIn(p.lowerBound, inner)
          val upper = if p.upperBound == Class(AnySymbol) then "" else " <: " + showIn(p.upperBound, inner)
          (if p.variance == Variance.Invariant then "" else varianceMark(p.variance)) + p.name + lower + upper
        }.mkString("[", ", ", "] =>> ") + showIn(body, inner)
      case Bound(l, i)      => at(env, l).flatMap(at(_, i)).fold(s"^$l.$i")(_.name)
      case ByName(u)        => "=> " + show(u)
      case Repeated(e)      => show(e) + "*"
      case Annotated(u, as) => show(u) + as.map(a => " @" + a.annotationType.simpleName).mkString
      case Unsupported(d)   => s"<unsupported: $d>"

  private def varianceMark(v: Variance): String = v match
    case Variance.Invariant     => "="
    case Variance.Covariant     => "+"
    case Variance.Contravariant => "-"

  /** `xs(i)` if `i` is an index of `xs`. The runtime's code uses this, loops and builders of types it already has
    * instead of `lift`, `indices` or `distinct`: a collection type or a `PartialFunction` the runtime newly makes
    * reachable becomes a possible receiver of the collection calls in application code that the dispatchers inline,
    * and is paid per described class in a native image (14.4; phase 1b's `Vector.range`, phase 4's `Range` and `lift`).
    */
  private[reflection] def at[A](xs: Seq[A], i: Int): Option[A] = if i >= 0 && i < xs.length then Some(xs(i)) else None

  /** `t` with every [[Param]] replaced by `f(param)`, applications of a lambda that result reduced (6.6 rule 4): a
    * higher-kinded parameter `F` replaced by `[X] =>> Either[String, X]` turns `F[Int]` into `Either[String, Int]`.
    */
  private[reflection] def mapParams(t: Type, f: Param => Type): Type =
    def go(t: Type): Type = t match
      case p: Param             => f(p)
      case Applied(c, as)       =>
        val args = as.map(go)
        go(c) match
          case l: Lambda if l.parameters.length == args.length => reduce(l, args)
          case other                                           => Applied(other, args)
      case Wildcard(lo, hi)     => Wildcard(go(lo), go(hi))
      case Union(ms)            => Type.union(ms.map(go))
      case Intersection(ms)     => Type.intersection(ms.map(go))
      case Opaque(s, as)        => Opaque(s, as.map(go))
      case Member(p, n)         => Member(go(p), n)
      case Lambda(ps, body)     => Lambda(ps.map(p => p.copy(lowerBound = go(p.lowerBound), upperBound = go(p.upperBound))), go(body))
      case ByName(u)            => ByName(go(u))
      case Repeated(e)          => Repeated(go(e))
      case Annotated(u, as)     => Annotated(go(u), as)
      case other                => other
    go(t)

  /** Whether the type parameter `p` occurs in `t`, in a lambda's bounds and in annotation arguments included (phase 4). */
  def mentions(t: Type, p: Param): Boolean =
    def data(d: AnnotationData): Boolean = d.values.exists(value)
    def value(v: AnnotationValue): Boolean = v match
      case AnnotationValue.ClassRef(c) => go(c)
      case AnnotationValue.Arr(es)     => es.exists(value)
      case AnnotationValue.Nested(d)   => data(d)
      case _                           => false
    def go(t: Type): Boolean = t match
      case q: Param         => q == p
      case Applied(c, as)   => go(c) || as.exists(go)
      case Wildcard(lo, hi) => go(lo) || go(hi)
      case Union(ms)        => ms.exists(go)
      case Intersection(ms) => ms.exists(go)
      case Opaque(_, as)    => as.exists(go)
      case Member(q, _)     => go(q)
      case Lambda(ps, body) => go(body) || ps.exists(q => go(q.lowerBound) || go(q.upperBound))
      case ByName(u)        => go(u)
      case Repeated(e)      => go(e)
      case Annotated(u, as) => go(u) || as.exists(data)
      case _                => false
    go(t)

  /** The body of `lambda` with its parameters replaced by `arguments` (beta reduction on de Bruijn levels): `Bound`s of
    * the lambda become the arguments, those of lambdas further out move one level in, and free `Bound`s inside the
    * arguments move out by the number of lambdas they are placed under.
    */
  private[reflection] def reduce(lambda: Lambda, arguments: Seq[Type]): Type =
    def go(t: Type, depth: Int): Type = t match
      case Bound(l, i) if l == depth && i < arguments.length => shift(arguments(i), depth, 0)
      case Bound(l, i) if l > depth                          => Bound(l - 1, i)
      case Applied(c, as)   => Applied(go(c, depth), as.map(go(_, depth)))
      case Wildcard(lo, hi) => Wildcard(go(lo, depth), go(hi, depth))
      case Union(ms)        => Type.union(ms.map(go(_, depth)))
      case Intersection(ms) => Type.intersection(ms.map(go(_, depth)))
      case Opaque(s, as)    => Opaque(s, as.map(go(_, depth)))
      case Member(p, n)     => Member(go(p, depth), n)
      case Lambda(ps, body) =>
        Lambda(ps.map(p => p.copy(lowerBound = go(p.lowerBound, depth + 1), upperBound = go(p.upperBound, depth + 1))), go(body, depth + 1))
      case ByName(u)        => ByName(go(u, depth))
      case Repeated(e)      => Repeated(go(e, depth))
      case Annotated(u, as) => Annotated(go(u, depth), as)
      case other            => other
    go(lambda.body, 0)

  /** `t` with its free `Bound`s (level at least `cutoff`) moved `by` levels out. */
  private def shift(t: Type, by: Int, cutoff: Int): Type =
    if by == 0 then t
    else
      def go(t: Type, c: Int): Type = t match
        case Bound(l, i) if l >= c => Bound(l + by, i)
        case Applied(k, as)   => Applied(go(k, c), as.map(go(_, c)))
        case Wildcard(lo, hi) => Wildcard(go(lo, c), go(hi, c))
        case Union(ms)        => Type.union(ms.map(go(_, c)))
        case Intersection(ms) => Type.intersection(ms.map(go(_, c)))
        case Opaque(s, as)    => Opaque(s, as.map(go(_, c)))
        case Member(p, n)     => Member(go(p, c), n)
        case Lambda(ps, body) =>
          Lambda(ps.map(p => p.copy(lowerBound = go(p.lowerBound, c + 1), upperBound = go(p.upperBound, c + 1))), go(body, c + 1))
        case ByName(u)        => ByName(go(u, c))
        case Repeated(e)      => Repeated(go(e, c))
        case Annotated(u, as) => Annotated(go(u, c), as)
        case other            => other
      go(t, cutoff)

  /** The hash code of a lambda: parameter names left out, as in equality (6.3). */
  private def lambdaHash(ps: Seq[TypeParameterInfo], body: Type): Int =
    var h = 0x4c616d62
    ps.foreach { p =>
      h = MurmurHash3.mix(h, p.variance.ordinal)
      h = MurmurHash3.mix(h, p.lowerBound.hashCode)
      h = MurmurHash3.mix(h, p.upperBound.hashCode)
    }
    h = MurmurHash3.mix(h, body.hashCode)
    MurmurHash3.finalizeHash(h, ps.length)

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
  private def sameElements(a: Type, b: Type): Boolean = (a, b) match
    case (Lambda(ps, x), Lambda(qs, y)) =>
      // Names are not part of equality (6.3).
      ps.length == qs.length && x == y && {
        // A loop, not `ps.indices.forall`: see `at`.
        var i    = 0
        var same = true
        while same && i < ps.length do
          same = ps(i).variance == qs(i).variance && ps(i).lowerBound == qs(i).lowerBound && ps(i).upperBound == qs(i).upperBound
          i += 1
        same
      }
    case _ => sameProducts(a, b)

  private def sameProducts(a: Product, b: Product): Boolean =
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

/** A type parameter as the type algebra sees it: of a [[Type.Lambda]], or of a declaration in [[TypeInfo]] and
  * [[TypeLookup.typeParameter]]. The name is for messages only; it is not part of a lambda's equality.
  */
final case class TypeParameterInfo(name: String, variance: Variance, lowerBound: Type, upperBound: Type)

/** Declared variance of a type parameter: `T`, `+T`, `-T`. */
enum Variance:
  case Invariant, Covariant, Contravariant
