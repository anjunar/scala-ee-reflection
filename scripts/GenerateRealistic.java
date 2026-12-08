import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes the realistic module of phase 1b (docs/phase1/phase1b.md, Q-34): a domain module whose classes are larger than
 * those of the synthetic module and mix the features that cost more per class than the synthetic ones do.
 *
 * <p>Usage (the build calls it, project/Ap0.scala {@code scriptSources}):
 * <ul>
 *   <li>{@code java scripts/GenerateRealistic.java --module <dir> <packages>}: the shared package {@code real.base} and
 *       {@code packages} domain packages {@code real.p00}, {@code real.p01}, ...; with a fourth argument
 *       {@code --annotated} the annotation class {@code Entity} and the trait {@code Repository} carry {@code @reflect}
 *       (phase 6b, Q-2: the module under the scope {@code Annotated}); with {@code --members} instead the member
 *       annotation classes {@code Column}, {@code NotNull}, {@code Id} and {@code Indexed} carry it (1.1.0, RR-V1:
 *       the roots are the classes whose members carry them); otherwise the same sources;</li>
 *   <li>{@code java scripts/GenerateRealistic.java --reach <dir> <packages>}: {@code real/reach/Main.scala}, the main of
 *       the third native executable (docs/phase1/abi2.md 6): no metadata, but every member the generated dispatchers
 *       call reachable, behind a guard that is false at run time.</li>
 * </ul>
 *
 * <p>Every package has, in this proportion:
 * <ul>
 *   <li>two entities, case classes extending the described trait {@code Audited} whose annotated members they implement
 *       and override: {@code Customer} (17 constructor properties, two of them arrays, one an array of a class of the
 *       module, 12 with defaults; 38 members) and {@code Order} (14 constructor properties, also extending a qualified
 *       private trait {@code Timestamped} without descriptor whose members are flattened and whose annotation is
 *       copied; 38 members);</li>
 *   <li>{@code Ledger}, a mutable entity with private state and a private constructor, {@code derives PrivateAccess}
 *       (24 members, 10 of them private or protected), and its companion;</li>
 *   <li>{@code CustomerService}, a service class with overloads, defaults, a {@code using} clause with a default,
 *       repeated, by-name and generic parameters (34 members);</li>
 *   <li>{@code CustomerRepository}, which overrides the annotated members of the described generic trait
 *       {@code Repository} (15 members);</li>
 *   <li>{@code Address}, a value object and the element type of arrays (14 members); {@code Order.Line}, a case class
 *       nested in {@code Order}'s companion (11 members); the companion itself (5 members);</li>
 *   <li>{@code Status}, an enum with a parameter and methods;</li>
 *   <li>in every second package, {@code Events}: an object with a sealed trait and two case classes nested in it.</li>
 * </ul>
 */
public final class GenerateRealistic {

  public static void main(String[] args) throws IOException {
    String mode = args[0];
    Path root = Path.of(args[1]);
    int packages = Integer.parseInt(args[2]);
    if (mode.equals("--module")) {
      // Phase 6b (Q-2): with --annotated, `Entity` and `Repository` carry @reflect, so that the scope Annotated describes
      // the entities, the repositories and what their signatures and proxy shapes reach.
      // 1.1.0 (RR-V1): with --members, the member annotation classes carry @reflect instead, so that the classes whose
      // members carry them are the roots.
      boolean annotated = args.length > 3 && args[3].equals("--annotated");
      boolean members = args.length > 3 && args[3].equals("--members");
      String reflect = "@com.anjunar.scalaee.reflection.annotation.reflect ";
      write(root.resolve("real/base/Base.scala"), BASE.replace("@R@", annotated ? reflect : "").replace("@M@", members ? reflect : ""));
      for (int p = 0; p < packages; p++) {
        String text = PACKAGE.replace("@P@", name(p)).replace("@EVENTS@", p % 2 == 0 ? EVENTS : "");
        write(root.resolve("real/p" + name(p) + "/Domain.scala"), text);
      }
      System.out.println("wrote real.base and " + packages + " packages to " + root);
    } else if (mode.equals("--reach")) {
      StringBuilder sb = new StringBuilder(REACH_HEAD);
      for (int p = 0; p < packages; p++) sb.append("    p").append(name(p)).append("()\n");
      sb.append('\n');
      for (int p = 0; p < packages; p++) {
        sb.append(REACH_PACKAGE.replace("@P@", name(p)).replace("@EVENTS@", p % 2 == 0 ? REACH_EVENTS : ""));
      }
      write(root.resolve("real/reach/Main.scala"), sb.toString());
      System.out.println("wrote the reach main for " + packages + " packages to " + root);
    } else throw new IllegalArgumentException("mode must be --module or --reach: " + mode);
  }

