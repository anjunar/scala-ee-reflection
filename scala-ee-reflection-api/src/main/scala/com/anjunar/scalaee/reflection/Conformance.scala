package com.anjunar.scalaee.reflection

/** The answer of the conformance algebra (architecture document 6.8, ADR-009): `Yes` and `No` are never wrong; where the
  * semantic subset cannot decide, the answer is `Unknown` with a reason. Completeness is not a goal.
  *
  * A reason starts with a fixed cause, then a colon and the details (`"type constructor: scala/List#"`), so that causes
  * can be counted.
  */
enum Conformance:

  /** The left type certainly conforms to the right one. */
  case Yes

  /** The left type certainly does not conform to the right one. */
  case No

  /** The algebra cannot decide; `reason` says why. */
  case Unknown(reason: String)

  /** This is `Yes`. */
  def isYes: Boolean     = this eq Conformance.Yes

  /** This is `No`. */
  def isNo: Boolean      = this eq Conformance.No

  /** This is `Unknown`. */
  def isUnknown: Boolean = this.isInstanceOf[Conformance.Unknown]

  /** Three-valued conjunction: `No` if either side is `No`, otherwise `Unknown` if either is, otherwise `Yes`. The right
    * side is not evaluated after a `No`.
    */
  def &&(other: => Conformance): Conformance =
    if isNo then this
    else
      val o = other
      if o.isNo then o else if isUnknown then this else o

  /** Three-valued disjunction: `Yes` if either side is `Yes`, otherwise `Unknown` if either is, otherwise `No`. The
    * right side is not evaluated after a `Yes`.
    */
  def ||(other: => Conformance): Conformance =
    if isYes then this
    else
      val o = other
      if o.isYes then o else if isUnknown then this else o

/** How much the registry knows about a class (6.5): a `Skeleton` has kind, type parameters and base types; a `Full`
  * class also has its members, annotations and dispatcher (a descriptor).
  */
enum TypeInfoLevel:

  /** Kind, type parameters, base types and modifiers only: an ancestor without descriptor, or a class a signature uses. */
  case Skeleton

  /** A described class: everything its descriptor has. */
  case Full

/** What the registry knows about a type declaration (6.5, 9.4 `typeInfo`; phase 4): a class (described, or a skeleton),
  * an opaque type alias, a transparent type alias, or a stable value whose singleton type appears in a signature.
  *
  * Type parameters are referenced in bounds, base types, upper bounds and aliases as `Type.Param(symbol, index)`.
  *
  * A sealed class, not an enum, since 1.0 (review finding F5 of docs/phase6/freeze.md): [[TypeInfo.ClassInfo]] is a
  * result with accessors that a later release can extend; the other three are closed case classes.
  */
sealed abstract class TypeInfo:

  /** The symbol of the declaration. */
  def symbol: SymbolId

  /** The declaration's type parameters; none for a stable value. */
  def parameters: Seq[TypeParameterInfo] = this match
    case c: TypeInfo.ClassInfo  => c.typeParameters
    case o: TypeInfo.OpaqueInfo => o.typeParameters
    case a: TypeInfo.AliasInfo  => a.typeParameters
    case _: TypeInfo.ValueInfo  => Nil

/** The kinds of [[TypeInfo]]. */
object TypeInfo:

  /** A class, trait, object or Java class. A result the registry creates, not a case class (review finding F5): match
    * it by type (`case c: TypeInfo.ClassInfo`) and read its accessors.
    *
    * @param baseTypes every base type in linearisation order as seen from this class, as the compiler computed them,
    *                  starting with the class applied to its own type parameters (`Type.Singleton(symbol)` for an object)
    * @param parents   declared parents as the compiler reports them; empty where the level does not record them
    */
  final class ClassInfo private[reflection] (
      val symbol: SymbolId,
      val kind: ClassKind,
      val level: TypeInfoLevel,
      val typeParameters: Seq[TypeParameterInfo],
      val parents: Seq[Type],
      val baseTypes: Seq[Type],
      val modifiers: Modifiers
  ) extends TypeInfo:

    override def equals(other: Any): Boolean = other match
      case c: ClassInfo =>
        c.symbol == symbol && c.kind == kind && c.level == level && c.typeParameters == typeParameters && c.parents == parents &&
        c.baseTypes == baseTypes && c.modifiers == modifiers
      case _ => false

    // Sequences through Object.hashCode: no collection method on the runtime path (collectionUsageCheck, 14.4).
    override def hashCode: Int =
      var h = symbol.hashCode
      h = 31 * h + kind.hashCode
      h = 31 * h + level.hashCode
      h = 31 * h + (typeParameters: AnyRef).hashCode
      h = 31 * h + (parents: AnyRef).hashCode
      h = 31 * h + (baseTypes: AnyRef).hashCode
      31 * h + modifiers.hashCode

    override def toString: String =
      "ClassInfo(" + symbol + ", " + kind + ", " + level + ", " + typeParameters + ", " + parents + ", " + baseTypes + ", " + modifiers + ")"

  /** An opaque type alias (6.6 rule 2): nominal. `underlying` is representation detail, visible only where the alias is
    * declared; outside, an opaque type conforms to itself, to its `upperBound` and to `Any` (6.8).
    */
  final case class OpaqueInfo(symbol: SymbolId, typeParameters: Seq[TypeParameterInfo], upperBound: Type, underlying: Type) extends TypeInfo

  /** A transparent type alias. Aliases are dealiased in every `Type` (6.6 rule 1), so this only describes the
    * declaration: `type Name = String` has `alias` `String`.
    */
  final case class AliasInfo(symbol: SymbolId, typeParameters: Seq[TypeParameterInfo], alias: Type) extends TypeInfo

  /** A stable value that is not an object, such as an enum case without parameters (`Color.Red`): `Type.Singleton(symbol)`
    * conforms to what `widened`, the value's declared type, conforms to.
    */
  final case class ValueInfo(symbol: SymbolId, widened: Type) extends TypeInfo

