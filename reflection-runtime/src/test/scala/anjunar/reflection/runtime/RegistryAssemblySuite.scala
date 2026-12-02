package anjunar.reflection.runtime

import anjunar.reflection.*
import anjunar.reflection.spi.*

/** Registry assembly with hand-built modules (docs/phase1/abi2.md): the ABI check, and the decoding of the index and of
  * a class specification through the runtime's own path.
  */
class RegistryAssemblySuite extends munit.FunSuite:

  private val Str = Type.Class(SymbolId("java/lang/String#"))

  final class Point(var label: String)

  private val pointId = "test/Point#"

  private val pointSpec = ClassSpec(
    id = pointId,
    fullName = "test.Point",
    binaryName = classOf[Point].getName,
    kind = ClassKind.Class,
    runtimeClass = 0,
    typeParameters = Seq.empty,
    parents = Seq(Type.Class(SymbolId("java/lang/Object#"))),
    baseTypes = Seq(Type.Class(SymbolId(pointId)), Type.Class(SymbolId("java/lang/Object#"))),
    annotations = Seq.empty,
    constructors = Seq(ConstructorSpec(pointId + "`<init>`().", 0, true, Seq(ParameterClause(ClauseKind.Plain, Seq(ParameterSpec("label", Str, 1, Seq.empty)))), Seq.empty)),
    properties = Seq(PropertySpec(pointId + "label.", "label", PropertyKind.Var, Str, 1, 0, 0, Seq.empty)),
    methods = Seq(MethodSpec(pointId + "inline().", "inline", -1, Seq.empty, Seq(ParameterClause(ClauseKind.Plain, Seq.empty)), Str, Seq.empty, Some("inline method")))
  )

  private val pointEntry = IndexEntry(pointId, "test.Point", classOf[Point].getName, ClassKind.Class, Seq.empty, Seq("java/lang/Object#"))

  /** What the generator would emit for `Point`, written by hand. */
  final class PointMetadata(encodedText: String) extends ClassMetadata:
    override def encoded: Array[String]       = Array[String](encodedText)
    override def classes: Array[Class[?]]     = Array[Class[?]](classOf[Point], classOf[String])
    override def construct(index: Int, args: Array[Any]): Any = (index: @scala.annotation.switch) match
      case 0 => new Point(args(0).asInstanceOf[String])
      case _ => noSuchMember(index)
    override def get(index: Int, target: AnyRef): Any = (index: @scala.annotation.switch) match
      case 0 => target.asInstanceOf[Point].label
      case _ => noSuchMember(index)
    override def set(index: Int, target: AnyRef, value: Any): Unit = (index: @scala.annotation.switch) match
      case 0 => target.asInstanceOf[Point].label = value.asInstanceOf[String]
      case _ => noSuchMember(index)

  final class TestModule(val id: String, val abiVersion: Int, specText: String = SpecCodec.encodeClass(pointSpec)) extends MetadataModule:
    var indexCalls = 0
    def index: Array[String] =
      indexCalls += 1
      Array[String](SpecCodec.encodeIndex(Vector(pointEntry)))
    def load(slot: Int): ClassMetadata = (slot: @scala.annotation.switch) match
      case 0 => new PointMetadata(specText)
      case _ => noSuchSlot(slot)

  test("a module generated for another ABI is rejected with its id and the supported range, before its index is read") {
    for version <- Seq(1, 4) do
      val module = new TestModule("com_acme_old", version)
      val e      = intercept[MetadataAbiException](RegistryAssembly.assemble(Vector(module)))
      assert(e.getMessage.contains("'com_acme_old'"), e.getMessage)
      assert(e.getMessage.contains("ABI " + version), e.getMessage)
      assert(e.getMessage.contains("supports ABI 2 to 3"), e.getMessage)
      assertEquals(module.indexCalls, 0)
  }

  test("ABI 2: the index is decoded at assembly, the specification on first member access") {
    val module   = new TestModule("com_acme_test", 2)
    val registry = RegistryAssembly.assemble(Vector(module))
    assertEquals(module.indexCalls, 1)
    assertEquals(registry.modules, Seq(ModuleInfo("com_acme_test", 2, Seq(SymbolId(pointId)))))
    val d = registry.bySymbol(SymbolId(pointId)).get.asInstanceOf[ClassDescriptor[Point]]
    assertEquals(d.fullName, "test.Point")
    assertEquals(d.runtimeClass, classOf[Point])
    val p = d.primaryConstructor.get.newInstance("a")
    val label = d.property("label").get
    assertEquals(label.runtimeClass, classOf[String])
    label.setAny(p, "b")
    assertEquals(label.get(p): Any, "b": Any)
    val e = intercept[NotInvocableException](d.methods.head.invoke(p))
    assertEquals(e.getMessage, "test.Point.inline() is not invocable: inline method")
  }

  test("a malformed specification fails on first member access with the module and slot, not at assembly") {
    val module   = new TestModule("com_acme_broken", 2, SpecCodec.encodeClass(pointSpec).replace("label", "lab%el"))
    val registry = RegistryAssembly.assemble(Vector(module))
    val d        = registry.bySymbol(SymbolId(pointId)).get
    assertEquals(d.fullName, "test.Point")
    val e = intercept[MetadataAbiException](d.properties)
    assert(e.getMessage.contains("module 'com_acme_broken', slot 0 (test/Point#)"), e.getMessage)
  }

  test("an index entry and a specification that name different classes are rejected") {
    val other    = SpecCodec.encodeClass(pointSpec.copy(id = "test/Other#"))
    val registry = RegistryAssembly.assemble(Vector(new TestModule("com_acme_mixed", 2, other)))
    val e        = intercept[MetadataAbiException](registry.bySymbol(SymbolId(pointId)).get.properties)
    assert(e.getMessage.contains("index names test/Point#, metadata class describes test/Other#"), e.getMessage)
  }

  test("two modules with the same id, and two modules describing the same class, are conflicts") {
    intercept[RegistryConflictException](RegistryAssembly.assemble(Vector(new TestModule("a", 2), new TestModule("a", 2))))
    intercept[RegistryConflictException](RegistryAssembly.assemble(Vector(new TestModule("a", 2), new TestModule("b", 2))))
  }

  test("UnknownTypeException names the plugin; on an empty registry it says that no module was found (9.4, R12)") {
    val empty = intercept[UnknownTypeException](RegistryAssembly.assemble(Vector.empty).resolve[java.util.UUID])
    assert(empty.getMessage.contains("no metadata module was found") && empty.getMessage.contains("ReflectionPlugin"), empty.getMessage)
    val some = intercept[UnknownTypeException](RegistryAssembly.assemble(Vector(new TestModule("com_acme_one", 2))).resolve[java.util.UUID])
    assert(some.getMessage.contains("modules: com_acme_one") && some.getMessage.contains("ReflectionPlugin"), some.getMessage)
  }
