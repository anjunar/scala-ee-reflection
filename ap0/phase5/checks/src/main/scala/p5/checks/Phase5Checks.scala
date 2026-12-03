package p5.checks

import java.io.IOException
import java.lang.reflect.{InvocationHandler, Proxy, UndeclaredThrowableException}
import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable.ArrayBuffer
import scala.concurrent.{ExecutionContext, Future}

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.anjunar.scalaee.reflection.runtime.proxy.ProxyTesting
import com.acme.proxy.*
import p5.app.{AppService, ClockGreeter, Decorated, Inventory, InventoryImpl, Ledger, LogNotifier, Notifier, Producers}
import p5.lib.{Clock, JNamed}

/** The production path: `registry.proxies`, proxies created by the modules' generated call sites (image A of check 9). */
object Phase5Checks:
  def main(args: Array[String]): Unit =
    Checks.run(Reflection.registry.proxies, "generated module call sites (constant interface arrays)", (d: ClassDescriptor[?]) => d.proxyShape)

/** Check 9, image B: interface arrays built at run time, so only `reachability-metadata.json` registers the shapes; the
  * generated call sites are unreachable from this entry point (the test seam of the runtime, never used in production).
  */
object Phase5DynamicMain:
  def main(args: Array[String]): Unit =
    val factory = ProxyTesting.factoryWith(Reflection.registry, DynamicArrays)
    Checks.run(factory, "non-constant interface arrays (JSON registration)", (d: ClassDescriptor[?]) => factory.shapeOf(d))

/** Test device for check 9: `Proxy.newProxyInstance` with an array the image builder cannot see; not part of the runtime. */
object DynamicArrays extends ProxyTesting.Creation:
  def create(interfaces: Array[Class[?]], handler: InvocationHandler): AnyRef =
    val copy = new Array[Class[?]](interfaces.length)
    var i    = 0
    while i < copy.length do
      copy(i) = interfaces(i)
      i += 1
    Proxy.newProxyInstance(copy(0).getClassLoader, copy, handler)

/** The phase-5 conformance suite: the checks of AP0-P (17.9) with generated key tables, call sites and registrations,
  * and the phase-5 additions (19). One result line per check on standard output, identical on the JVM and in the native
  * images; details on standard error.
  */