/** What the conformance algebra needs to know about declarations (6.8): their [[TypeInfo]] and the bounds of type
  * parameters. The [[ClassRegistry]] is one; tests and the build use others.
  */
trait TypeLookup:

  /** The declaration of a class, object, opaque type, alias or stable value, if known. */
  def typeInfo(symbol: SymbolId): Option[TypeInfo]

  /** The `index`-th type parameter of `owner`, a class, opaque type, alias or method (`Type.Param(owner, index)`).
    * The default answers for owners [[typeInfo]] knows.
    */
  def typeParameter(owner: SymbolId, index: Int): Option[TypeParameterInfo] =
    typeInfo(owner).flatMap(i => Type.at(i.parameters, index))

/** Lookups that need no registry. */
object TypeLookup:

  /** Knows nothing beyond the algebra's built-in classes ([[TypeAlgebra.builtIn]]). */
  val empty: TypeLookup = new TypeLookup:
    def typeInfo(symbol: SymbolId): Option[TypeInfo] = None

  /** A lookup over fixed declarations, for tests and the build. */
  def of(infos: Iterable[TypeInfo]): TypeLookup = of(infos, Map.empty)

  /** A lookup over fixed declarations and type-parameter bounds, for tests and the build. An overload, not a default
    * parameter (review finding F6 of docs/phase6/freeze.md), so that a later variant is another overload.
    */
  def of(infos: Iterable[TypeInfo], parameters: Map[(SymbolId, Int), TypeParameterInfo]): TypeLookup =
    val bySymbol = infos.iterator.map(i => i.symbol.value -> i).toMap
    new TypeLookup:
      def typeInfo(symbol: SymbolId): Option[TypeInfo] = bySymbol.get(symbol.value)
      override def typeParameter(owner: SymbolId, index: Int): Option[TypeParameterInfo] =
        parameters.get((owner, index)).orElse(super.typeParameter(owner, index))

/** The result of matching a type with type variables against a type (CDI's RR-7; phase 4): the bindings of the variables,
  * a reason why the types cannot match, or a reason why the algebra cannot decide.
  */
enum TypeMatch:

  /** The types match under `bindings`, one type per variable that occurs in the pattern. */
  case Matched(bindings: Map[Type.Param, Type])

  /** No bindings make the types match; `reason` says where they differ. */
  case Mismatched(reason: String)

  /** The algebra cannot decide; `reason` says why. */
  case Undecided(reason: String)

  /** This is `Matched`. */
  def isMatched: Boolean = this.isInstanceOf[TypeMatch.Matched]

/** The conformance algebra of section 6.8: subtyping on the canonical [[Type]], three-valued (ADR-009), with
  * substitution, base types and member types as seen from an applied receiver. Pure shared code: no reflection, no
  * platform API, so it runs on the JVM, in a native image, on Scala.js and Scala Native.
  *
  * The rules follow the compiler's subtype check (`dotty.tools.dotc.core.TypeComparer`) where the canonical model
  * carries what it needs, and answer `Unknown` elsewhere; phase 4's oracle (`ap0/oracle`) checks them against the
  * compiler pair by pair. In the order they are tried:
  *
  *  - equal normalised types: `Yes` (reflexivity); annotations are ignored;
  *  - `Nothing` on the left: `Yes`; `Any` on the right: `Yes` for a proper type, `Unknown` for a type constructor;
  *  - a union on the left: every member must conform; an intersection on the right: the left side must conform to every
  *    member;
  *  - a union on the right: `Yes` if some member accepts; `No` if every member answers `No` and the left side is a
  *    class, applied, singleton or constant type, for which the compiler's check is exactly this disjunction; an opaque
  *    type or a type parameter on the left is decided through its upper bound;
  *  - an intersection on the left: `Yes` if some member conforms; `No` only if no member has the right side's class
  *    among its base classes; `Unknown` otherwise, because the compiler also intersects the members' base types;
  *  - a type parameter on the left conforms to what its upper bound conforms to, or to a type parameter through that
  *    parameter's lower bound; a type conforms to a type parameter through the parameter's lower bound;
  *  - singleton and constant types conform to their widened type and to `scala.Singleton`; a constant to no other
  *    constant; the singleton types of two objects not to each other;
  *  - an opaque type conforms to itself (arguments by its declared variance) and through its upper bound; no other
  *    type conforms to it but `Nothing`;
  *  - `Null` conforms to every reference class (a class with `java.lang.Object` among its base classes, a Java class or
  *    interface) and to no value class;
  *  - class and applied types are nominal: the left side's base type for the right side's class, with wildcard
  *    arguments approximated as the compiler does (upper bound in covariant, lower bound in contravariant positions);
  *    its arguments are compared with the right side's by the declared variance of the right side's type parameters; a
  *    wildcard on the right must contain the left argument whatever the variance (the compiler's rule; `CoBox[String]`
  *    does not conform to `CoBox[? >: Dog]`); a wildcard on the left is compared through its bounds; `No` if the class
  *    is not a base class, `Unknown` if the lookup knows neither class;
  *  - the generic tuple `*:` against a `TupleN`: `Unknown` where the base types say `No` (the compiler converts);
  *  - type lambdas, path-dependent types, unapplied type constructors: equality only;
  *  - `Unsupported` (match types, refinements, recursive types): `Unknown`.
  *
  * Not part of the algebra: implicit or given resolution, match-type reduction, inference, overload resolution, capture
  * checking, sealed-hierarchy decomposition.
  */
