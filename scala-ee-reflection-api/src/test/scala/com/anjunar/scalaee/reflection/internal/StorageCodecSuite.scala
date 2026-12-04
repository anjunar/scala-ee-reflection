package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.*

/** The extension records of format 2 for phase 1b (docs/phase1/phase1b.md): `x l` (field), `x p` (constructor
  * parameter), `x h` (sealed children). The first two are written only where the model differs from the rule the codec
  * derives; round trip, the records written, the derived values and the reader's checks.
  */
class StorageCodecSuite extends munit.FunSuite:

  private val Id   = "com/acme/Item#"
  private val IntT = Type.Class(SymbolId("scala/Int#"))
  private val Str  = Type.Class(SymbolId("java/lang/String#"))

  private def p(name: String, tpe: Type, cls: Int) = ParameterSpec(name, tpe, cls, Nil)
  private def col(v: String) = AnnotationSpec("com/acme/Column#", Seq("name"), Seq(AnnotationValue.Str(v)), 0)

  /** `class Item(@Column("id") val id: Int, var name: String, plain: Int)` with body members: every property follows the
    * rule.
    */
  private val ruled: ClassSpec = SpecCodec.derivedSites(ClassSpec(
    id = Id,
    fullName = "com.acme.Item",
    binaryName = "com.acme.Item",
    kind = ClassKind.Class,
    runtimeClass = 0,
    typeParameters = Nil,
    parents = Seq(Type.Class(SymbolId("java/lang/Object#"))),
    baseTypes = Seq(Type.Class(SymbolId(Id)), Type.Class(SymbolId("scala/Any#"))),
    annotations = Nil,
    constructors = Seq(ConstructorSpec(Id + "`<init>`().", 0, true, Seq(ParameterClause(ClauseKind.Plain, Seq(p("id", IntT, 1), p("name", Str, 2), p("plain", IntT, 1)))), Nil)),
    properties = Seq(
      PropertySpec(Id + "id.", "id", PropertyKind.Val, IntT, 1, 0, -1, Seq(col("id")), field = Some(FieldSpec()), constructorParameter = 0),
      PropertySpec(Id + "name.", "name", PropertyKind.Var, Str, 2, 1, 1, Nil, field = Some(FieldSpec()), constructorParameter = 1),
      PropertySpec(Id + "title.", "title", PropertyKind.Val, Str, 2, 2, -1, Seq(col("title")), field = Some(FieldSpec(false, Seq(0)))),
      PropertySpec(Id + "cached.", "cached", PropertyKind.LazyVal, Str, 2, 3, -1, Nil, field = Some(FieldSpec())),
      PropertySpec(Id + "computed().", "computed", PropertyKind.Def, IntT, 1, 4, -1, Nil),
      PropertySpec("lib/Base#level.", "level", PropertyKind.Val, IntT, 1, 5, -1, Nil, inheritedFrom = Some("lib/Base#"), field = Some(FieldSpec()))
    ),
    methods = Nil
  ))

  private def decode(text: String): ClassSpec = SpecCodec.decodeClass(Array(text), new TypeFactory, 3, "test")

  /** The records of phase 1b in the text of `spec`. */
  private def records(spec: ClassSpec): Vector[String] =
    SpecCodec.encodeClass(spec).linesIterator.filter(l => l.startsWith("x l") || l.startsWith("x p") || l.startsWith("x h")).toVector

  private def malformed(text: String, fragment: String): Unit =
    val e = intercept[MetadataAbiException](decode(text))
    assert(e.getMessage.contains(fragment), "message '" + e.getMessage + "' should contain '" + fragment + "'")

  /** The text of `spec` with `record` inserted after the first line that starts with `after`, sealed again. */
  private def inserted(spec: ClassSpec, after: String, record: String): String =
    val lines = SpecCodec.encodeClass(spec).linesWithSeparators.filterNot(_.startsWith("z ")).toVector
    val at    = lines.indexWhere(_.startsWith(after))
    SpecCodec.seal((lines.take(at + 1) ++ Vector(record + "\n") ++ lines.drop(at + 1)).mkString)

  test("a class whose properties follow the rule has no x l and no x p record, and decodes to its fields and parameters") {
    assertEquals(records(ruled), Vector.empty)
    assertEquals(decode(SpecCodec.encodeClass(ruled)), ruled)
    assertEquals(SpecCodec.derivedStorage(ruled), ruled)
  }

  test("each exception to the rule is written and read back") {
    val props = ruled.properties
    val spec = ruled.copy(properties = Seq(
      // a constructor val whose annotation sits on the field (`@(Column @field)`)
      props(0).copy(field = Some(FieldSpec(false, Seq(0)))),
      // a static field
      props(1).copy(field = Some(FieldSpec(true, Nil))),
      // a body val whose annotation is not the field's (a setter's, say)
      props(2).copy(field = Some(FieldSpec(false, Nil))),
      // a lazy val without storage (abstract or inline)
      props(3).copy(field = None),
      props(4),
      // a flattened val that is nevertheless named as the constructor parameter `plain` is not: stated explicitly
      props(5).copy(constructorParameter = 2)
    ))
    assertEquals(records(spec), Vector("x l 0 0", "x l 1", "x l 0", "x l -", "x p 2"))
    assertEquals(decode(SpecCodec.encodeClass(spec)), spec)
  }

  test("a constructor parameter that the rule would derive is stated as none where the property is not its val") {
    // `class Item(name: String) { ... }` cannot declare a val `name` too (Scala reports conflicting definitions), but a
    // model may say so; the writer states it.
    val spec = ruled.copy(properties = ruled.properties.updated(1, ruled.properties(1).copy(constructorParameter = -1)))
    assertEquals(records(spec), Vector("x p -"))
    assertEquals(decode(SpecCodec.encodeClass(spec)), spec)
  }

  test("sealed children are written before the members and read back; none for a class that has none") {
    val spec = ruled.copy(sealedChildren = Seq("com/acme/Item#", "com/acme/Book#", "com/acme/None."))
    val text = SpecCodec.encodeClass(spec)
    assertEquals(records(spec), Vector("x h ~ com/acme/Book# com/acme/None."))
    assertEquals(decode(text), spec)
    assert(text.indexOf("x h") < text.indexOf("\nk "))
  }

  test("the writer refuses inconsistent models") {
    val props = ruled.properties
    intercept[IllegalArgumentException](SpecCodec.encodeClass(ruled.copy(properties = props.updated(4, props(4).copy(field = Some(FieldSpec()))))))
    intercept[IllegalArgumentException](SpecCodec.encodeClass(ruled.copy(properties = props.updated(2, props(2).copy(field = Some(FieldSpec(false, Seq(1))))))))
    intercept[IllegalArgumentException](SpecCodec.encodeClass(ruled.copy(properties = props.updated(0, props(0).copy(constructorParameter = 3)))))
  }

  test("the reader checks placement, flags, positions and references") {
    malformed(inserted(ruled, "v ~computed", "x l 0"), "field record for a property of kind Def")
    malformed(inserted(ruled, "v ~title", "x l 2"), "static flag of a field must be 0 or 1")
    // After the property's annotation record, which follows the property record.
    malformed(inserted(ruled, "a com/acme/Column# 0 name s title", "x l 0 1"), "beyond the property's 1 annotations")
    malformed(inserted(ruled, "a com/acme/Column# 0 name s id", "x l 0 0 0"), "must ascend")
    malformed(inserted(ruled, "v ~id", "x p 3"), "beyond the 3 parameters of the primary constructor")
    malformed(inserted(ruled, "k ", "x l 0"), "field without a preceding property")
    malformed(inserted(ruled, "k ", "x p 0"), "constructor parameter without a preceding property")
    malformed(inserted(ruled, "v ~id", "x h com/acme/Book#"), "sealed children after a member")
    malformed(inserted(ruled.copy(sealedChildren = Seq("a/B#")), "x h", "x h a/C#"), "a second list of sealed children")
    malformed(inserted(ruled.copy(properties = ruled.properties.updated(3, ruled.properties(3).copy(field = None))), "x l -", "x l -"), "a second field record")
  }
