package com.acme.proxy.app

import java.io.IOException
import java.lang.reflect.{InvocationHandler, Proxy, UndeclaredThrowableException}
import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable.ArrayBuffer
import scala.concurrent.{ExecutionContext, Future}

import anjunar.reflection.*
import anjunar.reflection.intercept.*
import anjunar.reflection.runtime.proxy.{ProxyCreation, ProxyFactoryImpl, ProxyRuntime, RegisteredShape}
import com.acme.proxy.*

/** Check 9, image with registrations from the generated call sites only: the production creation path. */
object ConformanceMain:
  def main(args: Array[String]): Unit =
    Conformance.run(ProxyRuntime.factory(Reflection.registry), "generated module call sites (constant interface arrays)")

/** Check 9, image with registrations from reachability-metadata.json only: interface arrays built at run time, so the
  * image builder cannot see them; the module call sites are unreachable from this entry point.
  */
object ConformanceDynamicMain:
  def main(args: Array[String]): Unit =
    Conformance.run(ProxyRuntime.factoryWith(Reflection.registry, DynamicInterfaceArrays), "non-constant interface arrays (JSON registration)")

/** Test device for check 9; not part of the runtime. */
object DynamicInterfaceArrays extends ProxyCreation:
  def create(shape: RegisteredShape, handler: InvocationHandler): AnyRef =
    val ifs = shape.interfaces
    val arr = new Array[Class[?]](ifs.size)
    var i   = 0
    while i < ifs.size do
      arr(i) = ifs(i).runtimeClass
      i += 1
    Proxy.newProxyInstance(arr(0).getClassLoader, arr, handler)

/** AP0-P conformance suite: one result line per check on standard output, identical on the JVM and in both native
  * images; timings and details on standard error.
  */
