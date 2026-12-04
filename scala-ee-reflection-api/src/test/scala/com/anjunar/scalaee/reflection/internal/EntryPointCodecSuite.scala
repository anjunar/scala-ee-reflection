package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.*

/** The extension records of format 2 for the entry points of 10.1 added in phase 1 (docs/phase1/completion.md,
  * milestone 1): `x y` (array creation), `x f` (defaults and the `…WithDefaults` index), `x u` (update index). Round
  * trip, what a reader without them sees, and the placement and consistency rules.
  */
class EntryPointCodecSuite extends munit.FunSuite:

  private val Id   = "com/acme/Point#"
  private val IntT = Type.Class(SymbolId("scala/Int#"))
  private val Str  = Type.Class(SymbolId("java/lang/String#"))

  private def p(name: String, tpe: Type, cls: Int, default: Boolean = false) = ParameterSpec(name, tpe, cls, Nil, Nil, default)

  private val spec: ClassSpec = SpecCodec.derivedStorage(ClassSpec(
    id = Id,
    fullName = "com.acme.Point",
    binaryName = "com.acme.Point",
    kind = ClassKind.Class,
    runtimeClass = 0,
    typeParameters = Nil,
    parents = Seq(Type.Class(SymbolId("java/lang/Object#"))),
    baseTypes = Seq(Type.Class(SymbolId(Id)), Type.Class(SymbolId("scala/Any#"))),
    annotations = Nil,
    constructors = Seq(
      ConstructorSpec(Id + "`<init>`().", 0, true, Seq(ParameterClause(ClauseKind.Plain, Seq(p("x", IntT, 1), p("label", Str, 2, default = true)))), Nil, defaultsIndex = 0),
      // Defaults without a case: a private constructor (ADR-027), reached through the accessor.
      ConstructorSpec(Id + "`<init>`(+1).", 1, false, Seq(ParameterClause(ClauseKind.Plain, Seq(p("y", IntT, 1, default = true)))), Nil, None, Visibility.Private, -1)
    ),
    properties = Seq(
      PropertySpec(Id + "x.", "x", PropertyKind.Val, IntT, 1, 0, -1, Nil, updater = 0),
      PropertySpec(Id + "label.", "label", PropertyKind.Val, Str, 2, 1, -1, Nil)
    ),
    methods = Seq(
      MethodSpec(
        Id + "scaled().",
        "scaled",
        0,
        Nil,
        Seq(ParameterClause(ClauseKind.Plain, Seq(p("a", IntT, 1))), ParameterClause(ClauseKind.Using, Seq(p("b", IntT, 1, default = true), p("c", IntT, 1, default = true)))),
        IntT,
        Nil,
        defaultsIndex = 0
      ),
      MethodSpec(Id + "plain().", "plain", 1, Nil, Seq(ParameterClause(ClauseKind.Plain, Seq(p("a", IntT, 1)))), IntT, Nil)
    ),
    newArray = true
  ))

  private def decode(text: String): ClassSpec = SpecCodec.decodeClass(Array(text), new TypeFactory, 3, "test")

  test("round trip; the records are written exactly where the model has them") {
    val text = SpecCodec.encodeClass(spec)
    assertEquals(decode(text), spec)
    val records = text.linesIterator.filter(_.startsWith("x ")).toVector
    assertEquals(records, Vector("x y", "x f 0 1", "x v private", "x f - 0", "x u 0", "x f 0 1 2"))
  }

  test("a reader without the records sees no defaults, no update and no array creation") {
    val text     = SpecCodec.encodeClass(spec)
    val body     = text.linesWithSeparators.filterNot(l => l.startsWith("x ") || l.startsWith("z ")).mkString
    val stripped = decode(SpecCodec.seal(body))
    def plainParams(cs: Seq[ParameterClause]) = cs.map(c => c.copy(parameters = c.parameters.map(_.copy(hasDefault = false))))
    val expected = spec.copy(
      newArray = false,
      constructors = spec.constructors.map(k => k.copy(clauses = plainParams(k.clauses), defaultsIndex = -1, visibility = Visibility.Public)),
      properties = spec.properties.map(_.copy(updater = -1)),
      methods = spec.methods.map(m => m.copy(clauses = plainParams(m.clauses), defaultsIndex = -1))
    )
    assertEquals(stripped, expected)
  }

  test("a model without the additions encodes as before: no x records") {
    val plain = SpecCodec.derivedStorage(spec.copy(
      newArray = false,
      constructors = Seq(spec.constructors.head.copy(clauses = Seq(ParameterClause(ClauseKind.Plain, Seq(p("x", IntT, 1)))), defaultsIndex = -1)),
      properties = spec.properties.map(_.copy(updater = -1)),
      methods = spec.methods.drop(1)
    ))
    assert(!SpecCodec.encodeClass(plain).linesIterator.exists(_.startsWith("x ")))
  }

  test("the writer refuses inconsistent models") {
    intercept[IllegalArgumentException](SpecCodec.encodeClass(spec.copy(properties = Seq(spec.properties.head.copy(updater = 1)))))
    intercept[IllegalArgumentException](SpecCodec.encodeClass(spec.copy(methods = Seq(spec.methods.head.copy(defaultsIndex = 1)))))
    intercept[IllegalArgumentException](SpecCodec.encodeClass(spec.copy(methods = Seq(spec.methods(1).copy(defaultsIndex = 1)))))
  }

  test("misplaced or inconsistent records fail with the line and the problem") {
    val text  = SpecCodec.encodeClass(spec)
    val lines = text.linesWithSeparators.filterNot(_.startsWith("z ")).toVector
    def broken(edit: Vector[String] => Vector[String], expected: String): Unit =
      val e = intercept[MetadataAbiException](decode(SpecCodec.seal(edit(lines).mkString)))
      assert(e.getMessage.contains(expected), e.getMessage)
    val firstMember = lines.indexWhere(_.startsWith("k "))
    broken(ls => ls.filterNot(_ == "x y\n") :+ "x y\n", "array flag after a member")
    broken(ls => ls.patch(firstMember, Seq("x f 0 0\n"), 0), "defaults without a preceding constructor or method")
    broken(ls => ls.patch(firstMember, Seq("x u 0\n"), 0), "update index without a preceding property")
    broken(ls => ls.map(l => if l == "x f 0 1\n" then "x f 0 1 0\n" else l), "default positions must ascend")
    broken(ls => ls.map(l => if l == "x f 0 1\n" then "x f 0 7\n" else l), "beyond the 2 parameters")
    broken(ls => ls.map(l => if l == "x f 0 1\n" then "x f 1 1\n" else l), "is not the constructor's index")
    broken(ls => ls.map(l => if l == "x u 0\n" then "x u 1\n" else l), "is not the property's position")
    broken(ls => ls.map(l => if l == "x f 0 1\n" then "x f 0\n" else l), "defaults record without a position")
  }

  test("x r: an unreadable property round-trips; it can be neither writable nor updatable; a reader without it sees a getter") {
    val unreadable = spec.copy(properties = spec.properties.map(_.copy(updater = -1)) :+
      PropertySpec(Id + "ctx.", "ctx", PropertyKind.Def, Str, 2, 2, -1, Nil, notReadable = Some("its type is a context function type")))
    val text = SpecCodec.encodeClass(unreadable)
    assertEquals(decode(text), unreadable)
    assert(text.linesIterator.contains("x r its%20type%20is%20a%20context%20function%20type") || text.linesIterator.exists(_.startsWith("x r ")), text)
    intercept[IllegalArgumentException](SpecCodec.encodeClass(unreadable.copy(properties = unreadable.properties.map(p => if p.name == "ctx" then p.copy(setter = 2) else p))))
    val body = text.linesWithSeparators.filterNot(l => l.startsWith("x r ") || l.startsWith("z ")).mkString
    assertEquals(decode(SpecCodec.seal(body)).properties.last.notReadable, None)
  }

  test("x m: class and method modifiers round-trip; none set writes nothing; misplaced ones fail, unknown ones are ignored") {
    val withModifiers = spec.copy(
      modifiers = Modifiers.of(isAbstract = false, isFinal = true, isSealed = false, isCase = true, isOpen = false, isValueClass = false),
      methods = spec.methods.map(_.copy(modifiers = MethodModifiers.of(false, true, true, false, true, true)))
    )
    val text = SpecCodec.encodeClass(withModifiers)
    assertEquals(decode(text), withModifiers)
    assert(text.linesIterator.contains("x m final case"), text)
    assert(text.linesIterator.contains("x m final override extension infix"), text)
    assert(!SpecCodec.encodeClass(spec).linesIterator.exists(_.startsWith("x m")))
    val lines = text.linesWithSeparators.filterNot(_.startsWith("z ")).toVector
    def broken(edit: Vector[String] => Vector[String], expected: String): Unit =
      val e = intercept[MetadataAbiException](decode(SpecCodec.seal(edit(lines).mkString)))
      assert(e.getMessage.contains(expected), e.getMessage)
    // 1.0 (review finding F2): a modifier word of a later release is ignored, for the class and for a method.
    val later = lines.map {
      case "x m final case\n"                     => "x m final transparent case\n"
      case "x m final override extension infix\n" => "x m final override tracked extension infix\n"
      case l                                      => l
    }
    assertEquals(decode(SpecCodec.seal(later.mkString)), withModifiers)
    broken(ls => ls.map(l => if l == "x m final case\n" then "x m final final\n" else l), "twice")
    broken(ls => ls.patch(ls.indexWhere(_.startsWith("v ")) + 1, Seq("x m final\n"), 0), "modifiers after a constructor or property")
  }

  test("x i: members flattened from an ancestor without descriptor round-trip; a reader without the record sees declared members") {
    val Anc = "com/acme/Stamped#"
    val flattened = spec.copy(
      properties = spec.properties :+ PropertySpec(Anc + "stamp().", "stamp", PropertyKind.Def, Str, 2, 2, -1, Nil, inheritedFrom = Some(Anc)),
      methods = spec.methods :+ MethodSpec(Anc + "stamped().", "stamped", 2, Nil, Seq(ParameterClause(ClauseKind.Plain, Seq(p("prefix", Str, 2)))), Str, Nil, inheritedFrom = Some(Anc))
    )
    val text = SpecCodec.encodeClass(flattened)
    assertEquals(decode(text), flattened)
    assertEquals(text.linesIterator.count(_ == "x i " + Anc), 2, text)
    val body = text.linesWithSeparators.filterNot(l => l.startsWith("x i ") || l.startsWith("z ")).mkString
    val stripped = decode(SpecCodec.seal(body))
    assertEquals(stripped.properties.last.inheritedFrom, None)
    assertEquals(stripped.methods.last.inheritedFrom, None)
    val lines = text.linesWithSeparators.filterNot(_.startsWith("z ")).toVector
    def broken(edit: Vector[String] => Vector[String], expected: String): Unit =
      val e = intercept[MetadataAbiException](decode(SpecCodec.seal(edit(lines).mkString)))
      assert(e.getMessage.contains(expected), e.getMessage)
    val first = lines.indexWhere(_ == "x i " + Anc + "\n")
    broken(ls => ls.patch(first, Seq("x i " + Anc + "\n", "x i " + Anc + "\n"), 1), "a second ancestor for one property")
    broken(ls => ls.patch(ls.indexWhere(_.startsWith("k ")), Seq("x i " + Anc + "\n"), 0), "an ancestor without a preceding property or method")
  }

  test("x n: enum cases round-trip in declaration order; a reader without the record sees none; inconsistent ones fail") {
    val cases = Seq(EnumCaseSpec("Red", 0, None), EnumCaseSpec("Rgb", -1, Some("com/acme/Color.Rgb#")), EnumCaseSpec("Green", 1, None))
    val enumSpec = spec.copy(kind = ClassKind.Enum, newArray = false, enumCases = cases)
    val text = SpecCodec.encodeClass(enumSpec)
    assertEquals(decode(text), enumSpec)
    assertEquals(text.linesIterator.count(_.startsWith("x n ")), 3, text)
    val body = text.linesWithSeparators.filterNot(l => l.startsWith("x n ") || l.startsWith("z ")).mkString
    assertEquals(decode(SpecCodec.seal(body)).enumCases, Nil)
    intercept[IllegalArgumentException](SpecCodec.encodeClass(enumSpec.copy(enumCases = Seq(EnumCaseSpec("Red", 1, None)))))
    intercept[IllegalArgumentException](SpecCodec.encodeClass(enumSpec.copy(enumCases = Seq(EnumCaseSpec("Red", 0, Some("com/acme/Color.Red#"))))))
    val lines = text.linesWithSeparators.filterNot(_.startsWith("z ")).toVector
    def broken(edit: Vector[String] => Vector[String], expected: String): Unit =
      val e = intercept[MetadataAbiException](decode(SpecCodec.seal(edit(lines).mkString)))
      assert(e.getMessage.contains(expected), e.getMessage)
    val red = lines.indexWhere(_.startsWith("x n Red"))
    broken(ls => ls.patch(red, Nil, 1), "out of order")
    broken(ls => ls :+ ls(red), "an enum case after a member")
  }
