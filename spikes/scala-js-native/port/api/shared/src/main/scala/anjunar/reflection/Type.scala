package anjunar.reflection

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

  case Constant(value: Boolean | Byte | Short | Char | Int | Long | Float | Double | String)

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

object Type:

  val AnySymbol: SymbolId     = SymbolId("scala/Any#")
  val NothingSymbol: SymbolId = SymbolId("scala/Nothing#")

  /** `?` without bounds. */
  def unbounded: Type = Wildcard(Class(NothingSymbol), Class(AnySymbol))

  /** An immutable, array-backed sequence of types. A varargs call already produces one. */
  def seq(types: Type*): Seq[Type] = types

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
    case Constant(v)         => "const:" + constantText(v)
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
    case Constant(v)      => constantText(v)
    case Opaque(s, args)  => s.simpleName + (if args.isEmpty then "" else args.map(show).mkString("[", ", ", "]"))
    case Member(p, n)     => show(p) + "#" + n
    case Lambda(ps, body) => ps.map(_.name).mkString("[", ", ", "] =>> ") + show(body)
    case ByName(u)        => "=> " + show(u)
    case Repeated(e)      => show(e) + "*"
    case Annotated(u, as) => show(u) + as.map(a => " @" + a.annotationType.simpleName).mkString
    case Unsupported(d)   => s"<unsupported: $d>"

  private def constantText(v: Any): String = v match
    case s: String => "\"" + s + "\""
    case c: Char   => "'" + c + "'"
    case l: Long   => s"${l}L"
    case f: Float  => s"${f}f"
    case other     => String.valueOf(other)

  /** Element-wise comparison of two cases with the same ordinal. `java.util.Objects.equals` keeps `Constant(1)` and
    * `Constant(1L)` apart, which Scala's cooperative `==` would not.
    */
  private def sameElements(a: Product, b: Product): Boolean =
    val n = a.productArity
    var i = 0
    var same = true
    while same && i < n do
      same = java.util.Objects.equals(a.productElement(i), b.productElement(i))
      i += 1
    same

/** Type parameter of a [[Type.Lambda]]. */
final case class TypeParameterInfo(name: String, variance: Variance, lowerBound: Type, upperBound: Type)

enum Variance:
  case Invariant, Covariant, Contravariant
