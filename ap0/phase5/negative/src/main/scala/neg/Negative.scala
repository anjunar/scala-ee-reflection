package neg

import p5.lib.{Logged, Remote, RequestScoped}

// Every case of 11.4 and 11.5 that the generator diagnoses (phase 5). The generator runs over this class directory in
// `ap0Phase5Negative/phase5NegativeCheck`; the expected diagnostics are listed there. Since milestone 2 of
// docs/proxies/generated-proxies.md the proxies are generated classes: UsesCm, IntBox, Io and NameBox, which a JDK proxy
// could not serve, are proxyable now and registered.

/** A Scala sealed trait requests a target-less shape: not proxyable (R131). */
@Remote
sealed trait Sealed:
  def x(): Int
final class SealedImpl extends Sealed:
  def x(): Int = 1

/** A class without trait requests a proxy (R130). */
@RequestScoped
final class Plain:
  def x(): Int = 1

/** A value class without descriptor in a signature: not proxyable for a JDK proxy (R131); a generated proxy class
  * passes the value-class instance on, so it is proxyable now.
  */
trait UsesCm:
  def f(c: neglib.Cm): neglib.Cm
@RequestScoped
final class UsesCmImpl extends UsesCm:
  def f(c: neglib.Cm): neglib.Cm = c

/** A generic member fixed to a primitive: `get()I` beside `get()Ljava/lang/Object;`, which the JDK refused (R131); the
  * Scala compiler writes the bridge of a generated proxy class, so it is proxyable now.
  */
trait Box[T]:
  def get(): T
trait IntBox extends Box[Int]:
  override def get(): Int
@RequestScoped
final class IntBoxImpl extends IntBox:
  def get(): Int = 1

/** An interceptor binding on a method no proxied trait declares (R133). */
trait Svc:
  def api(): Int
@RequestScoped
final class SvcImpl extends Svc:
  def api(): Int = 1
  @Logged
  def extra(): Int = 2

/** An implementation that declares a checked exception its trait method lacks: a JDK proxy wrapped it (R134); a
  * generated proxy passes it on unchanged, so there is no diagnostic.
  */
trait Io:
  def read(): String
@RequestScoped
final class IoImpl extends Io:
  @throws[java.io.IOException]
  def read(): String = "x"

/** A member outside the renderable subset, a context function: not proxyable (R131). */
trait Ctx:
  def c: Int ?=> Int
@RequestScoped
final class CtxImpl extends Ctx:
  def c: Int ?=> Int = summon[Int]

/** A trait without descriptor (a library without the plugin): no proxyable trait (R130 names it). */
@RequestScoped
final class UsesLib extends neglib.LibTrait:
  def lib(): Int = 1

/** Two traits with the same key and incompatible return types: the shape [A1, B1] that `--proxy-shapes` declares is
  * refused (R132).
  */
trait A1:
  def id(): Int
trait B1:
  def id(): Long

/** A proxyable trait that requests its own target-less shape: registered, no diagnostic. */
@Remote
trait Fine:
  def ok(): Int

object Units:
  opaque type Celsius = Double
  def celsius(d: Double): Celsius = d

/** A member with an opaque parameter type: outside the renderable subset until phase 6, so its trait was not proxyable
  * (11.4, R131; the AP0-P fixture's `Exotic.temp`, moved here). Since phase 6 (CDI RR-20, docs/phase6/types.md) the
  * parameter's run-time class is its underlying type's erasure, the method is invocable and the trait proxyable: the
  * positive case of the negative check.
  */
trait Thermo:
  def temp(c: Units.Celsius): Double
@p5.lib.Scoped
final class ThermoImpl extends Thermo:
  def temp(c: Units.Celsius): Double = 1.0

/** A value class over a reference type. */
final class Name(val value: String) extends AnyVal

trait GBox[T]:
  def get(): T

/** A value-class result that shares its JVM key with a generic member: the JDK proxy class of `[NameBox]` had
  * `get()Ljava/lang/String;` (expects the underlying `String`) and `get()Ljava/lang/Object;` (of `GBox`, expects the boxed
  * `Name`), and the JDK passed the same `Method` to both (phase-5 follow-up): not proxyable (R131). A generated proxy
  * class overrides `get(): Name` once and the compiler writes the bridge, so it is proxyable now.
  */