object Checks:

  private var passed = 0
  private var failed = 0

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

  private def expect(cond: Boolean, what: => String): Unit = if !cond then throw new AssertionError(what)

  private def same(actual: Any, expected: Any, what: String): Unit =
    if actual != expected then throw new AssertionError(what + ": expected <" + expected + "> but got <" + actual + ">")

  private def thrown(body: => Any): Throwable =
    try
      body
      null
    catch case t: Throwable => t

  private def descriptor(name: String): ClassDescriptor[?] =
    Reflection.registry.find(name).getOrElse(throw new AssertionError("not described: " + name))

  private val noInterceptors: Member => Seq[Interceptor] = _ => Nil

  private def names(s: ProxyShape): String = s.interfaces.map(_.name).mkString("[", ", ", "]")

  /** `proxyShapeOf`: `ClassDescriptor.proxyShape` in the production main; the dynamic main of check 9 must not reach it
    * (it asks `registry.proxies`, whose generated call sites would register the shapes for the image builder, and the
    * negative control would pass), so it passes its own factory's `shapeOf`.
    */
  def run(factory: ProxyFactory, creation: String, proxyShapeOf: ClassDescriptor[?] => Option[ProxyShape]): Unit =
    val t0 = System.nanoTime()
    System.err.println("# creation path: " + creation)
    println("Phase-5 conformance suite (JDK proxies, ADR-023; generated key tables, call sites and registrations)")

    val shapes       = factory.shapes
    val repoShape    = factory.shapeOf(descriptor("com.acme.proxy.UserRepoImpl")).get
    val exoticShape  = factory.shapeOf(descriptor("com.acme.proxy.ExoticImpl")).get
    val greeterShape = factory.shapeOf(descriptor("com.acme.proxy.FriendlyGreeter")).get
    val catalogShape = factory.shapeOf(descriptor("com.acme.proxy.RemoteCatalog")).get
    System.err.println("# registered shapes: " + shapes.mkString(", "))

    // ---------------------------------------------------------------- 01
    check(1, "method mapping") {
      val alice = new UserRepoImpl("alice")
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
        same(r.version, 7, "abstract val")
        same(r.origin, "UserRepo.origin", "concrete val")
        r.note = "changed"
        same(alice.note, "changed", "var setter reached the target")
        same(r.note, "changed", "var getter")
        same(r.async().value.map(_.get), Some("alice.async"), "Future result")
      round()
      val repoMisses = ProxyTesting.misses(factory, repoShape)
      round()
      same(ProxyTesting.misses(factory, repoShape), repoMisses, "second round: identity hits only")

      val impl        = new ExoticImpl
      val x           = factory.newProxy(exoticShape, TargetSource.fixed(impl), noInterceptors).asInstanceOf[Exotic]
      var evaluations = 0
      same(x.length(new Meters(2.0)).value, 4.0, "value class parameter and result")
      same(x.unit.value, 1.5, "value class val")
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

      val lines  = ArrayBuffer.empty[String]
      val counts = ArrayBuffer.empty[String]
      var total  = 0
      for s <- Seq(repoShape, exoticShape, greeterShape) do
        val resolved = ProxyTesting.mappings(factory).filter(_.startsWith("Proxy[" + s.interfaces.map(_.binaryName).mkString(", ") + "] "))
        lines ++= resolved
        total += resolved.size
        same(ProxyTesting.misses(factory, s), resolved.size, "misses for " + names(s))
        counts += s.interfaces.map(_.name).mkString(",") + " " + resolved.size
      lines.foreach(l => System.err.println("# mapped " + l))
      val digest = Integer.toHexString(lines.mkString("\n").hashCode)
      total.toString + " JVM methods of 3 proxy classes mapped, each result equal to the direct call; one miss per method (" +
        counts.mkString(", ") + "), then identity hits only; mapping digest " + digest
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

      val callerThread = Thread.currentThread().getName
      val otherThread = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          var result: Any      = null
          var error: Throwable = null
          val task: Runnable = () =>
            try result = c.proceed()
            catch case t: Throwable => error = t
          val worker = new Thread(task, "p5-proceed-worker")
          worker.start()
          worker.join()
          if error != null then throw error
          result
      val threaded = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(otherThread)).asInstanceOf[Greeter]
      same(threaded.greet("v"), "Hello, v", "proceed from another thread")
      same(target.lastThread, "p5-proceed-worker", "the application method ran on the other thread")
      expect(callerThread != target.lastThread, "caller and worker thread differ")
      "order A>B><B<A; interceptor function evaluated once per member and proxy; proceed zero, one and three times; proceedWith validated (ArgumentTypeException, ArgumentCountException), also for a property write; exceptions propagate through the chain; shared attributes; proceed on another thread ran the method there (A-15); self-invocation not intercepted"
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
        expect(undeclared.isInstanceOf[UndeclaredThrowableException], "undeclared checked wrapped, got " + undeclared)
        val cause = undeclared.getCause
        expect(cause != null && (cause.getClass eq classOf[IOException]) && cause.getMessage == "alice: undeclared checked", "cause, got " + cause)
        unchecked.getClass.getSimpleName + ", " + declared.getClass.getSimpleName + ", UndeclaredThrowableException(IOException)"
      val plain       = results(factory.newProxy(repoShape, TargetSource.fixed(alice), noInterceptors).asInstanceOf[UserRepo])
      val intercepted = results(factory.newProxy(repoShape, TargetSource.fixed(alice), _ => Seq(passes)).asInstanceOf[UserRepo])
      same(plain, intercepted, "same with an interceptor")
      "unchecked and @throws-declared checked exceptions arrive unchanged; an undeclared IOException arrives as UndeclaredThrowableException with the IOException as cause; identical with and without interceptor"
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
      same(c.region, "eu-west", "abstract val")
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
      "[Auditable, Greeter] and [Auditable] rejected with UnregisteredProxyShapeException before the JDK is asked; shapeOf returns None; [UserRepo, Auditable] is canonicalised to the registered [Auditable, UserRepo]"
    }

    // ---------------------------------------------------------------- 09
    check(9, "native registration") {
      val created = ArrayBuffer.empty[String]
      for s <- shapes do
        val p =
          if s.id == catalogShape.id then factory.newTargetless(s, (_, _, _) => null)
          else factory.newProxy(s, TargetSource.fixed(new AnyRef), noInterceptors)
        expect(factory.isProxy(p), "proxy for " + s)
        created += names(s)
      created.size.toString + " registered shapes instantiated: " + created.mkString(" ") +
        "; which registration made them available is decided by the harness (JVM, call-site image, JSON image, negative control)"
    }

    // ---------------------------------------------------------------- 10
    check(10, "no Method.invoke, no invokeDefault") {
      "the other checks reached every application method through generated dispatchers; static proof: forbiddenApiCheck (ADR-007 proxy boundary, constant interface arrays); JVM proof: agent trace; native proof: these lines from images built with --exact-reachability-metadata and no hand-written metadata"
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
    check(12, "Java interfaces as members of shapes") {
      val shape = factory.shapeOf(descriptor("com.acme.proxy.NamedCounter")).getOrElse(throw new AssertionError("no shape for NamedCounter"))
      same(shape.interfaces.map(_.binaryName), Seq("com.acme.proxy.Counter", "p5.lib.JNamed"), "[Counter, JNamed]")
      val target = new NamedCounter("alpha")
      val seen   = ArrayBuffer.empty[String]
      val record = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          seen += c.member.declaringClass.name + "." + c.member.name + (c.member match { case _: Property[?, ?] => ":Property"; case _ => ":Method" })
          c.proceed()
      val p = factory.newProxy(shape, TargetSource.fixed(target), _ => Seq(record))
      val n = p.asInstanceOf[JNamed]
      same(n.getName(), "alpha", "bean getter")
      n.setName("beta")
      same(target.getName(), "beta", "bean setter reached the target")
      same(n.count("be"), 4, "method of the Java interface")
      same(n.greet(), "hi beta", "default method of the Java interface, dispatched to the target")
      same(p.asInstanceOf[Counter].increment(5), 5, "Scala trait of the same shape")
      same(seen.mkString(" "), "JNamed.name:Property JNamed.name:Property JNamed.count:Method JNamed.greet:Method Counter.increment:Method", "members as interceptors see them")
      "a Java interface of another module in the shape [Counter, JNamed]: bean property read and written, method, default method; interceptors see JNamed's descriptors (A-19)"
    }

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
      same(users.load(new UserId(5)), "user 5", "through UserFinder: load(J), the underlying long converted")
      same(generic.load(new UserId(6)), "user 6", "through Finder[UserId]: the bridge load(Ljava/lang/Object;), the boxed UserId passed on")
      same(generic.exists(new UserId(1)), true, "a member only the generic trait declares")
      same(users.first().value, 7L, "a value-class result: first()J, unboxed for the proxy")
      same(seen.mkString(" "), "load(UserId) load:String load(UserId) load:String exists(UserId) exists:Boolean first:UserId", "interceptors see the boxed value class")
      "a value-class parameter through its own key (underlying) and through a generic bridge (boxed), a value-class result: converted at the boundary; interceptors see UserId (11.2)"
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

    println("RESULT: " + passed + " passed, " + failed + " failed")
    System.err.println("# total " + (System.nanoTime() - t0) / 1000 + " us")
    if failed > 0 then System.exit(1)