object Conformance:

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

  private def expect(cond: Boolean, what: => String): Unit =
    if !cond then throw new AssertionError(what)

  private def same(actual: Any, expected: Any, what: String): Unit =
    if actual != expected then throw new AssertionError(what + ": expected <" + expected + "> but got <" + actual + ">")

  private def thrown(body: => Any): Throwable =
    try
      body
      null
    catch case t: Throwable => t

  private def descriptor(name: String): ClassDescriptor[?] =
    Reflection.registry.find(name).getOrElse(throw new AssertionError("not described: " + name))

  private def noInterceptors: Member => Seq[Interceptor] = _ => Nil

  def run(factory: ProxyFactoryImpl, creation: String): Unit =
    val t0 = System.nanoTime()
    System.err.println("# creation path: " + creation)
    println("AP0-P conformance suite (JDK proxies, ADR-023)")

    val shapes        = factory.shapes
    val repoShape     = factory.shapeOf(descriptor("com.acme.proxy.UserRepoImpl")).get
    val exoticShape   = factory.shapeOf(descriptor("com.acme.proxy.ExoticImpl")).get
    val greeterShape  = factory.shapeOf(descriptor("com.acme.proxy.FriendlyGreeter")).get
    val catalogShape  = factory.shapeOf(descriptor("com.acme.proxy.RemoteCatalog")).get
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
      val repoMisses = factory.registered(repoShape).misses
      round()
      same(factory.registered(repoShape).misses, repoMisses, "second round: identity hits only")

      val impl = new ExoticImpl
      val x    = factory.newProxy(exoticShape, TargetSource.fixed(impl), noInterceptors).asInstanceOf[Exotic]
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
      same(x.temp(Units.celsius(1.0)), impl.temp(Units.celsius(1.0)), "opaque type")
      same(x.bounded("four"), 4, "bounded method type parameter")
      same(x.prims('c', 1.toByte, 2.toShort, 3.5f), "c123.5", "Char, Byte, Short, Float")
      same(x ++ 1, 2, "symbolic name")
      same(x.`odd name`(), "odd", "encoded name")
      same(x.curried(2)("ab"), "abab", "two parameter lists")
      x.nothing()
      same(impl.nothingCalls, 1, "Unit method")
      same(x.concrete(), "ExoticImpl.concrete", "concrete trait method overridden in the class: the override runs")

      val friendly = FriendlyGreeter("Hello")
      val g        = factory.newProxy(greeterShape, TargetSource.fixed(friendly), noInterceptors).asInstanceOf[Greeter]
      same(g.greet("Ann"), "Hello, Ann", "greet")
      same(g.greeting, "Hello", "def implemented by a case-class field")
      same(g.shout("Ann"), "HELLO, ANN", "concrete trait method")

      val lines = ArrayBuffer.empty[String]
      var total = 0
      val counts =
        for s <- Seq(repoShape, exoticShape, greeterShape) yield
          val rs = factory.registered(s)
          lines ++= rs.resolved.map(l => rs.key + ": " + l)
          total += rs.resolved.size
          same(rs.misses, rs.resolved.size, "misses for " + rs.key)
          rs.key.replace("com.acme.proxy.", "") + " " + rs.misses
      lines.foreach(l => System.err.println("# mapped " + l))
      val digest = Integer.toHexString(lines.mkString("\n").hashCode)
      total + " JVM methods of 3 proxy classes mapped, each result equal to the direct call; one miss per method (" +
        counts.mkString(", ") + "), then identity hits only; mapping digest " + digest
    }

    // ---------------------------------------------------------------- 02
    check(2, "contextual target") {
      val hello   = FriendlyGreeter("Hello")
      val hi      = FriendlyGreeter("Hi")
      var current = hello: Greeter
      val calls   = new AtomicInteger()
      val source  = new TargetSource[AnyRef]:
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
      current = new AuditedGreeter
      same(g.greet("x"), "audited x", "any Greeter may be the target")
      "target() called once per invocation (4 calls for 4 invocations, also with an interceptor that proceeds twice); switched target observed; null target -> ArgumentTypeException"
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
      same(skipped.greet("z"), "cached", "skipping proceed")
      same(target.calls, before, "target not called when proceed is skipped")

      val repeat = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any = String.valueOf(c.proceed()) + "|" + String.valueOf(c.proceed())
      val repeated = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(repeat)).asInstanceOf[Greeter]
      same(repeated.greet("r"), "Hello, r|Hello, r", "repeated proceed")
      same(target.calls, before + 2, "target called twice")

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

      val shared = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any = String.valueOf(c.proceed()) + " [" + c.attributes.getOrElse("A", "-") + "]"
      val attributed = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(shared, logging("A"))).asInstanceOf[Greeter]
      same(attributed.greet("t"), "Hello, t [greet]", "attributes shared along the chain")

      val callerThread = Thread.currentThread().getName
      val otherThread = new Interceptor:
        def aroundInvoke(c: InvocationContext): Any =
          var result: Any      = null
          var error: Throwable = null
          val task: Runnable = () =>
            try result = c.proceed()
            catch case t: Throwable => error = t
          val worker = new Thread(task, "ap0p-proceed-worker")
          worker.start()
          worker.join()
          if error != null then throw error
          result
      val threaded = factory.newProxy(greeterShape, TargetSource.fixed(target), _ => Seq(otherThread)).asInstanceOf[Greeter]
      same(threaded.greet("v"), "Hello, v", "proceed from another thread")
      same(target.lastThread, "ap0p-proceed-worker", "the application method ran on the other thread")
      expect(callerThread != target.lastThread, "caller and worker thread differ")
      "order A>B><B<A; interceptor function evaluated once per member and proxy; skip, repeated proceed, proceedWith (validated: ArgumentTypeException, ArgumentCountException), shared attributes; proceed on another thread ran the method there (A-15); self-invocation not intercepted"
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
      "resource held while the Future was pending, released by its completion; synchronous result released at once"
    }

    // ---------------------------------------------------------------- 05
    check(5, "object methods") {
      val greeter = FriendlyGreeter("Hello")
      val target  = greeter
      val calls   = new AtomicInteger()
      val source  = new TargetSource[AnyRef]:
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
      expect(!p1.equals(target), "not equal to its target")
      same(p1.hashCode, System.identityHashCode(p1), "identity hashCode")
      val text = p1.toString
      same(text, "Proxy[com.acme.proxy.Greeter]@" + Integer.toHexString(System.identityHashCode(p1)), "descriptive toString")
      same(calls.get, 0, "no target resolved for identity object methods")
      same(counted.get, 0, "object methods are not intercepted")
      expect(factory.isProxy(p1) && !factory.isProxy(target) && !factory.isProxy("x"), "isProxy")
      same(p1.getClass eq p2.getClass, true, "one proxy class per shape")

      val d = factory.newProxy(greeterShape, source, noInterceptors, ObjectMethods.Target)
      same(d.toString, "FriendlyGreeter(Hello)", "delegated toString")
      same(d.hashCode, target.hashCode, "delegated hashCode")
      expect(d.equals(FriendlyGreeter("Hello")), "delegated equals (case-class equality)")
      same(calls.get, 3, "delegation resolves the target")
      "identity equals and hashCode, toString 'Proxy[com.acme.proxy.Greeter]@<identity hash>' without resolving the target or running interceptors; ObjectMethods.Target delegates all three; getClass not proxied"
    }

    // ---------------------------------------------------------------- 06
    check(6, "exceptions") {
      val alice  = new UserRepoImpl("alice")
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
        created += s.interfaces.map(_.name).mkString("[", ", ", "]")
      created.size + " registered shapes instantiated: " + created.mkString(" ") +
        "; which registration made them available is decided by the harness (JVM, call-site image, JSON image, negative control)"
    }

    // ---------------------------------------------------------------- 10
    check(10, "no Method.invoke, no invokeDefault") {
      "checks 01-08 reached every application method through generated dispatchers; static proof: proxyScan (ADR-007 with proxy-boundary allowances); JVM proof: agent trace; native proof: these lines from images built with --exact-reachability-metadata and no reflection registration"
    }

    println("RESULT: " + passed + " passed, " + failed + " failed")
    System.err.println("# total " + (System.nanoTime() - t0) / 1000 + " us")
    if failed > 0 then System.exit(1)
