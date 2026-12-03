package m1

object Scenarios:
  private var lines = Vector.empty[String]
  def out(s: String): Unit =
    lines :+= s
    println(s)

  private def attempt(label: String)(body: => Any): Unit =
    try out(label + ": " + String.valueOf(body))
    catch case e: Throwable => out(label + ": threw " + e.getClass.getSimpleName)

  private def effects(label: String): Unit = out("  effects of " + label + ": " + World.drain().mkString(" | "))

  private def handler(source: TargetSource[AnyRef], names: String*): Handler = new Handler(source, names.toArray, Array.empty)
  private def traced(source: TargetSource[AnyRef], rec: Recording, names: String*): Handler = new Handler(source, names.toArray, Array[Interceptor](rec))

  def run(): Vector[String] =
    val repo  = new MemRepo("u")
    val clock = new FixedClock(42L)

    out("== S1 delegating proxy, placeholder arguments (client proxy)")
    World.drain()
    attempt("UserService: new proxy")(new UserService$Delegating(handler(new Fixed(new UserService(repo, clock)), "find", "describe", "revealed", "trace")))
    effects("UserService (one real instance, then the proxy)")

    val realReport = new ReportService("sales", 5, clock)
    World.registered.clear(); World.drain()
    val report = new ReportService$Delegating(handler(new Fixed(realReport), "render"))
    effects("ReportService proxy")
    out("  registered globally during proxy construction: " + World.registered.size + " (the proxy itself: " + World.registered.exists(_ eq report) + ")")
    out("  render(3) delegated: " + report.render(3))
    out("  title (a val, not delegable): " + report.title + "  (target: " + realReport.title + ")")
    out("  header() (final, not delegable): " + report.header() + "  (target: " + realReport.header() + ")")

    val realInert = new InertService(repo, clock)
    World.drain()
    val inert = new InertService$Delegating(handler(new Fixed(realInert), "find", "now"))
    effects("InertService proxy")
    out("  find(0) " + inert.find(0) + ", find(9) " + inert.find(9) + ", now() " + inert.now())

    val s1 = new Switching[AnyRef](new Store(List("a")))
    val store = new Store$Delegating[String](handler(s1, "add", "first", "size"))
    store.add("b")
    out("  Store[String] proxy: first " + store.first + ", size " + store.size)
    s1.current = new Store(List("x", "y", "z"))
    out("  after switching the target: first " + store.first + ", size " + store.size + ", resolutions " + s1.resolutions)

    World.drain()
    val realGreeter = new Greeter("Ann")
    World.drain()
    val greeter = new Greeter$Delegating(handler(new Fixed(realGreeter), "greet"))
    effects("Greeter proxy (trait parameter)")
    out("  greet(Bob) delegated: " + greeter.greet("Bob") + "; name (trait val parameter): " + greeter.name)

    val point = new Point$Delegating(handler(new Fixed(Point(1, 2)), "plus"))
    out("  Point proxy: plus(Point(10,10)) " + point.plus(Point(10, 10)) + "; x,y " + point.x + "," + point.y + "; matches Point(1, 2): " +
      (point match { case Point(1, 2) => true; case _ => false }))

    out("== S2 the author's proxy constructor (calls the primary constructor first)")
    World.drain()
    val authored = new AuthoredService$Delegating(handler(new Fixed(new AuthoredService(repo, clock)), "find"))
    effects("AuthoredService (one real instance, then the proxy)")
    out("  find(3) delegated: " + authored.find(3))

    out("== S4 the proxy is the instance (interception subclass, real arguments)")
    World.drain()
    val rec = new Recording("intercepted")
    val svc = new UserService$Intercepted(traced(null, rec, "find", "describe", "revealed", "secret"), repo, clock)
    effects("UserService$Intercepted construction")
    out("  find(1) " + svc.find(1) + "; createdAt " + svc.createdAt + "; version() " + svc.version())
    out("  describe() " + svc.describe() + "  (self-invocation of find)")
    out("  revealed() " + svc.revealed() + "  (protected secret() intercepted through super)")
    effects("calls")
    out("  hits " + svc.hits + "; trace " + svc.trace("x") + "; is a UserService: " + svc.isInstanceOf[UserService])

    World.drain()
    val eager = new Eager$Intercepted(traced(null, new Recording("intercepted"), "compute"), 5)
    effects("Eager$Intercepted construction (Eager's body calls compute)")
    out("  Eager: first " + eager.first + "; compute(1) after construction: " + eager.compute(1))
    effects("compute(1)")

    val istore = new Store$Intercepted[Int](handler(null, "add", "first", "size"), List(1))
    istore.add(2)
    out("  Store[Int] intercepted: first " + istore.first + ", size " + istore.size)
    val ipoint = new Point$Intercepted(handler(null, "plus"), 1, 2)
    out("  Point intercepted: plus " + ipoint.plus(Point(1, 1)) + ", equals Point(1, 2): " + (ipoint == Point(1, 2)) + ", copy() class is the case class: " + (ipoint.copy().getClass eq classOf[Point]))
    World.drain()
    val igreeter = new Greeter$Intercepted(handler(null, "greet"), "Ann")
    effects("Greeter$Intercepted construction")
    out("  greet(Bob) " + igreeter.greet("Bob") + "; name " + igreeter.name)
    lines
