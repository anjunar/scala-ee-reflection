package com.anjunar.scalaee.reflection.runtime.proxy

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.anjunar.scalaee.reflection.runtime.RegistryAssembly
import com.anjunar.scalaee.reflection.spi.*
import com.anjunar.scalaee.reflection.internal.*

final class Meters(val value: Double) extends AnyVal

trait Greeter:
  def greet(name: String): String
  def length(m: Meters): Meters
  def greeting: String

final class Friendly(val greeting: String) extends Greeter:
  var calls = 0
  def greet(name: String): String =
    calls += 1
    greeting + ", " + name
  def length(m: Meters): Meters = new Meters(m.value * 2)

/** The proxy class of the shape [Greeter] as the generator writes it (docs/proxies/generated-proxies.md, milestone 2):
  * every member overridden, passed to the handle with its position in the shape's member list.
  */
final class GreeterProxy(h: ProxyHandle) extends Greeter, GeneratedProxy:
  override def `$reflectionProxyHandle`: ProxyHandle = h
  override def greet(name: String): String =
    val a = new Array[Any](1)
    a(0) = name
    h.invoke(this, 0, a).asInstanceOf[String]
  override def length(m: Meters): Meters =
    val a = new Array[Any](1)
    a(0) = m
    h.invoke(this, 1, a).asInstanceOf[Meters]
  override def greeting: String                = h.invoke(this, 2, ProxyHandle.NoArguments).asInstanceOf[String]
  override def equals(other: Any): Boolean     = h.proxyEquals(this, other)
  override def hashCode(): Int                 = h.proxyHashCode(this)
  override def toString(): String              = h.proxyToString(this)

/** A proxy class of another runtime's handle: `isProxy` must not claim it. */
final class ForeignProxy extends Greeter, GeneratedProxy:
  override def `$reflectionProxyHandle`: ProxyHandle = new ProxyHandle:
    def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any = null
    def proxyEquals(proxy: AnyRef, other: Any): Boolean            = false
    def proxyHashCode(proxy: AnyRef): Int                          = 0
    def proxyToString(proxy: AnyRef): String                       = "foreign"
  def greet(name: String): String = name
  def length(m: Meters): Meters   = m
  def greeting: String            = "foreign"

/** A class with an intercepted subclass (S4) and a delegating class proxy (S5); milestone 3. `initial` is read by the
  * constructor through an overridable member.
  */
class Counter(start: Int):
  private var n        = start
  val initial: Int     = current
  def add(k: Int): Int = { n += k; n }
  def twice(k: Int): Int = add(k) + add(k)
  def current: Int     = n

/** The intercepted subclass of [[Counter]] as the generator writes it (milestone 3). */
final class CounterIntercepted(h0: ProxyHandle, c0: Int) extends Counter(c0), InterceptedProxy:
  private val h: ProxyHandle = h0
  override def `$reflectionProxyHandle`: ProxyHandle = h
  override def add(p0: Int): Int =
    if h eq null then super.add(p0)
    else
      val a = new Array[Any](1)
      a(0) = p0
      h.invoke(this, 0, a).asInstanceOf[Int]
  override def twice(p0: Int): Int =
    if h eq null then super.twice(p0)
    else
      val a = new Array[Any](1)
      a(0) = p0
      h.invoke(this, 1, a).asInstanceOf[Int]
  override def current: Int = if h eq null then super.current else h.invoke(this, 2, ProxyHandle.NoArguments).asInstanceOf[Int]
  override def `$reflectionSuper`(member: Int, a: Array[Any]): Any = member match
    case 0 => super.add(a(0).asInstanceOf[Int])
    case 1 => super.twice(a(0).asInstanceOf[Int])
    case 2 => super.current
    case _ => noSuchMember(member)

/** A class whose construction is inert and whose members are all delegable: a delegating class proxy (S5). */
class Tally(start: Int):
  private var n        = start
  def add(k: Int): Int = { n += k; n }
  def current: Int     = n

/** The delegating class proxy of [[Tally]] as the generator writes it (S5, milestone 3): placeholder arguments. */
final class TallyProxy(h: ProxyHandle) extends Tally(null.asInstanceOf[Int]), GeneratedProxy:
  override def `$reflectionProxyHandle`: ProxyHandle = h
  override def add(p0: Int): Int =
    val a = new Array[Any](1)
    a(0) = p0
    h.invoke(this, 0, a).asInstanceOf[Int]
  override def current: Int                = h.invoke(this, 1, ProxyHandle.NoArguments).asInstanceOf[Int]
  override def equals(other: Any): Boolean = h.proxyEquals(this, other)
  override def hashCode(): Int             = h.proxyHashCode(this)
  override def toString(): String          = h.proxyToString(this)