  private static String name(int p) {
    return String.format("%02d", p);
  }

  private static final String BASE = """
      // GENERATED by scripts/GenerateRealistic.java. Do not edit.
      package real.base

      @R@final class Entity(val table: String = "") extends scala.annotation.StaticAnnotation
      @M@final class Column(val name: String = "", val nullable: Boolean = true) extends scala.annotation.StaticAnnotation
      @M@final class Id extends scala.annotation.StaticAnnotation
      @M@final class NotNull extends scala.annotation.StaticAnnotation
      @M@final class Indexed(val unique: Boolean = false) extends scala.annotation.StaticAnnotation

      /** A described trait whose annotated members the entities implement and override (8.7). */
      trait Audited:
        @Column("created_at", nullable = false) def created: Long
        @Column("version") def version: Int = 1
        @NotNull def touch(at: Long): Audited
        def describe(prefix: String = "audited"): String = prefix + "@" + created

      /** A described generic trait whose annotated members the repositories override. */
      @R@trait Repository[T]:
        @Indexed(unique = true) def find(id: Long): Option[T]
        def save(item: T): T
        def all: List[T]
        def count: Int = all.size
        @Indexed def delete(id: Long): Boolean = false
      """;

  private static final String PACKAGE = """
      // GENERATED by scripts/GenerateRealistic.java. Do not edit.
      package real.p@P@

      import com.anjunar.scalaee.reflection.PrivateAccess
      import real.base.{Audited, Column, Entity, Id, Indexed, NotNull, Repository}

      /** Status of an entity: an enum with a parameter and methods. */
      enum Status(val severity: Int):
        case Active extends Status(0)
        case Suspended extends Status(5)
        case Closed extends Status(9)
        def isOpen: Boolean = this != Status.Closed
        def label(prefix: String = "status"): String = prefix + ":" + toString
        def worse(than: Status): Boolean = severity > than.severity
        def escalate(by: Int = 1): Int = severity + by

      /** A library-like ancestor without descriptor: its members are flattened into Order, its annotation copied (8.7). */
      private[p@P@] trait Timestamped:
        @Column("updated_at") def updated: Long = 0L
        var touches: Int = 0
        def stamp(prefix: String): String = prefix + updated

      /** A value object, and the element type of arrays in described signatures (array creation, 7.2). */
      final case class Address(street: String, number: String, city: String, zip: String, country: String = "DE", floor: Int = 0, note: Option[String] = None, verified: Boolean = false):
        def line: String = street + " " + number + ", " + zip + " " + city
        def isDomestic: Boolean = country == "DE"
        def withCity(city: String): Address = copy(city = city)
        def withFloor(floor: Int = 1): Address = copy(floor = floor)
        def distanceTo(other: Address): Int = math.abs(zip.hashCode - other.zip.hashCode) % 1000

      /** An entity: annotated constructor properties, arrays, defaults, implemented and overridden members of Audited. */
      @Entity("customer_@P@")
      final case class Customer(
          @Id id: Long,
          @Column("name", nullable = false) @NotNull name: String,
          @Column("email") email: String,
          address: Address,
          status: Status = Status.Active,
          tags: Array[String] = Array.empty,
          scores: Array[Int] = Array.empty,
          created: Long = 0L,
          override val version: Int = 1,
          phone: Option[String] = None,
          vip: Boolean = false,
          credit: Double = 0.0,
          birthYear: Int = 1990,
          language: String = "de",
          newsletter: Boolean = true,
          referrer: Option[Long] = None,
          @Column("previous_addresses") previous: Array[Address] = Array.empty
      ) extends Audited:
        def displayName: String = name + " <" + email + ">"
        def isActive: Boolean = status == Status.Active
        def total: Int = scores.sum
        def tagCount: Int = tags.length
        def age: Int = 2026 - birthYear
        def rename(newName: String): Customer = copy(name = newName)
        def addTag(tag: String): Customer = copy(tags = tags :+ tag)
        def removeTag(tag: String): Customer = copy(tags = tags.filterNot(_ == tag))
        def score(index: Int = 0): Int = if index < scores.length then scores(index) else 0
        def touch(at: Long): Customer = copy(created = at)
        override def describe(prefix: String = "customer"): String = prefix + " " + name
        def matches(query: String, caseSensitive: Boolean = false): Boolean =
          if caseSensitive then name.contains(query) else name.toLowerCase.contains(query.toLowerCase)
        def nearest(others: Seq[Customer]): Option[Customer] = others.find(_.address.city == address.city)
        def merge(other: Customer, preferOther: Boolean = false): Customer = if preferOther then other else this
        def upgrade(amount: Double)(using reason: String = "upgrade"): Customer = copy(vip = true, credit = credit + amount)
        def relocate(city: String, zip: String): Customer = copy(address = address.copy(city = city, zip = zip), previous = previous :+ address)
        def suspend(): Customer = copy(status = Status.Suspended)
        def withPhone(number: String): Customer = copy(phone = Some(number))
        def referredBy(other: Customer): Customer = copy(referrer = Some(other.id))
        def bestScores(n: Int = 3): Array[Int] = scores.sorted.reverse.take(n)

      /** An entity that also mixes in an ancestor without descriptor, with an array of a nested class. */
      @Entity("order_@P@")
      final case class Order(
          @Id id: Long,
          customer: Customer,
          lines: Array[Order.Line],
          shipping: Address,
          billing: Option[Address] = None,
          status: Status = Status.Active,
          created: Long = 0L,
          discount: Double = 0.0,
          currency: String = "EUR",
          priority: Int = 0,
          notes: List[String] = Nil,
          express: Boolean = false,
          @Column("tracking_code") tracking: Option[String] = None,
          weights: Array[Double] = Array.empty
      ) extends Audited, Timestamped:
        def total: Double = lines.map(_.amount).sum * (1 - discount)
        def lineCount: Int = lines.length
        def isEmpty: Boolean = lines.isEmpty
        def isClosed: Boolean = status == Status.Closed
        def amounts: Array[Double] = lines.map(_.amount)
        def heaviest: Option[Double] = weights.maxOption
        def addLine(line: Order.Line): Order = copy(lines = lines :+ line)
        def removeLine(index: Int): Order = copy(lines = lines.patch(index, Nil, 1))
        def touch(at: Long): Order = copy(created = at)
        def ship(to: Address, express: Boolean = false): Order = copy(shipping = to, express = express)
        def bill(to: Address): Order = copy(billing = Some(to))
        def applyDiscount(rate: Double = 0.1): Order = copy(discount = rate)
        def note(texts: String*): Order = copy(notes = notes ++ texts)
        def lineAt(index: Int): Option[Order.Line] = lines.lift(index)
        def sortedLines(byAmount: Boolean = true): List[Order.Line] = if byAmount then lines.sortBy(_.amount).toList else lines.toList
        def convert(rate: Double, to: String = "USD"): Order = copy(currency = to, discount = discount * rate)
        def summary(verbose: => Boolean): String = if verbose then toString else id.toString
        def track(code: String): Order = copy(tracking = Some(code))
        def close(): Order = copy(status = Status.Closed)
        def split(at: Int): (Order, Order) = (copy(lines = lines.take(at)), copy(lines = lines.drop(at)))

      object Order:
        /** A class nested in a companion (7.4). */
        final case class Line(sku: String, quantity: Int, price: Double, @Column("line_note") note: String = "", tax: Double = 0.19):
          def amount: Double = quantity * price
          def gross: Double = amount * (1 + tax)
          def isFree: Boolean = price == 0.0
          def withQuantity(quantity: Int): Line = copy(quantity = quantity)
          def scaled(factor: Int = 2): Line = copy(quantity = quantity * factor)
        val maxLines: Int = 100
        def empty(id: Long, customer: Customer): Order = Order(id, customer, Array.empty, customer.address)
        def of(id: Long, customer: Customer, lines: Order.Line*): Order = Order(id, customer, lines.toArray, customer.address)
        def boosted(order: Order, boost: Int = 1): Int = order.priority + boost
        def merge(a: Order, b: Order): Order = a.copy(lines = a.lines ++ b.lines)

      /** A mutable entity with private state, hydrated through its private constructor (ADR-027). */
      final class Ledger private (private var balance: Long, private var owner: String, val currency: String) derives PrivateAccess:
        private var entries: Int      = 0
        private val createdBy: String = "system"
        private var frozen: Boolean   = false
        private var limit: Long       = 1000L
        protected def audit(message: String): String = owner + ": " + message
        private def post(amount: Long): Unit =
          balance += amount
          entries += 1
        private def check(amount: Long): Boolean = !frozen && amount <= limit
        def deposit(amount: Long): Long =
          post(amount)
          balance
        def withdraw(amount: Long, fee: Long = 0L): Long =
          if check(amount) then post(-(amount + fee))
          balance
        def currentBalance: Long = balance
        def ownerName: String    = owner
        def entryCount: Int      = entries
        def isFrozen: Boolean    = frozen
        def creator: String      = createdBy
        def freeze(): Unit       = frozen = true
        def unfreeze(): Unit     = frozen = false
        def raiseLimit(by: Long = 100L): Long =
          limit += by
          limit
        def transfer(to: Ledger, amount: Long): Boolean =
          if frozen then false
          else
            withdraw(amount)
            to.deposit(amount)
            true
        def statement(from: Int = 0, count: Int = 10): String = audit(from.toString + "+" + count)
        def rename(name: String): Unit = owner = name

      object Ledger:
        def open(owner: String, currency: String = "EUR"): Ledger = new Ledger(0L, owner, currency)

      /** A repository: overrides the annotated members of the described generic trait. */
      class CustomerRepository extends Repository[Customer]:
        private var store: Map[Long, Customer] = Map.empty
        def find(id: Long): Option[Customer] = store.get(id)
        def save(item: Customer): Customer =
          store = store.updated(item.id, item)
          item
        def all: List[Customer] = store.values.toList
        override def count: Int = store.size
        override def delete(id: Long): Boolean =
          val had = store.contains(id)
          store = store - id
          had
        def ids: Set[Long] = store.keySet
        def isEmpty: Boolean = store.isEmpty
        def findByEmail(email: String): Option[Customer] = all.find(_.email == email)
        def findByStatus(status: Status, limit: Int = 50): List[Customer] = all.filter(_.status == status).take(limit)
        def findByCity(city: String): List[Customer] = all.filter(_.address.city == city)
        def clear(): Unit = store = Map.empty
        def exists(id: Long): Boolean = store.contains(id)
        def replaceAll(items: Seq[Customer]): Int =
          store = items.map(c => c.id -> c).toMap
          store.size
        def newest(n: Int = 5): List[Customer] = all.sortBy(-_.created).take(n)

      /** A service: overloads, defaults, a using clause with a default, repeated, by-name and generic parameters. */
      class CustomerService(val repository: CustomerRepository, var pageSize: Int = 20):
        def find(id: Long): Option[Customer] = repository.find(id)
        def find(name: String): List[Customer] = repository.all.filter(_.name == name)
        def find(name: String, status: Status): List[Customer] = find(name).filter(_.status == status)
        def page(offset: Int = 0, count: Int = 20): List[Customer] = repository.all.slice(offset, offset + count)
        def save(customer: Customer): Customer = repository.save(customer)
        def saveAll(customers: Customer*): Int = customers.map(save).size
        def delete(id: Long): Boolean = repository.delete(id)
        def rename(id: Long, name: String): Option[Customer] = find(id).map(_.rename(name))
        def activate(id: Long): Option[Customer] = find(id).map(_.copy(status = Status.Active))
        def search[A](query: String, f: Customer => A): List[A] = repository.all.filter(_.matches(query)).map(f)
        def bulk[R](ids: Seq[Long])(f: Customer => R): Seq[R] = ids.flatMap(id => find(id)).map(f)
        def count: Int = repository.count
        def first: Option[Customer] = repository.all.headOption
        def isEmpty: Boolean = repository.count == 0
        def averageCredit: Double = if isEmpty then 0.0 else repository.all.map(_.credit).sum / count
        def countBy(status: Status = Status.Active): Int = repository.all.count(_.status == status)
        def statistics(from: Long = 0L, to: Long = Long.MaxValue): Map[Status, Int] =
          repository.all.filter(c => c.created >= from && c.created <= to).groupBy(_.status).map((k, v) => k -> v.size)
        def exportAll(format: String = "csv")(using separator: Char = ','): String = repository.all.map(_.name).mkString(separator.toString)
        def importNames(names: String*): Int = names.size
        def cached(compute: => Int): Int = compute
        def vip(minCredit: Double = 1000.0): List[Customer] = repository.all.filter(_.credit >= minCredit)
        def byCity(city: String, limit: Int = 10): List[Customer] = repository.all.filter(_.address.city == city).take(limit)
        def tagged(tags: Array[String]): List[Customer] = repository.all.filter(c => c.tags.exists(tags.contains))
        def scoresOf(id: Long): Array[Int] = find(id).map(_.scores).getOrElse(Array.empty)
        def archive(ids: List[Long], reason: String = "archived"): Int = ids.size
        def ledgerFor(customer: Customer, currency: String = "EUR"): Ledger = Ledger.open(customer.name, currency)
        def order(customer: Customer, lines: Order.Line*): Order = Order.of(customer.id, customer, lines*)
        def topScorers(n: Int = 10): List[Customer] = repository.all.sortBy(-_.total).take(n)
        def lookup(email: String): Option[Customer] = repository.findByEmail(email)
        def merge(a: Long, b: Long): Option[Customer] = for x <- find(a); y <- find(b) yield x.merge(y)
        def report(using locale: String = "de"): String = locale + ": " + count
      @EVENTS@""";

