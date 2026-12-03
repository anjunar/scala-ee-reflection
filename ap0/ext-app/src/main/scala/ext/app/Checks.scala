package ext.app

import com.anjunar.scalaee.reflection.*

/** Checks over the extension corpus (first written for the AP0-R prototype, docs/ap0r/prototype.md): the member
  * categories the generated dispatchers do not execute yet, and the persistence-like scenario. One result line per
  * check on standard output, timings on standard error.
  *
  * A refusal (`NotInvocableException`, a member or class that is not described) is an expected outcome and printed as
  * `[refused]`; ADR-026 removed the dynamic backend that executed these categories, and the static backend closes them
  * in later phases (16.6). Scenario (a) runs; scenario (b) needs the class author's opt-in (ADR-027). `--rows <n>` sets
  * the number of rows of the scenario (default 1000).
  */
object Checks:

  private var failed = 0

  def main(args: Array[String]): Unit =
    val rows     = args.sliding(2).collectFirst { case Array("--rows", n) => n.toInt }.getOrElse(1000)
    val registry = Reflection.registry
    println("extension checks (static backend)")

    def cls(name: String): ClassDescriptor[Any] =
      registry.find(name).getOrElse(throw new UnknownTypeException(name + " is not described")).asInstanceOf[ClassDescriptor[Any]]
    def method(d: ClassDescriptor[Any], name: String): Method[Any] = d.methodsNamed(name).head
    def property(d: ClassDescriptor[Any], name: String): Property[Any, Any] =
      d.property(name).getOrElse(throw new NoSuchElementException(d.fullName + " has no property " + name)).asInstanceOf[Property[Any, Any]]

    // 1. Opaque types in signatures
    check("opaque type parameter: Accounts.describe(id: Ids.UserId)") {
      val a = cls("ext.Accounts")
      show(method(a, "describe").invoke(new ext.Accounts, java.lang.Long.valueOf(41L)))
    }
    check("opaque type result: Accounts.next(id: Ids.UserId): Ids.UserId") {
      val a = cls("ext.Accounts")
      show(method(a, "next").invoke(new ext.Accounts, java.lang.Long.valueOf(41L)))
    }
    check("opaque type parameter rejects widening: Accounts.describe with an Int") {
      val a = cls("ext.Accounts")
      show(method(a, "describe").invoke(new ext.Accounts, Integer.valueOf(41)))
    }
    // 2. F-bounded and higher-kinded type parameters
    check("F-bounded type parameter: Ranking.max[A <: Comparable[A]]") {
      show(method(cls("ext.Ranking"), "max").invoke(new ext.Ranking, "pear", "apple"))
    }
    check("higher-kinded type parameter: Ranking.sizeOf[F[_] <: Iterable[?]]") {
      show(method(cls("ext.Ranking"), "sizeOf").invoke(new ext.Ranking, List(1, 2, 3)))
    }
    // 3. Top-level definitions
    check("top-level definitions: ext.TopLevel$package") {
      val o = registry.findObject("ext.TopLevel$package").getOrElse(throw new UnknownTypeException("ext.TopLevel$package is not described")).asInstanceOf[ObjectDescriptor[Any]]
      val shout  = o.methodsNamed("shout").head.invoke(o.instance, "hello")
      val answer = o.property("answer").get.get(o.instance)
      show(shout) + ", answer = " + show(answer)
    }
    // 4. Private and protected members with the author's opt-in
    check("private constructor and private var: Vault") {
      val v      = cls("ext.Vault")
      val vault  = v.constructors.find(_.parameters.size == 2).get.newInstance("s3cr3t", "alice")
      val secret = property(v, "secret")
      val before = secret.get(vault)
      secret.setAny(vault, "changed")
      show(before) + " -> " + show(secret.get(vault)) + "; summary " + show(property(v, "summary").get(vault))
    }
    check("private secondary constructor: Vault()") {
      val v = cls("ext.Vault")
      show(property(v, "summary").get(v.constructors.find(_.parameters.isEmpty).get.newInstance()))
    }
    check("private method and protected method: Vault.reveal, Vault.hint") {
      val v     = cls("ext.Vault")
      val vault = ext.Vault.open("bob")
      show(method(v, "reveal").invoke(vault, 2)) + ", " + show(property(v, "hint").get(vault))
    }
    check("visibility of the members of Vault (Member.visibility)") {
      val v = cls("ext.Vault")
      (v.constructors.map(c => c.toString + " " + c.visibility) ++ v.properties.map(p => p.name + " " + p.visibility) ++
        v.methods.map(m => m.name + " " + m.visibility)).mkString("; ")
    }
    check("generic class with the val form: Box[Any] through its private constructor, var and method") {
      val b     = cls("ext.Box")
      val box   = b.constructors.head.newInstance("first")
      val value = property(b, "value")
      val swap  = method(b, "swap")
      val old   = swap.invoke(box, "second")
      value.setAny(box, Integer.valueOf(3))
      show(old) + " -> " + show(property(b, "peek").get(box)) + "; value " + value.visibility + " writable " + value.isWritable
    }
    check("private val is read-only (never written, JEP 500): Vault.created") {
      val v       = cls("ext.Vault")
      val created = property(v, "created")
      val vault   = ext.Vault.open("carol")
      val value   = created.get(vault)
      show(value) + "; writable " + created.isWritable + "; set -> " + attempt(created.setAny(vault, java.lang.Long.valueOf(8L)))
    }
    // 5. Persistence-like scenario
    check(s"(a) hydrate $rows Order rows through the public primary constructor") {
      val ctor  = cls("ext.Order").primaryConstructor.get
      val data  = table(rows)
      val start = System.nanoTime()
      var sum   = 0.0
      var i     = 0
      while i < data.length do
        val r = data(i)
        sum += ctor.newInstance(r(0), r(1), r(2), r(3)).asInstanceOf[ext.Order].amount
        i += 1
      System.err.println(f"# (a) $rows rows in ${(System.nanoTime() - start) / 1e6}%.2f ms")
      "sum of amounts " + sum + "; first " + ctor.newInstance(data(0)(0), data(0)(1), data(0)(2), data(0)(3))
    }
    check(s"(b) hydrate $rows OrderRecord rows through the private constructor and private var fields") {
      val d      = cls("ext.OrderRecord")
      val ctor   = d.constructors.head
      val fields = Vector("id", "customer", "amount", "paid").map(n => property(d, n))
      val data   = table(rows)
      val start  = System.nanoTime()
      var total  = 0.0
      var i      = 0
      val total0 = property(d, "total")
      while i < data.length do
        val r      = data(i)
        val record = ctor.newInstance()
        var f      = 0
        while f < 4 do
          fields(f).setAny(record, r(f))
          f += 1
        total += total0.get(record).asInstanceOf[Double]
        i += 1
      System.err.println(f"# (b) $rows rows in ${(System.nanoTime() - start) / 1e6}%.2f ms")
      val version = property(d, "version")
      val first   = ctor.newInstance()
      fields.zipWithIndex.foreach((p, f) => p.setAny(first, data(0)(f)))
      "sum of unpaid totals " + total + "; first " + first + "; version writable " + version.isWritable +
        ", set -> " + attempt(version.setAny(first, Integer.valueOf(2)))
    }

    println("RESULT: " + (if failed == 0 then "no unexpected failure" else s"$failed unexpected failures"))
    // A failed check ends the main with an exception: exit code 1 on the JVM, in a native image and on Node.js
    // (System.exit does not exist on Scala.js; docs/platforms/scalajs-core.md, milestone 3).
    if failed > 0 then throw new IllegalStateException(s"$failed checks failed")

  /** Rows as a JDBC driver would deliver them: boxed column values. */
  private def table(rows: Int): Array[Array[Any]] =
    Array.tabulate(rows)(i => Array[Any](java.lang.Long.valueOf(i.toLong), "customer-" + (i % 97), java.lang.Double.valueOf(i * 0.5), java.lang.Boolean.valueOf(i % 3 == 0)))

  private def show(v: Any): String = v match
    case null      => "null"
    case s: String => "\"" + s + "\""
    case other     => other.toString + " (" + other.getClass.getSimpleName + ")"

  private def attempt(body: => Any): String =
    try "ok " + show(body)
    catch case e: Throwable => e.getClass.getSimpleName + ": " + e.getMessage

  /** A refusal by the framework is an expected outcome, not a failure. */
  private def check(label: String)(body: => String): Unit =
    val line =
      try "[ran]     " + label + ": " + body
      catch
        case e: NotInvocableException => "[refused] " + label + ": NotInvocableException: " + e.getMessage
        case e: UnknownTypeException  => "[refused] " + label + ": UnknownTypeException: " + e.getMessage
        case e: ArgumentTypeException => "[refused] " + label + ": ArgumentTypeException: " + e.getMessage
        case e: NoSuchElementException => "[refused] " + label + ": not described: " + e.getMessage
        case e: Throwable =>
          failed += 1
          e.printStackTrace()
          "[FAIL]    " + label + ": " + e
    println(line)
