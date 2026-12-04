package com.anjunar.scalaee.reflection.testkit

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*

/** Members built by hand: the kit needs nothing from a registry. The runtime's suite runs the kit against generated-form
  * proxies (ProxyRuntimeSuite).
  */
object Stubs:

  trait NoAnnotations extends AnnotatedElement:
    def declaredAnnotations: Seq[Annotation]            = Nil
    def annotations: Seq[Annotation]                    = Nil
    def annotation[A](using TypeToken[A]): Option[A]    = None
    def annotationsOf[A](using TypeToken[A]): Seq[A]    = Nil
    def findAnnotation[A](using TypeToken[A]): Option[Annotation] = None
    def isAnnotated[A](using TypeToken[A]): Boolean     = false

  trait StubMember extends Member, NoAnnotations:
    def id: SymbolId                        = SymbolId("stub/Greeter#" + name + "().")
    def declaringClass: ClassDescriptor[?]  = throw new UnsupportedOperationException("stub")
    def isInherited: Boolean                = false
    def visibility: Visibility              = Visibility.Public
    override def toString: String           = "stub.Greeter." + name

  final class StubParameter(val name: String, val index: Int, val runtimeClass: Class[?]) extends Parameter, NoAnnotations:
    def tpe: Type             = Type.Class(SymbolId("stub/" + runtimeClass.getName + "#"))
    def hasDefault: Boolean   = false
    def isByName: Boolean     = false
    def isRepeated: Boolean   = false

  final class StubExecutable(val name: String, parameterClasses: Class[?]*) extends Executable, StubMember:
    val parameters: Seq[Parameter]          = parameterClasses.zipWithIndex.map((c, i) => new StubParameter("p" + i, i, c))
    def parameterLists: Seq[ParameterList]  = Seq(ParameterList(ParameterListKind.Regular, parameters))
    def typeParameters: Seq[TypeParameter]  = Nil
    def invocability: Invocability          = Invocability.Invocable

  final class StubProperty(val name: String, val runtimeClass: Class[?]) extends Property[Any, Any], StubMember:
    def tpe: Type                                           = Type.Class(SymbolId("stub/" + runtimeClass.getName + "#"))
    def kind: PropertyKind                                  = PropertyKind.Var
    def isWritable: Boolean                                 = true
    def isReadable: Boolean                                 = true
    def get(target: Any): Any                               = ???
    def set(target: Any, value: Any): Unit                  = ???
    def setAny(target: Any, value: Any): Unit               = ???
    def isUpdatable: Boolean                                = false
    def updated(target: Any, value: Any): Any               = ???
    def updatedAny(target: Any, value: Any): Any            = ???
    def constructorParameter: Option[Parameter]             = None
    def typed[W](using TypeToken[W]): Option[Property[Any, W]] = None