trait NameBox extends GBox[Name]:
  override def get(): Name
@p5.lib.Scoped
final class NameBoxImpl extends NameBox:
  def get(): Name = new Name("n")

/** Phase-5 follow-up: result and parameter requests that find no proxyable trait (R136, R137). */
object NegProducers:
  @p5.lib.Produced def plain: Plain             = new Plain
  @p5.lib.Produced def number: Int              = 1
  @p5.lib.Produced def sealedOne: Sealed        = new SealedImpl
  @p5.lib.Produced def generic[T](t: T): T      = t

final class NegDecorator(@p5.lib.Delegate val plain: Plain, @p5.lib.Delegate val sealedOne: Sealed):
  def handle(@p5.lib.Delegate cm: UsesCm): Int = 1

/** Phase-5 follow-up, decision 4: classes without proxyable trait that request optionally (R130 as an info) and not. */
@p5.lib.OptionalScoped
final class PlainOptional:
  def x(): Int = 1

@p5.lib.OptionalStereotype
final class PlainStereotyped:
  def x(): Int = 1

/** An optional scope and an interceptor binding: the binding is not optional, so R130 stays a warning. */
@p5.lib.OptionalScoped
final class PlainOptionalBound:
  @Logged
  def x(): Int = 1

@p5.lib.MixedScope
final class PlainMixed:
  def x(): Int = 1

// Generated proxies (docs/proxies/generated-proxies.md, milestone 2): what a proxy class written in Scala source cannot
// do. Each trait requests its own target-less shape, so each case is one R131.

/** Decision D3: a `val` (R131). */
@Remote
trait WithVal:
  val v: Int

/** Decision D3: a concrete `var` (R131): no `def` can override its getter or its setter. (An abstract `var` is
  * proxyable: the proxy class implements its accessors.)
  */
@Remote
trait WithVar:
  var n: Int = 0

/** Decision D3: a `lazy val` (R131). */
@Remote
trait WithLazy:
  lazy val l: Int = 1

/** Decision D4: an initialiser that runs a statement (R131). */
@Remote
trait WithInit:
  println("initialising")
  def a(): Int

/** Decision D4: a value initialised with code (R131). */
@Remote
trait WithComputed:
  private val start = System.nanoTime()
  def a(): Long

/** Decision D4: an inert initialiser, a literal and allocations of the fixed list: proxyable, registered. */
@Remote
trait WithInert:
  private val limit = 3
  private val cache = new java.util.concurrent.ConcurrentHashMap[String, Integer]()
  private val seen  = scala.collection.mutable.ArrayBuffer.empty[String]
  def a(): Int

/** A final member (R131): a call to it would not reach the proxy. */
@Remote
trait WithFinal:
  final def f(): Int = 1
  def a(): Int

/** Trait parameters (R131). */
@Remote
trait WithParams(x: Int):
  def a(): Int

/** An abstract type member (R131). */
@Remote
trait WithType:
  type T
  def a(): T

trait SelfPart:
  def part(): Int

/** A self type the proxy class need not satisfy (R131). (With an annotated trait as self type, the annotation model
  * of 8.7 counts that trait's annotations as inherited: an observation of milestone 2, not changed here.)
  */
@Remote
trait WithSelf:
  this: SelfPart =>
  def a(): Int

/** A higher-kinded type parameter (R131). */
@Remote
trait WithHigherKinded[F[_]]:
  def a(): F[Int]

// Generated proxies, milestone 3: classes without trait that request a proxy. Each gets an intercepted subclass (S4)
// where it can, so R138 says why it has no delegating class proxy (S5); R139 says why an abstract class has no S4; R130
// when neither form is possible.

/** Decision D3: a public `val` (R138). */
@RequestScoped
class OpenVal(val v: Int):
  def x(): Int = v

/** Decision D4: an initialiser that runs a statement (R138). */
@RequestScoped
class OpenInit:
  println("initialising")
  def x(): Int = 1

class NegBase(t: Long):
  def base(): Long = t

/** Decision D4: code passed to the superclass constructor (R138). */
@RequestScoped
class OpenSuperArg extends NegBase(System.nanoTime()):
  def x(): Int = 1

/** A final member (R138): a delegating proxy cannot override it, and the call would run on the proxy. */
@RequestScoped
class OpenFinalMember:
  final def f(): Int = 1
  def x(): Int       = 2