/** The proxy runtime (11.2 to 11.6) with a hand-built module, written as the generator writes it: a trait, a value
  * class, the index records `x s`, `x t` and `x p`, and the module's proxy classes ([[ProxyModule]]). The generated form
  * is checked by the phase-5 conformance suite.
  */
class ProxyRuntimeSuite extends munit.FunSuite:

  private val Str      = Type.Class(SymbolId("java/lang/String#"))
  private val GreeterT = "com/anjunar/scalaee/reflection/runtime/proxy/Greeter#"
  private val MetersT  = "com/anjunar/scalaee/reflection/runtime/proxy/Meters#"
  private val Dbl      = Type.Class(SymbolId("scala/Double#"))
  private val MetersTy = Type.Class(SymbolId(MetersT))

  private def plain(ps: ParameterSpec*) = Seq(ParameterClause(ClauseKind.Plain, ps))

  private val greeterSpec = ClassSpec(
    id = GreeterT, fullName = "com.anjunar.scalaee.reflection.runtime.proxy.Greeter", binaryName = classOf[Greeter].getName,
    kind = ClassKind.Trait, runtimeClass = 0, typeParameters = Nil, parents = Seq(Type.Class(SymbolId("java/lang/Object#"))),
    baseTypes = Seq(Type.Class(SymbolId(GreeterT))), annotations = Nil, constructors = Nil,
    properties = Seq(PropertySpec(GreeterT + "greeting().", "greeting", PropertyKind.Def, Str, 1, 0, -1, Nil)),
    methods = Seq(
      MethodSpec(GreeterT + "greet().", "greet", 0, Nil, plain(ParameterSpec("name", Str, 1, Nil)), Str, Nil),
      MethodSpec(GreeterT + "length().", "length", 1, Nil, plain(ParameterSpec("m", MetersTy, 2, Nil)), MetersTy, Nil)
    ),
    modifiers = Modifiers.of(isAbstract = true, isFinal = false, isSealed = false, isCase = false, isOpen = false, isValueClass = false)
  )

  private val metersSpec = ClassSpec(
    id = MetersT, fullName = "com.anjunar.scalaee.reflection.runtime.proxy.Meters", binaryName = classOf[Meters].getName,
    kind = ClassKind.Class, runtimeClass = 0, typeParameters = Nil, parents = Seq(Type.Class(SymbolId("scala/AnyVal#"))),
    baseTypes = Seq(Type.Class(SymbolId(MetersT))), annotations = Nil,
    constructors = Seq(ConstructorSpec(MetersT + "`<init>`().", 0, true, plain(ParameterSpec("value", Dbl, 1, Nil)), Nil)),
    properties = Seq(PropertySpec(MetersT + "value.", "value", PropertyKind.Val, Dbl, 1, 0, -1, Nil, field = Some(FieldSpec()), constructorParameter = 0)),
    methods = Nil,
    modifiers = Modifiers.of(isAbstract = false, isFinal = true, isSealed = false, isCase = false, isOpen = false, isValueClass = true)
  )

  final class GreeterMetadata extends ClassMetadata:
    override def encoded: Array[String]   = Array[String](SpecCodec.encodeClass(greeterSpec))
    override def classes: Array[Class[?]] = Array[Class[?]](classOf[Greeter], classOf[String], classOf[Meters])
    override def get(index: Int, target: AnyRef): Any = index match
      case 0 => target.asInstanceOf[Greeter].greeting
      case _ => noSuchMember(index)
    override def invoke(index: Int, target: AnyRef, args: Array[Any]): Any = index match
      case 0 => target.asInstanceOf[Greeter].greet(args(0).asInstanceOf[String])
      case 1 => target.asInstanceOf[Greeter].length(args(0).asInstanceOf[Meters])
      case _ => noSuchMember(index)

  final class MetersMetadata extends ClassMetadata:
    override def encoded: Array[String]   = Array[String](SpecCodec.encodeClass(metersSpec))
    override def classes: Array[Class[?]] = Array[Class[?]](classOf[Meters], classOf[Double])
    override def construct(index: Int, args: Array[Any]): Any = new Meters(args(0).asInstanceOf[Double])
    override def get(index: Int, target: AnyRef): Any        = target.asInstanceOf[Meters].value

  private val greeterMembers = Seq(
    ProxyMemberSpec(GreeterT, ProxyMemberSpec.Invoke, GreeterT + "greet()."),
    ProxyMemberSpec(GreeterT, ProxyMemberSpec.Invoke, GreeterT + "length()."),
    ProxyMemberSpec(GreeterT, ProxyMemberSpec.Get, GreeterT + "greeting().")
  )

  final class TestProxies(moduleId: String, abi: Int) extends ProxyModule:
    def id: String      = moduleId
    def abiVersion: Int = abi
    def newProxy(shape: Int, h: ProxyHandle): AnyRef = shape match
      case 0 => new GreeterProxy(h)
      case _ => noSuchShape(shape)

  final class TestModule(
      members: Seq[ProxyMemberSpec] = greeterMembers,
      proxyModule: String => ProxyModule = id => new TestProxies(id, Abi.Version)
  ) extends MetadataModule:
    def id: String      = "com_acme_proxy"
    def abiVersion: Int = Abi.Version
    def index: Array[String] = Array[String](SpecCodec.encodeIndex(
      Vector(
        IndexEntry(GreeterT, greeterSpec.fullName, greeterSpec.binaryName, ClassKind.Trait, Nil, Seq("java/lang/Object#"), proxyable = true),
        IndexEntry(MetersT, metersSpec.fullName, metersSpec.binaryName, ClassKind.Class, Nil, Seq("scala/AnyVal#"))
      ),
      Nil, Nil, Seq(ProxyShapeSpec(Seq(GreeterT), members))
    ))
    def load(slot: Int): ClassMetadata = slot match
      case 0 => new GreeterMetadata
      case 1 => new MetersMetadata
      case _ => noSuchSlot(slot)
    override def proxies: ProxyModule = proxyModule(id)

  private def fixture(module: TestModule = new TestModule()) =
    val registry = RegistryAssembly.assemble(Vector(module))
    (registry, registry.proxies)

  test("the shape is listed from the index; the shape of a class and of the trait; isProxy is exact") {
    val (registry, factory) = fixture()
    assertEquals(factory.shapes.map(_.toString), Seq("ProxyShape(0, [" + classOf[Greeter].getName + "])"))
    val greeter = registry.bySymbol(SymbolId(GreeterT)).get
    assertEquals(factory.shapeOf(greeter).map(_.id), Some(0))
    assertEquals(factory.shapeFor(Seq(greeter, greeter)).map(_.id), Some(0))
    assertEquals(factory.shapeFor(Seq(registry.bySymbol(SymbolId(MetersT)).get)), None)
    assertEquals(factory.shapeFor(Nil), None)
    assertEquals(factory.proxyability(registry.bySymbol(SymbolId(MetersT)).get).left.map(_.contains("implements no proxyable trait")), Left(true))
    val target = new Friendly("Hello")
    val p      = factory.newProxy(factory.shapes.head, TargetSource.fixed(target), _ => Nil).asInstanceOf[Greeter]
    assert(factory.isProxy(p))
    assert(p.isInstanceOf[GreeterProxy])
    assert(!factory.isProxy(target))
    assert(!factory.isProxy(new ForeignProxy))
    assert(!factory.isProxy(null))
  }

  test("calls reach the target through the dispatcher; value classes pass as their instances; properties are read") {
    val (_, factory) = fixture()
    val target       = new Friendly("Hello")
    val p            = factory.newProxy(factory.shapes.head, TargetSource.fixed(target), _ => Nil).asInstanceOf[Greeter]
    assertEquals(p.greet("Ann"), "Hello, Ann")
    assertEquals(p.greeting, "Hello")
    assertEquals(p.length(new Meters(1.5)).value, 3.0)
  }

  test("the target is resolved once per invocation, before the chain; the chain runs in order; proceedWith is validated") {
    val (_, factory) = fixture()
    val friendly     = new Friendly("Hi")
    var resolved     = 0
    val trace        = new StringBuilder
    def tracing(name: String) = new Interceptor:
      def aroundInvoke(c: InvocationContext): Any =
        trace.append(name).append('>')
        val r = c.proceed()
        trace.append('<').append(name)
        r
    val twice = new Interceptor:
      def aroundInvoke(c: InvocationContext): Any =
        c.proceed()
        c.proceedWith(Seq("Bob"))
    val p = factory.newProxy(
      factory.shapes.head,
      new TargetSource[AnyRef] { def target(): AnyRef = { resolved += 1; friendly } },
      m => if m.name == "greet" then Seq(tracing("A"), tracing("B"), twice) else Nil
    ).asInstanceOf[Greeter]
    assertEquals(p.greet("Ann"), "Hi, Bob")
    assertEquals(resolved, 1)
    assertEquals(friendly.calls, 2)
    assertEquals(trace.toString, "A>B><B<A")
    val bad = factory.newProxy(factory.shapes.head, TargetSource.fixed(friendly), _ => Seq(new Interceptor {
      def aroundInvoke(c: InvocationContext): Any = c.proceedWith(Seq(42))
    })).asInstanceOf[Greeter]
    val e = intercept[ArgumentTypeException](bad.greet("x"))
    assert(e.getMessage.contains("parameter 'name' expects java.lang.String"), e.getMessage)
    intercept[ArgumentCountException](factory.newProxy(factory.shapes.head, TargetSource.fixed(friendly), _ => Seq(new Interceptor {
      def aroundInvoke(c: InvocationContext): Any = c.proceedWith(Seq("a", "b"))
    })).asInstanceOf[Greeter].greet("x"))
  }

  test("a null target or one of the wrong class fails before the chain; object methods follow the policy") {
    val (_, factory) = fixture()
    val nullTarget   = factory.newProxy(factory.shapes.head, TargetSource.fixed[AnyRef](null), _ => Nil).asInstanceOf[Greeter]
    assert(intercept[ArgumentTypeException](nullTarget.greet("x")).getMessage.contains("the target source returned null"))
    val wrong = factory.newProxy(factory.shapes.head, TargetSource.fixed[AnyRef]("not a greeter"), _ => Nil).asInstanceOf[Greeter]
    assert(intercept[ArgumentTypeException](wrong.greet("x")).getMessage.contains("which is not a com.anjunar.scalaee.reflection.runtime.proxy.Greeter"))
    val target   = new Friendly("Hi")
    val identity = factory.newProxy(factory.shapes.head, TargetSource.fixed(target), _ => Nil)
    assert(identity.toString.startsWith("Proxy[" + classOf[Greeter].getName + "]@"))
    assert(identity != target && identity == identity)
    val mixed = factory.newProxy(factory.shapes.head, TargetSource.fixed(target), _ => Nil, ObjectMethods.TargetToString)
    assertEquals(mixed.toString, target.toString)
    assert(mixed != target)
    assertEquals(mixed.hashCode, System.identityHashCode(mixed))
    val delegated = factory.newProxy(factory.shapes.head, TargetSource.fixed(target), _ => Nil, ObjectMethods.Target)
    assert(delegated.equals(target))
    assertEquals(delegated.hashCode, target.hashCode)
  }

  test("proxy options (review finding F6): the ObjectMethods overload is the options overload; a target-less proxy refuses delegation") {
    val (_, factory) = fixture()
    val target  = new Friendly("Hi")
    val options = ProxyOptions.Default.withObjectMethods(ObjectMethods.TargetToString)
    assertEquals(factory.newProxy(factory.shapes.head, TargetSource.fixed(target), _ => Nil, options).toString, target.toString)
    assertEquals(options, ProxyOptions.Default.withObjectMethods(ObjectMethods.TargetToString))
    assertEquals(ProxyOptions.Default.objectMethods, ObjectMethods.Identity)
    val handler: ProxyHandler = (_, _, _) => null
    intercept[IllegalArgumentException](factory.newTargetless(factory.shapes.head, handler, options))
  }

  test("target-less proxies answer through the handler, with value classes in descriptor representation") {
    val (_, factory) = fixture()
    val p = factory.newTargetless(factory.shapes.head, (proxy, member, args) =>
      member.name match
        case "length" => new Meters(args.head.asInstanceOf[Meters].value + 1)
        case other    => other + args.mkString("(", ",", ")")
    ).asInstanceOf[Greeter]
    assertEquals(p.greet("x"), "greet(x)")
    assertEquals(p.greeting, "greeting()")
    assertEquals(p.length(new Meters(1.0)).value, 2.0)
  }

  test("an unregistered combination fails with UnregisteredProxyShapeException, naming the registered shapes") {
    val (registry, factory) = fixture()
    val meters = registry.bySymbol(SymbolId(MetersT)).get
    val e      = intercept[UnregisteredProxyShapeException](factory.newProxy(new ProxyShape(-1, Seq(meters)), TargetSource.fixed(new AnyRef), _ => Nil))
    assert(e.getMessage.contains("No proxy shape [" + classOf[Meters].getName + "] is registered"), e.getMessage)
    assert(e.getMessage.contains("registered: [" + classOf[Greeter].getName + "]"), e.getMessage)
  }

  test("the factory of a registry is created on first use; registry.proxies lists the same shapes") {
    val (registry, _) = fixture()
    assertEquals(registry.proxies.shapes.map(_.interfaces.map(_.binaryName)), Seq(Seq(classOf[Greeter].getName)))
    assertEquals(registry.bySymbol(SymbolId(GreeterT)).get.proxyShape.map(_.id), Some(0))
  }

  test("members resolve by id on their first call; a member list that names an unknown member fails on that call") {
    val wrong = greeterMembers.updated(1, ProxyMemberSpec(GreeterT, ProxyMemberSpec.Invoke, GreeterT + "missing()."))
    val (_, factory) = fixture(new TestModule(members = wrong))
    val p            = factory.newProxy(factory.shapes.head, TargetSource.fixed(new Friendly("Hi")), _ => Nil).asInstanceOf[Greeter]
    assertEquals(p.greet("a"), "Hi, a")
    val e = intercept[MetadataAbiException](p.length(new Meters(1.0)))
    assert(e.getMessage.contains("has no method " + GreeterT + "missing(). for a proxy member"), e.getMessage)
    val owner = greeterMembers.updated(2, ProxyMemberSpec("com/acme/Unknown#", ProxyMemberSpec.Get, "com/acme/Unknown#x()."))
    val (_, f2) = fixture(new TestModule(members = owner))
    val q       = f2.newProxy(f2.shapes.head, TargetSource.fixed(new Friendly("Hi")), _ => Nil).asInstanceOf[Greeter]
    assert(intercept[MetadataAbiException](q.greeting).getMessage.contains("which no module describes"))
  }

  test("the module's proxy classes are checked on the first proxy: present, of this ABI, of this module") {
    def failure(module: TestModule): String =
      val (_, factory) = fixture(module)
      intercept[MetadataAbiException](factory.newProxy(factory.shapes.head, TargetSource.fixed(new Friendly("x")), _ => Nil)).getMessage
    assert(failure(new TestModule(proxyModule = _ => null)).contains("returns no proxy classes (MetadataModule.proxies)"))
    assert(failure(new TestModule(proxyModule = id => new TestProxies(id, Abi.Version - 1))).contains("was generated for ABI " + (Abi.Version - 1)))
    assert(failure(new TestModule(proxyModule = _ => new TestProxies("other", Abi.Version))).contains("returns the proxy classes of module 'other'"))
  }

  // ---- Class proxies (milestone 3): an intercepted subclass (S4) and a delegating class proxy (S5) -----------------

  private val IntT     = Type.Class(SymbolId("scala/Int#"))
  private val CounterT = "com/anjunar/scalaee/reflection/runtime/proxy/Counter#"
  private val TallyT   = "com/anjunar/scalaee/reflection/runtime/proxy/Tally#"

  private def classSpec(id: String, cls: Class[?], methods: Seq[MethodSpec]) = ClassSpec(
    id = id, fullName = id.stripSuffix("#").replace('/', '.'), binaryName = cls.getName,
    kind = ClassKind.Class, runtimeClass = 0, typeParameters = Nil, parents = Seq(Type.Class(SymbolId("java/lang/Object#"))),
    baseTypes = Seq(Type.Class(SymbolId(id))), annotations = Nil,
    constructors = Seq(ConstructorSpec(id + "`<init>`().", 0, true, plain(ParameterSpec("start", IntT, 1, Nil)), Nil)),
    properties = Seq(PropertySpec(id + "current().", "current", PropertyKind.Def, IntT, 1, 0, -1, Nil)),
    methods = methods,
    modifiers = Modifiers.Empty
  )
  private def intMethod(owner: String, name: String, index: Int) =
    MethodSpec(owner + name + "().", name, index, Nil, plain(ParameterSpec("k", IntT, 1, Nil)), IntT, Nil)

  private val counterSpec = classSpec(CounterT, classOf[Counter], Seq(intMethod(CounterT, "add", 0), intMethod(CounterT, "twice", 1)))
  private val tallySpec   = classSpec(TallyT, classOf[Tally], Seq(intMethod(TallyT, "add", 0)))

  final class CounterMetadata extends ClassMetadata:
    override def encoded: Array[String]   = Array[String](SpecCodec.encodeClass(counterSpec))
    override def classes: Array[Class[?]] = Array[Class[?]](classOf[Counter], classOf[Int])
    override def construct(index: Int, args: Array[Any]): Any = new Counter(args(0).asInstanceOf[Int])
    override def get(index: Int, target: AnyRef): Any        = target.asInstanceOf[Counter].current
    override def invoke(index: Int, target: AnyRef, args: Array[Any]): Any = index match
      case 0 => target.asInstanceOf[Counter].add(args(0).asInstanceOf[Int])
      case 1 => target.asInstanceOf[Counter].twice(args(0).asInstanceOf[Int])
      case _ => noSuchMember(index)

  final class TallyMetadata extends ClassMetadata:
    override def encoded: Array[String]   = Array[String](SpecCodec.encodeClass(tallySpec))
    override def classes: Array[Class[?]] = Array[Class[?]](classOf[Tally], classOf[Int])
    override def construct(index: Int, args: Array[Any]): Any = new Tally(args(0).asInstanceOf[Int])
    override def get(index: Int, target: AnyRef): Any        = target.asInstanceOf[Tally].current
    override def invoke(index: Int, target: AnyRef, args: Array[Any]): Any = index match
      case 0 => target.asInstanceOf[Tally].add(args(0).asInstanceOf[Int])
      case _ => noSuchMember(index)

  final class ClassProxies(moduleId: String) extends ProxyModule:
    def id: String      = moduleId
    def abiVersion: Int = Abi.Version
    def newProxy(shape: Int, h: ProxyHandle): AnyRef = shape match
      case 0 => new TallyProxy(h)
      case _ => noSuchShape(shape)
    override def newIntercepted(entry: Int, h: ProxyHandle, args: Array[Any]): AnyRef = entry match
      case 0 => new CounterIntercepted(h, args(0).asInstanceOf[Int])
      case _ => noSuchIntercepted(entry)

  final class ClassModule extends MetadataModule:
    def id: String      = "com_acme_classes"
    def abiVersion: Int = Abi.Version
    def index: Array[String] = Array[String](SpecCodec.encodeIndex(
      Vector(
        IndexEntry(CounterT, counterSpec.fullName, counterSpec.binaryName, ClassKind.Class, Nil, Seq("java/lang/Object#"),
          notDelegable = Some("the initialiser of Counter initialises initial with code (line 3)")),
        IndexEntry(MetersT, metersSpec.fullName, metersSpec.binaryName, ClassKind.Class, Nil, Seq("scala/AnyVal#")),
        IndexEntry(TallyT, tallySpec.fullName, tallySpec.binaryName, ClassKind.Class, Nil, Seq("java/lang/Object#"),
          notInterceptable = Some("left out for the test"))
      ),
      Nil, Nil,
      Seq(ProxyShapeSpec(Seq(TallyT), Seq(
        ProxyMemberSpec(TallyT, ProxyMemberSpec.Invoke, TallyT + "add()."), ProxyMemberSpec(TallyT, ProxyMemberSpec.Get, TallyT + "current().")))),
      Seq(InterceptedSpec(CounterT, Seq(
        ProxyMemberSpec(CounterT, ProxyMemberSpec.Invoke, CounterT + "add()."), ProxyMemberSpec(CounterT, ProxyMemberSpec.Invoke, CounterT + "twice()."),
        ProxyMemberSpec(CounterT, ProxyMemberSpec.Get, CounterT + "current().")
      )))
    ))
    def load(slot: Int): ClassMetadata = slot match
      case 0 => new CounterMetadata
      case 1 => new MetersMetadata
      case 2 => new TallyMetadata
      case _ => noSuchSlot(slot)
    override def proxies: ProxyModule = new ClassProxies(id)

  private def classFixture() =
    val registry = RegistryAssembly.assemble(Vector(new ClassModule))
    def d[T](id: String) = registry.bySymbol(SymbolId(id)).get.asInstanceOf[ClassDescriptor[T]]
    (registry.proxies, d[Counter](CounterT), d[Tally](TallyT), d[Meters](MetersT))

  test("intercepted: the constructor runs once with the arguments and its own calls are not intercepted; later calls and self-invocation are") {
    val (factory, counter, _, _) = classFixture()
    assertEquals(factory.interceptable(counter), Right(()))
    val trace = new StringBuilder
    val tracing = new Interceptor:
      def aroundInvoke(c: InvocationContext): Any =
        trace.append(c.member.name).append(c.parameters.mkString("(", ",", ") "))
        c.proceed()
    val inst = factory.newIntercepted(counter, Seq(5), _ => Seq(tracing))
    assert(inst.isInstanceOf[CounterIntercepted])
    assertEquals(inst.initial, 5)
    assertEquals(trace.toString, "")
    assert(factory.isProxy(inst))
    assertEquals(inst.add(2), 7)
    assertEquals(inst.twice(1), 17)
    assertEquals(inst.current, 9)
    assertEquals(trace.toString, "add(2) twice(1) add(1) add(1) current() ")
    // The class's own equals, hashCode and toString (Object's here).
    assert(inst.toString.contains("CounterIntercepted"), inst.toString)
    assertEquals(inst.hashCode, System.identityHashCode(inst))
  }

  test("intercepted: proceedToTarget skips the rest of the chain, so a framework suppresses self-invocation with its own state") {
    val (factory, counter, _, _) = classFixture()
    val inside = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap[AnyRef, java.lang.Boolean]())
    val calls  = new StringBuilder
    val suppress = new Interceptor:
      def aroundInvoke(c: InvocationContext): Any =
        val t = c.target.asInstanceOf[AnyRef]
        if inside.contains(t) then c.proceedToTarget()
        else
          inside.add(t)
          try c.proceed()
          finally inside.remove(t)
    val counting = new Interceptor:
      def aroundInvoke(c: InvocationContext): Any =
        calls.append(c.member.name).append(' ')
        c.proceed()
    val inst = factory.newIntercepted(counter, Seq(0), _ => Seq(suppress, counting))
    assertEquals(inst.twice(2), 6)
    assertEquals(calls.toString, "twice ")
    assertEquals(inst.add(1), 5)
    assertEquals(calls.toString, "twice add ")
  }

  test("intercepted: the constructor arguments are validated; a class without an intercepted subclass says why") {
    val (factory, counter, tally, meters) = classFixture()
    intercept[ArgumentTypeException](factory.newIntercepted(counter, Seq("five"), _ => Nil))
    intercept[ArgumentCountException](factory.newIntercepted(counter, Nil, _ => Nil))
    assert(factory.interceptable(meters).left.exists(_.contains("has no intercepted subclass (S4): it requests no proxy")), factory.interceptable(meters))
    assert(factory.interceptable(tally).left.exists(_.contains("left out for the test")))
    val e = intercept[UnregisteredProxyShapeException](factory.newIntercepted(tally, Seq(1), _ => Nil))
    assert(e.getMessage.contains("left out for the test"), e.getMessage)
  }

  test("a delegating class proxy: classShape and shapeFor find it, calls reach the target, a handler answers a target-less one") {
    val (factory, counter, tally, meters) = classFixture()
    val shape = factory.classShape(tally).toOption.get
    assertEquals(shape.interfaces.map(_.binaryName), Seq(classOf[Tally].getName))
    assertEquals(factory.shapeFor(Seq(tally)).map(_.id), Some(shape.id))
    val target = new Tally(10)
    val p      = factory.newProxy(shape, TargetSource.fixed(target), _ => Nil).asInstanceOf[Tally]
    assert(p.isInstanceOf[TallyProxy] && factory.isProxy(p))
    assertEquals(p.add(1), 11)
    assertEquals(target.current, 11)
    assertEquals(p.current, 11)
    assert(p.toString.startsWith("Proxy[" + classOf[Tally].getName + "]@"), p.toString)
    val t = factory.newTargetless(shape, (_, m, _) => if m.name == "add" then 100 else -1).asInstanceOf[Tally]
    assertEquals(t.add(1), 100)
    assertEquals(t.current, -1)
    assert(factory.classShape(counter).left.exists(_.contains("has no delegating class proxy (S5): the initialiser of Counter")), factory.classShape(counter))
    assert(factory.classShape(meters).left.exists(_.contains("requests no proxy")))
  }

  test("a checked exception the trait does not declare passes through the proxy unchanged") {
    val (_, factory) = fixture()
    val failing = new Greeter:
      def greet(name: String): String = throw new java.io.IOException("undeclared " + name)
      def length(m: Meters): Meters   = m
      def greeting: String            = "x"
    val p = factory.newProxy(factory.shapes.head, TargetSource.fixed(failing), _ => Nil).asInstanceOf[Greeter]
    val e = intercept[java.io.IOException](p.greet("y"))
    assertEquals(e.getMessage, "undeclared y")
  }

  test("an invocation's attributes: the operations of a concurrent map (milestone 5: no TrieMap, which Scala.js does not link)") {
    val a = new Attributes
    assertEquals(a.putIfAbsent("k", 1), None)
    assertEquals(a.putIfAbsent("k", 2), Some(1))
    assert(!a.replace("k", 2, 3))
    assert(a.replace("k", 1, 3))
    assertEquals(a.replace("k", 4), Some(3))
    assertEquals(a.replace("absent", 5), None)
    assert(!a.contains("absent"))
    assert(!a.remove("k", 3))
    a("other") = "x"
    assertEquals(a.toMap, Map[String, Any]("k" -> 4, "other" -> "x"))
    assert(a.remove("k", 4))
    a -= "other"
    assert(a.isEmpty)
  }

  // ---- The test kit (scala-ee-reflection-testkit, 6c) against proxies in generated form ----------------------------

  test("test kit: a recording interceptor and a switchable target source on a contextual proxy") {
    import com.anjunar.scalaee.reflection.testkit.*
    val (registry, factory) = fixture()
    val log    = new RecordingInterceptor
    val source = SwitchableTargetSource[AnyRef](new Friendly("Hello"))
    val p      = factory.newProxy(factory.shapes.head, source, _ => Seq(log)).asInstanceOf[Greeter]
    assertEquals(p.greet("Ann"), "Hello, Ann")
    source.set(new Friendly("Hi"))
    assertEquals(p.greeting, "Hi")
    assertEquals(log.calls.map(_.toString), Seq("greet(Ann)", "greeting()"))
    val greeter = registry.bySymbol(SymbolId(GreeterT)).get
    assert(log.calls.head.member eq TestKit.member(greeter, "greet"))
    assertEquals(source.resolutions, 2)
    source.unset()
    intercept[IllegalStateException](p.greet("x"))
  }

  test("test kit: a stub handler answers a target-less proxy and names a call it has no answer for") {
    import com.anjunar.scalaee.reflection.testkit.*
    val (_, factory) = fixture()
    val handler = StubHandler.byName("greet" -> (args => "stub " + args.head), "length" -> (args => new Meters(args.head.asInstanceOf[Meters].value + 1)))
    val p       = factory.newTargetless(factory.shapes.head, handler).asInstanceOf[Greeter]
    assertEquals(p.greet("x"), "stub x")
    assertEquals(p.length(new Meters(1.0)).value, 2.0)
    assertEquals(intercept[UnsupportedOperationException](p.greeting).getMessage, "StubHandler has no answer for greeting()")
    assertEquals(handler.calls.map(_.name), Seq("greet", "length", "greeting"))
  }

  test("test kit: InterceptorChain.run gives an interceptor what a proxy gives it, validation of proceedWith included") {
    import com.anjunar.scalaee.reflection.testkit.*
    val (registry, factory) = fixture()
    val greet = TestKit.member(registry.bySymbol(SymbolId(GreeterT)).get, "greet")
    val upper: Interceptor = c => c.proceedWith(c.parameters.map(_.toString.toUpperCase))
    val viaProxy = factory.newProxy(factory.shapes.head, TargetSource.fixed(new Friendly("Hi")), _ => Seq(upper)).asInstanceOf[Greeter].greet("ann")
    val viaChain = InterceptorChain.run(greet, Seq("ann"), Seq(upper), target = new Friendly("Hi"))(args => new Friendly("Hi").greet(args.head.asInstanceOf[String]))
    assertEquals(viaChain, viaProxy)
    val wrong: Interceptor = _.proceedWith(Seq(42))
    val fromProxy = intercept[ArgumentTypeException](factory.newProxy(factory.shapes.head, TargetSource.fixed(new Friendly("Hi")), _ => Seq(wrong)).asInstanceOf[Greeter].greet("x"))
    val fromChain = intercept[ArgumentTypeException](InterceptorChain.run(greet, Seq("x"), Seq(wrong))(_.head))
    assert(fromProxy.getMessage.contains("parameter 'name' expects java.lang.String"), fromProxy.getMessage)
    assert(fromChain.getMessage.contains("parameter 'name' expects java.lang.String"), fromChain.getMessage)
  }
