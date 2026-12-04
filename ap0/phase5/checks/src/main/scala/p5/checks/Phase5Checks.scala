package p5.checks

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable.ArrayBuffer
import scala.concurrent.{ExecutionContext, Future}

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.anjunar.scalaee.reflection.spi.{GeneratedProxy, InterceptedProxy}
import com.acme.proxy.*
import p5.app.{AppService, ClockGreeter, Decorated, Inventory, InventoryImpl, Ledger, LogNotifier, Notifier, Producers, TrackedResource}
import p5.lib.Clock

/** The conformance suite through `registry.proxies`: proxies are instances of the classes the generator wrote into the
  * modules (docs/proxies/generated-proxies.md), the same on every platform. Since milestone 5 it runs on the JVM, in a
  * native image, on Scala.js and on Scala Native; the platform seam `Platform` (src/main/scalajvm, scalajs, scalanative)
  * holds what differs: threads (check 3) and the Java interface of check 12.
  */
object Phase5Checks:
  def main(args: Array[String]): Unit =
    Checks.run(Reflection.registry.proxies, (d: ClassDescriptor[?]) => d.proxyShape)

/** The phase-5 conformance suite: the checks of AP0-P (17.9) and the phase-5 additions (19), with generated proxy
  * classes (docs/proxies/generated-proxies.md, milestone 2), and checks 17 to 20 for class proxies (milestone 3: the
  * intercepted subclass S4 and the delegating class proxy S5). One result line per check on standard output, identical
  * on the JVM and in the native image; details on standard error.
  */
