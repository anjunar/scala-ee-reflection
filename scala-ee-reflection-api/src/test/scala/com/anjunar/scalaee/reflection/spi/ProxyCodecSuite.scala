package com.anjunar.scalaee.reflection.spi

import com.anjunar.scalaee.reflection.*

/** The proxy records of the module index (11.4; generated proxies, docs/proxies/generated-proxies.md): `x s` (a proxy
  * shape), `x t` (the members of its generated proxy class), `x p` (a proxyable trait) and `x q` (a trait that is not,
  * with the reason). Round trip, placement, a reader that skips them, and the reader's checks. The class records `x b`
  * (JVM keys of the JDK proxies) are gone with milestone 2.
  */
class ProxyCodecSuite extends munit.FunSuite:

  private val Id = "com/acme/UserRepo#"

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

  // ---- members of a shape's proxy class (x t) ----------------------------------------------------------------------

  private val members = Seq(
    ProxyMemberSpec("com/acme/Auditable#", ProxyMemberSpec.Invoke, "com/acme/Auditable#audit()."),
    ProxyMemberSpec(Id, ProxyMemberSpec.Get, Id + "note()."),
    ProxyMemberSpec(Id, ProxyMemberSpec.Set, Id + "note()."),
    ProxyMemberSpec("lib/Base#", ProxyMemberSpec.Invoke, "lib/Base#save(+1).")
  )
  private val withMembers = Seq(ProxyShapeSpec(Seq("com/acme/Auditable#", Id), members), ProxyShapeSpec(Seq("lib/Clock#")))

  test("a shape's members round-trip as one x t record after its x s; an owner of another module joins the symbol table") {
    val text  = SpecCodec.encodeIndex(Vector(auditable, userRepo), Nil, Nil, withMembers)
    val index = SpecCodec.decodeModuleIndex(Array(text), "test")
    assertEquals(index.proxyShapes, withMembers)
    val records = text.linesIterator.filter(_.startsWith("x ")).toVector
    assertEquals(records.map(_.take(3)), Vector("x s", "x t", "x s", "x p", "x p"))
    assert(text.linesIterator.filter(_.startsWith("s ")).toVector.contains("s lib/Base#"))
    // A reader without x t sees the shapes without members.
    val stripped = SpecCodec.seal(text.linesWithSeparators.filterNot(l => l.startsWith("x t") || l.startsWith("z ")).mkString)
    assertEquals(SpecCodec.decodeModuleIndex(Array(stripped), "test").proxyShapes, withMembers.map(_.copy(members = Nil)))
  }

  test("the writer refuses a member of an unknown kind or without id") {
    for bad <- Seq(ProxyMemberSpec(Id, 3, Id + "x()."), ProxyMemberSpec(Id, -1, Id + "x()."), ProxyMemberSpec(Id, ProxyMemberSpec.Get, "")) do
      intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(userRepo), Nil, Nil, Seq(ProxyShapeSpec(Seq(Id), Seq(bad)))))
  }

  test("misplaced or malformed member lists fail") {
    def fails(body: String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body)), "idx"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    fails("s a/A#\nx t 0 0 a/A#f().\ne Trait 0 a.A a.A 0\n", "proxy members without a preceding shape")
    fails("s a/A#\nx s 0\nx t 0 0 a/A#f().\nx t 0 0 a/A#f().\ne Trait 0 a.A a.A 0\n", "a second member list for one proxy shape")
    fails("s a/A#\nx s 0\nx t\ne Trait 0 a.A a.A 0\n", "an empty member list")
    fails("s a/A#\nx s 0\nx t 0 3 a/A#f().\ne Trait 0 a.A a.A 0\n", "a proxy member of kind 3")
    fails("s a/A#\nx s 0\nx t 0\ne Trait 0 a.A a.A 0\n", "a proxy member without kind")
    fails("s a/A#\nx s 0\nx t 0 1\ne Trait 0 a.A a.A 0\n", "a proxy member without id")
    fails("s a/A#\nx s 0\nx t 1 0 a/A#f().\ne Trait 0 a.A a.A 0\n", "symbol 1 is not defined")
    fails("s a/A#\ne Trait 0 a.A a.A 0\nx s 0\nx t 0 0 a/A#f().\n", "a proxy shape after the first entry")
  }
