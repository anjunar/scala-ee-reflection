package com.anjunar.scalaee.reflection.internal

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
    assertEquals(records.map(_.take(3)), Vector("x s", "x s", "x p", "x Q", "x p"))
    // The shape of another module's trait adds its symbol at the end of the table: existing numbers do not move. The reason
    // texts follow every other symbol (phase 6a).
    assertEquals(text.linesIterator.filter(_.startsWith("s ")).toVector.takeRight(2), Vector("s lib/Clock#", "s Scala%20sealed%20trait"))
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

  // ---- class proxies (milestone 3): x i, x u, x v -------------------------------------------------------------------

  private val Billing  = "com/acme/Billing#"
  private val Ledger   = "com/acme/Ledger#"
  private val billing  = IndexEntry(Billing, "com.acme.Billing", "com.acme.Billing", ClassKind.Class, Nil, Seq("java/lang/Object#"),
    notDelegable = Some("its initialiser runs a statement (line 12)"))
  private val ledger   = IndexEntry(Ledger, "com.acme.Ledger", "com.acme.Ledger", ClassKind.Class, Nil, Seq("java/lang/Object#"),
    notInterceptable = Some("it is final"))
  private val classShape  = ProxyShapeSpec(Seq(Ledger), Seq(ProxyMemberSpec(Ledger, ProxyMemberSpec.Invoke, Ledger + "add().")))
  private val intercepted = Seq(
    InterceptedSpec(Billing, Seq(ProxyMemberSpec(Billing, ProxyMemberSpec.Invoke, Billing + "charge()."), ProxyMemberSpec(Billing, ProxyMemberSpec.Get, Billing + "name()."))),
    InterceptedSpec("lib/Plain#")
  )

  test("intercepted classes round-trip as x i records after the shapes; the reasons of a class as x U and x V") {
    val text  = SpecCodec.encodeIndex(Vector(billing, ledger), Nil, Nil, Seq(classShape), intercepted)
    val index = SpecCodec.decodeModuleIndex(Array(text), "test")
    assertEquals(index, ModuleIndex(Vector(billing, ledger), Nil, Nil, Seq(classShape), intercepted))
    val records = text.linesIterator.filter(_.startsWith("x ")).toVector
    assertEquals(records.map(_.take(3)), Vector("x s", "x t", "x i", "x t", "x i", "x U", "x V"))
    // A class of another module joins the symbol table, as a shape's interface does.
    assert(text.linesIterator.filter(_.startsWith("s ")).toVector.contains("s lib/Plain#"))
  }

  test("the writer refuses a class with two intercepted subclasses and a class reason that is empty") {
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(billing), Nil, Nil, Nil, Seq(InterceptedSpec(Billing), InterceptedSpec(Billing))))
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(billing.copy(notDelegable = Some("")))))
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(ledger.copy(notInterceptable = Some("")))))
  }

  test("misplaced or malformed class-proxy records fail") {
    def fails(body: String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body)), "idx"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    fails("s a/A#\ne Class 0 a.A a.A 0\nx i 0\n", "an intercepted class after the first entry")
    fails("s a/A#\ns a/B#\nx i 0\nx s 1\ne Class 0 a.A a.A 0\n", "a proxy shape after an intercepted class")
    fails("s a/A#\nx i 0\nx i 0\ne Class 0 a.A a.A 0\n", "a second intercepted subclass of a/A#")
    fails("s a/A#\nx i 0\nx t 0 0 a/A#f().\nx t 0 0 a/A#f().\ne Class 0 a.A a.A 0\n", "a second member list")
    fails("s a/A#\nx i 3\ne Class 0 a.A a.A 0\n", "symbol 3 is not defined")
    fails("s a/A#\nx u why\n", "a reason against a delegating class proxy without a preceding entry")
    fails("s a/A#\nx v why\n", "a reason against an intercepted subclass without a preceding entry")
    fails("s a/A#\ne Class 0 a.A a.A 0\nx u why\nx u again\n", "a second reason against a delegating class proxy")
    fails("s a/A#\ne Class 0 a.A a.A 0\nx v why\nx v again\n", "a second reason against an intercepted subclass")
    fails("s a/A#\ne Class 0 a.A a.A 0\nx u %\n", "an empty reason against a delegating class proxy")
  }

  // ---- phase 6a: each reason once, as a symbol (x Q, x U, x V) -----------------------------------------------------

  test("a reason that several entries share is stored once, after every other symbol; x Q, x U and x V reference it") {
    val Final  = "it is final: no generated class can extend it"
    val finals = Vector.tabulate(3)(i =>
      IndexEntry("com/acme/C" + i + "#", "com.acme.C" + i, "com.acme.C" + i, ClassKind.Class, Nil, Seq("java/lang/Object#"),
        notDelegable = Some(Final), notInterceptable = Some(Final)))
    val sealedTrait = event.copy(notProxyable = Some(Final))
    val text    = SpecCodec.encodeIndex(finals :+ sealedTrait)
    assertEquals(SpecCodec.decodeModuleIndex(Array(text), "test").entries, finals :+ sealedTrait)
    assertEquals(text.split(java.util.regex.Pattern.quote("it%20is%20final"), -1).length - 1, 1, "the reason text once")
    val symbols = text.linesIterator.filter(_.startsWith("s ")).toVector
    assert(symbols.last.startsWith("s it%20is%20final"), "the reason after every other symbol: " + symbols)
    val records = text.linesIterator.filter(_.startsWith("x ")).map(_.take(3)).toVector
    assertEquals(records, Vector("x U", "x V", "x U", "x V", "x U", "x V", "x Q"))
  }

  test("the inline reasons of before (x q, x u, x v) still decode") {
    val body = "s a/A#\ns a/T#\ne Class 0 a.A a.A 0\nx u why\nx v final\ne Trait 1 a.T a.T 0\nx q sealed\n"
    val index = SpecCodec.decodeModuleIndex(Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body)), "idx")
    assertEquals(index.entries.map(e => (e.notDelegable, e.notInterceptable, e.notProxyable)),
      Vector((Some("why"), Some("final"), None), (None, None, Some("sealed"))))
  }

  test("a reason symbol that is not defined fails") {
    def fails(body: String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body)), "idx"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    fails("s a/A#\ne Class 0 a.A a.A 0\nx U 4\n", "symbol 4 is not defined")
    fails("s a/A#\ns why\nx Q 1\n", "a reason against proxying without a preceding entry")
    fails("s a/A#\ns why\ne Class 0 a.A a.A 0\nx V 1\nx v again\n", "a second reason against an intercepted subclass")
  }

  test("the constructor an intercepted subclass calls round-trips as x I after its members; a reader skips nothing it needs") {
    val chosen = Seq(InterceptedSpec(Billing, Seq(ProxyMemberSpec(Billing, ProxyMemberSpec.Invoke, Billing + "charge().")), Some(Billing + "`<init>`(+1).")))
    val text   = SpecCodec.encodeIndex(Vector(billing), Nil, Nil, Nil, chosen)
    assertEquals(SpecCodec.decodeModuleIndex(Array(text), "test").intercepted, chosen)
    assertEquals(text.linesIterator.filter(_.startsWith("x ")).map(_.take(3)).toVector, Vector("x i", "x t", "x I", "x U"))
    // Without a chosen constructor nothing is written.
    assert(!SpecCodec.encodeIndex(Vector(billing), Nil, Nil, Nil, intercepted).linesIterator.exists(_.startsWith("x I")))
    def fails(body: String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body)), "idx"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    fails("s a/A#\nx I k\ne Class 0 a.A a.A 0\n", "a constructor without a preceding intercepted class")
    fails("s a/A#\nx i 0\nx I k\nx I l\ne Class 0 a.A a.A 0\n", "a second constructor for one intercepted subclass")
    fails("s a/A#\nx i 0\ne Class 0 a.A a.A 0\nx I k\n", "an intercepted subclass's constructor after the first entry")
  }

  test("member annotation classes round-trip as x M after x c under the module flag x w; their symbols come last") {
    val tagged = Vector(impl.copy(copiedAnnotations = Seq("com/acme/Audited#"), memberAnnotations = Seq("jakarta/inject/Inject#", "com/acme/Audited#")), userRepo)
    val text   = SpecCodec.encodeIndex(tagged, membersIndexed = true)
    assertEquals(SpecCodec.decodeModuleIndex(Array(text), "test"), ModuleIndex(tagged, Nil, membersIndexed = true))
    assertEquals(text.linesIterator.filter(_.startsWith("x ")).map(_.take(3)).toVector, Vector("x w", "x c", "x M", "x p"))
    // Without member annotations the table is the table of before: an annotation class known from x c keeps its number.
    val plain = SpecCodec.encodeIndex(tagged.map(_.copy(memberAnnotations = Nil)))
    assertEquals(text.linesIterator.filter(_.startsWith("s ")).toVector.dropRight(1), plain.linesIterator.filter(_.startsWith("s ")).toVector)
    assertEquals(text.linesIterator.filter(_.startsWith("s ")).toVector.last, "s jakarta/inject/Inject#")
    // The flag alone: a module whose classes carry no member annotations still says that it recorded them.
    assertEquals(SpecCodec.decodeModuleIndex(Array(SpecCodec.encodeIndex(Vector(userRepo), membersIndexed = true)), "test").membersIndexed, true)
    // A reader that skips the records sees the index of before; the writer refuses member annotations without the flag.
    val stripped = SpecCodec.seal(text.linesWithSeparators.filterNot(l => l.startsWith("x w") || l.startsWith("x M") || l.startsWith("z ")).mkString)
    assertEquals(SpecCodec.decodeModuleIndex(Array(stripped), "test"), ModuleIndex(tagged.map(_.copy(memberAnnotations = Nil)), Nil))
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(tagged))
    def fails(body: String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body)), "idx"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    fails("s a/A#\ne Class 0 a.A a.A 0\nx w\n", "the member-annotation flag after the first entry")
    fails("s a/A#\nx w\nx M 0\n", "member annotation classes without a preceding entry")
    fails("s a/A#\ne Class 0 a.A a.A 0\nx M 0\n", "member annotation classes in an index without the x w record")
    fails("s a/A#\nx w\ne Class 0 a.A a.A 0\nx M 0\nx M 0\n", "a second list of member annotation classes for one entry")
    fails("s a/A#\nx w\ne Class 0 a.A a.A 0\nx M\n", "an empty list of member annotation classes")
  }