class TestKitSuite extends munit.FunSuite:
  import Stubs.*

  private val greet = new StubExecutable("greet", classOf[String])
  private val count = new StubExecutable("count", classOf[Int])
  private val text  = new StubProperty("text", classOf[String])

  /** An interceptor from a function, typed for `Seq(...)`. */
  private def ic(f: InvocationContext => Any): Interceptor = c => f(c)

  private def tracing(name: String, trace: StringBuilder): Interceptor = context =>
    trace.append(name).append('>')
    val r = context.proceed()
    trace.append('<').append(name)
    r

  test("the chain runs in order around the terminal, which receives the arguments the chain passes on") {
    val trace = new StringBuilder
    val result = InterceptorChain.run(greet, Seq("Ann"), Seq(tracing("A", trace), tracing("B", trace))) { args =>
      trace.append("T")
      "Hello, " + args.head
    }
    assertEquals(result, "Hello, Ann")
    assertEquals(trace.toString, "A>B>T<B<A")
  }

  test("proceedWith replaces the arguments for the rest of the chain and is validated as a proxy validates them") {
    val log     = new RecordingInterceptor
    val replace: Interceptor = _.proceedWith(Seq("Bob"))
    assertEquals(InterceptorChain.run(greet, Seq("Ann"), Seq(replace, log))(args => args.head), "Bob")
    assertEquals(log.calls.map(_.parameters), Seq(Seq("Bob")))
    val wrongType = intercept[ArgumentTypeException](InterceptorChain.run(greet, Seq("Ann"), Seq(ic(_.proceedWith(Seq(42)))))(_.head))
    assert(wrongType.getMessage.contains("stub.Greeter.greet: parameter 'p0' expects java.lang.String, got java.lang.Integer"), wrongType.getMessage)
    intercept[ArgumentCountException](InterceptorChain.run(greet, Seq("Ann"), Seq(ic(_.proceedWith(Seq("a", "b")))))(_.head))
    // Primitives through their boxes; null only for reference types.
    assertEquals(InterceptorChain.run(count, Seq(1), Seq(ic(_.proceedWith(Seq(2)))))(_.head), 2)
    intercept[ArgumentTypeException](InterceptorChain.run(count, Seq(1), Seq(ic(_.proceedWith(Seq(null)))))(_.head))
    intercept[ArgumentTypeException](InterceptorChain.run(count, Seq(1), Seq(ic(_.proceedWith(Seq(2L)))))(_.head))
    assertEquals(InterceptorChain.run(greet, Seq("Ann"), Seq(ic(_.proceedWith(Seq(null)))))(_.head), null)
  }

  test("a property read takes no arguments, a write one value of the property's class") {
    assertEquals(InterceptorChain.run(text, Nil, Seq(ic(_.proceedWith(Nil))))(_ => "read"), "read")
    intercept[ArgumentCountException](InterceptorChain.run(text, Nil, Seq(ic(_.proceedWith(Seq("x")))))(_ => "read"))
    assertEquals(InterceptorChain.run(text, Seq("a"), Seq(ic(_.proceedWith(Seq("b")))))(_.head), "b")
    intercept[ArgumentTypeException](InterceptorChain.run(text, Seq("a"), Seq(ic(_.proceedWith(Seq(1)))))(_.head))
  }

  test("proceedToTarget skips the rest of the chain; proceed may run twice; attributes are shared; exceptions pass unchanged") {
    val trace = new StringBuilder
    val skip: Interceptor = _.proceedToTarget()
    assertEquals(InterceptorChain.run(greet, Seq("Ann"), Seq(skip, tracing("never", trace)))(_.head), "Ann")
    assertEquals(trace.toString, "")
    var terminal = 0
    val twice: Interceptor = c => { c.proceed(); c.proceed() }
    InterceptorChain.run(greet, Seq("Ann"), Seq(twice)) { _ => terminal += 1; () }
    assertEquals(terminal, 2)
    val first: Interceptor  = c => { c.attributes.put("seen", "first"); c.proceed() }
    val second: Interceptor = c => c.attributes.get("seen")
    assertEquals(InterceptorChain.run(greet, Seq("Ann"), Seq(first, second), target = "the target")(_ => ()), Some("first"))
    val target: Interceptor = _.target
    assertEquals(InterceptorChain.run(greet, Seq("Ann"), Seq(target), target = "the target")(_ => ()), "the target")
    val e = intercept[java.io.IOException](InterceptorChain.run(greet, Seq("Ann"), Nil)(_ => throw new java.io.IOException("boom")))
    assertEquals(e.getMessage, "boom")
  }

  test("RecordingInterceptor records member and arguments in order; callsTo filters by name; clear forgets") {
    val log = new RecordingInterceptor
    InterceptorChain.run(greet, Seq("Ann"), Seq(log))(_ => ())
    InterceptorChain.run(count, Seq(3), Seq(log))(_ => ())
    InterceptorChain.run(greet, Seq("Bob"), Seq(log))(_ => ())
    assertEquals(log.calls.map(_.toString), Seq("greet(Ann)", "count(3)", "greet(Bob)"))
    assertEquals(log.callsTo("greet").map(_.parameters.head), Seq("Ann", "Bob"))
    assert(log.calls.head.member eq greet)
    log.clear()
    assertEquals(log.calls, Nil)
  }

  test("StubHandler answers what it is defined for, records every call, and names an unexpected one") {
    val handler = StubHandler.byName("greet" -> (args => "Hi " + args.head))
    assertEquals(handler.invoke(new AnyRef, greet, Seq("Ann")), "Hi Ann")
    val e = intercept[UnsupportedOperationException](handler.invoke(new AnyRef, count, Seq(1)))
    assertEquals(e.getMessage, "StubHandler has no answer for count(1)")
    assertEquals(handler.calls.map(_.name), Seq("greet", "count"))
    val partial = StubHandler { case RecordedCall(m, Seq(n: Int)) if m.name == "count" => n + 1 }
    assertEquals(partial.invoke(new AnyRef, count, Seq(1)), 2)
  }

  test("SwitchableTargetSource gives the current target, counts resolutions, and fails without one") {
    val source = SwitchableTargetSource("first")
    assertEquals(source.target(), "first")
    source.set("second")
    assertEquals(source.target(), "second")
    source.unset()
    intercept[IllegalStateException](source.target())
    assertEquals(source.resolutions, 3)
    val empty = SwitchableTargetSource.empty[String]
    intercept[IllegalStateException](empty.target())
  }