  private static final String EVENTS = """
      /** Domain events: a sealed hierarchy nested in an object (7.2 sealedChildren, 7.4). */
      object Events:
        sealed trait Event:
          def id: Long
          def at: Long
          def describe: String = "event#" + id
        final case class Created(id: Long, at: Long, by: String = "system", source: String = "api") extends Event:
          def isSystem: Boolean = by == "system"
          def delayed(delta: Long = 1L): Created = copy(at = at + delta)
        final case class Renamed(id: Long, at: Long, from: String, to: String, reason: Option[String] = None) extends Event:
          def changed: Boolean = from != to
          def reversed: Renamed = copy(from = to, to = from)
        def all(id: Long): List[Event] = List(Created(id, 0L), Renamed(id, 1L, "a", "b"))
        def latest(events: Seq[Event]): Option[Event] = events.sortBy(_.at).lastOption
      """;

  private static final String REACH_HEAD = """
      // GENERATED by scripts/GenerateRealistic.java --reach. Do not edit.
      package real.reach

      import real.base.*

      /** The third native executable of docs/phase1/abi2.md for the realistic module: no metadata, but every member that the
        * generated dispatchers call is reachable, because this main calls it directly behind a guard that is false at run
        * time. Private members are reached only through the class author's accessor and count as metadata. The run itself
        * does what `real.Main` does (on a classpath without metadata: an empty registry).
        */
      object Main:

        @volatile private var sunk: Any = null

        private def sink(value: Any): Unit = sunk = value

        def main(args: Array[String]): Unit =
          real.Main.main(Array.empty)
          if args.length == 99 then use()

        private def use(): Unit =
          sink(new Entity("t")); sink(new Column("n", nullable = false)); sink(new Column()); sink(new Id); sink(new NotNull); sink(new Indexed(unique = true)); sink(new Indexed())
          sink(real.Main)
      """;

