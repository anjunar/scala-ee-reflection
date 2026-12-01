package spike.app

import spike.pa.PrivateAccess

/** One result line per check on standard output, identical on every platform except where a platform's own
  * semantics differ (stated in the report). Timings go to standard error.
  */
object Checks:

  private var failed = 0

  def run(rows: Int): Int =
    println("Q-10 spike checks, " + Platform.name)

    // Layouts: the accessors' own text, to compare with the generator's view (inspect) and across platforms
    layout("ext.OrderRecord", ext.OrderRecord.derived$PrivateAccess)
    layout("ext.Vault", ext.Vault.derived$PrivateAccess)
    layout("ext.Box[Any]", ext.Box.access)
    layout("ext.Money", summon[PrivateAccess[ext.Money]])
    layout("ext.Meters", ext.Meters.derived$PrivateAccess)
    layout("ext.Outer.Inner", ext.Outer.Inner.derived$PrivateAccess)
    layout("ext.Lonely", ext.Lonely.derived$PrivateAccess)
    layout("ext.Guarded", ext.Guarded.derived$PrivateAccess)
    layout("ext.Base", ext.Base.derived$PrivateAccess)
    layout("ext.Sub", ext.Sub.derived$PrivateAccess)
    layout("ext.Shape", ext.Shape.derived$PrivateAccess)

    // Persistence scenario (a): public constructor through the generated class
    check(s"(a) hydrate $rows Order rows through the public primary constructor") {
      val d     = Registry.find[ext.Order]("ext.Order")
      val data  = Rows.table(rows)
      val start = System.nanoTime()
      var sum   = 0.0
      var i     = 0
      while i < data.length do
        sum += d.metadata.construct(0, data(i)).amount
        i += 1
      System.err.println("# (a) " + rows + " rows in " + (System.nanoTime() - start) / 1000 + " us")
      "sum of amounts " + sum + "; first " + d.construct(0, data(0)(0), data(0)(1), data(0)(2), data(0)(3))
    }

    // Persistence scenario (b): private constructor, private vars, private val, through the generated class
    check(s"(b) hydrate $rows OrderRecord rows through the private constructor and private var fields") {
      val d      = Registry.find[ext.OrderRecord]("ext.OrderRecord")
      val fields = Vector("id", "customer", "amount", "paid")
      val data   = Rows.table(rows)
      val start  = System.nanoTime()
      var total  = 0.0
      var i      = 0
      while i < data.length do
        val r      = data(i)
        val record = d.construct(0)
        var f      = 0
        while f < 4 do
          d.set(fields(f), record, r(f))
          f += 1
        total += d.get("total", record).asInstanceOf[Double]
        i += 1
      System.err.println("# (b) " + rows + " rows in " + (System.nanoTime() - start) / 1000 + " us")
      val first = d.construct(0)
      fields.zipWithIndex.foreach((p, f) => d.set(p, first, data(0)(f)))
      "sum of unpaid totals " + total + "; first " + first + "; version " + d.get("version", first) +
        ", writable " + d.isWritable("version") + ", set -> " + attempt(d.set("version", first, Integer.valueOf(2)))
    }

    // The prototype's Vault rows (docs/ap0r/prototype.md 4.2), through the generated class
    check("private constructor and private var: Vault(secret, owner), secret") {
      val d     = Registry.find[ext.Vault]("ext.Vault")
      val vault = d.construct(0, "s3cret", "alice")
      val before = d.get("secret", vault)
      d.set("secret", vault, "changed")
      show(before) + " -> " + show(d.get("secret", vault)) + "; summary " + show(d.get("summary", vault))
    }
    check("private secondary constructor: Vault()") {
      val d = Registry.find[ext.Vault]("ext.Vault")
      show(d.get("summary", d.construct(1)))
    }
    check("private method and protected member: Vault.reveal, Vault.hint") {
      val d     = Registry.find[ext.Vault]("ext.Vault")
      val vault = ext.Vault.open("bob")
      show(d.invoke(0, vault, 2)) + ", " + show(d.get("hint", vault))
    }
    check("private val is read-only (never written): Vault.created") {
      val d     = Registry.find[ext.Vault]("ext.Vault")
      val vault = ext.Vault.open("carol")
      show(d.get("created", vault)) + "; writable " + d.isWritable("created") + "; set -> " +
        attempt(d.set("created", vault, java.lang.Long.valueOf(8L)))
    }

    // Categories of question 1, through the accessors directly
    check("generic class Box[Any]: private constructor, var, method, bounded generic method, F-bounded method") {
      val a   = ext.Box.access
      val box = a.construct(0, Array[Any]("first"))
      val old = a.invoke(0, box, Array[Any]("second"))
      show(old) + " -> " + show(a.get(0, box)) + "; pick " + show(a.invoke(1, box, Array[Any]("x"))) + "; max -> " +
        attempt(a.invoke(2, box, Array[Any]("a", "b")))
    }
    check("case class Money: private constructor, private val, private parameterless def") {
      val a = summon[PrivateAccess[ext.Money]]
      val m = a.construct(0, Array[Any](java.lang.Long.valueOf(250L), "EUR"))
      show(m.show) + "; cents " + show(a.get(0, m)) + "; doubled " + show(a.get(1, m)) + "; equals " + (m == ext.Money.of(250L, "EUR"))
    }
    check("value class Meters: private underlying val") {
      val a = ext.Meters.derived$PrivateAccess
      show(a.get(0, new ext.Meters(12.5)))
    }
    check("class nested in an object: Outer.Inner") {
      val a = ext.Outer.Inner.derived$PrivateAccess
      val i = a.construct(0, Array[Any](7))
      a.set(0, i, 8)
      show(i.value)
    }
    check("class without a companion in the source: Lonely") {
      val a = ext.Lonely.derived$PrivateAccess
      show(a.construct(0, Array[Any](3)).value)
    }
    check("protected var, protected method, private lazy val: Guarded") {
      val a = ext.Guarded.derived$PrivateAccess
      val g = new ext.Guarded
      a.set(0, g, 5)
      show(a.invoke(0, g, Array[Any](2))) + "; " + show(g.describe) + "; lazy " + show(a.get(1, g))
    }
    check("superclass privates: Sub's accessor has its own only, Base's accessor reads them on a Sub") {
      val s = ext.Sub.derived$PrivateAccess.construct(0, Array.empty[Any])
      s.bump()
      show(ext.Sub.derived$PrivateAccess.get(0, s)) + "; through Base: " + show(ext.Base.derived$PrivateAccess.get(0, s)) +
        ", " + show(ext.Base.derived$PrivateAccess.get(1, s))
    }
    check("abstract class Shape: no constructor, private val read on a subclass instance") {
      val a = ext.Shape.derived$PrivateAccess
      show(a.get(0, new ext.Triangle)) + "; construct -> " + attempt(a.construct(0, Array.empty[Any]))
    }

    println("RESULT: " + (if failed == 0 then "no unexpected failure" else s"$failed unexpected failures"))
    failed

  private def layout(name: String, a: PrivateAccess[?]): Unit = println("layout " + name + ": " + a.layout)

  private def show(v: Any): String = v match
    case null      => "null"
    case s: String => "\"" + s + "\""
    case other     => other.toString

  private def attempt(body: => Any): String =
    try "ok " + show(body)
    catch case e: Throwable => e.getClass.getSimpleName + ": " + e.getMessage

  private def check(label: String)(body: => String): Unit =
    val line =
      try "[ran]     " + label + ": " + body
      catch
        case e: Throwable =>
          failed += 1
          "[FAILED]  " + label + ": " + e.getClass.getName + ": " + e.getMessage
    println(line)