object TypeAlgebra:

  private val S = SymbolId

  /** `scala.Any`, the top of the lattice. */
  val AnySymbol: SymbolId       = Type.AnySymbol

  /** `scala.Nothing`, the bottom of the lattice. */
  val NothingSymbol: SymbolId   = Type.NothingSymbol

  /** `scala.Null`. */
  val NullSymbol: SymbolId      = S("scala/Null#")

  /** `java.lang.Object`, the root of the reference classes. */
  val ObjectSymbol: SymbolId    = S("java/lang/Object#")

  /** `scala.Matchable`. */
  val MatchableSymbol: SymbolId = S("scala/Matchable#")

  /** `scala.AnyVal`, the root of the value classes. */
  val AnyValSymbol: SymbolId    = S("scala/AnyVal#")

  /** `scala.Singleton`, the upper bound of singleton and constant types. */
  val SingletonSymbol: SymbolId = S("scala/Singleton#")

  /** `scala.*:`, the class of generic tuples. */
  val PairSymbol: SymbolId      = S("scala/`*:`#")

  /** Recursion limit: F-bounded types and their bounds can lead the check through the same types again. */
  private val MaxDepth = 48

  /** The classes the language defines, which every lookup knows (6.8 "lattice ends"; the primitive types, whose base
    * classes the compiler reports as the class, `AnyVal`, `Matchable` and `Any`; `Object` as `Object`, `Matchable` and
    * `Any`; `Nothing` and `Null` with the base classes the compiler reports). A lookup's own information takes
    * precedence. `None` for any other symbol.
    *
    * A lookup, not the map itself (1.0, a finding of the review of docs/phase6/freeze.md): the collection that holds
    * the built-in classes is no API.
    */
  def builtIn(symbol: SymbolId): Option[TypeInfo] = builtInInfos.get(symbol.value)

  private val builtInInfos: Map[String, TypeInfo] =
    // Lists and a builder, not `Seq(...)` and varargs (`Type.at` says why).
    def info(symbol: String, bases: List[String]): (String, TypeInfo) =
      symbol -> new TypeInfo.ClassInfo(S(symbol), ClassKind.Class, TypeInfoLevel.Skeleton, Nil, Nil, (symbol :: bases).map(b => Type.Class(S(b))), Modifiers.Empty)
    val any       = "scala/Any#"
    val matchable = "scala/Matchable#"
    val anyVal    = "scala/AnyVal#"
    val obj       = "java/lang/Object#"
    val primitive = "Int" :: "Long" :: "Short" :: "Byte" :: "Char" :: "Boolean" :: "Float" :: "Double" :: "Unit" :: Nil
    val b         = Map.newBuilder[String, TypeInfo]
    primitive.foreach(p => b += info("scala/" + p + "#", anyVal :: matchable :: any :: Nil))
    b += info(any, Nil)
    b += info(matchable, any :: Nil)
    b += info(anyVal, matchable :: any :: Nil)
    b += info(obj, matchable :: any :: Nil)
    b += info("scala/Nothing#", any :: Nil)
    b += info("scala/Null#", obj :: matchable :: any :: Nil)
    b.result()

  // ---------------------------------------------------------------------------------------------------------------
  // Public operations

  /** Whether `a` conforms to `b` (`a <: b`) by the rules above, with what `lookup` knows about the declarations. */
  def conforms(a: Type, b: Type, lookup: TypeLookup): Conformance = new Run(lookup).conf(a, b, 0)

  /** Equivalence: both directions conform. */
  def equivalent(a: Type, b: Type, lookup: TypeLookup): Conformance =
    val run = new Run(lookup)
    run.conf(a, b, 0) && run.conf(b, a, 0)

  /** The base type of `t` for class `base` (6.8 `baseType`), as the compiler computes it: for a class or applied type
    * the stored, compiler-computed base type with `t`'s arguments substituted (a wildcard argument approximated by its
    * upper bound in a covariant position and by its lower bound in a contravariant one); for a singleton or constant
    * that of its widened type; for a type parameter or opaque type that of its upper bound; for an intersection the
    * members' base type if they agree; for a union the members' base type if all members have the same one. `None` if
    * `base` is not a base class or the lookup does not know enough.
    */
  def baseType(t: Type, base: SymbolId, lookup: TypeLookup): Option[Type] = new Run(lookup).baseType(t, base, 0)

  /** `t`, a type that mentions the type parameters of `owner`, as seen from `receiver` (6.4, 7.3; phase 4): every
    * `Param(owner, i)` is replaced by the `i`-th argument of `receiver`'s base type for `owner`, a wildcard approximated
    * by the variance of the position it lands in. For a member of a generic class this is its type as seen from an
    * applied subclass, across any number of levels of generic inheritance, because base types are stored as the
    * compiler computed them. `None` if `owner` is not a base class of `receiver`, the lookup does not know `receiver`'s
    * class, or a wildcard would land where no approximation exists.
    */
  def asSeenFrom(t: Type, receiver: Type, owner: SymbolId, lookup: TypeLookup): Option[Type] =
    val run = new Run(lookup)
    run.baseType(receiver, owner, 0).flatMap {
      case Type.Applied(_, args) => run.substituteApprox(t, owner, args)
      case _                     => Some(t)
    }

  /** `t` with every type parameter in `bindings` replaced (6.8 `substitute`). */
  def substitute(t: Type, bindings: Map[Type.Param, Type]): Type =
    if bindings.isEmpty then t else Type.mapParams(t, p => bindings.getOrElse(p, p))

  /** Matches `pattern`, a type in which the parameters that `isVariable` accepts are variables, against `target`
    * (CDI's RR-7; phase 4). Gives the bindings of the variables such that `pattern` with them substituted is `target`
    * (lifted first to `pattern`'s class through its base type, where `pattern` is a class or applied type of another
    * class), with every binding checked against the variable's bounds by conformance. A variable bound twice must be
    * bound to equal types. `Undecided` where a bound check or a lifting answers `Unknown`.
    */
  def matchType(pattern: Type, target: Type, isVariable: Type.Param => Boolean, lookup: TypeLookup): TypeMatch =
    new Matcher(new Run(lookup), isVariable).run(pattern, target)

  // ---------------------------------------------------------------------------------------------------------------
  // The check

  private def unknown(cause: String, detail: String): Conformance = Conformance.Unknown(cause + ": " + detail)

  private def all(xs: Seq[Type], f: Type => Conformance): Conformance =
    var r: Conformance = Conformance.Yes
    val it             = xs.iterator
    while it.hasNext && !r.isNo do r = r && f(it.next())
    r

  private def any(xs: Seq[Type], f: Type => Conformance): Conformance =
    var r: Conformance = Conformance.No
    val it             = xs.iterator
    while it.hasNext && !r.isYes do r = r || f(it.next())
    r

  private def stripped(t: Type): Type = t match
    case Type.Annotated(u, _) => stripped(u)
    case other                => other

  /** The class of a constant type's kind. */
  private def widenConstant(k: ConstantKind): Type = k match
    case ConstantKind.String => Type.Class(S("java/lang/String#"))
    case other               => Type.Class(S("scala/" + other.toString + "#"))

  private def isTupleN(s: SymbolId): Boolean =
    val v = s.value
    v.startsWith("scala/Tuple") && v.endsWith("#") && v.length > 12 && v.substring(11, v.length - 1).forall(_.isDigit)

  private final class Run(val lookup: TypeLookup):

    def info(s: SymbolId): Option[TypeInfo] = lookup.typeInfo(s).orElse(builtInInfos.get(s.value))

    def classInfo(s: SymbolId): Option[TypeInfo.ClassInfo] = info(s) match
      case Some(c: TypeInfo.ClassInfo) => Some(c)
      case _                           => None

    /** A class symbol used without arguments although its class has type parameters: an unapplied type constructor. */
    def isConstructor(s: SymbolId): Boolean = info(s).exists(_.parameters.nonEmpty)

    /** The lookup or the built-in table knows the class of a class, applied or singleton type. */
    def knows(t: Type): Boolean = t match
      case Type.Class(s)                  => classInfo(s).isDefined
      case Type.Applied(Type.Class(s), _) => classInfo(s).isDefined
      case Type.Singleton(s)              => info(s).isDefined
      case _                              => false

    def isProper(t: Type): Boolean = t match
      case Type.Class(s)        => !isConstructor(s)
      case _: Type.Lambda       => false
      case _: Type.Bound        => false
      case Type.Unsupported(d)  => !d.startsWith("type lambda")
      case Type.Annotated(u, _) => isProper(u)
      case p: Type.Param        => lookup.typeParameter(p.owner, p.index).forall(tp => isProper(tp.upperBound))
      case _                    => true

    /** The left side is one for which the compiler's check against a union is exactly the disjunction over its members. */
    def simple(t: Type): Boolean = t match
      case Type.Class(_) | Type.Applied(Type.Class(_), _) | _: Type.Singleton | _: Type.Constant => true
      case _                                                                                        => false

    def nominalSymbol(t: Type): Option[SymbolId] = t match
      case Type.Class(s)                  => Some(s)
      case Type.Applied(Type.Class(s), _) => Some(s)
      case _                              => None

    def conf(a0: Type, b0: Type, depth: Int): Conformance =
      if a0 == b0 then Conformance.Yes
      else if depth > MaxDepth then unknown("recursion limit", a0.show + " against " + b0.show)
      else
        val a = stripped(a0)
        val b = stripped(b0)
        if (a ne a0) || (b ne b0) then conf(a, b, depth + 1)
        else check(a, b, depth + 1)

    private def check(a: Type, b: Type, d: Int): Conformance = (a, b) match
      case (Type.Unsupported(r), _) => unknown("unsupported type", r)
      case (_, Type.Unsupported(r)) => unknown("unsupported type", r)

      // Lattice ends.
      case (Type.Class(NothingSymbol), _) => Conformance.Yes
      case (_, Type.Class(AnySymbol)) =>
        if isProper(a) then Conformance.Yes else unknown("type constructor", a.show + " against Any")

      // By-name and repeated parameter types (only at the top of a parameter type).
      case (Type.ByName(x), Type.ByName(y))     => conf(x, y, d)
      case (Type.Repeated(x), Type.Repeated(y)) => conf(x, y, d)
      case (_: Type.ByName, _) | (_, _: Type.ByName) | (_: Type.Repeated, _) | (_, _: Type.Repeated) =>
        unknown("by-name or repeated type", a.show + " against " + b.show)

      case (_: Type.Wildcard, _) | (_, _: Type.Wildcard) => unknown("wildcard outside a type argument", a.show + " against " + b.show)

      // Unions and intersections.
      case (Type.Union(ms), _)        => all(ms, conf(_, b, d))
      case (_, Type.Intersection(ms)) => all(ms, conf(a, _, d))
      case (_, Type.Union(ms)) =>
        val r = any(ms, conf(a, _, d))
        if !r.isNo || simple(a) || a == Type.Class(NullSymbol) then r
        else
          // The compiler has more rules than the disjunction for these left sides.
          a match
            case Type.Intersection(as) => any(as, conf(_, b, d)) || unknown("intersection against a union", a.show + " against " + b.show)
            case o: Type.Opaque        => viaOpaqueBound(o, b, d)
            case p: Type.Param         => viaUpperBound(p, b, d)
            case _                     => unknown("against a union", a.show + " against " + b.show)
      case (Type.Intersection(ms), _) =>
        val r = any(ms, conf(_, b, d))
        if r.isYes then
          // The compiler merges members of one class (`CoBox[Dog] & CoBox[Cat]` is `CoBox[Dog & Cat]`) before it
          // compares; against a wildcard, containment is not monotone, so the merged answer can differ.
          b match
            case Type.Applied(Type.Class(t), bs) if bs.exists(_.isInstanceOf[Type.Wildcard]) && ms.count(m => baseType(m, t, d).isDefined) > 1 =>
              unknown("intersection", "members of one class against a wildcard: " + a.show + " against " + b.show)
            case _ => r
        else
          b match
            case _: Type.Singleton | _: Type.Constant if r.isNo && ms.forall(simple) => Conformance.No
            case _ =>
              nominalSymbol(b) match
                case Some(s) if ms.forall(m => notABase(m, s)) => Conformance.No
                case _                                        => r || unknown("intersection", a.show + " against " + b.show)

      // Type parameters: through their bounds, as the compiler compares abstract types.
      case (p: Type.Param, q: Type.Param) => viaUpperBound(p, b, d) || viaLowerBound(a, q, d)
      case (p: Type.Param, _)             => viaUpperBound(p, b, d)
      case (_, q: Type.Param)             => viaLowerBound(a, q, d)

      // Higher-kinded and path-dependent types: equality only (equal types were answered above).
      case (_: Type.Lambda | _: Type.Bound, _) | (_, _: Type.Lambda | _: Type.Bound) =>
        unknown("type lambda", "equality only: " + a.show + " against " + b.show)
      case (_: Type.Member, _) | (_, _: Type.Member) => unknown("path-dependent type", "equality only: " + a.show + " against " + b.show)

      // Opaque types: nominal.
      case (Type.Opaque(s, as), Type.Opaque(t, bs)) if s == t =>
        info(s) match
          case Some(i) if i.parameters.size == as.size && as.size == bs.size =>
            arguments(as, bs, i.parameters, s, d) || viaOpaqueBound(a.asInstanceOf[Type.Opaque], b, d)
          case _ => unknown("no type information", "opaque type " + s.value)
      case (o: Type.Opaque, _) => viaOpaqueBound(o, b, d)
      case (_, _: Type.Opaque) =>
        if simple(a) || a == Type.Class(NullSymbol) then Conformance.No else unknown("against an opaque type", a.show + " against " + b.show)

      // Null: below every reference type.
      case (Type.Class(NullSymbol), _) => nullConforms(b, d)

      // Singleton and constant types.
      case (Type.Constant(_, _), Type.Constant(_, _))      => Conformance.No // equal constants were answered above
      case (_: Type.Constant, Type.Singleton(_))           => Conformance.No
      case (_: Type.Constant, Type.Class(SingletonSymbol)) => Conformance.Yes
      case (Type.Constant(_, k), _)                        => conf(widenConstant(k), b, d)
      case (Type.Singleton(_), Type.Class(SingletonSymbol)) => Conformance.Yes
      case (Type.Singleton(s), _) =>
        info(s) match
          // The compiler compares a stable value's singleton type through the value's type.
          case Some(TypeInfo.ValueInfo(_, w)) => conf(w, b, d)
          case Some(i: TypeInfo.ClassInfo) =>
            b match
              case Type.Constant(_, _) => Conformance.No
              case Type.Singleton(t) =>
                // An object's singleton type is below no other object's, nor below a value's whose type is not itself
                // a singleton type (`val v: O.type = O` would be an alias).
                info(t) match
                  case Some(j: TypeInfo.ClassInfo) if j.kind == ClassKind.Object                  => Conformance.No
                  case Some(TypeInfo.ValueInfo(_, w)) if !w.isInstanceOf[Type.Singleton]          => Conformance.No
                  case _                                                                         => unknown("singleton types", a.show + " against " + b.show)
              case _ => nominal(i, Nil, s, b, d)
          case _ => unknown("no type information", "singleton type " + a.show)
      case (_, _: Type.Singleton) | (_, _: Type.Constant) =>
        if simple(a) then Conformance.No else unknown("against a singleton type", a.show + " against " + b.show)

      // Classes and applied types: nominal.
      case (Type.Class(s), _) if isConstructor(s)        => unknown("type constructor", s.value + ": equality only")
      case (_, Type.Class(t)) if isConstructor(t)        => unknown("type constructor", t.value + ": equality only")
      case (_, Type.Class(SingletonSymbol)) if simple(a) => Conformance.No
      case (Type.Class(s), _)                            => nominalFrom(s, Nil, b, d)
      case (Type.Applied(Type.Class(s), as), _)          => nominalFrom(s, as, b, d)
      case _                                             => unknown("not decided", a.show + " against " + b.show)

    private def isObject(s: SymbolId): Boolean = classInfo(s).exists(_.kind == ClassKind.Object)

    /** `p <: b` for a type parameter `p`: the compiler compares `p`'s upper bound. */
    private def viaUpperBound(p: Type.Param, b: Type, d: Int): Conformance =
      lookup.typeParameter(p.owner, p.index) match
        case Some(tp) =>
          conf(tp.upperBound, b, d) match
            case Conformance.Unknown(r) => unknown("type parameter", p.show + " through its upper bound: " + r)
            case other                  => other
        case None => unknown("type parameter", "bounds of " + p.show + " unknown")

    /** `a <: q` for a type parameter `q`: the compiler compares with `q`'s lower bound. */
    private def viaLowerBound(a: Type, q: Type.Param, d: Int): Conformance =
      lookup.typeParameter(q.owner, q.index) match
        case Some(tp) =>
          conf(a, tp.lowerBound, d) match
            case Conformance.Unknown(r) => unknown("type parameter", q.show + " through its lower bound: " + r)
            case other                  => other
        case None => unknown("type parameter", "bounds of " + q.show + " unknown")

    private def viaOpaqueBound(o: Type.Opaque, b: Type, d: Int): Conformance =
      info(o.symbol) match
        case Some(i: TypeInfo.OpaqueInfo) =>
          val upper = if o.arguments.isEmpty then i.upperBound else i.upperBound.substitute(o.symbol, o.arguments)
          conf(upper, b, d) match
            case Conformance.Unknown(r) => unknown("opaque type", o.show + " through its upper bound: " + r)
            case other                  => other
        case _ => unknown("no type information", "opaque type " + o.symbol.value)

    /** `Null <: b` as the compiler decides it without explicit nulls (`TypeComparer.isNullable`): `b`'s class is
      * nullable (a class that is neither a value class nor an object), a stable value's type is nullable, constants and
      * objects are not. With `-Yexplicit-nulls` the compiler answers differently; the algebra does not model it.
      */
    private def nullConforms(b: Type, d: Int): Conformance = b match
      case Type.Class(s)                  => nullableClass(s)
      case Type.Applied(Type.Class(s), _) => nullableClass(s)
      case Type.Constant(_, _)            => Conformance.No
      case Type.Singleton(s) =>
        info(s) match
          case Some(i: TypeInfo.ClassInfo) if i.kind == ClassKind.Object => Conformance.No
          case Some(TypeInfo.ValueInfo(_, w))                          => if d > MaxDepth then unknown("recursion limit", "Null") else nullConforms(w, d + 1)
          case _                                                       => unknown("no type information", "singleton type " + b.show)
      case _ => unknown("Null", "against " + b.show)

    private def nullableClass(s: SymbolId): Conformance =
      if s == NothingSymbol then Conformance.No
      else if s == AnySymbol || s == MatchableSymbol || s == SingletonSymbol || s == NullSymbol then Conformance.Yes
      else
        classInfo(s) match
          case Some(i) if i.kind == ClassKind.Object                                => Conformance.No
          case Some(i) if i.baseTypes.exists(_.classSymbol.contains(AnyValSymbol)) => Conformance.No
          case Some(_)                                                             => Conformance.Yes
          case None                                                                => unknown("no type information", s.value)

    /** Whether `m` certainly does not have `s` among its base classes. */
    private def notABase(m: Type, s: SymbolId): Boolean = nominalSymbol(m) match
      case Some(c) => classInfo(c).exists(i => !i.baseTypes.exists(_.classSymbol.contains(s)))
      case None    => false

    private def nominalFrom(s: SymbolId, args: Seq[Type], b: Type, d: Int): Conformance =
      classInfo(s) match
        case Some(i) => nominal(i, args, s, b, d)
        case None =>
          nominalSymbol(b) match
            case Some(t) if t == s =>
              (b, args) match
                case (Type.Applied(_, bs), as) if as.nonEmpty =>
                  classInfo(t) match
                    case Some(ti) => arguments(as, bs, ti.typeParameters, t, d)
                    case None     => unknown("no type information", s.value + ": variance of its type parameters unknown")
                case _ => unknown("no type information", s.value)
            case _ => unknown("no type information", s.value)

    /** The nominal rule (6.8): `i` describes the left side's class `s` (applied to `args`, or a singleton). */
    private def nominal(i: TypeInfo.ClassInfo, args: Seq[Type], s: SymbolId, b: Type, d: Int): Conformance =
      nominalSymbol(b) match
        case None => unknown("not decided", s.value + " against " + b.show)
        case Some(t) =>
          i.baseTypes.find(_.classSymbol.contains(t)) match
            case None =>
              if s == PairSymbol && isTupleN(t) then unknown("generic tuple", s.value + " against " + t.value)
              else Conformance.No
            case Some(bt0) =>
              // The compiler compares the arguments of one class as they are; it approximates wildcards only in the
              // base type of a subclass.
              val bt =
                if s == t && args.nonEmpty then Some(Type.Applied(Type.Class(s), args))
                else if args.isEmpty || i.typeParameters.isEmpty then Some(bt0)
                else substituteApprox(bt0, s, args)
              (bt, b) match
                case (None, _) => unknown("wildcard approximation", "base type " + bt0.show + " of " + s.value)
                case (_, Type.Class(_)) if isConstructor(t) => unknown("type constructor", t.value + ": equality only")
                case (_, Type.Class(_)) => Conformance.Yes
                case (Some(Type.Applied(_, as)), Type.Applied(_, bs)) =>
                  classInfo(t) match
                    case Some(ti) => arguments(as, bs, ti.typeParameters, t, d)
                    case None     => unknown("no type information", t.value + ": variance of its type parameters unknown")
                case (Some(x), _) => unknown("not decided", "base type " + x.show + " against " + b.show)

    /** Arguments compared as the compiler's `isSubArgs` does: by the declared variance of the parameters of `owner`,
      * a wildcard on the right by containment, a wildcard on the left through its bounds intersected with the declared
      * bounds of its parameter.
      */
    def arguments(as: Seq[Type], bs: Seq[Type], params: Seq[TypeParameterInfo], owner: SymbolId, d: Int): Conformance =
      if as.size != bs.size || params.size != as.size then unknown("arity", "type arguments differ from the declaration")
      else
        var r: Conformance = Conformance.Yes
        var i              = 0
        while i < as.size && !r.isNo do
          r = r && argument(as(i), bs(i), params(i), owner, d)
          i += 1
        r

    private def argument(x: Type, y: Type, p: TypeParameterInfo, owner: SymbolId, d: Int): Conformance =
      if x == y then Conformance.Yes
      else
        (x, y) match
          case (Type.Wildcard(lo1, hi1), _) =>
            // The compiler intersects a left wildcard with the declared bounds of its parameter. Where the bounds do
            // not mention the class's parameters they are exact; otherwise (F-bounds) only a `Yes` without them is
            // certain.
            if !mentions(p.lowerBound, owner) && !mentions(p.upperBound, owner) then
              val lo = if p.lowerBound == Type.Class(NothingSymbol) then lo1 else if lo1 == Type.Class(NothingSymbol) then p.lowerBound else Type.union(lo1 :: p.lowerBound :: Nil)
              val hi = if p.upperBound == Type.Class(AnySymbol) then hi1 else if hi1 == Type.Class(AnySymbol) then p.upperBound else Type.intersection(hi1 :: p.upperBound :: Nil)
              leftWildcard(lo, hi, y, p.variance, d)
            else
              val r = leftWildcard(lo1, hi1, y, p.variance, d)
              if r.isYes then r else unknown("wildcard of an F-bounded type parameter", x.show + " against " + y.show)
          case (_, Type.Wildcard(lo2, hi2)) => conf(lo2, x, d) && conf(x, hi2, d)
          case _ =>
            p.variance match
              case Variance.Covariant     => conf(x, y, d)
              case Variance.Contravariant => conf(y, x, d)
              case Variance.Invariant     => conf(x, y, d) && conf(y, x, d)

    private def leftWildcard(lo1: Type, hi1: Type, y: Type, v: Variance, d: Int): Conformance = y match
      case Type.Wildcard(lo2, hi2) => conf(lo2, lo1, d) && conf(hi1, hi2, d)
      case _ =>
        v match
          case Variance.Covariant     => conf(hi1, y, d)
          case Variance.Contravariant => conf(y, lo1, d)
          case Variance.Invariant     => conf(hi1, y, d) && conf(y, lo1, d)

    private def mentions(t: Type, owner: SymbolId): Boolean = t match
      case Type.Param(o, _)      => o == owner
      case Type.Applied(c, as)   => mentions(c, owner) || as.exists(mentions(_, owner))
      case Type.Wildcard(lo, hi) => mentions(lo, owner) || mentions(hi, owner)
      case Type.Union(ms)        => ms.exists(mentions(_, owner))
      case Type.Intersection(ms) => ms.exists(mentions(_, owner))
      case Type.Opaque(_, as)    => as.exists(mentions(_, owner))
      case Type.Member(q, _)     => mentions(q, owner)
      case Type.Lambda(ps, body) =>
        mentions(body, owner) || ps.exists(p => mentions(p.lowerBound, owner) || mentions(p.upperBound, owner))
      case Type.ByName(u)        => mentions(u, owner)
      case Type.Repeated(e)      => mentions(e, owner)
      case Type.Annotated(u, _)  => mentions(u, owner)
      case _                     => false

    // -------------------------------------------------------------------------------------------------------------
    // Substitution with approximation, base types

    /** The declared variances of the parameters of a class or opaque type, if known. */
    private def variances(c: Type): Option[Seq[Variance]] = c match
      case Type.Class(s) => info(s).map(_.parameters.map(_.variance))
      case _             => None

    /** `t` with `Param(owner, i)` replaced by `args(i)`, a wildcard argument approximated as the compiler's
      * `asSeenFrom` and `substApprox` do: by its upper bound in a covariant position, by its lower bound in a
      * contravariant one, kept where it lands as an argument for an invariant parameter; `None` where it would land in
      * another invariant position.
      */
    def substituteApprox(t: Type, owner: SymbolId, args: Seq[Type]): Option[Type] =
      if !args.exists(_.isInstanceOf[Type.Wildcard]) then Some(t.substitute(owner, args))
      else
        var failed = false
        // The arguments of an applied or opaque type, each in the position its parameter's variance gives. A loop over
        // a builder, not `as.indices.map` (`Type.at` says why).
        def goArguments(as: Seq[Type], vs: Option[Seq[Variance]], v: Int): Vector[Type] =
          val b = Vector.newBuilder[Type]
          val it = as.iterator
          var i = 0
          while it.hasNext do
            val pv = vs.flatMap(Type.at(_, i)) match
              case Some(Variance.Covariant)     => 1
              case Some(Variance.Contravariant) => -1
              case _                            => 0
            b += go(it.next(), if v == 0 || pv == 0 then 0 else v * pv, true)
            i += 1
          b.result()
        def go(t: Type, v: Int, asArgument: Boolean): Type =
          if failed then t
          else
            t match
              case Type.Param(o, i) if o == owner && i < args.size =>
                args(i) match
                  case Type.Wildcard(lo, hi) =>
                    if v > 0 then hi
                    else if v < 0 then lo
                    else if asArgument then args(i)
                    else { failed = true; t }
                  case other => other
              case Type.Applied(c, as) =>
                val arguments = goArguments(as, variances(c), v)
                go(c, 0, false) match
                  case l: Type.Lambda if l.parameters.length == arguments.length => Type.reduce(l, arguments)
                  case constructor                                               => Type.Applied(constructor, arguments)
              case Type.Opaque(s, as) =>
                Type.Opaque(s, goArguments(as, info(s).map(_.parameters.map(_.variance)), v))
              case Type.Wildcard(lo, hi) => Type.Wildcard(go(lo, -1, false), go(hi, 1, false))
              case Type.Union(ms)        => Type.union(ms.map(go(_, v, false)))
              case Type.Intersection(ms) => Type.intersection(ms.map(go(_, v, false)))
              case Type.Member(p, n)     => Type.Member(go(p, 0, false), n)
              case Type.Lambda(ps, body) =>
                Type.Lambda(ps.map(p => p.copy(lowerBound = go(p.lowerBound, 0, false), upperBound = go(p.upperBound, 0, false))), go(body, 0, false))
              case Type.ByName(u)        => Type.ByName(go(u, v, false))
              case Type.Repeated(e)      => Type.Repeated(go(e, v, false))
              case Type.Annotated(u, as) => Type.Annotated(go(u, v, asArgument), as)
              case other                 => other
        val r = go(t, 1, false)
        if failed then None else Some(r)

    def baseType(t: Type, base: SymbolId, depth: Int): Option[Type] =
      if depth > MaxDepth then None
      else
        t match
          case Type.Class(s) =>
            if s == base && isConstructor(s) then Some(t)
            else classInfo(s).flatMap(i => i.baseTypes.find(_.classSymbol.contains(base)))
          case Type.Applied(Type.Class(s), _) if s == base => Some(t)
          case Type.Applied(Type.Class(s), as) =>
            classInfo(s).flatMap { i =>
              i.baseTypes.find(_.classSymbol.contains(base)).flatMap { bt =>
                if i.typeParameters.isEmpty then Some(bt) else substituteApprox(bt, s, as)
              }
            }
          case Type.Singleton(s) =>
            info(s) match
              case Some(i: TypeInfo.ClassInfo)    => i.baseTypes.find(_.classSymbol.contains(base))
              case Some(TypeInfo.ValueInfo(_, w)) => baseType(w, base, depth + 1)
              case _                              => None
          case Type.Constant(_, k) => baseType(widenConstant(k), base, depth + 1)
          case p: Type.Param       => lookup.typeParameter(p.owner, p.index).flatMap(tp => baseType(tp.upperBound, base, depth + 1))
          case Type.Opaque(s, as) =>
            info(s) match
              case Some(i: TypeInfo.OpaqueInfo) =>
                val upper = if as.isEmpty then i.upperBound else i.upperBound.substitute(s, as)
                baseType(upper, base, depth + 1)
              case _ => None
          case Type.Annotated(u, _) => baseType(u, base, depth + 1)
          // Loops, not `distinct` (`Type.at` says why).
          case Type.Intersection(ms) =>
            // The one base type the members have, if those that have one agree.
            var found: Option[Type] = None
            var agree               = true
            val it                  = ms.iterator
            while agree && it.hasNext do
              baseType(it.next(), base, depth + 1) match
                case Some(bt) => if found.isEmpty then found = Some(bt) else if found.get != bt then agree = false
                case None     => ()
            if agree then found else None
          case Type.Union(ms) =>
            // The base type every member has, if they all have the same.
            var found: Option[Type] = None
            var agree               = ms.nonEmpty
            val it                  = ms.iterator
            while agree && it.hasNext do
              baseType(it.next(), base, depth + 1) match
                case Some(bt) => if found.isEmpty then found = Some(bt) else if found.get != bt then agree = false
                case None     => agree = false
            if agree then found else None
          case _ => None

  // ---------------------------------------------------------------------------------------------------------------
  // Matching with bindings (RR-7)

  private final class Matcher(alg: Run, isVariable: Type.Param => Boolean):

    private var bindings                  = Map.empty[Type.Param, Type]
    private var undecided: Option[String] = None
    private var mismatch: Option[String]  = None

    private def fail(reason: String): Unit  = if mismatch.isEmpty then mismatch = Some(reason)
    private def defer(reason: String): Unit = if undecided.isEmpty then undecided = Some(reason)

    /** `go` over the arguments of two applications of the same arity. A loop, not `indices` (`Type.at` says why). */
    private def goPairs(as: Seq[Type], bs: Seq[Type], depth: Int): Unit =
      val ai = as.iterator
      val bi = bs.iterator
      while ai.hasNext && bi.hasNext do go(ai.next(), bi.next(), depth)

    def run(pattern: Type, target: Type): TypeMatch =
      go(pattern, target, 0)
      // Bounds, with every binding substituted into them (a bound may mention another variable).
      if mismatch.isEmpty then
        bindings.foreach { (p, t) =>
          alg.lookup.typeParameter(p.owner, p.index).foreach { tp =>
            val upper = substitute(tp.upperBound, bindings)
            val lower = substitute(tp.lowerBound, bindings)
            val bound = t match
              case Type.Wildcard(lo, hi) => alg.conf(hi, upper, 0) && alg.conf(lower, lo, 0)
              case _                     => alg.conf(t, upper, 0) && alg.conf(lower, t, 0)
            bound match
              case Conformance.No         => fail(t.show + " is outside the bounds of " + p.show + " (" + lower.show + " .. " + upper.show + ")")
              case Conformance.Unknown(r) => defer("bounds of " + p.show + ": " + r)
              case Conformance.Yes        => ()
          }
        }
      mismatch match
        case Some(r) => TypeMatch.Mismatched(r)
        case None =>
          undecided match
            case Some(r) => TypeMatch.Undecided(r)
            case None    => TypeMatch.Matched(bindings)

    private def go(pattern: Type, target: Type, depth: Int): Unit =
      if mismatch.isDefined then ()
      else if depth > MaxDepth then defer("recursion limit reached")
      else
        (stripped(pattern), stripped(target)) match
          case (p: Type.Param, t) if isVariable(p) =>
            bindings.get(p) match
              case Some(existing) => if existing != t then fail(p.show + " is bound to " + existing.show + " and to " + t.show)
              case None           => bindings = bindings.updated(p, t)
          case (x, y) if x == y => ()
          case (Type.Applied(Type.Class(s), as), Type.Applied(Type.Class(t), bs)) if s == t =>
            if as.size != bs.size then fail("arity of " + s.value)
            else goPairs(as, bs, depth + 1)
          case (Type.Applied(Type.Class(s), _), y) =>
            alg.baseType(y, s, 0) match
              case Some(lifted @ Type.Applied(Type.Class(t), _)) if t == s && lifted != y => go(pattern, lifted, depth + 1)
              case Some(_)                                                                => fail(y.show + " is not an applied " + s.value)
              case None =>
                if alg.knows(y) then fail(y.show + " does not have " + s.value + " among its base classes")
                else defer("no type information to lift " + y.show + " to " + s.value)
          case (Type.Opaque(s, as), Type.Opaque(t, bs)) if s == t && as.size == bs.size =>
            goPairs(as, bs, depth + 1)
          case (Type.Wildcard(lo1, hi1), Type.Wildcard(lo2, hi2)) =>
            go(lo1, lo2, depth + 1)
            go(hi1, hi2, depth + 1)
          case (x, y) if mentionsVariable(x) => defer("cannot match " + x.show + " against " + y.show + " structurally")
          case (x, y)                        => fail(x.show + " is not " + y.show)

    private def mentionsVariable(t: Type): Boolean = t match
      case p: Type.Param         => isVariable(p)
      case Type.Applied(c, as)   => mentionsVariable(c) || as.exists(mentionsVariable)
      case Type.Wildcard(lo, hi) => mentionsVariable(lo) || mentionsVariable(hi)
      case Type.Union(ms)        => ms.exists(mentionsVariable)
      case Type.Intersection(ms) => ms.exists(mentionsVariable)
      case Type.Opaque(_, as)    => as.exists(mentionsVariable)
      case Type.Member(p, _)     => mentionsVariable(p)
      case Type.Lambda(_, body)  => mentionsVariable(body)
      case Type.ByName(u)        => mentionsVariable(u)
      case Type.Repeated(e)      => mentionsVariable(e)
      case Type.Annotated(u, _)  => mentionsVariable(u)
      case _                     => false
