package com.anjunar.scalaee.reflection.runtime

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.spi.*
import com.anjunar.scalaee.reflection.internal.*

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

  test("api and runtime of one release (review finding F1): the build's api and runtime agree; another api release is rejected naming both") {
    assertEquals(Abi.release, RuntimeRelease.Version)
    RegistryAssembly.checkRelease(RuntimeRelease.Version, RuntimeRelease.Version)
    val e = intercept[ReflectionException](RegistryAssembly.checkRelease("1.2.0", "1.0.0"))
    assert(e.getMessage.contains("scala-ee-reflection-api 1.2.0 and scala-ee-reflection-runtime 1.0.0"), e.getMessage)
    assert(e.getMessage.contains("reflectionVersion := \"1.2.0\""), e.getMessage)
  }

  test("a module generated for another ABI is rejected with its id and the supported range, before its index is read (Q-23, D5: exactly 4)") {
    for version <- Seq(1, 2, 3, 5) do
      val module = new TestModule("com_acme_old", version)
      val e      = intercept[MetadataAbiException](RegistryAssembly.assemble(Vector(module)))
      assert(e.getMessage.contains("'com_acme_old'"), e.getMessage)
      assert(e.getMessage.contains("ABI " + version), e.getMessage)
      assert(e.getMessage.contains("supports ABI 4 to 4"), e.getMessage)
      assertEquals(module.indexCalls, 0)
  }

  test("ABI 4: the index is decoded at assembly, the specification on first member access") {
    val module   = new TestModule("com_acme_test", Abi.Version)
    val registry = RegistryAssembly.assemble(Vector(module))
    assertEquals(module.indexCalls, 1)
    assertEquals(registry.modules, Seq(new ModuleInfo("com_acme_test", Abi.Version, Seq(SymbolId(pointId)))))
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
    val module   = new TestModule("com_acme_broken", Abi.Version, SpecCodec.encodeClass(pointSpec).replace("label", "lab%el"))
    val registry = RegistryAssembly.assemble(Vector(module))
    val d        = registry.bySymbol(SymbolId(pointId)).get
    assertEquals(d.fullName, "test.Point")
    val e = intercept[MetadataAbiException](d.properties)
    assert(e.getMessage.contains("module 'com_acme_broken', slot 0 (test/Point#)"), e.getMessage)
  }

  test("an index entry and a specification that name different classes are rejected") {
    val other    = SpecCodec.encodeClass(pointSpec.copy(id = "test/Other#"))
    val registry = RegistryAssembly.assemble(Vector(new TestModule("com_acme_mixed", Abi.Version, other)))
    val e        = intercept[MetadataAbiException](registry.bySymbol(SymbolId(pointId)).get.properties)
    assert(e.getMessage.contains("index names test/Point#, metadata class describes test/Other#"), e.getMessage)
  }

  test("two modules with the same id, and two modules describing the same class, are conflicts") {
    intercept[RegistryConflictException](RegistryAssembly.assemble(Vector(new TestModule("a", Abi.Version), new TestModule("a", Abi.Version))))
    intercept[RegistryConflictException](RegistryAssembly.assemble(Vector(new TestModule("a", Abi.Version), new TestModule("b", Abi.Version))))
  }

  test("UnknownTypeException names the plugin; on an empty registry it says that no module was found (9.4, R12)") {
    val empty = intercept[UnknownTypeException](RegistryAssembly.assemble(Vector.empty).resolve[java.util.UUID])
    assert(empty.getMessage.contains("no metadata module was found") && empty.getMessage.contains("ReflectionPlugin"), empty.getMessage)
    val some = intercept[UnknownTypeException](RegistryAssembly.assemble(Vector(new TestModule("com_acme_one", Abi.Version))).resolve[java.util.UUID])
    assert(some.getMessage.contains("modules: com_acme_one") && some.getMessage.contains("ReflectionPlugin"), some.getMessage)
  }

  /** A module that contributes index entries only: the queries of 9.4 below read the index, no specification. */
  final class IndexOnly(val id: String, entries: Seq[IndexEntry]) extends MetadataModule:
    def abiVersion: Int                 = Abi.Version
    def index: Array[String]            = Array[String](SpecCodec.encodeIndex(entries))
    def load(slot: Int): ClassMetadata  = noSuchSlot(slot)

  test("9.4: every sequence result is ordered by SymbolId and independent of the order in which modules are found") {
    def entry(id: String, kind: ClassKind, annotations: Seq[String], bases: Seq[String]) =
      val full = id.stripSuffix("#").stripSuffix(".").replace('/', '.')
      IndexEntry(id, full, full + (if kind == ClassKind.Object then "$" else ""), kind, annotations, bases)
    val ann   = "z/Ann#"
    val base  = "z/Base#"
    val other = "z/Other#"
    val a = new IndexOnly("m_a", Seq(entry("q/Zeta#", ClassKind.Class, Seq(ann), Seq(base, "java/lang/Object#")), entry("p/Alpha#", ClassKind.Trait, Nil, Seq(base))))
    val b = new IndexOnly("m_b", Seq(entry("p/Mid#", ClassKind.Class, Seq(ann, ann), Seq(base)), entry("p/Mid.", ClassKind.Object, Seq(ann), Nil)))
    val c = new IndexOnly("m_c", Seq(entry("p/Beta#", ClassKind.Class, Seq(other), Seq("p/Alpha#", base)), entry("q/Aaa#", ClassKind.Class, Seq(ann), Nil)))
    def answers(modules: Vector[MetadataModule]): Vector[String] =
      val r = RegistryAssembly.assemble(modules)
      def ids(ds: Seq[ClassDescriptor[?]]) = ds.map(_.id.value).mkString(",")
      Vector(
        "classes " + ids(r.classes),
        "annotatedWith " + ids(r.annotatedWith(using new TypeToken[Any](Type.Class(SymbolId(ann))))),
        "declaredAnnotatedWith " + ids(r.declaredAnnotatedWith(using new TypeToken[Any](Type.Class(SymbolId(ann))))),
        "subtypesOf " + ids(r.subtypesOf(using new TypeToken[Any](Type.Class(SymbolId(base))))),
        "packageOf p " + ids(r.packageOf("p")),
        "find p.Mid " + r.find("p.Mid").map(_.id.value),
        "findObject p.Mid " + r.findObject("p.Mid").map(_.id.value),
        "modules " + r.modules.map(m => m.id + m.classes.map(_.value).mkString("[", ",", "]")).mkString(",")
      )
    val reference = answers(Vector(a, b, c))
    Vector(a, b, c).permutations.foreach(order => assertEquals(answers(order), reference))
    // Ordered by SymbolId, as String order.
    val all = RegistryAssembly.assemble(Vector(c, a, b))
    Seq(all.classes, all.annotatedWith(using new TypeToken[Any](Type.Class(SymbolId(ann)))), all.subtypesOf(using new TypeToken[Any](Type.Class(SymbolId(base)))), all.packageOf("p"))
      .foreach(ds => assertEquals(ds.map(_.id.value), ds.map(_.id.value).sorted))
    assertEquals(reference(0), "classes p/Alpha#,p/Beta#,p/Mid#,p/Mid.,q/Aaa#,q/Zeta#")
    assertEquals(reference(1), "annotatedWith p/Mid#,p/Mid.,q/Aaa#,q/Zeta#")
    assertEquals(reference(5), "find p.Mid Some(p/Mid#)")
    assertEquals(reference(6), "findObject p.Mid Some(p/Mid.)")
  }

  // -----------------------------------------------------------------------------------------------------------------
  // 9.6, duplicates (phase 3 follow-up): owning over adopted; adopted by fingerprint; strict mode.

  private def shared(adopted: Boolean, fingerprint: String = "") =
    IndexEntry("lib/Shared#", "lib.Shared", "lib.Shared", ClassKind.Class, Nil, Seq("java/lang/Object#"), Nil, adopted, if adopted then fingerprint else "")
  private def own(id: String) =
    IndexEntry(id, id.stripSuffix("#").replace('/', '.'), id.stripSuffix("#").replace('/', '.'), ClassKind.Class, Nil, Seq("java/lang/Object#"))

  /** Which module each class's descriptor comes from. */
  private def owners(r: Registry): Map[String, String] = r.modules.flatMap(m => m.classes.map(c => c.value -> m.id)).toMap

  test("9.6: the owning module's descriptor wins over adopted ones, whatever the id order, without a warning") {
    val warnings = Vector.newBuilder[String]
    val a = new IndexOnly("a_adopter", Seq(shared(adopted = true, "1111111111111111"), own("a/A#")))
    val z = new IndexOnly("z_owner", Seq(shared(adopted = false)))
    val m = new IndexOnly("m_adopter", Seq(shared(adopted = true, "2222222222222222")))
    val r = RegistryAssembly.assemble(Vector(a, z, m), strict = true, warnings += _)
    assertEquals(owners(r), Map("lib/Shared#" -> "z_owner", "a/A#" -> "a_adopter"))
    assertEquals(r.classes.map(_.id.value), Seq("a/A#", "lib/Shared#"))
    assertEquals(warnings.result(), Vector.empty)
  }

  test("9.6: among adopted descriptors with the same fingerprint the first module in id order wins, without a warning") {
    val warnings = Vector.newBuilder[String]
    val one = new IndexOnly("m_one", Seq(shared(adopted = true, "abcdef0123456789")))
    val two = new IndexOnly("m_two", Seq(shared(adopted = true, "abcdef0123456789"), own("b/B#")))
    for order <- Vector(one, two).permutations do
      val r = RegistryAssembly.assemble(order, strict = true, warnings += _)
      assertEquals(owners(r), Map("lib/Shared#" -> "m_one", "b/B#" -> "m_two"))
    assertEquals(warnings.result(), Vector.empty)
  }

  test("9.6: adopted descriptors with different fingerprints: a warning and the first in id order, or in strict mode a conflict") {
    val one = new IndexOnly("m_one", Seq(shared(adopted = true, "1111111111111111")))
    val two = new IndexOnly("m_two", Seq(shared(adopted = true, "2222222222222222")))
    val warnings = Vector.newBuilder[String]
    val r = RegistryAssembly.assemble(Vector(two, one), strict = false, warnings += _)
    assertEquals(owners(r), Map("lib/Shared#" -> "m_one"))
    val w = warnings.result()
    assertEquals(w.size, 1)
    assert(w(0).contains("lib/Shared# is adopted by modules 'm_one' (fingerprint 1111111111111111), 'm_two' (fingerprint 2222222222222222)"), w(0))
    assert(w(0).contains("The descriptor of module 'm_one'") && w(0).contains("-Dcom.anjunar.scalaee.reflection.strict=true"), w(0))
    val e = intercept[RegistryConflictException](RegistryAssembly.assemble(Vector(one, two), strict = true, _ => fail("no warning in strict mode")))
    assert(e.getMessage.contains("'m_one' (fingerprint 1111111111111111), 'm_two' (fingerprint 2222222222222222)") && e.getMessage.contains("Strict mode"), e.getMessage)
  }

  test("9.6: two owning modules are a conflict, also next to an adopted descriptor") {
    val adopter = new IndexOnly("a_adopter", Seq(shared(adopted = true, "1111111111111111")))
    val e = intercept[RegistryConflictException](
      RegistryAssembly.assemble(Vector(adopter, new IndexOnly("m_owner", Seq(shared(adopted = false))), new IndexOnly("z_owner", Seq(shared(adopted = false)))), strict = false, _ => ())
    )
    assertEquals(e.getMessage, "lib/Shared# is described by module 'm_owner' and by module 'z_owner'")
  }

  test("9.6: the system property com.anjunar.scalaee.reflection.strict switches strict mode on") {
    val one = new IndexOnly("m_one", Seq(shared(adopted = true, "1111111111111111")))
    val two = new IndexOnly("m_two", Seq(shared(adopted = true, "2222222222222222")))
    val before = System.getProperty(RegistryAssembly.StrictProperty)
    try
      System.setProperty(RegistryAssembly.StrictProperty, "true")
      intercept[RegistryConflictException](RegistryAssembly.assemble(Vector(one, two)))
    finally
      if before == null then System.clearProperty(RegistryAssembly.StrictProperty) else System.setProperty(RegistryAssembly.StrictProperty, before)
  }

  // -----------------------------------------------------------------------------------------------------------------
  // Phase 6a (CDI RR-24): the member-annotation index; a module generated before it.

  test("memberAnnotatedWith: x M of an indexed module without decoding, the specification of a module without x w") {
    val marked = "test/Marked#"
    val meta   = "test/Stereo#"
    val plain  = "test/Plain#"
    val withMarked = pointSpec.copy(
      properties = pointSpec.properties.map(_.copy(annotations = Seq(AnnotationSpec(plain, Nil, Nil, -1)))),
      constructors = pointSpec.constructors.map(k => k.copy(clauses = k.clauses.map(c => c.copy(parameters = c.parameters.map(_.copy(annotations = Seq(AnnotationSpec(meta, Nil, Nil, -1))))))))
    )
    // A module of before: no x w, so its classes' specifications are decoded on the first query.
    val old = new TestModule("m_old", Abi.Version, SpecCodec.encodeClass(withMarked))
    // A module with the records: its class is never decoded (load fails).
    val other = IndexEntry("test/Other#", "test.Other", "test.Other", ClassKind.Class, Nil, Seq("java/lang/Object#"), memberAnnotations = Seq(marked))
    val annotation = IndexEntry(meta, "test.Stereo", "test.Stereo", ClassKind.Class, Seq(marked), Seq("java/lang/Object#"))
    val indexed = new MetadataModule:
      def id: String                     = "m_new"
      def abiVersion: Int                = Abi.Version
      def index: Array[String]           = Array[String](SpecCodec.encodeIndex(Vector(other, annotation), membersIndexed = true))
      def load(slot: Int): ClassMetadata = fail("slot " + slot + " decoded")
    val r = RegistryAssembly.assemble(Vector(indexed, old))
    def ids(ds: Seq[ClassDescriptor[?]]) = ds.map(_.id.value)
    def token(id: String) = new TypeToken[Any](Type.Class(SymbolId(id)))
    assertEquals(ids(r.memberAnnotatedWith(using token(marked))), Seq("test/Other#"))
    assertEquals(ids(r.memberAnnotatedWith(using token(plain))), Seq(pointId))
    assertEquals(ids(r.memberAnnotatedWith(using token(meta))), Seq(pointId))
    // test/Stereo# carries test/Marked#: a member annotated with it is a member stereotype of test/Marked#.
    assertEquals(ids(r.memberMetaAnnotatedWith(using token(marked))), Seq("test/Other#", pointId))
    assertEquals(ids(r.memberAnnotatedWith(using token("test/None#"))), Nil)
    // An indexed module's class without member annotations is not decoded either.
    val unmarked = new MetadataModule:
      def id: String                     = "m_plain"
      def abiVersion: Int                = Abi.Version
      def index: Array[String]           = Array[String](SpecCodec.encodeIndex(Vector(pointEntry), membersIndexed = true))
      def load(slot: Int): ClassMetadata = fail("slot " + slot + " decoded")
    assertEquals(ids(RegistryAssembly.assemble(Vector(unmarked)).memberAnnotatedWith(using token(marked))), Nil)
  }