/** Decision D4: a Java superclass (R138). */
@RequestScoped
class OpenJavaSuper extends JBase:
  def x(): Int = 2

/** A package-private member (R138). */
@RequestScoped
class OpenPackagePrivate:
  private[neg] def hidden(): Int = 1
  def x(): Int                   = 2

/** Decision D3: a `lazy val` (R138). */
@RequestScoped
class OpenLazy:
  lazy val l: Int = 1

/** Decision D3: a concrete `var` (R138). */
@RequestScoped
class OpenVar:
  var n: Int = 0

/** An inline method (R138): its body is inlined at the call site and would run on the proxy. */
@RequestScoped
class OpenInline:
  inline def i(): Int = 1
  def x(): Int        = 2

/** A final member with an interceptor binding (R138, and R133: neither class proxy overrides it). */
@RequestScoped
class OpenFinalLogged:
  @Logged final def f(): Int = 1

/** An abstract class: a delegating class proxy, but no intercepted subclass (R139). */
@RequestScoped
abstract class OpenAbstract:
  def a(): Int

/** A private primary constructor: no generated class can extend it, so neither form (R130). */
@RequestScoped
class ClosedCtor private (x: Int):
  def a(): Int = x

// ---- Phase 6a ---------------------------------------------------------------------------------------------------------

/** Q-45 (CDI RR-21): optional result and parameter requests: R136 and R137 as infos. */
object NegOptionalProducers:
  @p5.lib.OptionalProduced def optionalPlain: Plain = new Plain
final class NegOptionalDecorator(@p5.lib.OptionalDelegate val plain: Plain)

/** RR-30: the intercepted form only, of a final class: R130 names the intercepted subclass only. */
@p5.lib.Traced
final class TracedFinal:
  def x(): Int = 1

/** RR-30: the intercepted form only, of a class whose delegating class proxy would fail (a val): no R138, its S4. */
@p5.lib.Traced
class TracedOpen:
  val v: Int = 1
  def x(): Int = v

/** RR-30: the intercepted form only on a trait that is not proxyable: nothing is registered for it, and no R131. */
@p5.lib.Traced
trait TracedTrait:
  val v: Int

/** RR-30: the delegating form only, optional, of a class whose S5 fails: R130 as an info that names S5 only. */
@p5.lib.NormalScoped
class ScopedVal:
  val v: Int = 1

/** RR-19: interception requested, but a final class is served by its trait shape only: the calls through `this` in its
  * own code are reported (R150, an info), each caller and callee once; a `super` call is not.
  */
trait Counter:
  def inc(): Int
  def twice(): Int
@RequestScoped
final class SelfCalling extends Counter:
  private var n = 0
  def inc(): Int =
    n += 1
    n
  def twice(): Int =
    inc()
    this.inc()

/** RR-19 with a delegating class proxy (S5) and no intercepted subclass (an abstract class): R139 and R150. */
@RequestScoped
abstract class SelfAbstract:
  def a(): Int
  def b(): Int = a() + 1

/** 11.7: the class's own code reads private state of another instance, which on a delegating proxy is placeholders: no
  * S5 (R138), its S4.
  */
@RequestScoped
class PeerState:
  private val secret: Int = 1
  def same(other: PeerState): Boolean = other.secret == secret

/** 11.7: the companion object reaches private state of an instance: no S5 (R138), its S4. */
@RequestScoped
class CompanionPeek(private val token: String):
  def x(): Int = 1
object CompanionPeek:
  def peek(c: CompanionPeek): String = c.token

/** 11.7: a self alias is `this`: both forms, no diagnostic. */
@RequestScoped
class SelfAliased:
  self =>
  private val secret: Int = 1
  def x(): Int = self.secret

// 11.7, the closed inertness rule set (decision D4): one class per expression form that is not inert, each with the
// delegating form only (`@NormalScoped`, optional), so R130 is an info naming why S5 is missing and nothing is generated.

/** An allocation of a class outside the allowlist. */
@p5.lib.NormalScoped
class InertNewOther:
  private val r = new java.util.Random()
  def x(): Int = r.hashCode

/** An allowlisted class with an argument that is not a literal. */
@p5.lib.NormalScoped
class InertNewArgument(n: Int):
  private val a = new java.util.concurrent.atomic.AtomicInteger(n)
  def x(): Int = a.get