  private static final String REACH_PACKAGE = """
        private def p@P@(): Unit =
          import real.p@P@.*
          sink(Status.Active); sink(Status.Suspended); sink(Status.Closed)
          val st: Status = Status.Active
          sink(st.severity); sink(st.isOpen); sink(st.label()); sink(st.label("p")); sink(st.worse(st)); sink(st.escalate()); sink(st.escalate(2))
          val a = Address("s", "1", "c", "z")
          sink(Address("s", "1", "c", "z", "AT", 1, None, true))
          sink(a.street); sink(a.number); sink(a.city); sink(a.zip); sink(a.country); sink(a.floor); sink(a.note); sink(a.verified)
          sink(a.line); sink(a.isDomestic); sink(a.withCity("x")); sink(a.withFloor()); sink(a.withFloor(2)); sink(a.distanceTo(a))
          sink(a.copy(street = "x")); sink(a.copy(number = "x")); sink(a.copy(city = "x")); sink(a.copy(zip = "x")); sink(a.copy(country = "x"))
          sink(a.copy(floor = 1)); sink(a.copy(note = None)); sink(a.copy(verified = true)); sink(new Array[Address](1))
          val c = Customer(1L, "n", "e", a)
          sink(Customer(1L, "n", "e", a, Status.Active, Array("t"), Array(1), 0L, 1, None, false, 0.0, 1990, "de", true, None, Array(a)))
          sink(c.id); sink(c.name); sink(c.email); sink(c.address); sink(c.status); sink(c.tags); sink(c.scores); sink(c.created); sink(c.version)
          sink(c.phone); sink(c.vip); sink(c.credit); sink(c.birthYear); sink(c.language); sink(c.newsletter); sink(c.referrer); sink(c.previous)
          sink(c.displayName); sink(c.isActive); sink(c.total); sink(c.tagCount); sink(c.age)
          sink(c.rename("x")); sink(c.addTag("t")); sink(c.removeTag("t")); sink(c.score()); sink(c.score(1)); sink(c.touch(1L)); sink(c.describe())
          sink(c.describe("p")); sink(c.matches("q")); sink(c.matches("q", true)); sink(c.nearest(Nil)); sink(c.merge(c)); sink(c.merge(c, true))
          sink(c.upgrade(1.0)); sink(c.upgrade(1.0)(using "r")); sink(c.relocate("c", "z")); sink(c.suspend()); sink(c.withPhone("1")); sink(c.referredBy(c))
          sink(c.bestScores()); sink(c.bestScores(1))
          sink(c.copy(id = 2L)); sink(c.copy(name = "x")); sink(c.copy(email = "x")); sink(c.copy(address = a)); sink(c.copy(status = Status.Closed))
          sink(c.copy(tags = Array.empty)); sink(c.copy(scores = Array.empty)); sink(c.copy(created = 1L)); sink(c.copy(version = 2)); sink(c.copy(phone = None))
          sink(c.copy(vip = true)); sink(c.copy(credit = 1.0)); sink(c.copy(birthYear = 1)); sink(c.copy(language = "x")); sink(c.copy(newsletter = false))
          sink(c.copy(referrer = None)); sink(c.copy(previous = Array.empty))
          val line = Order.Line("s", 1, 1.0)
          sink(Order.Line("s", 1, 1.0, "n", 0.1))
          sink(line.sku); sink(line.quantity); sink(line.price); sink(line.note); sink(line.tax); sink(line.amount); sink(line.gross); sink(line.isFree)
          sink(line.withQuantity(2)); sink(line.scaled()); sink(line.scaled(3))
          sink(line.copy(sku = "x")); sink(line.copy(quantity = 2)); sink(line.copy(price = 2.0)); sink(line.copy(note = "x")); sink(line.copy(tax = 0.0))
          sink(new Array[Order.Line](1))
          val o = Order(1L, c, Array(line), a)
          sink(Order(1L, c, Array(line), a, None, Status.Active, 0L, 0.0, "EUR", 0, Nil, false, None, Array(1.0)))
          sink(o.id); sink(o.customer); sink(o.lines); sink(o.shipping); sink(o.billing); sink(o.status); sink(o.created); sink(o.discount); sink(o.currency)
          sink(o.priority); sink(o.notes); sink(o.express); sink(o.tracking); sink(o.weights); sink(o.version); sink(o.updated); sink(o.touches); o.touches = 1
          sink(o.total); sink(o.lineCount); sink(o.isEmpty); sink(o.isClosed); sink(o.amounts); sink(o.heaviest)
          sink(o.addLine(line)); sink(o.removeLine(0)); sink(o.touch(1L)); sink(o.ship(a)); sink(o.ship(a, true)); sink(o.bill(a)); sink(o.applyDiscount())
          sink(o.applyDiscount(0.2)); sink(o.note("n")); sink(o.lineAt(0)); sink(o.sortedLines()); sink(o.sortedLines(false)); sink(o.convert(1.0))
          sink(o.convert(1.0, "CHF")); sink(o.summary(true)); sink(o.track("t")); sink(o.close()); sink(o.split(1)); sink(o.stamp("p")); sink(o.describe())
          sink(o.copy(id = 2L)); sink(o.copy(customer = c)); sink(o.copy(lines = Array.empty)); sink(o.copy(shipping = a)); sink(o.copy(billing = None))
          sink(o.copy(status = Status.Closed)); sink(o.copy(created = 1L)); sink(o.copy(discount = 0.1)); sink(o.copy(currency = "x")); sink(o.copy(priority = 1))
          sink(o.copy(notes = Nil)); sink(o.copy(express = true)); sink(o.copy(tracking = None)); sink(o.copy(weights = Array.empty))
          sink(Order); sink(Order.maxLines); sink(Order.empty(1L, c)); sink(Order.of(1L, c, line)); sink(Order.boosted(o)); sink(Order.boosted(o, 2)); sink(Order.merge(o, o))
          val l = Ledger.open("o")
          sink(Ledger); sink(Ledger.open("o", "CHF"))
          sink(l.currency); sink(l.deposit(1L)); sink(l.withdraw(1L)); sink(l.withdraw(1L, 1L)); sink(l.currentBalance); sink(l.ownerName); sink(l.entryCount)
          sink(l.isFrozen); sink(l.creator); l.freeze(); l.unfreeze(); sink(l.raiseLimit()); sink(l.raiseLimit(1L)); sink(l.transfer(l, 1L))
          sink(l.statement()); sink(l.statement(1, 2)); l.rename("n")
          val r = new CustomerRepository
          val ar: Repository[Customer] = r
          sink(r.find(1L)); sink(r.save(c)); sink(r.all); sink(r.count); sink(r.delete(1L)); sink(r.ids); sink(r.isEmpty); sink(r.findByEmail("e"))
          sink(r.findByStatus(Status.Active)); sink(r.findByStatus(Status.Active, 1)); sink(r.findByCity("c")); r.clear(); sink(r.exists(1L)); sink(r.replaceAll(Nil))
          sink(r.newest()); sink(r.newest(1)); sink(ar.find(1L)); sink(ar.count)
          val s = new CustomerService(r)
          sink(new CustomerService(r, 10))
          sink(s.repository); sink(s.pageSize); s.pageSize = 1
          sink(s.find(1L)); sink(s.find("n")); sink(s.find("n", Status.Active)); sink(s.page()); sink(s.page(1, 2)); sink(s.save(c)); sink(s.saveAll(c))
          sink(s.delete(1L)); sink(s.rename(1L, "n")); sink(s.activate(1L)); sink(s.search[Any]("q", x => x)); sink(s.bulk[Any](Nil)(x => x)); sink(s.count)
          sink(s.first); sink(s.isEmpty); sink(s.averageCredit); sink(s.countBy()); sink(s.countBy(Status.Closed)); sink(s.statistics()); sink(s.statistics(1L, 2L))
          sink(s.exportAll()); sink(s.exportAll("x")(using ';')); sink(s.importNames("n")); sink(s.cached(1)); sink(s.vip()); sink(s.vip(1.0)); sink(s.byCity("c"))
          sink(s.byCity("c", 1)); sink(s.tagged(Array("t"))); sink(s.scoresOf(1L)); sink(s.archive(Nil)); sink(s.archive(Nil, "r")); sink(s.ledgerFor(c))
          sink(s.ledgerFor(c, "CHF")); sink(s.order(c, line)); sink(s.topScorers()); sink(s.topScorers(1)); sink(s.lookup("e")); sink(s.merge(1L, 2L))
          sink(s.report); sink(s.report(using "en"))
          val au: Audited = c
          sink(au.created); sink(au.version); sink(au.touch(1L)); sink(au.describe())
      @EVENTS@
      """;

