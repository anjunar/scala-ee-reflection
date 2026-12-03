package com.anjunar.scalaee.reflection.runtime.proxy

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.anjunar.scalaee.reflection.runtime.RegistryAssembly
import com.anjunar.scalaee.reflection.spi.*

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
    modifiers = Modifiers.Empty.copy(isAbstract = true)
  )

  private val metersSpec = ClassSpec(
    id = MetersT, fullName = "com.anjunar.scalaee.reflection.runtime.proxy.Meters", binaryName = classOf[Meters].getName,
    kind = ClassKind.Class, runtimeClass = 0, typeParameters = Nil, parents = Seq(Type.Class(SymbolId("scala/AnyVal#"))),
    baseTypes = Seq(Type.Class(SymbolId(MetersT))), annotations = Nil,
    constructors = Seq(ConstructorSpec(MetersT + "`<init>`().", 0, true, plain(ParameterSpec("value", Dbl, 1, Nil)), Nil)),
    properties = Seq(PropertySpec(MetersT + "value.", "value", PropertyKind.Val, Dbl, 1, 0, -1, Nil, field = Some(FieldSpec()), constructorParameter = 0)),
    methods = Nil,
    modifiers = Modifiers.Empty.copy(isFinal = true, isValueClass = true)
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