/** A factory of the allowlist with elements. */
@p5.lib.NormalScoped
class InertFactoryElements:
  private val l = List(1, 2)
  def x(): Int = l.size

/** A member of an object other than `Nil` and `None`. */
@p5.lib.NormalScoped
class InertModuleMember:
  private val o = Console.out
  def x(): Int = o.hashCode

/** A string interpolation. */
@p5.lib.NormalScoped
class InertInterpolation(n: Int):
  private val s = s"n=$n"
  def x(): Int = s.length

/** Arithmetic on a constructor parameter. */
@p5.lib.NormalScoped
class InertArithmetic(n: Int):
  private val m = n + 1
  def x(): Int = m

/** A lambda. */
@p5.lib.NormalScoped
class InertLambda:
  private val f: Int => Int = _ + 1
  def x(): Int = f(1)

/** A conditional. */
@p5.lib.NormalScoped
class InertIf(n: Int):
  private val b = if n > 0 then 1 else 2
  def x(): Int = b

/** A match. */
@p5.lib.NormalScoped
class InertMatch(n: Int):
  private val m = n match
    case 0 => 1
    case _ => 2
  def x(): Int = m

/** A throw. */
@p5.lib.NormalScoped
class InertThrow:
  private val t: Int = throw new IllegalStateException("never constructed")
  def x(): Int = t

/** A loop statement. */
@p5.lib.NormalScoped
class InertWhile:
  while false do ()
  def x(): Int = 1

/** A try. */
@p5.lib.NormalScoped
class InertTry:
  private val t = try 1 finally ()
  def x(): Int = t

/** An assignment statement. */
@p5.lib.NormalScoped
class InertAssignment:
  private var c = 0
  c = 1
  def x(): Int = c

/** A default argument that runs code: it would be computed on the proxy. */
@p5.lib.NormalScoped
class InertDefault:
  def x(y: Int = Console.out.hashCode): Int = y

/** Every inert form: a literal, a constructor parameter, `None`, `Nil`, an empty allowlisted collection by `empty`, by
  * an empty factory call and by allocation, an atomic and a lock with literal arguments, `uninitialized`, and a lazy val
  * whose code runs on first use only. Its delegating class proxy is generated.
  */
@p5.lib.NormalScoped
class InertAll(n: Int):
  private val lit                = 1
  private val param              = n
  private val nothing            = None
  private val nil                = Nil
  private val listEmpty          = List.empty[Int]
  private val listNone           = List[Int]()
  private val map                = scala.collection.mutable.HashMap.empty[String, Int]
  private val buffer             = new scala.collection.mutable.ArrayBuffer[Int](16)
  private val atomic             = new java.util.concurrent.atomic.AtomicInteger(0)
  private val lock               = new java.util.concurrent.locks.ReentrantLock()
  private var later: String      = compiletime.uninitialized
  private lazy val computed: Int = n * 2
  def value(): Int =
    lit + param + nothing.size + nil.size + listEmpty.size + listNone.size + map.size + buffer.size + atomic.get +
      (if lock.isLocked then 1 else 0) + (if later == null then 0 else 1) + computed

// ---- Phase 6a, 11.7: extension methods, given members, JavaScript types, serialisation --------------------------------

/** Extension methods, abstract and concrete: the proxy overrides each with an extension method (E164 forbids a plain
  * method), so the trait is proxyable.
  */
@Remote
trait WithExtension:
  def base(): Int
  extension (s: String) def shout: String

@Remote
trait WithConcreteExtension:
  def base(): Int
  extension [T](t: T) def whisper(suffix: String): String = t.toString.toLowerCase + suffix

/** An extension method with a leading `using` clause: its receiver is not its first clause (R131). */
@Remote
trait WithUsingExtension:
  extension (using o: Ordering[Int])(x: Int) def bigger(y: Int): Int

/** An abstract given: the proxy overrides it, so the trait is proxyable. */
@Remote
trait WithGiven:
  def base(): Int
  given ordering: Ordering[Int]

/** A given alias, which Scala makes final (R131). */
@Remote
trait WithGivenAlias:
  def base(): Int
  given Ordering[String] = Ordering.String

/** A class with an extension method: both class proxies. */
@RequestScoped
class ClassExtension:
  def base(): Int = 1
  extension (s: String) def shout: String = s.toUpperCase

