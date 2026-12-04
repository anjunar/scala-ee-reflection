package com.anjunar.scalaee.reflection.runtime

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.spi.*
import com.anjunar.scalaee.reflection.internal.*

/** The descriptor layer above the SPI (docs/phase1/spi-finalisation.md, milestone 5): what reaches the dispatcher on the
  * successful path (the caller's array, unchanged; a copy only for sequences that are not an immutable array sequence),
  * and the error model of 7.5 with the validation rules of 10.3, message by message, in the order of draft 0.7.
  */
class DescriptorCallSuite extends munit.FunSuite:

  final class Calc(var count: Int, val label: String):
    def add(a: Int, b: Long): Long = a + b
    def echo(x: Any): Any          = x
    def none(): Int                = 7

  private val Id    = "test/Calc#"
  private def t(s: String) = Type.Class(SymbolId(s))
  private val IntT  = t("scala/Int#")
  private val LongT = t("scala/Long#")
  private val StrT  = t("java/lang/String#")
  private val AnyT  = t("scala/Any#")
  private def p(name: String, tpe: Type, cls: Int) = ParameterSpec(name, tpe, cls, Seq.empty)
  private def plain(ps: ParameterSpec*)            = Seq(ParameterClause(ClauseKind.Plain, ps))

  // classes(0) Calc, (1) int, (2) long, (3) String, (4) Object
  private val spec = ClassSpec(
    id = Id,
    fullName = "test.Calc",
    binaryName = classOf[Calc].getName,
    kind = ClassKind.Class,
    runtimeClass = 0,
    typeParameters = Seq.empty,
    parents = Seq(t("java/lang/Object#")),
    baseTypes = Seq(t(Id), t("java/lang/Object#")),
    annotations = Seq.empty,
    constructors = Seq(ConstructorSpec(Id + "`<init>`().", 0, true, plain(p("count", IntT, 1), p("label", StrT, 3)), Seq.empty)),
    properties = Seq(
      PropertySpec(Id + "count.", "count", PropertyKind.Var, IntT, 1, 0, 0, Seq.empty),
      PropertySpec(Id + "label.", "label", PropertyKind.Val, StrT, 3, 1, -1, Seq.empty)
    ),
    methods = Seq(
      MethodSpec(Id + "add().", "add", 0, Seq.empty, plain(p("a", IntT, 1), p("b", LongT, 2)), LongT, Seq.empty, None),
      MethodSpec(Id + "echo().", "echo", 1, Seq.empty, plain(p("x", AnyT, 4)), AnyT, Seq.empty, None),
      MethodSpec(Id + "none().", "none", 2, Seq.empty, plain(), IntT, Seq.empty, None),
      MethodSpec(Id + "later().", "later", -1, Seq.empty, plain(p("x", IntT, 1)), IntT, Seq.empty, Some("inline method"))
    )
  )

  /** What the generator would emit for `Calc`, by hand, recording the argument array it receives. */
  final class CalcMetadata extends ClassMetadata:
    var received: Array[Any] = null
    override def encoded: Array[String]   = Array[String](SpecCodec.encodeClass(spec))
    override def classes: Array[Class[?]] = Array[Class[?]](classOf[Calc], classOf[Int], classOf[Long], classOf[String], classOf[Object])
    override def construct(index: Int, args: Array[Any]): Any =
      received = args
      (index: @scala.annotation.switch) match
        case 0 => new Calc(args(0).asInstanceOf[Int], args(1).asInstanceOf[String])
        case _ => noSuchMember(index)
    override def get(index: Int, target: AnyRef): Any =
      val c = target.asInstanceOf[Calc]
      (index: @scala.annotation.switch) match
        case 0 => c.count
        case 1 => c.label
        case _ => noSuchMember(index)
    override def set(index: Int, target: AnyRef, value: Any): Unit =
      val c = target.asInstanceOf[Calc]
      (index: @scala.annotation.switch) match
        case 0 => c.count = value.asInstanceOf[Int]
        case _ => noSuchMember(index)
    override def invoke(index: Int, target: AnyRef, args: Array[Any]): Any =
      received = args
      val c = target.asInstanceOf[Calc]
      (index: @scala.annotation.switch) match
        case 0 => c.add(args(0).asInstanceOf[Int], args(1).asInstanceOf[Long])
        case 1 => c.echo(args(0))
        case 2 => c.none()
        case _ => noSuchMember(index)

  private val metadata = new CalcMetadata

  private val module = new MetadataModule:
    def id: String           = "com_acme_calc"
    def abiVersion: Int      = Abi.Version
    def index: Array[String] = Array[String](SpecCodec.encodeIndex(Vector(IndexEntry(Id, "test.Calc", classOf[Calc].getName, ClassKind.Class, Seq.empty, Seq("java/lang/Object#")))))
    def load(slot: Int): ClassMetadata = metadata

  private val d     = RegistryAssembly.assemble(Vector(module)).bySymbol(SymbolId(Id)).get.asInstanceOf[ClassDescriptor[Any]]
  private val ctor  = d.primaryConstructor.get
  private val count = d.property("count").get.asInstanceOf[Property[Any, Any]]
  private val label = d.property("label").get.asInstanceOf[Property[Any, Any]]
  private val add   = d.methodsNamed("add").head
  private val echo  = d.methodsNamed("echo").head
  private val none  = d.methodsNamed("none").head
  private val later = d.methodsNamed("later").head
  private val calc  = new Calc(1, "c")

  private def message[E <: Throwable](body: => Any)(using ct: scala.reflect.ClassTag[E]): String =
    intercept[E](body).getMessage

  test("successful calls: the caller's array reaches the dispatcher unchanged") {
    val args = Array[Any](Integer.valueOf(2), java.lang.Long.valueOf(3L))
    assertEquals(add.invoke(calc, args*), 5L: Any)
    assert(metadata.received eq args, "the varargs array of the call site is passed on, not copied")
    val row = Array[Any](Integer.valueOf(4), "row")
    val created = ctor.newInstance(row*).asInstanceOf[Calc]
    assert(metadata.received eq row)
    assertEquals((created.count, created.label), (4, "row"))
    // a literal varargs call: an immutable ArraySeq over a fresh array, also passed on
    assertEquals(echo.invoke(calc, "x"), "x": Any)
    assertEquals(metadata.received.toSeq, Seq[Any]("x"))
    assertEquals(none.invoke(calc), 7: Any)
    assertEquals(metadata.received.length, 0)
  }

  test("a sequence that is not an array sequence (a List, a Vector) is copied once, so that what is validated is dispatched") {
    val list = List[Any](Integer.valueOf(2), java.lang.Long.valueOf(3L))
    assertEquals(add.invoke(calc, list*), 5L: Any)
    assertEquals(metadata.received.toSeq, list)
    val vector = Vector[Any](Integer.valueOf(2), java.lang.Long.valueOf(5L))
    assertEquals(add.invoke(calc, vector*), 7L: Any)
    assertEquals(metadata.received.toSeq, vector)
    // a call without arguments that is not an array sequence gets the shared empty array
    assertEquals(none.invoke(calc, Nil*), 7: Any)
    assertEquals(metadata.received.length, 0)
    assert(metadata.received eq ArgumentArrays.Empty)
  }

  test("properties: get, set, setAny") {
    val c = new Calc(1, "c")
    assertEquals(count.get(c), 1: Any)
    count.set(c, 5)
    count.setAny(c, Integer.valueOf(6))
    assertEquals(c.count, 6)
    assertEquals(label.get(c), "c": Any)
  }

  test("the error model of 7.5: every message of draft 0.7, in its order of checks") {
    val where = "test.Calc.add(a: Int, b: Long)"
    // not invocable comes first, before the target and the arguments
    assertEquals(message[NotInvocableException](later.invoke(null, "x", "y")), "test.Calc.later(x: Int) is not invocable: inline method")
    // the target, before the arguments
    assertEquals(message[ArgumentTypeException](add.invoke(null)), s"$where: target is null")
    assertEquals(message[ArgumentTypeException](add.invoke("calc", 1)), s"$where: target must be a test.Calc, got java.lang.String")
    // the count, before the values
    assertEquals(message[ArgumentCountException](add.invoke(calc, null)), s"$where: expected 2 argument(s), got 1")
    assertEquals(message[ArgumentCountException](none.invoke(calc, 1)), "test.Calc.none(): expected 0 argument(s), got 1")
    // the values, in order: null for a primitive, then the class, without numeric widening
    assertEquals(message[ArgumentTypeException](add.invoke(calc, null, 2)), s"$where: parameter 'a' of type int does not accept null")
    assertEquals(message[ArgumentTypeException](add.invoke(calc, 1, 2)), s"$where: parameter 'b' expects long, got java.lang.Integer")
    assertEquals(message[ArgumentTypeException](add.invoke(calc, 1L, 2L)), s"$where: parameter 'a' expects int, got java.lang.Long")
    assertEquals(message[ArgumentTypeException](add.invoke(calc, List[Any](1, "2")*)), s"$where: parameter 'b' expects long, got java.lang.String")
    // a parameter of class Object accepts everything, null included
    assertEquals(echo.invoke(calc, null), null)
    // constructors
    val init = "test.Calc.<init>(count: Int, label: String)"
    assertEquals(message[ArgumentCountException](ctor.newInstance(1)), s"$init: expected 2 argument(s), got 1")
    assertEquals(message[ArgumentTypeException](ctor.newInstance("1", "x")), s"$init: parameter 'count' expects int, got java.lang.String")
    assertEquals(ctor.newInstance(1, null).asInstanceOf[Calc].label, null)
    // properties
    assertEquals(message[ArgumentTypeException](count.get(null)), "property test.Calc.count: target is null")
    assertEquals(message[ArgumentTypeException](count.get(3)), "property test.Calc.count: target must be a test.Calc, got java.lang.Integer")
    assertEquals(message[ReadOnlyPropertyException](label.setAny(null, null)), "property test.Calc.label is read-only")
    assertEquals(message[ArgumentTypeException](count.setAny(null, 1)), "property test.Calc.count: target is null")
    assertEquals(message[ArgumentTypeException](count.setAny(calc, "1")), "property test.Calc.count: value expects int, got java.lang.String")
    assertEquals(message[ArgumentTypeException](count.setAny(calc, null)), "property test.Calc.count: value of type int does not accept null")
    assertEquals(message[ArgumentTypeException](count.set(calc, 1L)), "property test.Calc.count: value expects int, got java.lang.Long")
  }