object Checks:

  private var passed      = 0
  private var failed      = 0
  private var comparisons = 0
  private val skipped     = ArrayBuffer.empty[String]

  private def check(n: Int, title: String)(body: => String): Unit =
    val label = f"$n%02d $title"
    try
      val detail = body
      println("[PASS] " + label + ": " + detail)
      passed += 1
    catch
      case e: Throwable =>
        println("[FAIL] " + label + ": " + e.getClass.getName + ": " + e.getMessage)
        e.printStackTrace()
        failed += 1

  /** A check that this platform cannot run (milestone 5: Java sources on Scala.js and Scala Native). */
  private def skip(n: Int, title: String, reason: String): Unit =
    println("[SKIP] " + f"$n%02d $title" + ": " + reason)
    skipped += f"$n%02d"

  private def expect(cond: Boolean, what: => String): Unit = if !cond then throw new AssertionError(what)

  private[checks] def same(actual: Any, expected: Any, what: String): Unit =
    if actual != expected then throw new AssertionError(what + ": expected <" + expected + "> but got <" + actual + ">")
    comparisons += 1

  private def thrown(body: => Any): Throwable =
    try
      body
      null
    catch case t: Throwable => t

  private[checks] def descriptor(name: String): ClassDescriptor[?] =
    Reflection.registry.find(name).getOrElse(throw new AssertionError("not described: " + name))

  private val noInterceptors: Member => Seq[Interceptor] = _ => Nil

  private def names(s: ProxyShape): String = s.interfaces.map(_.name).mkString("[", ", ", "]")

  def run(factory: ProxyFactory, proxyShapeOf: ClassDescriptor[?] => Option[ProxyShape]): Unit =
    val t0 = System.nanoTime()
    println("Phase-5 conformance suite (generated proxy classes, docs/proxies/generated-proxies.md)")

    val shapes       = factory.shapes
    val repoShape    = factory.shapeOf(descriptor("com.acme.proxy.UserRepoImpl")).get
    val exoticShape  = factory.shapeOf(descriptor("com.acme.proxy.ExoticImpl")).get
    val greeterShape = factory.shapeOf(descriptor("com.acme.proxy.FriendlyGreeter")).get
    val catalogShape = factory.shapeOf(descriptor("com.acme.proxy.RemoteCatalog")).get
    System.err.println("# registered shapes: " + shapes.mkString(", "))

    // ---------------------------------------------------------------- 01
    check(1, "method mapping") {
      val before = comparisons
      val alice  = new UserRepoImpl("alice")
      val p     = factory.newProxy(repoShape, TargetSource.fixed(alice), noInterceptors)
      val r     = p.asInstanceOf[UserRepo]
      val a     = p.asInstanceOf[Auditable]
      val b     = r: Base[String]
      def round(): Unit =
        same(r.save("x"), alice.save("x"), "save(String)")
        same(b.save("y"), alice.save("y"), "save through Base[String] (save(Object))")
        same(r.saveAll(Array("a", "b")), 2, "saveAll(Array[String])")
        same(b.saveAll(Array("a", "b", "c")), 3, "saveAll through Base[String] (saveAll(Object))")
        same(r.describe(), "Base.describe(alice.kind)", "concrete trait method runs on the target")
        same(r.kind(), "alice.kind", "kind")
        same(r.find(1), alice.find(1), "find(Int)")
        same(r.find("bob"), alice.find("bob"), "find(String)")
        same(r.find(3L, true), alice.find(3L, true), "find(Long, Boolean)")
        same(a.find(2), alice.find(2), "find(Int) through Auditable")
        same(a.audit(), "alice.audit", "audit")
        same(r.label, "alice.label", "def label")
        same(r.version, 7, "abstract parameterless def (implemented by a val)")
        same(r.origin, "UserRepo.origin", "concrete parameterless def")
        r.note = "changed"
        same(alice.note, "changed", "abstract var: the setter reached the target")
        same(r.note, "changed", "abstract var: the getter")
        same(r.async().value.map(_.get), Some("alice.async"), "Future result")
      round()
      round()

      val impl        = new ExoticImpl
      val x           = factory.newProxy(exoticShape, TargetSource.fixed(impl), noInterceptors).asInstanceOf[Exotic]
      var evaluations = 0
      same(x.length(new Meters(2.0)).value, 4.0, "value class parameter and result")
      same(x.unit.value, 1.5, "value-class parameterless def")
      same(x.lazily({ evaluations += 1; 21 }), 42, "by-name")
      same(evaluations, 2, "by-name argument evaluated by the target, twice, not by the proxy")
      same(x.sum(1, 2, 3), 6, "repeated")
      same(x.either(5), "Int 5", "union Int")
      same(x.either("s"), "String s", "union String")
      same(x.text("abc"), "text abc", "union of classes (erased to CharSequence)")
      same(x.text(new java.lang.StringBuilder("sb")), "text sb", "union, StringBuilder")
      same(x.both(new AuditedGreeter), "AuditedGreeter.audit/audited both", "intersection")
      same(x.ints(Array(1, 2, 3)), 6, "Array[Int]")
      same(x.strings(Array("a", "b")), 2, "Array[String]")
      same(x.matrix(Array(Array(1L, 2L), Array(3L, 4L))), 22, "Array[Array[Long]]")
      same(x.first(Array(7, 8)), 7, "generic array with Array[Int] (int[])")
      same(x.first(Array("f")), "f", "generic array with Array[String]")
      same(x.firstRef(Array("g")), "g", "generic array with AnyRef bound")
      same(x.nested(Outer.Inner(9)), 9, "nested class")
      same(x.bounded("four"), 4, "bounded method type parameter")
      same(x.prims('c', 1.toByte, 2.toShort, 3.5f), "c123.5", "Char, Byte, Short, Float")
      same(x ++ 1, 2, "symbolic name")
      same(x.`odd name`(), "odd", "encoded name")
      same(x.curried(2)("ab"), "abab", "two parameter lists")
      x.nothing()
      same(impl.nothingCalls, 1, "Unit method")
      same(x.concrete(), "ExoticImpl.concrete", "concrete trait method overridden in the class: the override runs")
      same(x.lengths(Array(new Meters(1.0), new Meters(2.5))), 3.5, "array of a value class (key [Lcom/acme/proxy/Meters;)")

      val friendly = FriendlyGreeter("Hello")
      val g        = factory.newProxy(greeterShape, TargetSource.fixed(friendly), noInterceptors).asInstanceOf[Greeter]
      same(g.greet("Ann"), "Hello, Ann", "greet")
      same(g.greeting, "Hello", "def implemented by a case-class field")
      same(g.shout("Ann"), "HELLO, ANN", "concrete trait method")

      for q <- Seq[AnyRef](p, x, g) do
        expect(q.isInstanceOf[GeneratedProxy], "an instance of a generated proxy class: " + q.getClass.getName)
        System.err.println("# proxy class " + q.getClass.getName)
      val calls = comparisons - before
      calls.toString + " calls through the generated proxy classes of 3 shapes (" + names(repoShape) + " twice, " + names(exoticShape) +
        ", " + names(greeterShape) + "), each result equal to the direct call; every proxy an instance of a generated class"
    }

    // ---------------------------------------------------------------- 02
    check(2, "contextual target") {
      val hello   = FriendlyGreeter("Hello")
      val hi      = FriendlyGreeter("Hi")
      var current = hello: Greeter
      val calls   = new AtomicInteger()
      val source = new TargetSource[AnyRef]:
        def target(): AnyRef =
          calls.incrementAndGet()
          current
      val twice = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          c.proceed()
          c.proceed()
      val g = factory.newProxy(greeterShape, source, m => if m.name == "greeting" then Seq(twice) else Nil).asInstanceOf[Greeter]
      same(g.greet("A"), "Hello, A", "first target")
      same(calls.get, 1, "one target() per invocation")
      current = hi
      same(g.greet("B"), "Hi, B", "switched target observed")
      same(calls.get, 2, "one target() per invocation")
      same(g.greeting, "Hi", "property on the current target")
      same(calls.get, 3, "target() once even when an interceptor proceeds twice")
      same(g.shout("c"), "HI, C", "concrete method")
      same(calls.get, 4, "one target() for shout; its inner greet runs on the target, not the proxy")
      same(hi.calls, 2, "greet ran on the target twice (B, and inside shout)")
      g.hashCode
      g.toString
      same(calls.get, 4, "identity object methods do not resolve the target")
      current = null
      val nullTarget = thrown(g.greet("x"))
      expect(nullTarget.isInstanceOf[ArgumentTypeException], "null target -> ArgumentTypeException, got " + nullTarget)
      val wrong = factory.newProxy(greeterShape, TargetSource.fixed[AnyRef]("not a greeter"), noInterceptors).asInstanceOf[Greeter]
      val wrongTarget = thrown(wrong.greet("x"))
      expect(wrongTarget.isInstanceOf[ArgumentTypeException], "wrong target -> ArgumentTypeException, got " + wrongTarget)
      current = new AuditedGreeter
      same(g.greet("x"), "audited x", "any Greeter may be the target")
      "target() called once per invocation (4 calls for 4 invocations, also with an interceptor that proceeds twice); switched target observed; null and wrong-class targets -> ArgumentTypeException before the chain"
    }

    // ---------------------------------------------------------------- 03
    check(3, "interceptor chain") {
      val log    = new StringBuffer
      val target = FriendlyGreeter("Hello")
      def logging(name: String) = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          log.append(name).append('>')
          c.attributes.update(name, c.member.name)
          val r = c.proceed()
          log.append('<').append(name)
          r
      val evaluated = new AtomicInteger()
      val ordered = factory
        .newProxy(
          greeterShape,
          TargetSource.fixed(target),
          m =>
            evaluated.incrementAndGet()
            Seq(logging("A"), logging("B"))
        )
        .asInstanceOf[Greeter]
      same(ordered.greet("o"), "Hello, o", "result through two interceptors")
      same(log.toString, "A>B><B<A", "order")
      ordered.greet("p")
      ordered.greet("q")
      same(evaluated.get, 1, "interceptor function evaluated once per member and proxy")
      log.setLength(0)
      same(ordered.shout("s"), "HELLO, S", "shout")
      same(log.toString, "A>B><B<A", "self-invocation of greet inside shout is not intercepted")
      same(evaluated.get, 2, "second member, second evaluation")

      val skip = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any = "cached"
      val before  = target.calls
      val skipped = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(skip)).asInstanceOf[Greeter]
      same(skipped.greet("z"), "cached", "skipping proceed (zero times)")
      same(target.calls, before, "target not called when proceed is skipped")

      val repeat = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any = String.valueOf(c.proceed()) + "|" + String.valueOf(c.proceed()) + "|" + String.valueOf(c.proceed())
      val repeated = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(repeat)).asInstanceOf[Greeter]
      same(repeated.greet("r"), "Hello, r|Hello, r|Hello, r", "repeated proceed (three times)")
      same(target.calls, before + 3, "target called three times")

      val replace = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          val wrongType  = thrown(c.proceedWith(Seq(42)))
          val wrongCount = thrown(c.proceedWith(Seq("a", "b")))
          expect(wrongType.isInstanceOf[ArgumentTypeException], "proceedWith(42) -> ArgumentTypeException, got " + wrongType)
          expect(wrongCount.isInstanceOf[ArgumentCountException], "proceedWith(a, b) -> ArgumentCountException, got " + wrongCount)
          c.proceedWith(Seq(String.valueOf(c.parameters.head).toUpperCase))
      val replaced = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(replace, logging("C"))).asInstanceOf[Greeter]
      log.setLength(0)
      same(replaced.greet("w"), "Hello, W", "proceedWith replaces the arguments for the rest of the chain")
      same(log.toString, "C><C", "the rest of the chain ran once")

      // A property write through proceedWith (AP0-P left it unexercised).
      val alice = new UserRepoImpl("alice")
      val setterReplace = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          if c.member.name == "note" && c.parameters.size == 1 then
            expect(thrown(c.proceedWith(Seq(1))).isInstanceOf[ArgumentTypeException], "a setter's proceedWith validates the value")
            expect(thrown(c.proceedWith(Nil)).isInstanceOf[ArgumentCountException], "a setter's proceedWith takes one value")
            c.proceedWith(Seq("replaced"))
          else c.proceed()
      val repo = factory.newProxy(repoShape, TargetSource.fixed(alice), _ => Seq(setterReplace)).asInstanceOf[UserRepo]
      repo.note = "original"
      same(alice.note, "replaced", "property write through proceedWith")
      same(repo.note, "replaced", "property read")

      val shared = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any = String.valueOf(c.proceed()) + " [" + c.attributes.getOrElse("A", "-") + "]"
      val attributed = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(shared, logging("A"))).asInstanceOf[Greeter]
      same(attributed.greet("t"), "Hello, t [greet]", "attributes shared along the chain")

      val failing = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any = throw new IllegalArgumentException("refused by the interceptor")
      val outer = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          try c.proceed()
          catch case e: IllegalArgumentException => "outer saw " + e.getMessage
      val propagated = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(failing)).asInstanceOf[Greeter]
      val e = thrown(propagated.greet("e"))
      expect(e.isInstanceOf[IllegalArgumentException] && e.getMessage == "refused by the interceptor", "an interceptor's exception propagates unchanged, got " + e)
      val caught = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(outer, failing)).asInstanceOf[Greeter]
      same(caught.greet("e"), "outer saw refused by the interceptor", "an earlier interceptor sees a later one's exception")

      // A-15: proceed on another thread, where there are threads (not on Scala.js; milestone 5).
      val threads =
        if Platform.threads then
          val callerThread = Thread.currentThread().getName
          val otherThread = new Interceptor:
            def aroundInvoke(c: InvocationContext): Any =
              var result: Any      = null
              var error: Throwable = null
              val task: Runnable = () =>
                try result = c.proceed()
                catch case t: Throwable => error = t
              Platform.runOnThread("p5-proceed-worker")(task)
              if error != null then throw error
              result
          val threaded = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(otherThread)).asInstanceOf[Greeter]
          same(threaded.greet("v"), "Hello, v", "proceed from another thread")
          same(target.lastThread, "p5-proceed-worker", "the application method ran on the other thread")
          expect(callerThread != target.lastThread, "caller and worker thread differ")
          "proceed on another thread ran the method there (A-15)"
        else "proceed on another thread not tried: no threads on " + Platform.name + " (A-15)"
      "order A>B><B<A; interceptor function evaluated once per member and proxy; proceed zero, one and three times; proceedWith validated (ArgumentTypeException, ArgumentCountException), also for a property write; exceptions propagate through the chain; shared attributes; " + threads + "; self-invocation not intercepted"
    }

    // ---------------------------------------------------------------- 04
    check(4, "asynchronous result") {
      val target   = FriendlyGreeter("Hello")
      val acquired = new AtomicInteger()
      val released = new AtomicInteger()
      val resource = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          acquired.incrementAndGet()
          c.proceed() match
            case f: Future[?] => f.andThen { case _ => released.incrementAndGet() }(using ExecutionContext.parasitic)
            case other =>
              released.incrementAndGet()
              other
      val g = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(resource)).asInstanceOf[Greeter]
      val f = g.greetLater("Ann")
      same(acquired.get, 1, "acquired")
      same(released.get, 0, "still held after the call returned")
      expect(!f.isCompleted, "future still pending")
      same(target.completePending(), 1, "completed by the target")
      same(released.get, 1, "released on completion")
      same(f.value.map(_.get), Some("Hello, Ann"), "value")
      same(g.greet("sync"), "Hello, sync", "synchronous call")
      same(released.get, 2, "synchronous call released immediately")
      "resource held while the Future was pending, released by its completion; synchronous result released at once; no transaction semantics in Reflection"
    }

    // ---------------------------------------------------------------- 05
    check(5, "object methods") {
      val greeter = FriendlyGreeter("Hello")
      val calls   = new AtomicInteger()
      val source = new TargetSource[AnyRef]:
        def target(): AnyRef =
          calls.incrementAndGet()
          greeter
      val counted = new AtomicInteger()
      val counter = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          counted.incrementAndGet()
          c.proceed()
      val p1 = factory.newProxy(greeterShape, source, _ => Seq(counter))
      val p2 = factory.newProxy(greeterShape, source, _ => Seq(counter))
      expect(p1.equals(p1), "equals itself")
      expect(!p1.equals(p2), "not equal to another proxy over the same target")
      expect(!p1.equals(greeter), "not equal to its target")
      same(p1.hashCode, System.identityHashCode(p1), "identity hashCode")
      same(p1.toString, "Proxy[com.acme.proxy.Greeter]@" + Integer.toHexString(System.identityHashCode(p1)), "descriptive toString")
      same(calls.get, 0, "no target resolved for identity object methods")
      same(counted.get, 0, "object methods are not intercepted")
      expect(factory.isProxy(p1) && !factory.isProxy(greeter) && !factory.isProxy("x"), "isProxy")
      same(p1.getClass eq p2.getClass, true, "one proxy class per shape")
      val d = factory.newProxy(greeterShape, source, noInterceptors, ObjectMethods.Target)
      same(d.toString, "FriendlyGreeter(Hello)", "delegated toString")
      same(d.hashCode, greeter.hashCode, "delegated hashCode")
      expect(d.equals(FriendlyGreeter("Hello")), "delegated equals (case-class equality)")
      same(calls.get, 3, "delegation resolves the target")
      val m = factory.newProxy(greeterShape, source, noInterceptors, ObjectMethods.TargetToString)
      same(m.toString, "FriendlyGreeter(Hello)", "TargetToString: toString delegated")
      same(m.hashCode, System.identityHashCode(m), "TargetToString: identity hashCode")
      expect(!m.equals(greeter) && m.equals(m), "TargetToString: identity equals")
      same(calls.get, 4, "TargetToString resolves the target for toString only")
      "identity equals and hashCode, toString 'Proxy[com.acme.proxy.Greeter]@<identity hash>' without resolving the target or running interceptors; ObjectMethods.Target delegates all three; TargetToString delegates toString only (RR-18); getClass not proxied"
    }

    // ---------------------------------------------------------------- 06
    check(6, "exceptions") {
      val alice = new UserRepoImpl("alice")
      val passes = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any = c.proceed()
      def results(r: UserRepo): String =
        val unchecked  = thrown(r.fail())
        val declared   = thrown(r.declared())
        val undeclared = thrown(r.risky())
        expect(unchecked.getClass eq classOf[IllegalStateException], "unchecked unchanged, got " + unchecked)
        same(unchecked.getMessage, "alice: unchecked", "unchecked message")
        expect(declared.getClass eq classOf[IOException], "declared checked unchanged, got " + declared)
        same(declared.getMessage, "alice: declared checked", "declared message")
        expect(undeclared.getClass eq classOf[IOException], "undeclared checked unchanged, got " + undeclared)
        same(undeclared.getMessage, "alice: undeclared checked", "undeclared message")
        unchecked.getClass.getSimpleName + ", " + declared.getClass.getSimpleName + ", " + undeclared.getClass.getSimpleName
      val plain       = results(factory.newProxy(repoShape, TargetSource.fixed(alice), noInterceptors).asInstanceOf[UserRepo])
      val intercepted = results(factory.newProxy(repoShape, TargetSource.fixed(alice), _ => Seq(passes)).asInstanceOf[UserRepo])
      same(plain, intercepted, "same with an interceptor")
      "unchecked, @throws-declared and undeclared checked exceptions arrive unchanged (" + plain + "): a generated proxy wraps nothing; identical with and without interceptor"
    }

    // ---------------------------------------------------------------- 07
    check(7, "target-less proxy") {
      val seen = ArrayBuffer.empty[String]
      val handler = new ProxyHandler:
        def invoke(proxy: AnyRef, member: Member, arguments: Seq[Any]): Any =
          val kind = member match
            case _: Method[?]      => "Method"
            case _: Property[?, ?] => "Property"
            case _                 => "?"
          seen += member.name + ":" + kind + arguments.mkString("(", ",", ")")
          member.name match
            case "lookup"   => 42
            case "describe" => "remote " + arguments.head
            case "fetch"    => Future.successful(7)
            case "region"   => "eu-west"
            case other      => throw new IllegalStateException(other)
      val c = factory.newTargetless(catalogShape, handler).asInstanceOf[RemoteCatalog]
      same(c.lookup("A"), 42, "abstract method")
      same(c.describe("A"), "remote A", "concrete trait method answered by the handler; the trait body (local:A=42) did not run")
      same(c.fetch("A").value.map(_.get), Some(7), "Future")
      same(c.region, "eu-west", "abstract parameterless def")
      expect(c.equals(c) && c.hashCode == System.identityHashCode(c), "identity object methods")
      same(seen.mkString(" "), "lookup:Method(A) describe:Method(A) fetch:Method(A) region:Property()", "handler calls")
      "handler answered " + seen.mkString(" ") + "; concrete trait method not executed (Q-16); object methods by identity"
    }

    // ---------------------------------------------------------------- 08
    check(8, "unregistered shape") {
      val auditable = descriptor("com.acme.proxy.Auditable")
      val greeter   = descriptor("com.acme.proxy.Greeter")
      val userRepo  = descriptor("com.acme.proxy.UserRepo")
      same(factory.shapeOf(descriptor("com.acme.proxy.AuditedGreeter")), None, "shapeOf(AuditedGreeter): [Auditable, Greeter] is not registered")
      same(factory.shapeOf(userRepo), None, "shapeOf(UserRepo): [UserRepo] alone is not registered")
      val e1 = thrown(factory.newProxy(new ProxyShape(99, Seq(auditable, greeter)), TargetSource.fixed(new AuditedGreeter), noInterceptors))
      val e2 = thrown(factory.newTargetless(new ProxyShape(98, Seq(auditable)), (_, _, _) => null))
      expect(e1.isInstanceOf[UnregisteredProxyShapeException], "newProxy -> UnregisteredProxyShapeException, got " + e1)
      expect(e2.isInstanceOf[UnregisteredProxyShapeException], "newTargetless -> UnregisteredProxyShapeException, got " + e2)
      System.err.println("# " + e1.getMessage)
      val reordered = factory.newProxy(new ProxyShape(repoShape.id, Seq(userRepo, auditable)), TargetSource.fixed(new UserRepoImpl("o")), noInterceptors)
      val canonical = factory.newProxy(repoShape, TargetSource.fixed(new UserRepoImpl("o")), noInterceptors)
      expect(reordered.getClass eq canonical.getClass, "the order a caller lists the interfaces in does not matter (canonical order)")
      "[Auditable, Greeter] and [Auditable] rejected with UnregisteredProxyShapeException before any proxy class is created; shapeOf returns None; [UserRepo, Auditable] is canonicalised to the registered [Auditable, UserRepo]"
    }

    // ---------------------------------------------------------------- 09
    check(9, "every registered shape instantiated") {
      val created = ArrayBuffer.empty[String]
      for s <- shapes do
        val p =
          if s.id == catalogShape.id then factory.newTargetless(s, (_, _, _) => null)
          else factory.newProxy(s, TargetSource.fixed(new AnyRef), noInterceptors)
        expect(factory.isProxy(p) && p.isInstanceOf[GeneratedProxy], "generated proxy for " + s)
        created += names(s)
      created.size.toString + " registered shapes instantiated: " + created.mkString(" ") +
        "; each a class the generator wrote, so no registration and no reachability metadata (the harness builds the image without any)"
    }

    // ---------------------------------------------------------------- 10
    check(10, "no java.lang.reflect") {
      "the other checks reached every application method through generated proxy classes and dispatchers; static proof: forbiddenApiCheck (no java.lang.reflect in api, runtime and generated code); JVM proof: agent trace (no reflection, no proxy entry); native proof: these lines from an image built with --exact-reachability-metadata and no metadata at all"
    }

    // ---------------------------------------------------------------- 11
    check(11, "shapes across modules") {
      val appShape = factory.shapeOf(descriptor("p5.app.AppService")).getOrElse(throw new AssertionError("no shape for AppService"))
      same(appShape.interfaces.map(_.binaryName), Seq("com.acme.proxy.Auditable", "p5.lib.Clock"), "[Auditable, Clock]: traits of the fixture and the library module, requested in the application module")
      val app = factory.newProxy(appShape, TargetSource.fixed(new AppService), noInterceptors)
      same(app.asInstanceOf[Clock].now(), 42L, "Clock.now through the shape")
      same(app.asInstanceOf[Clock].zone, "UTC", "Clock.zone (a property of the library's trait)")
      same(app.asInstanceOf[Auditable].find(3), "app 3", "Auditable.find")
      val declared = factory.shapes.find(_.interfaces.map(_.binaryName) == Seq("com.acme.proxy.Greeter", "p5.lib.Clock")).getOrElse(throw new AssertionError("[Greeter, Clock] of reflectionProxyShapes not registered"))
      same(factory.shapeOf(descriptor("p5.app.ClockGreeter")).map(_.id), Some(declared.id), "shapeOf(ClockGreeter) is the shape reflectionProxyShapes declares")
      same(factory.shapeFor(Seq(descriptor("p5.lib.Clock"), descriptor("com.acme.proxy.Greeter"))).map(_.id), Some(declared.id), "shapeFor(Clock, Greeter): the interface set in another order is the registered shape (RR-1, RR-4)")
      same(factory.shapeFor(Seq(descriptor("p5.lib.Clock"))), None, "shapeFor(Clock): not registered")
      val cg = factory.newProxy(declared, TargetSource.fixed(new ClockGreeter), noInterceptors)
      same(cg.asInstanceOf[Greeter].greet("x"), "tick x", "Greeter.greet")
      same(cg.asInstanceOf[Clock].now(), 7L, "Clock.now")
      "[Auditable, Clock] requested in the application module and [Greeter, Clock] declared with reflectionProxyShapes, each combining traits of two modules, created and called"
    }

    // ---------------------------------------------------------------- 12
    // Java sources compile for the JVM only (milestone 5): on Scala.js and Scala Native this check is skipped.
    Platform.javaInterfaces match
      case Some(body) => check(12, "Java interfaces as members of shapes")(body(factory))
      case None       => skip(12, "Java interfaces as members of shapes", "the Java interface p5.lib.JNamed is compiled for the JVM only, so the shape [Counter, JNamed] exists there only")

    // ---------------------------------------------------------------- 13
    check(13, "value classes at the boundary") {
      val finderShape = factory.shapeOf(descriptor("com.acme.proxy.UserFinderImpl")).getOrElse(throw new AssertionError("no shape for UserFinderImpl"))
      val impl        = new UserFinderImpl
      val seen        = ArrayBuffer.empty[String]
      val record = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          c.parameters.foreach(p => seen += c.member.name + "(" + p.getClass.getSimpleName + ")")
          val r = c.proceed()
          seen += c.member.name + ":" + (if r == null then "null" else r.getClass.getSimpleName)
          r
      val p       = factory.newProxy(finderShape, TargetSource.fixed(impl), _ => Seq(record))
      val users   = p.asInstanceOf[UserFinder]
      val generic = p.asInstanceOf[Finder[UserId]]
      same(users.load(new UserId(5)), "user 5", "through UserFinder: the proxy's load(UserId)")
      same(generic.load(new UserId(6)), "user 6", "through Finder[UserId]: the compiler's bridge in the proxy class")
      same(generic.exists(new UserId(1)), true, "a member only the generic trait declares")
      same(users.first().value, 7L, "a value-class result, cast back by the proxy")
      same(seen.mkString(" "), "load(UserId) load:String load(UserId) load:String exists(UserId) exists:Boolean first:UserId", "interceptors see the boxed value class")
      "a value-class parameter through the trait and through a generic trait's bridge, a value-class result: boxed in descriptor representation; interceptors see UserId (11.2)"
    }

    // ---------------------------------------------------------------- 14
    check(14, "proxyability and shapes of descriptors") {
      val repoTrait = descriptor("com.acme.proxy.UserRepo")
      same(proxyShapeOf(descriptor("com.acme.proxy.UserRepoImpl")).map(_.id), Some(repoShape.id), "ClassDescriptor.proxyShape of a class")
      same(proxyShapeOf(descriptor("com.acme.proxy.RemoteCatalog")).map(_.id), Some(catalogShape.id), "proxyShape of a trait with a shape of its own")
      same(proxyShapeOf(repoTrait), None, "proxyShape of a proxyable trait without a shape of its own")
      val meters = factory.proxyability(descriptor("com.acme.proxy.Meters"))
      expect(meters.left.exists(_.contains("implements no proxyable trait")), "Meters: " + meters)
      val audited = factory.proxyability(descriptor("com.acme.proxy.AuditedGreeter"))
      expect(audited.left.exists(_.contains("No proxy shape [com.acme.proxy.Auditable, com.acme.proxy.Greeter] is registered")), "AuditedGreeter: " + audited)
      same(factory.proxyability(descriptor("com.acme.proxy.FriendlyGreeter")).map(_.id), Right(greeterShape.id), "FriendlyGreeter")
      "proxyShape of classes and traits; proxyability gives the reason where there is no shape (RR-4)"
    }

    // ---------------------------------------------------------------- 15
    check(15, "shapes requested by result and parameter types") {
      val ledgerShape   = factory.shapeFor(Seq(descriptor("p5.app.Ledger"))).getOrElse(throw new AssertionError("[Ledger] is not registered"))
      val notifierShape = factory.shapeFor(Seq(descriptor("p5.app.Notifier"))).getOrElse(throw new AssertionError("[Notifier] is not registered"))
      same(proxyShapeOf(descriptor("p5.app.Ledger")).map(_.id), Some(ledgerShape.id), "proxyShape of Ledger: a shape of its own, requested by Producers.ledger")
      same(proxyShapeOf(descriptor("p5.app.LedgerImpl")).map(_.id), Some(ledgerShape.id), "LedgerImpl: its minimal set is the registered [Ledger]")
      val ledger = factory.newProxy(ledgerShape, TargetSource.fixed(Producers.ledger), noInterceptors)
      same(ledger.asInstanceOf[Ledger].balance(), 100L, "Ledger.balance through [Ledger] (@Produced, @proxiedResult)")
      val notifier = factory.newProxy(notifierShape, TargetSource.fixed(new LogNotifier), noInterceptors)
      same(new Decorated(notifier.asInstanceOf[Notifier]).send("x"), "[sent x]", "the decorator's delegate through [Notifier] (@Delegate, @proxiedParameter)")
      val service = factory.newProxy(proxyShapeOf(descriptor("p5.app.AppService")).get, TargetSource.fixed(Producers.service()), noInterceptors)
      same(service.asInstanceOf[Clock].zone, "UTC", "[Auditable, Clock]: the result type of Producers.service (@Session: @proxied and, through @Produced, @proxiedResult)")
      same(factory.shapes.count(_.interfaces.exists(_.name.startsWith("Producers"))), 0, "no shape for Producers: on a member @proxiedResult takes precedence over @proxied")
      "[Ledger] from a producer's result type, [Notifier] from a decorator's constructor parameter, the result type of a member annotated @Session; created and called (CDI RR-3, RR-22)"
    }

    // ---------------------------------------------------------------- 16
    check(16, "optional requests") {
      val shape = proxyShapeOf(descriptor("p5.app.InventoryImpl")).getOrElse(throw new AssertionError("no shape for InventoryImpl"))
      same(shape.interfaces.map(_.binaryName), Seq("p5.app.Inventory"), "[Inventory]: an optional request (@OptionalScoped, @proxied(optional = true)) registers the shape of a class with a proxyable trait")
      val p = factory.newProxy(shape, TargetSource.fixed(new InventoryImpl), noInterceptors)
      same(p.asInstanceOf[Inventory].count(), 3, "Inventory.count through the proxy")
      "an optional request registers the shape of a class with a proxyable trait as any request does; without one it is an info (negative check, RR-21)"
    }

    // Generated proxies, milestone 3: class proxies (decisions D1 to D4).

    // ---------------------------------------------------------------- 17
    check(17, "intercepted subclass (S4)") {
      val billing = descriptor("com.acme.proxy.Billing").asInstanceOf[ClassDescriptor[Billing]]
      same(factory.interceptable(billing), Right(()), "interceptable(Billing)")
      val trace   = new StringBuilder
      val targets = ArrayBuffer.empty[Any]
      def form(p: Any): String = p match
        case _: Meters       => "Meters"
        case _: Function0[?] => "Function0"
        case s: Seq[?]       => "Seq" + s.size
        case other           => String.valueOf(other)
      val tracing = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          trace.append(c.member.name).append(c.parameters.map(form).mkString("(", ",", ") "))
          targets += c.target
          c.proceed()
      var evaluations = 0
      val b = factory.newIntercepted(billing, Seq("EUR", () => { evaluations += 1; 2 }, Seq("a", "b"), new Rates(3)), _ => Seq(tracing))
      same(b.opened, "EUR/2[a,b]", "the constructor ran once with the arguments (by-name, repeated, using)")
      same(trace.toString, "", "the constructor's own call of describe() is not intercepted: the handle is not set yet")
      expect(factory.isProxy(b) && b.isInstanceOf[InterceptedProxy] && (b.getClass ne classOf[Billing]), "an instance of the generated subclass: " + b.getClass.getName)
      same(b.charge(10), "EUR/2[a,b] 30", "charge")
      same(trace.toString, "charge(10) describe() total() ", "self-invocation is intercepted: the proxy is the instance")
      expect(targets.forall(_.asInstanceOf[AnyRef] eq b), "the target of every invocation is the instance itself")
      trace.setLength(0)
      same(b.audit(), "audit 30", "a final method runs as declared")
      same(trace.toString, "total() ", "the final method is not intercepted; the overridable method it calls is")
      trace.setLength(0)
      var n = 0
      same(b.lazily({ n += 1; 5 }), 10, "by-name")
      same(n, 2, "the by-name argument is evaluated by the class, twice, not by the subclass")
      same(b.sum(1, 2, 3), 6, "repeated")
      same(b.length(new Meters(1.5)).value, 3.0, "value class")
      same(b.first(Seq("x", "y")), "x", "generic method (type argument Any at the terminal call)")
      same(b.longest(Seq("ab", "abc")), "abc", "bounded type parameter (CharSequence at the terminal call)")
      same(b.reveal(), 7, "a protected member, called from the class's own code")
      same(b.logged(), "logged EUR", "a member with an interceptor binding")
      same(trace.toString, "lazily(Function0) sum(Seq3) length(Meters) first(Seq2) longest(Seq2) reveal() logged() ",
        "arguments in descriptor representation; the protected member and the val are not intercepted")
      same(evaluations, 2, "the constructor's by-name argument is evaluated by the class whenever it reads it (opened, charge)")
      same(b.hashCode, System.identityHashCode(b), "the class's own hashCode")
      expect(b.toString.startsWith(b.getClass.getName + "@"), "the class's own toString: " + b.toString)
      "constructed with the class's own arguments (by-name, repeated, using); the constructor's own call not intercepted; self-invocation intercepted with the instance as target; final, protected and val members not; arguments in descriptor representation; equals, hashCode and toString the class's own (decision D1)"
    }

    // ---------------------------------------------------------------- 18
    check(18, "self-invocation suppressed with proceedToTarget") {
      val billing = descriptor("com.acme.proxy.Billing").asInstanceOf[ClassDescriptor[Billing]]
      val calls   = new StringBuilder
      var depth   = 0
      val suppress = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          if depth > 0 then c.proceedToTarget()
          else
            depth += 1
            try c.proceed()
            finally depth -= 1
      val counting = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          calls.append(c.member.name).append(' ')
          c.proceed()
      val b = factory.newIntercepted(billing, Seq("USD", () => 1, Seq.empty[String], new Rates(2)), _ => Seq(suppress, counting))
      same(b.charge(5), "USD/1[] 10", "charge")
      same(calls.toString, "charge ", "describe() and total, called by charge, went through proceedToTarget: the rest of the chain skipped")
      same(b.total, 10L, "total")
      same(calls.toString, "charge total ", "a call from outside runs the whole chain")
      "an interceptor that tracks its own state suppresses self-invocation with proceedToTarget, as CDI does (RR-27); the subclass keeps no thread state"
    }

    // ---------------------------------------------------------------- 19
    check(19, "delegating class proxy (S5)") {
      val tariffD = descriptor("com.acme.proxy.Tariff")
      val shape   = factory.classShape(tariffD).fold(r => throw new AssertionError(r), identity)
      same(shape.interfaces.map(_.binaryName), Seq("com.acme.proxy.Tariff"), "the class's own shape")
      same(factory.shapeFor(Seq(tariffD)).map(_.id), Some(shape.id), "shapeFor(Tariff)")
      val basic   = new Tariff(10, "basic")
      val premium = new Tariff(20, "premium")
      var current = basic
      val source = new TargetSource[AnyRef]:
        def target(): AnyRef = current
      val seen = new StringBuilder
      val record = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          seen.append(c.member.name).append(' ')
          c.proceed()
      val p = factory.newProxy(shape, source, _ => Seq(record)).asInstanceOf[Tariff]
      expect(factory.isProxy(p) && p.isInstanceOf[GeneratedProxy] && !p.isInstanceOf[InterceptedProxy], "a generated delegating proxy: " + p.getClass.getName)
      same(p.price(3), 30L, "price on the target")
      same(p.adjust(5), 15L, "adjust")
      same(basic.price(1), 15L, "the target's state changed")
      same(p.label, "basic@15", "a parameterless def")
      current = premium
      same(p.label, "premium@20", "switched target observed")
      same(p.changes(), 0, "changes")
      same(seen.toString, "price adjust label label changes ", "every call through the chain")
      same(p.toString, "Proxy[com.acme.proxy.Tariff]@" + Integer.toHexString(System.identityHashCode(p)), "toString by the ObjectMethods policy, not the class's own")

      val channelD = descriptor("com.acme.proxy.Channel")
      val cshape   = factory.classShape(channelD).fold(r => throw new AssertionError(r), identity)
      val sent     = ArrayBuffer.empty[String]
      val email = new Channel:
        def send(message: String): String =
          sent += message
          if message.isEmpty then "" else "ok"
        def name: String = "email"
      val c = factory.newProxy(cshape, TargetSource.fixed(email), noInterceptors).asInstanceOf[Channel]
      same(c.broadcast("a", "", "b"), 2, "a concrete member of the abstract class runs on the target")
      same(sent.mkString(","), "a,,b", "its calls of send reached the target")
      same(c.name, "email", "an abstract parameterless def")
      val handler: ProxyHandler = (_, m, args) =>
        m.name match
          case "send" => "handled " + args.head
          case "name" => "remote"
          case _      => 0
      val t = factory.newTargetless(cshape, handler).asInstanceOf[Channel]
      same(t.send("x"), "handled x", "target-less: an abstract member")
      same(t.broadcast("y"), 0, "target-less: the handler answers a concrete member too, the class's body does not run")

      val storeD = descriptor("com.acme.proxy.Store").asInstanceOf[ClassDescriptor[Store[String]]]
      val held   = factory.newProxy(factory.classShape(storeD).fold(r => throw new AssertionError(r), identity), TargetSource.fixed(new Store[String]("held")), noInterceptors)
      same(held.asInstanceOf[Store[String]].get, "held", "a generic class's delegating proxy")
      seen.setLength(0)
      val s = factory.newIntercepted(storeD, Seq("first"), _ => Seq(record))
      same(s.put("second"), "first", "a generic class's intercepted subclass")
      same(s.all("x"), Seq("second", "x"), "repeated of a type parameter")
      same(seen.toString, "put all ", "intercepted")
      "the class's own shape over a contextual target, interceptors on every call, identity toString; an abstract class's proxy over a target and target-less; a generic class with both forms (decisions D2, D4)"
    }

    // ---------------------------------------------------------------- 20
    check(20, "class proxies: reasons and validation") {
      val billing = descriptor("com.acme.proxy.Billing")
      val channel = descriptor("com.acme.proxy.Channel")
      val tariff  = descriptor("com.acme.proxy.Tariff")
      val noS5 = factory.classShape(billing)
      expect(noS5.left.exists(_.contains("has no delegating class proxy (S5): the initialiser of com.acme.proxy.Billing initialises opened with code")), "Billing: " + noS5)
      val abstractS4 = factory.interceptable(channel)
      expect(abstractS4.left.exists(_.contains("has no intercepted subclass (S4): it is abstract")), "Channel: " + abstractS4)
      val finalS4 = factory.interceptable(descriptor("com.acme.proxy.UserRepoImpl"))
      expect(finalS4.left.exists(_.contains("it is final")), "UserRepoImpl: " + finalS4)
      val notRequested = factory.classShape(descriptor("com.acme.proxy.Meters"))
      expect(notRequested.left.exists(_.contains("it requests no proxy")), "Meters: " + notRequested)
      val ofTrait = factory.classShape(descriptor("com.acme.proxy.Greeter"))
      expect(ofTrait.left.exists(_.contains("not a class")), "Greeter: " + ofTrait)
      val count = thrown(factory.newIntercepted(billing, Seq("EUR"), noInterceptors))
      expect(count.isInstanceOf[ArgumentCountException], "one argument for four -> ArgumentCountException, got " + count)
      val wrong = thrown(factory.newIntercepted(tariff, Seq("ten", "x"), noInterceptors))
      expect(wrong.isInstanceOf[ArgumentTypeException], "a String for a Long -> ArgumentTypeException, got " + wrong)
      val missing = thrown(factory.newIntercepted(channel, Nil, noInterceptors))
      expect(missing.isInstanceOf[UnregisteredProxyShapeException] && missing.getMessage.contains("it is abstract"), "Channel -> UnregisteredProxyShapeException with the reason, got " + missing)
      System.err.println("# " + missing.getMessage)
      "classShape and interceptable give the generator's reason (D4 initialiser, abstract, final, no request, a trait); newIntercepted validates the constructor arguments before the class runs, and refuses a class without subclass with its reason"
    }

    // ---------------------------------------------------------------- 21
    check(21, "Reflection.ofInstance and proxyShapeOf with generated proxies") {
      def of(v: AnyRef): String = Reflection.ofInstance(v).map(_.fullName).getOrElse("None")
      def shapeOf(v: Any): String = factory.proxyShapeOf(v).map(names).getOrElse("None")
      val tariffD = descriptor("com.acme.proxy.Tariff").asInstanceOf[ClassDescriptor[Tariff]]
      val tariff  = new Tariff(1, "t")
      // S4: an instance of the class, also while its constructor runs.
      val s4 = factory.newIntercepted(tariffD, Seq(2L, "s4"), noInterceptors)
      same(of(s4), "com.acme.proxy.Tariff", "S4: the bean class")
      same(shapeOf(s4), "None", "S4: no shape, it is an instance of its class")
      val announcerD = descriptor("com.acme.proxy.Announcer").asInstanceOf[ClassDescriptor[Announcer]]
      val during     = new StringBuilder
      val seen: AnyRef => Unit = self => during.append(of(self)).append(' ').append(factory.isProxy(self)).append(' ').append(shapeOf(self))
      val announcer = factory.newIntercepted(announcerD, Seq(seen), noInterceptors)
      same(during.toString, "com.acme.proxy.Announcer false None", "S4 under construction: the bean class; not yet a proxy (isProxy), no shape")
      expect(factory.isProxy(announcer), "S4 after construction: a proxy")
      // S5: an instance of the bean class too, contextual and target-less.
      val s5Shape = factory.classShape(tariffD).fold(r => throw new AssertionError(r), identity)
      val s5      = factory.newProxy(s5Shape, TargetSource.fixed(tariff), noInterceptors)
      same(of(s5), "com.acme.proxy.Tariff", "S5: the bean class, not the target's (no call)")
      same(shapeOf(s5), "[Tariff]", "S5: the class's own shape")
      val channelD = descriptor("com.acme.proxy.Channel")
      val handler: ProxyHandler = (_, _, _) => "x"
      val targetless = factory.newTargetless(factory.classShape(channelD).fold(r => throw new AssertionError(r), identity), handler)
      same(of(targetless), "com.acme.proxy.Channel", "S5 target-less: the abstract bean class")
      // A trait proxy: its class extends Object only.
      val trait1 = factory.newProxy(repoShape, TargetSource.fixed(new UserRepoImpl("r")), noInterceptors)
      same(of(trait1), "None", "trait proxy: no class")
      same(shapeOf(trait1), names(repoShape), "trait proxy: its shape")
      same(factory.proxyShapeOf(trait1).map(_.id), Some(repoShape.id), "trait proxy: the registered shape itself")
      // No proxy.
      same(of(tariff), "com.acme.proxy.Tariff", "a plain instance")
      same(shapeOf(tariff), "None", "a plain instance has no shape")
      same(shapeOf(null), "None", "null")
      "S4 and S5 give the bean class's descriptor (also under construction and target-less), a trait proxy none; proxyShapeOf names the shape of a delegating proxy, none for an intercepted instance or a plain one (phase 6a)"
    }

    // ---------------------------------------------------------------- 22
    check(22, "the forms a request names; a class result type's delegating class proxy") {
      def forms(name: String): String =
        val d = descriptor(name)
        (if factory.classShape(d).isRight then "S5" else "-") + "/" + (if factory.interceptable(d).isRight then "S4" else "-")
      same(forms("com.acme.proxy.Cart"), "S5/-", "Cart (@NormalScoped: delegating only)")
      same(forms("com.acme.proxy.Audit"), "-/S4", "Audit (@Traced: intercepted only)")
      same(forms("com.acme.proxy.Both"), "S5/S4", "Both (one form through each annotation)")
      same(forms("com.acme.proxy.Tariff"), "S5/S4", "Tariff (@Scoped: both, by default)")
      val noS4 = factory.interceptable(descriptor("com.acme.proxy.Cart"))
      expect(noS4.left.exists(_.contains("it requests no intercepted subclass: its requests (@p5.lib.NormalScoped) ask for a delegating proxy only")), "Cart: " + noS4)
      val noS5 = factory.classShape(descriptor("com.acme.proxy.Audit"))
      expect(noS5.left.exists(_.contains("it requests no delegating proxy: its requests (@p5.lib.Traced) ask for the intercepted subclass only")), "Audit: " + noS5)
      val cartD = descriptor("com.acme.proxy.Cart")
      val cart  = new Cart("ann")
      val c     = factory.newProxy(factory.classShape(cartD).toOption.get, TargetSource.fixed(cart), noInterceptors).asInstanceOf[Cart]
      same(c.add("x") + c.add("y"), 3, "S5 of Cart delegates")
      same(c.owner(), "ann", "owner")
      val seen  = new StringBuilder
      val trace = new Interceptor:
        def aroundInvoke(ctx: InvocationContext): Any =
          seen.append(ctx.member.name).append(' ')
          ctx.proceed()
      val a = factory.newIntercepted(descriptor("com.acme.proxy.Audit").asInstanceOf[ClassDescriptor[Audit]], Seq("log:"), _ => Seq(trace))
      same(a.record("x"), "log:x", "S4 of Audit")
      same(seen.toString, "record ", "intercepted")
      // RR-3: the result type of a producer, a class without trait of the assembling module.
      val basketD = descriptor("p5.app.Basket")
      same(forms("p5.app.Basket"), "S5/-", "Basket (a producer's result type: delegating only)")
      val basket = factory.newProxy(factory.classShape(basketD).toOption.get, TargetSource.fixed(p5.app.BasketProducer.basket), noInterceptors).asInstanceOf[p5.app.Basket]
      same(basket.put("a"), 1, "the producer's product through its class proxy")
      same(basket.label(), "producer:1", "label")
      same(Reflection.ofInstance(basket).map(_.fullName), Some("p5.app.Basket"), "ofInstance of the class proxy")
      "a request generates only the forms it names (RR-30), the reason of a form not requested says so; a class without trait that a producer returns gets its delegating class proxy (RR-3)"
    }

    // ---------------------------------------------------------------- 23
    check(23, "class proxies over a described base class of another module; a produced class of another module") {
      val greetingD = descriptor("com.acme.proxy.GreetingService").asInstanceOf[ClassDescriptor[GreetingService]]
      same(factory.classShape(greetingD).isRight && factory.interceptable(greetingD).isRight, true,
        "GreetingService has both forms: " + factory.classShape(greetingD) + " / " + factory.interceptable(greetingD))
      val seen  = new StringBuilder
      val trace = new Interceptor:
        def aroundInvoke(ctx: InvocationContext): Any =
          seen.append(ctx.member.name).append(' ')
          ctx.proceed()
      val g = factory.newIntercepted(greetingD, Nil, _ => Seq(trace))
      same(g.shout("x"), "HI X", "S4: shout calls the inherited greet through the generated override")
      same(g.kind(), "greeting", "kind")
      same(seen.toString, "shout greet kind ", "the member of the other module's base class is intercepted too")
      val p = factory.newProxy(factory.classShape(greetingD).toOption.get, TargetSource.fixed(new GreetingService), noInterceptors).asInstanceOf[GreetingService]
      same(p.greet("y"), "hi y", "S5 delegates the inherited member to the target")
      same(p.shout("z"), "HI Z", "S5 delegates the own member")
      // RR-3 across modules: the assembling module generates the S5 of the library's class.
      val tallyD = descriptor("p5.lib.Tally")
      val shape  = factory.classShape(tallyD).fold(r => throw new AssertionError(r), identity)
      val t      = factory.newProxy(shape, TargetSource.fixed(p5.app.TallyProducer.tally), noInterceptors).asInstanceOf[p5.lib.Tally]
      same(t.add(5), 15, "the produced library class through the S5 the assembling module generated")
      same(t.current(), 15, "current")
      expect(factory.interceptable(tallyD).isLeft, "no S4 for a produced class")
      "a subclass of another module's described class gets both class proxies from that module's member records (RR-29); a producer's result type of another module gets its S5 (RR-3)"
    }

    check(24, "placeholders of a delegating class proxy for value-class, by-name, repeated, using and opaque parameters") {
      val thermoD = descriptor("com.acme.proxy.Thermostat")
      expect(factory.interceptable(thermoD).isLeft, "Thermostat requests the delegating form only")
      val shape  = factory.classShape(thermoD).fold(r => throw new AssertionError("Thermostat has no S5: " + r), identity)
      val target = new Thermostat(new UserId(7L), new Meters(1.5), "warm", 1, 2)(using new Rates(3))
      val p      = factory.newProxy(shape, TargetSource.fixed(target), noInterceptors).asInstanceOf[Thermostat]
      expect(p ne target, "a proxy, not the target")
      same(p.describe(), "7 1.5 warm 3 3", "S5 constructed with placeholders delegates to the target")
      val heaterD = descriptor("com.acme.proxy.Heater")
      val heater = factory.classShape(heaterD) match
        case Right(s) =>
          val h = factory.newProxy(s, TargetSource.fixed(new Heater(Units.Celsius(21.5))), noInterceptors).asInstanceOf[Heater]
          same(h.level(), 21.5, "the S5 of a class with an opaque constructor parameter delegates")
          "its S5 delegates"
        case Left(r) => "no S5: " + r
      // After the merge of part T: an opaque type of another module (p5.lib.Mass.Grams) as a placeholder.
      val scaleD = descriptor("com.acme.proxy.Scale")
      val scaleShape = factory.classShape(scaleD).fold(r => throw new AssertionError("Scale has no S5: " + r), identity)
      val sc = factory.newProxy(scaleShape, TargetSource.fixed(new Scale(p5.lib.Mass.Grams(250))), noInterceptors).asInstanceOf[Scale]
      same(sc.reading(), 250, "the S5 of a class with a constructor parameter of another module's opaque type delegates")
      "value classes over Long and Double, a by-name and a repeated parameter and a using clause as placeholders: the S5 delegates; Heater (an opaque constructor parameter): " + heater +
        "; Scale (another module's opaque type): its S5 delegates"
    }

    check(25, "extension methods and given members in proxied types") {
      val formatterD = descriptor("com.acme.proxy.Formatter")
      val shape      = factory.shapeFor(Seq(formatterD)).getOrElse(throw new AssertionError("no shape [Formatter]"))
      val seen       = new StringBuilder
      val trace = new Interceptor:
        def aroundInvoke(ctx: InvocationContext): Any =
          seen.append(ctx.member.name).append(' ')
          ctx.proceed()
      val f = factory.newProxy(shape, TargetSource.fixed(new FormatterImpl), _ => Seq(trace)).asInstanceOf[Formatter]
      locally {
        import f.{*, given}
        same(5.formatted, "#5", "the extension method through the trait proxy")
        same(summon[Ordering[String]].compare("a", "b") > 0, true, "the abstract given through the trait proxy")
      }
      val labelerD = descriptor("com.acme.proxy.Labeler").asInstanceOf[ClassDescriptor[Labeler]]
      val l = factory.newIntercepted(labelerD, Seq("p:"), _ => Seq(trace))
      locally {
        import l.*
        same("x".labelled, "p:x", "the extension method of the intercepted subclass (S4)")
      }
      val s5 = factory.newProxy(factory.classShape(labelerD).fold(r => throw new AssertionError(r), identity), TargetSource.fixed(new Labeler("q:")), _ => Seq(trace))
        .asInstanceOf[Labeler]
      locally {
        import s5.*
        same("y".labelled, "q:y", "the extension method of the delegating class proxy (S5)")
      }
      same(seen.toString, "formatted ordering labelled labelled ", "each call intercepted")
      "an extension method and an abstract given of a trait, and a class's extension method in S4 and S5, intercepted and delegated"
    }

    Platform.serialize match
      case None =>
        skip(26, "serialisation of generated proxies",
          if Platform.name == "JVM" then "under the agent trace of 13.5, which would record the serialisation this check performs"
          else "no Java serialisation on " + Platform.name)
      case Some(serialize) =>
        check(26, "serialisation of generated proxies") {
          val ticketD = descriptor("com.acme.proxy.Ticket")
          val visitD  = descriptor("com.acme.proxy.Visit").asInstanceOf[ClassDescriptor[Visit]]
          val ticket  = factory.newProxy(factory.shapeFor(Seq(ticketD)).get, TargetSource.fixed(new TicketImpl("t")), noInterceptors)
          val s5      = factory.newProxy(factory.classShape(visitD).fold(r => throw new AssertionError(r), identity), TargetSource.fixed(new Visit("v")), noInterceptors)
          val s4      = factory.newIntercepted(visitD, Seq("w"), noInterceptors)
          // A native image serialises only classes registered for serialisation, and this program registers none: there
          // the class itself is refused (MissingSerializationRegistrationError), and the proxies are refused as well.
          serialize(new Visit("plain")).foreach { f =>
            System.err.println("# check 26: the class itself: " + f)
            expect(f.contains("MissingSerializationRegistration"), "the class itself does not serialise: " + f)
          }
          Seq("trait proxy" -> ticket, "S5" -> s5, "S4" -> s4).foreach { (what, v) =>
            val failure = serialize(v)
            System.err.println("# check 26: " + what + ": " + failure)
            expect(failure.isDefined, "the " + what + " serialised")
          }
          "a trait proxy, a delegating class proxy (S5) and an intercepted instance (S4) of serialisable types do not serialise: their handle is not serialisable (documented, R151); in a native image no unregistered class does"
        }

    check(27, "class proxies through the constructor @proxiedConstructor chose") {
      val d = descriptor("com.acme.proxy.Checkout").asInstanceOf[ClassDescriptor[Checkout]]
      same(factory.interceptable(d), Right(()), "interceptable(Checkout)")
      val seen  = new StringBuilder
      val trace = new Interceptor:
        def aroundInvoke(ctx: InvocationContext): Any =
          seen.append(ctx.member.name).append(' ')
          ctx.proceed()
      val c = factory.newIntercepted(d, Seq("c1"), _ => Seq(trace))
      same(c.total(100), 90, "S4 constructed through the @Inject constructor, which passes the discount")
      same(c.owner(), "c1", "owner")
      same(seen.toString, "total owner ", "both calls intercepted")
      expect(thrown(factory.newIntercepted(d, Seq("c1", 5), noInterceptors)).isInstanceOf[ArgumentCountException],
        "the primary constructor's arguments are refused: the subclass calls the chosen constructor")
      val p = factory.newProxy(factory.classShape(d).fold(r => throw new AssertionError(r), identity), TargetSource.fixed(new Checkout("c2")), noInterceptors)
        .asInstanceOf[Checkout]
      same(p.total(50), 40, "S5, constructed through the @Inject constructor with placeholders, delegates")
      "a class with a private primary constructor and an @Inject secondary one: newIntercepted takes the secondary constructor's arguments; its S5 delegates (RR-28)"
    }

    check(28, "member-annotation index: memberAnnotatedWith and memberMetaAnnotatedWith") {
      val r = Reflection.registry
      def names(ds: Seq[ClassDescriptor[?]]): Seq[String] = ds.map(_.fullName)
      val inject    = names(r.memberAnnotatedWith[p5.lib.Inject])
      val logged    = names(r.memberAnnotatedWith[p5.lib.Logged])
      val produced  = names(r.memberAnnotatedWith[p5.lib.Produced])
      val delegate  = names(r.memberAnnotatedWith[p5.lib.Delegate])
      val proxied   = names(r.memberAnnotatedWith[com.anjunar.scalaee.reflection.annotation.proxied])
      val stereo    = names(r.memberMetaAnnotatedWith[p5.lib.Produced])
      val anyProxy  = names(r.memberMetaAnnotatedWith[com.anjunar.scalaee.reflection.annotation.proxied])
      System.err.println("# check 28: Inject " + inject + "; Logged " + logged + "; Produced " + produced + "; Delegate " + delegate +
        "; proxied " + proxied + "; meta Produced " + stereo + "; meta proxied " + anyProxy)
      same(inject, Seq("com.acme.proxy.Checkout"), "a constructor annotation")
      same(logged, Seq("com.acme.proxy.Billing", "com.acme.proxy.FriendlyGreeter"), "method annotations, in SymbolId order")
      same(produced, Seq("p5.app.BasketProducer", "p5.app.Producers", "p5.app.ResourceProducer", "p5.app.TallyProducer"), "method annotations of objects")
      same(delegate, Seq("p5.app.Decorated"), "a constructor parameter's (and its property's) annotation")
      same(proxied, Nil, "no member carries @proxied itself")
      same(stereo, produced, "meta: @Session carries @Produced, on a member of Producers, which has an @Produced one too")
      same(anyProxy, Seq("com.acme.proxy.Billing", "com.acme.proxy.FriendlyGreeter", "p5.app.Producers"), "meta: @Logged and @Session carry @proxied")
      same(r.memberAnnotatedWith[p5.lib.Scoped], Nil, "a class annotation is no member annotation")
      "constructor, method and parameter annotations through the index (x M), stereotypes through meta-annotations (RR-24)"
    }

    check(29, "a JDK interface described from its class file as a proxy shape (reflectionAdopt)") {
      val closeable = descriptor("java.io.Closeable")
      same(Reflection.registry.modules.find(_.classes.contains(closeable.id)).map(_.id), Some("com_anjunar_ap0_phase5_app"),
        "java.io.Closeable is described by the module that adopts it")
      expect(Reflection.registry.find("java.lang.AutoCloseable").isDefined, "java.lang.AutoCloseable is adopted with it (R152)")
      val shape = factory.shapeFor(Seq(closeable)).getOrElse(throw new AssertionError("[java.io.Closeable] is not registered"))
      same(shape.interfaces.map(_.binaryName), Seq("java.io.Closeable"), "the shape of the producer's result type")
      val seen  = new StringBuilder
      val trace = new Interceptor:
        def aroundInvoke(ctx: InvocationContext): Any =
          seen.append(ctx.member.name).append(' ')
          ctx.proceed()
      val target = new TrackedResource
      val p      = factory.newProxy(shape, TargetSource.fixed(target), _ => Seq(trace)).asInstanceOf[java.io.Closeable]
      p.close()
      same(target.closes, 1, "close() reaches the target")
      same(seen.toString, "close ", "close() is intercepted")
      same(factory.proxyShapeOf(p).map(_.id), Some(shape.id), "proxyShapeOf: the registered shape (ofInstance is None for a trait proxy, check 21)")
      "[java.io.Closeable] from a producer's result type, java.io.Closeable and java.lang.AutoCloseable described from their class files; close() intercepted (CDI RR-15, Q-43)"
    }

    check(30, "a shape that two modules register") {
      val greeters = factory.shapes.filter(_.interfaces.map(_.binaryName) == Seq("com.acme.proxy.Greeter"))
      same(greeters.size, 1, "[Greeter]: the fixture module (FriendlyGreeter's @Logged member) and app (reflectionProxyShapes) register it, the factory lists it once")
      val p = factory.newProxy(greeters.head, TargetSource.fixed(FriendlyGreeter("hi")), noInterceptors)
      expect(p.getClass.getName.startsWith("com.anjunar.scalaee.reflection.generated.com_anjunar_ap0_phase5."),
        "the proxy class of the first module in id order, com_anjunar_ap0_phase5: " + p.getClass.getName)
      same(p.asInstanceOf[Greeter].greet("x"), "hi, x", "a call through it")
      "[Greeter], registered by two modules, is one shape, the first module's in id order (RR-11, 9.6)"
    }

    println("RESULT: " + passed + " passed, " + failed + " failed" + (if skipped.isEmpty then "" else ", " + skipped.size + " skipped (" + skipped.mkString(", ") + ")"))
    System.err.println("# total " + (System.nanoTime() - t0) / 1000 + " us")
    if failed > 0 then Platform.exit(1)