  private static final String REACH_EVENTS = """
          sink(Events); sink(Events.all(1L)); sink(Events.latest(Nil))
          val created = Events.Created(1L, 0L)
          sink(Events.Created(1L, 0L, "u", "s"))
          sink(created.id); sink(created.at); sink(created.by); sink(created.source); sink(created.isSystem); sink(created.delayed()); sink(created.delayed(2L))
          sink(created.describe); sink(created.copy(id = 2L)); sink(created.copy(at = 1L)); sink(created.copy(by = "x")); sink(created.copy(source = "x"))
          val renamed = Events.Renamed(1L, 0L, "a", "b")
          sink(Events.Renamed(1L, 0L, "a", "b", Some("r")))
          sink(renamed.id); sink(renamed.at); sink(renamed.from); sink(renamed.to); sink(renamed.reason); sink(renamed.changed); sink(renamed.reversed)
          sink(renamed.copy(id = 2L)); sink(renamed.copy(at = 1L)); sink(renamed.copy(from = "x")); sink(renamed.copy(to = "x")); sink(renamed.copy(reason = None))
          val ev: Events.Event = created
          sink(ev.id); sink(ev.at); sink(ev.describe)
      """;

  private static void write(Path file, String text) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, text, StandardCharsets.UTF_8);
  }
}
