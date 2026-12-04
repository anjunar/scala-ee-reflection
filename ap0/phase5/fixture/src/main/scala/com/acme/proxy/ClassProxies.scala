package com.acme.proxy

// Generated proxies, milestone 3 (docs/proxies/generated-proxies.md, decisions D1 to D4): classes with class proxies.

/** The context `Billing` takes as a `using` parameter. */
final class Rates(val factor: Int)

/** An intercepted subclass (S4, decision D1) and no delegating class proxy (S5): its constructor runs code, and it has a
  * public `val` (decision D3). The constructor's own call, self-invocation, a final method, by-name, repeated,
  * value-class and generic parameters (a bounded one among them), a protected member, and an interceptor binding on a
  * member.
  */
@p5.lib.RequestScoped
class Billing(currency: String, rounding: => Int, tags: String*)(using rates: Rates):
  /** Computed by the constructor, through an overridable method: not intercepted, the handle is not set yet. */
  val opened: String = describe()
  private var charged = 0L

  def charge(amount: Long): String =
    charged += amount * rates.factor
    describe() + " " + total
  def total: Long                  = charged
  def describe(): String           = currency + "/" + rounding + tags.mkString("[", ",", "]")
  final def audit(): String        = "audit " + total
  def lazily(n: => Int): Int       = n + n
  def sum(xs: Int*): Int           = xs.sum
  def length(m: Meters): Meters    = new Meters(m.value * 2)
  def first[A](xs: Seq[A]): A      = xs.head
  def longest[A <: CharSequence](xs: Seq[A]): A = xs.reduce((a, b) => if a.length >= b.length then a else b)
  protected def secret(): Int      = 7
  def reveal(): Int                = secret()
  @p5.lib.Logged def logged(): String = "logged " + currency

/** A delegating class proxy (S5, decision D2) and an intercepted subclass (S4): its construction is inert (constructor
  * parameters and an allocation of the fixed list only, decision D4) and every public member is a `def`.
  */
@p5.lib.Scoped
class Tariff(base: Long, name: String):
  private var adjusted = base
  private val history  = new java.util.ArrayList[String]()
  def price(units: Int): Long   = adjusted * units
  def adjust(by: Long): Long    =
    adjusted += by
    history.add(name + by)
    adjusted
  def label: String             = name + "@" + adjusted
  def changes(): Int            = history.size
  override def toString: String = "Tariff(" + name + ")"

/** A delegating class proxy only: abstract, so no intercepted subclass (S4). The proxy implements its abstract members
  * and overrides the concrete one, which then runs on the target.
  */
@p5.lib.Scoped
abstract class Channel:
  def send(message: String): String
  def name: String
  def broadcast(messages: String*): Int = messages.count(m => send(m).nonEmpty)

/** A generic class with both class proxies: where `newIntercepted` creates its subclass, the type argument is the type
  * parameter's bound.
  */
@p5.lib.Scoped
class Store[T <: AnyRef](initial: T):
  private var current: T = initial
  def get: T                 = current
  def put(value: T): T       =
    val old = current
    current = value
    old
  def all(extra: T*): Seq[T] = current +: extra

/** Phase 6a (`Reflection.ofInstance` with generated proxies): an intercepted subclass (S4) whose constructor hands
  * `this` out, so that what the registry and the factory say of an intercepted instance under construction can be
  * observed. No delegating class proxy (S5): its constructor runs a statement (decision D4).
  */
@p5.lib.Scoped
class Announcer(seen: AnyRef => Unit):
  seen(this)
  def hello(): String = "hello"

/** Phase 6a (CDI RR-30): a normal-scoped class, which requests the delegating form only: its delegating class proxy
  * (S5), no intercepted subclass.
  */
@p5.lib.NormalScoped
class Cart(who: String):
  private val items = new java.util.ArrayList[String]()
  def add(item: String): Int =
    items.add(item)
    items.size
  def owner(): String = who

/** Phase 6a (RR-30): an intercepted class, which requests the intercepted form only: its S4, no S5. */
@p5.lib.Traced
class Audit(prefix: String):
  def record(event: String): String = prefix + event

/** Phase 6a (RR-30): both forms, one through each annotation. */
@p5.lib.NormalScoped
@p5.lib.Traced
class Both(n: Int):
  def twice(): Int = n * 2

/** Phase 6a (CDI RR-29): a class whose described base class is of another module (p5.lib.BaseService, whose manifest
  * records its members): both class proxies.
  */
@p5.lib.Scoped
class GreetingService extends p5.lib.BaseService("hi "):
  def kind(): String             = "greeting"
  def shout(who: String): String = greet(who).toUpperCase

/** Phase 6a (11.7): the placeholders of a delegating class proxy (S5) for constructor parameters of value-class types
  * over a `Long` and a `Double`, a by-name and a repeated parameter and a `using` clause: the proxy is constructed with
  * `null.asInstanceOf[T]` for each, the repeated parameter left out. The initialiser evaluates the by-name parameter,
  * which is inert (a constructor parameter), so the proxy's creation evaluates its placeholder thunk.
  */
@p5.lib.NormalScoped
class Thermostat(id: UserId, step: Meters, label: => String, extra: Int*)(using rates: Rates):
  private val initialLabel: String = label
  def describe(): String = id.value.toString + " " + step.value + " " + initialLabel + " " + extra.sum + " " + rates.factor

/** Phase 6a (11.7): an opaque type of this module, whose underlying type is visible here only. */
object Units:
  opaque type Celsius = Double
  object Celsius:
    def apply(d: Double): Celsius = d
  extension (c: Celsius) def degrees: Double = c

/** Phase 6a (11.7): a constructor parameter of an opaque type in a delegating class proxy (S5). */
@p5.lib.NormalScoped
class Heater(target: Units.Celsius):
  def level(): Double = target.degrees

/** Phase 6a (11.7, after the merge of part T): a constructor parameter of another module's opaque type in a delegating
  * class proxy (S5): its placeholder is `null.asInstanceOf[p5.lib.Mass.Grams]`.
  */
@p5.lib.NormalScoped
class Scale(load: p5.lib.Mass.Grams):
  def reading(): Int = load.amount
