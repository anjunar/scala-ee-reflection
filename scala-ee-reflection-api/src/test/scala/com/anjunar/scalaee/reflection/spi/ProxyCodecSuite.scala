package com.anjunar.scalaee.reflection.spi

import com.anjunar.scalaee.reflection.*

/** The extension records of phase 5 (11.3, 11.4): `x b` (JVM keys of a member of a proxyable trait) in a class
  * specification; `x s` (a proxy shape), `x p` (a proxyable trait) and `x q` (a trait that is not, with the reason) in the
  * module index. Round trip, placement, a reader that skips them, and the reader's checks.
  */
class ProxyCodecSuite extends munit.FunSuite:

  private val Id   = "com/acme/UserRepo#"
  private val IntT = Type.Class(SymbolId("scala/Int#"))
  private val Str  = Type.Class(SymbolId("java/lang/String#"))

  private def p(name: String, tpe: Type, cls: Int) = ParameterSpec(name, tpe, cls, Nil)

  private val repo: ClassSpec = SpecCodec.derivedSites(ClassSpec(
    id = Id,
    fullName = "com.acme.UserRepo",
    binaryName = "com.acme.UserRepo",
    kind = ClassKind.Trait,
    runtimeClass = 0,
    typeParameters = Nil,
    parents = Seq(Type.Class(SymbolId("java/lang/Object#"))),
    baseTypes = Seq(Type.Class(SymbolId(Id)), Type.Class(SymbolId("scala/Any#"))),
    annotations = Nil,
    constructors = Nil,
    properties = Seq(
      PropertySpec(Id + "version.", "version", PropertyKind.Val, IntT, 1, 0, -1, Nil, field = None, proxyKeys = Seq("version()I")),
      PropertySpec(Id + "note.", "note", PropertyKind.Var, Str, 2, 1, 1, Nil, field = None, proxyKeys = Seq("note()Ljava/lang/String;", "note_$eq(Ljava/lang/String;)V"))
    ),
    methods = Seq(
      MethodSpec(Id + "find().", "find", 0, Nil, Seq(ParameterClause(ClauseKind.Plain, Seq(p("id", IntT, 1)))), Str, Nil, proxyKeys = Seq("find(I)Ljava/lang/String;")),
      MethodSpec(Id + "save().", "save", 1, Nil, Seq(ParameterClause(ClauseKind.Plain, Seq(p("item", Str, 2)))), Str, Nil,
        overrides = Seq("com/acme/Base#save()."), proxyKeys = Seq("save(Ljava/lang/String;)Ljava/lang/String;", "save(Ljava/lang/Object;)Ljava/lang/String;")),
      MethodSpec(Id + "plain().", "plain", 2, Nil, Seq(ParameterClause(ClauseKind.Plain, Nil)), Str, Nil)
    )
  ))

  private def decode(text: String): ClassSpec = SpecCodec.decodeClass(Array(text), new TypeFactory, 3, "test")

  private def malformed(text: String, fragment: String): Unit =
    val e = intercept[MetadataAbiException](decode(text))
    assert(e.getMessage.contains(fragment), "message '" + e.getMessage + "' should contain '" + fragment + "'")

  private def resealed(text: String): String = SpecCodec.seal(text.linesWithSeparators.filterNot(_.startsWith("z ")).mkString)

  test("the keys of a proxyable trait's members round-trip as x b records after each member's other records") {
    val text = SpecCodec.encodeClass(repo)
    assertEquals(decode(text), repo)
    val lines = text.linesIterator.toVector
    assertEquals(lines.filter(_.startsWith("x b")), Vector(
      "x b version()I",
      "x b note()Ljava/lang/String; note_$eq(Ljava/lang/String;)V",
      "x b find(I)Ljava/lang/String;",
      "x b save(Ljava/lang/String;)Ljava/lang/String; save(Ljava/lang/Object;)Ljava/lang/String;"
    ))
    // `save`'s keys follow its override record.
    assert(lines.indexWhere(_.startsWith("x b save")) == lines.indexWhere(_.startsWith("x o com/acme/Base#save().")) + 1)
  }

  test("a class without keys encodes as before; a reader without x b sees no keys") {
    val bare = repo.copy(properties = repo.properties.map(_.copy(proxyKeys = Nil)), methods = repo.methods.map(_.copy(proxyKeys = Nil)))
    assert(!SpecCodec.encodeClass(bare).contains("\nx b "))
    val stripped = resealed(SpecCodec.encodeClass(repo).linesWithSeparators.filterNot(_.startsWith("x b ")).mkString)
    assertEquals(decode(stripped), bare)
  }

  test("the writer refuses malformed keys and two descriptors of one key") {
    for bad <- Seq(Seq("find"), Seq("find(I)"), Seq("(I)V"), Seq("find(I)V", "find(I)V"), Seq("find(I)V", "find(I)I")) do
      intercept[IllegalArgumentException](SpecCodec.encodeClass(repo.copy(methods = Seq(repo.methods(0).copy(proxyKeys = bad)))))
  }

  test("misplaced or malformed key records fail") {
    val text = SpecCodec.encodeClass(repo)
    val find = "x b find(I)Ljava/lang/String;\n"
    malformed(resealed(text.replace(find, find + "x b find(J)V\n")), "a second proxy key record for one method")
    malformed(resealed(text.replace("x b version()I\n", "x b version()I\nx b other()I\n")), "a second proxy key record for one property")
    malformed(resealed(text.replace(find, "x b\n")), "a proxy key record without keys")
    malformed(resealed(text.replace(find, "x b find(I)\n")), "malformed proxy key 'find(I)'")
    malformed(resealed(text.replace(find, "x b find(I)I find(I)V\n")), "duplicate proxy keys")
    val noMember = repo.copy(properties = Nil, methods = Nil)
    val head     = SpecCodec.encodeClass(noMember).linesWithSeparators.filterNot(_.startsWith("z ")).mkString
    malformed(SpecCodec.seal(head + "x b find(I)V\n"), "proxy keys without a preceding property or method")
  }

  // ---- module index ----------------------------------------------------------------------------------------------

  private val auditable = IndexEntry("com/acme/Auditable#", "com.acme.Auditable", "com.acme.Auditable", ClassKind.Trait, Nil, Seq("scala/Any#"), proxyable = true)
  private val userRepo  = IndexEntry(Id, "com.acme.UserRepo", "com.acme.UserRepo", ClassKind.Trait, Nil, Seq("scala/Any#"), proxyable = true)
  private val event     = IndexEntry("com/acme/Event#", "com.acme.Event", "com.acme.Event", ClassKind.Trait, Nil, Seq("scala/Any#"), notProxyable = Some("Scala sealed trait"))
  private val impl      = IndexEntry("com/acme/Impl#", "com.acme.Impl", "com.acme.Impl", ClassKind.Class, Nil, Seq("com/acme/Auditable#", Id, "scala/Any#"))
  private val shapes    = Seq(ProxyShapeSpec(Seq("com/acme/Auditable#", Id)), ProxyShapeSpec(Seq("lib/Clock#")))

  test("shapes and proxyability round-trip; an index without them is the index of before") {
    val text  = SpecCodec.encodeIndex(Vector(auditable, event, impl, userRepo), Nil, Nil, shapes)
    val index = SpecCodec.decodeModuleIndex(Array(text), "test")
    assertEquals(index, ModuleIndex(Vector(auditable, event, impl, userRepo), Nil, Nil, shapes))
    val records = text.linesIterator.filter(_.startsWith("x ")).toVector
    assertEquals(records.map(_.take(3)), Vector("x s", "x s", "x p", "x q", "x p"))
    // The shape of another module's trait adds its symbol at the end of the table: existing numbers do not move.
    assert(text.linesIterator.filter(_.startsWith("s ")).toVector.last == "s lib/Clock#")
    val plain = Vector(auditable, event, impl, userRepo).map(_.copy(proxyable = false, notProxyable = None))
    assert(!SpecCodec.encodeIndex(plain).contains("\nx "))
  }

  test("a reader without the records sees no shapes and no proxyability") {
    val text     = SpecCodec.encodeIndex(Vector(auditable, event), Nil, Nil, shapes.take(1) :+ ProxyShapeSpec(Seq("com/acme/Auditable#")))
    val stripped = SpecCodec.seal(text.linesWithSeparators.filterNot(l => l.startsWith("x ") || l.startsWith("z ")).mkString)
    assertEquals(SpecCodec.decodeModuleIndex(Array(stripped), "test"),
      ModuleIndex(Vector(auditable, event).map(_.copy(proxyable = false, notProxyable = None)), Nil, Nil, Nil))
  }

  test("the writer refuses a shape without interfaces or with one twice, and an entry both proxyable and not") {
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(auditable), Nil, Nil, Seq(ProxyShapeSpec(Nil))))
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(auditable), Nil, Nil, Seq(ProxyShapeSpec(Seq("com/acme/Auditable#", "com/acme/Auditable#")))))
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(auditable.copy(notProxyable = Some("x")))))
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(event.copy(notProxyable = Some("")))))
  }

  test("misplaced proxy records of the index fail") {
    def fails(body: String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body)), "idx"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    fails("s a/A#\ne Trait 0 a.A a.A 0\nx s 0\n", "a proxy shape after the first entry")
    fails("s a/A#\nx s\ne Trait 0 a.A a.A 0\n", "a proxy shape without interfaces")
    fails("s a/A#\nx s 0 0\ne Trait 0 a.A a.A 0\n", "a proxy shape names an interface twice")
    fails("s a/A#\nx s 1\ne Trait 0 a.A a.A 0\n", "symbol 1 is not defined")
    fails("s a/A#\nx p\n", "a proxyable flag without a preceding entry")
    fails("s a/A#\nx q why\n", "a reason against proxying without a preceding entry")
    fails("s a/A#\ne Trait 0 a.A a.A 0\nx p\nx q why\n", "a second proxyability record for one entry")
    fails("s a/A#\ne Trait 0 a.A a.A 0\nx q %\n", "an empty reason against proxying")
  }
