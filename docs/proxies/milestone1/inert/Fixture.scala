package m1

/** Global, observable effects: what constructing a proxy may do behind the caller's back. */
object World:
  private val events = scala.collection.mutable.ArrayBuffer.empty[String]
  def record(s: String): Unit = events += s
  def drain(): List[String] =
    val l = events.toList
    events.clear()
    l
  private var ids = 0
  def nextId(): Int =
    ids += 1
    ids
  val registered = scala.collection.mutable.ArrayBuffer.empty[AnyRef]

trait UserRepository:
  def find(id: Int): String
  def all(): List[String]

trait Clock:
  def now(): Long

final class MemRepo(prefix: String) extends UserRepository:
  def find(id: Int): String = prefix + id
  def all(): List[String]   = List(prefix + "a", prefix + "b")

final class FixedClock(t: Long) extends Clock:
  def now(): Long = t

/** A trait with an initialiser: it runs for every instance of a class that mixes it in, proxies included. */
trait Tracing:
  val traceId: Int = World.nextId()
  World.record("Tracing.<init> traceId=" + traceId)
  def trace(msg: String): String = "[" + traceId + "] " + msg

/** Case 1, idiomatic Scala: constructor injection, a body that dereferences a dependency. Not `open`. */
class UserService(repo: UserRepository, clock: Clock) extends Tracing:
  private val cache: Map[Int, String] = buildCache(repo)
  val createdAt: Long                 = clock.now()
  var hits: Int                       = 0
  lazy val report: String             = "report " + cache.size
  World.record("UserService.<init> cache=" + cache.size)
  private def buildCache(r: UserRepository): Map[Int, String] = r.all().zipWithIndex.map((n, i) => i -> n).toMap
  def find(id: Int): String =
    hits += 1
    cache.getOrElse(id, repo.find(id))
  /** Self-invocation of `find`. */
  def describe(): String         = "UserService(" + find(0) + ")"
  final def version(): String    = "v" + cache.size
  protected def secret(): String = "secret:" + cache.size
  def revealed(): String         = secret()

/** Case 2: a body that never dereferences its parameters, so placeholder construction succeeds. */
class ReportService(name: String, limit: Int, clock: Clock):
  val title: String        = "Report " + name
  private val maxRows: Int = limit * 10
  World.record("ReportService.<init> " + title)
  World.registered += this // registers itself (listeners, MBeans, metrics)
  def render(rows: Int): String = title + " rows=" + math.min(rows, maxRows)
  final def header(): String    = title + " (max " + maxRows + ")"

/** Case 3: an inert body: it stores its parameters and defines only lazy vals and defs. */
class InertService(repo: UserRepository, clock: Clock):
  private lazy val cache: Map[Int, String] = repo.all().zipWithIndex.map((n, i) => i -> n).toMap
  def find(id: Int): String                = cache.getOrElse(id, repo.find(id))
  def now(): Long                          = clock.now()

/** Case 4: a generic class. */
class Store[T](initial: List[T]):
  private var items: List[T] = initial
  def add(t: T): Store[T] =
    items = t :: items
    this
  def first: T  = items.head
  def size: Int = items.size

/** Case 5: a trait with a parameter (Scala 3) and a class that mixes it in. */
trait Named(val name: String):
  World.record("Named.<init> " + name)

class Greeter(n: String) extends Named(n):
  def greet(who: String): String = name + " greets " + who

/** Case 6: a case class. */
case class Point(x: Int, y: Int):
  def plus(o: Point): Point = Point(x + o.x, y + o.y)

/** Case 7: a body that calls an overridable member during construction. */
class Eager(seed: Int):
  val first: Int          = compute(seed)
  def compute(x: Int): Int = x * 2

/** Case 8: the class author's own constructor for proxies (strategy S2). A secondary constructor must call the primary
  * one first, so the body runs, with the author's values.
  */
class AuthoredService(repo: UserRepository, clock: Clock):
  private val size: Int = repo.all().size
  World.record("AuthoredService.<init> size=" + size)
  def this(marker: ProxyConstruction) = this(NoRepository, EpochClock)
  def find(id: Int): String = repo.find(id)

final class ProxyConstruction
object NoRepository extends UserRepository:
  def find(id: Int): String = throw new IllegalStateException("no repository in a proxy")
  def all(): List[String]   = Nil
object EpochClock extends Clock:
  def now(): Long = 0L

// More cases for the inertness check only.

/** Stores parameters, a literal, a `var` with `uninitialized`; derived state lazy. Inert. */
class StoresOnly(val repo: UserRepository, clock: Clock, limit: Int):
  private var counter: Int = 0
  private var last: String = scala.compiletime.uninitialized
  private val unit: String = "ms"
  private lazy val derived: Int = limit * 10
  def next(): Int =
    counter += 1
    counter

/** A superclass whose constructor is not inert, extended by a class whose own body is. */
class NoisyBase(seed: Int):
  World.record("NoisyBase " + seed)
class QuietChild(seed: Int) extends NoisyBase(seed):
  def m(): Int = seed

/** Parent constructor arguments are evaluated in the child's constructor. */
class PlainBase(val label: String)
class DerivedArg(name: String) extends PlainBase(name.toUpperCase):
  def m(): String = label

/** An allocation in the body: harmless in practice, not provably so. */
class Allocates(repo: UserRepository):
  private val cache = new java.util.concurrent.ConcurrentHashMap[Int, String]()
  def find(id: Int): String = cache.computeIfAbsent(id, i => repo.find(i))

/** A trait without initialiser and one with only a literal val. */
trait Pure:
  def pure(): Int = 1
trait LiteralVal:
  val origin: String = "literal"
class UsesPureTraits(repo: UserRepository) extends Pure, LiteralVal:
  def find(id: Int): String = repo.find(id)

/** An object member read in the body forces the object's initialiser. */
object Config:
  World.record("Config.<clinit>")
  val limit: Int = 10
class ReadsObject:
  private val limit: Int = Config.limit
  def m(): Int = limit