/** A class with a given alias: no S5 (R138), its S4, which leaves the final given alone. */
@RequestScoped
class ClassGiven:
  def base(): Int = 1
  given ord: Ordering[Int] = Ordering.Int

/** JavaScript types (the negative library stands in for scala.scalajs.js on the JVM): no proxy (R131, R130). */
@Remote
trait JsFacade extends scala.scalajs.js.Any:
  def call(): Int

@RequestScoped
class JsBacked extends scala.scalajs.js.Object:
  def x(): Int = 1

/** A trait that declares java.io.Serializable, in a trait shape: R151, an info. */
trait Ticket extends java.io.Serializable:
  def code(): String
@RequestScoped
final class TicketImpl extends Ticket:
  def code(): String = "t"

/** A class that declares java.io.Serializable, with both class proxies: R151. A case class, to which Scala adds
  * Serializable itself, is not reported.
  */
@RequestScoped
class Visit(name: String) extends java.io.Serializable:
  def visitor(): String = name

trait Named:
  def name(): String
@RequestScoped
case class CaseNamed(n: String) extends Named:
  def name(): String = n

// ---- Phase 6a, CDI RR-28: the constructor the class proxies call --------------------------------------------------

/** Two constructors chosen: no class proxies (R130). */
@RequestScoped
class TwoInjected(a: Int):
  @p5.lib.Inject def this(s: String) = this(s.length)
  @p5.lib.Inject def this(b: Boolean) = this(if b then 1 else 0)
  def x(): Int = a

/** A chosen secondary constructor that runs code: no S5 (R138), its S4. */
@RequestScoped
class InjectedCode(a: Int):
  @p5.lib.Inject def this(s: String) = this(s.length)
  def x(): Int = a

/** A protected primary constructor is not described, so no class proxies: R130 suggests @proxiedConstructor. */
@RequestScoped
class ProtectedCtor protected (a: Int):
  def x(): Int = a

/** Phase 6a (CDI requirement RR-15, Q-43): the standard producer of a JDK interface. `--adopt java.sql.Connection`
  * describes it from its class file, with java.sql.Wrapper and java.lang.AutoCloseable (R152); its proxy class compiles
  * (ap0Phase5NegativeGenerated).
  */
object Connections:
  @p5.lib.Produced def connection: java.sql.Connection = null

// ---- 1.0.2, the stack audit's F-AS22 and F-AS23: private members that carry a framework annotation ----------------

/** A framework annotation (it carries `@reflect`), as CDI's `@Inject` is one. */
@com.anjunar.scalaee.reflection.annotation.reflect
final class Wired extends scala.annotation.StaticAnnotation

/** F-AS22: a private annotated `var` that `PrivateAccess` describes, in a class with both class proxies. They override
  * only what a caller can reach, so their generated source compiles (ap0Phase5NegativeGenerated); no R117.
  */
@RequestScoped
class PrivateWired derives com.anjunar.scalaee.reflection.PrivateAccess:
  @Wired private var dep: String = scala.compiletime.uninitialized
  def dependency(): String = dep

/** F-AS23: the same members without `PrivateAccess` are not described, and each is reported (R117). */
class HiddenWired:
  @Wired private var dep: String = scala.compiletime.uninitialized
  @Wired protected def init(): Unit = ()
  def dependency(): String = dep

/** R117 in an object, which has no `PrivateAccess`. */
object HiddenObject:
  @Wired private def make(): Int = 1
  def made(): Int = make()

/** 1.1.0, R118 (Scala EE UI's F-UI18-2): a class that carries `@reflect` but is qualified private is not described, and
  * reported; so is one that a framework annotation on a member makes a root, and one nested in an object.
  */
@com.anjunar.scalaee.reflection.annotation.reflect
private[neg] final class HiddenReflected(val name: String)

private[neg] final class HiddenMemberRoot:
  @Wired var dep: String = ""

object HiddenHolder:
  @com.anjunar.scalaee.reflection.annotation.reflect
  protected[neg] final class NestedHidden

/** Not a root: not public, and not reported. */
private[neg] final class PlainHidden(val name: String)

/** Left out by `@unreflected`: not reported. */
@com.anjunar.scalaee.reflection.annotation.reflect
@com.anjunar.scalaee.reflection.annotation.unreflected
private[neg] final class HiddenUnreflected
