package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.*

/** The extension records of format 2 for effective annotations (architecture document 8.7, ADR-025;
  * docs/phase1/annotations-and-private-access.md, milestone 2): round trip, what a reader without them sees, placement
  * rules. The generator proves the round trip of every class it emits as well.
  */
class InheritanceCodecSuite extends munit.FunSuite:

  private val Id   = "com/acme/C#"
  private val Str  = Type.Class(SymbolId("java/lang/String#"))
  private val IntT = Type.Class(SymbolId("scala/Int#"))

  private def marker(v: String, instance: Int, source: String = ""): AnnotationSpec =
    AnnotationSpec("com/acme/Marker#", Seq("value"), Seq(AnnotationValue.Str(v)), instance, source)

  private val spec: ClassSpec = SpecCodec.derivedStorage(ClassSpec(
    id = Id,
    fullName = "com.acme.C",
    binaryName = "com.acme.C",
    kind = ClassKind.Class,
    runtimeClass = 0,
    typeParameters = Nil,
    parents = Seq(Type.Class(SymbolId("lib/Audited#"))),
    baseTypes = Seq(Type.Class(SymbolId(Id)), Type.Class(SymbolId("lib/Audited#")), Type.Class(SymbolId("scala/Any#"))),
    annotations = Seq(marker("C", 0)),
    constructors = Seq(ConstructorSpec(Id + "`<init>`().", 0, true, Seq(ParameterClause(ClauseKind.Plain, Nil)), Nil)),
    properties = Seq(
      PropertySpec(Id + "prop.", "prop", PropertyKind.Val, Str, 1, 0, -1, Nil, Seq("com/acme/Base#prop()."), Nil),
      PropertySpec(Id + "plain.", "plain", PropertyKind.Val, Str, 1, 1, -1, Seq(marker("plain", 1)))
    ),
    methods = Seq(
      MethodSpec(
        Id + "audit().",
        "audit",
        0,
        Nil,
        Seq(
          ParameterClause(ClauseKind.Plain, Seq(ParameterSpec("who", Str, 1, Nil, Seq(marker("who", 5, "lib/Audited#audit()."))))),
          ParameterClause(ClauseKind.Using, Seq(ParameterSpec("n", IntT, 2, Seq(marker("n", 2)), Seq(marker("n2", 6, "lib/Audited#audit().")))))
        ),
        Str,
        Seq(marker("audit", 3)),
        None,
        Seq("lib/Audited#audit().", "com/acme/Root#audit()."),
        Seq(marker("Audited.audit", 4, "lib/Audited#audit()."))
      ),
      MethodSpec(Id + "other().", "other", 1, Nil, Seq(ParameterClause(ClauseKind.Plain, Nil)), Str, Nil)
    ),
    copiedAnnotations = Seq(marker("Audited", 7, "lib/Audited#"))
  ))

  private def decode(text: String): ClassSpec = SpecCodec.decodeClass(Array(text), new TypeFactory, 3, "test")

  /** The text without the extension records, sealed again: what a reader of format 2 without them reads. */
  private def withoutExtensions(text: String): String =
    val body = text.linesWithSeparators.filterNot(l => l.startsWith("x ") || l.startsWith("z ")).mkString
    SpecCodec.seal(body)

  private def failsWith(text: String, fragment: String): Unit =
    val e = intercept[MetadataAbiException](decode(SpecCodec.seal(text)))
    assert(e.getMessage.contains(fragment), e.getMessage)

  test("round trip: overrides, copied annotations of class, member and parameters") {
    val text = SpecCodec.encodeClass(spec)
    assertEquals(decode(text), spec)
    val x = text.linesIterator.filter(_.startsWith("x ")).toVector
    assertEquals(x.map(_.take(3)), Vector("x c", "x o", "x o", "x d", "x e", "x e"))
    assert(x.exists(_.startsWith("x e lib/Audited#audit(). 1 0 ")), x.mkString("\n"))
  }

  test("a reader without the extension records reads the declared model of before") {
    val text      = SpecCodec.encodeClass(spec)
    val stripped  = decode(withoutExtensions(text))
    val declared = spec.copy(
      copiedAnnotations = Nil,
      properties = spec.properties.map(p => p.copy(overrides = Nil, copiedAnnotations = Nil)),
      methods = spec.methods.map { m =>
        m.copy(overrides = Nil, copiedAnnotations = Nil, clauses = m.clauses.map(c => c.copy(parameters = c.parameters.map(_.copy(copiedAnnotations = Nil)))))
      }
    )
    assertEquals(stripped, declared)
    // A class without additions encodes exactly as before: no extension record, nothing else changed.
    assertEquals(SpecCodec.encodeClass(declared), withoutExtensions(text))
  }

  test("unknown extension records are skipped wherever a member record may stand") {
    val text = SpecCodec.encodeClass(spec)
    val body = text.linesWithSeparators.filterNot(_.startsWith("z ")).toVector
    val withUnknown = body.flatMap(l => if l.startsWith("v ") || l.startsWith("m ") then Vector("x future record 1 2\n", l) else Vector(l)).mkString
    assertEquals(decode(SpecCodec.seal(withUnknown)), spec)
  }

  test("placement: misplaced extension records fail with the line and the problem") {
    val header = SpecCodec.ClassHeader + "\nc com/acme/C# com.acme.C com.acme.C Class 0\nC ~\np\nb 0\n"
    failsWith(header + "x o a/B#m().\n", "overridden members without a preceding property or method")
    failsWith(header + "k ~`<init>`(). 0 1\nl p\nx d a/B#m(). a/T# -\n", "copied member annotation without a preceding property or method")
    failsWith(header + "v ~p. p Val 0 0 0 -\nx c a/B# a/T# -\n", "copied into the class after a member")
    failsWith(header + "v ~p. p Val 0 0 0 -\nx e a/B#m(). 0 0 a/T# -\n", "copied parameter annotation without a preceding method")
    failsWith(header + "m ~m(). m 0 0\nl p\nq a 0 0\nx e a/B#m(). 0 1 a/T# -\n", "no parameter 1 in clause 0")
    failsWith(header + "m ~m(). m 0 0\nx o a/B#m().\nx o a/C#m().\n", "a second list of overridden members")
  }

  test("the writer refuses a copy without source and a declared annotation with one") {
    intercept[IllegalArgumentException](SpecCodec.encodeClass(spec.copy(copiedAnnotations = Seq(marker("x", 7)))))
    intercept[IllegalArgumentException](SpecCodec.encodeClass(spec.copy(annotations = Seq(marker("x", 0, "a/B#")))))
  }

  test("module index: not-inherited annotation classes and copied annotation classes round-trip; a reader without them sees the entries of before") {
    val entries = Vector(
      IndexEntry("a/A#", "a.A", "a.A", ClassKind.Class, Seq("a/Local#", "a/Marker#"), Seq("lib/L#", "scala/Any#"), Seq("a/Marker#")),
      IndexEntry("a/B#", "a.B", "a.B", ClassKind.Trait, Seq.empty, Seq("scala/Any#"))
    )
    val text = SpecCodec.encodeIndex(entries, Seq("a/Local#"))
    assertEquals(SpecCodec.decodeModuleIndex(Array(text), "test"), ModuleIndex(entries, Seq("a/Local#")))
    assertEquals(text.linesIterator.filter(_.startsWith("x ")).map(_.take(3)).toVector, Vector("x n", "x c"))
    val stripped = text.linesWithSeparators.filterNot(l => l.startsWith("x ") || l.startsWith("z ")).mkString
    assertEquals(SpecCodec.decodeIndex(Array(SpecCodec.seal(stripped)), "test"), entries.map(_.copy(copiedAnnotations = Nil)))
    // Without additions the index is the one of before.
    assertEquals(SpecCodec.encodeIndex(entries.map(_.copy(copiedAnnotations = Nil))), SpecCodec.encodeIndex(entries.map(_.copy(copiedAnnotations = Nil)), Nil))
  }

  test("module index: misplaced extension records fail") {
    def fails(body: String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body)), "idx"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    fails("s a/A#\nx c 0\n", "copied annotation classes without a preceding entry")
    fails("s a/A#\ne Class 0 a.A a.A 0\nx n 0\n", "not-inherited annotation classes after the first entry")
    fails("s a/A#\ne Class 0 a.A a.A 0\nx c 0\nx c 0\n", "a second list of copied annotation classes")
  }
