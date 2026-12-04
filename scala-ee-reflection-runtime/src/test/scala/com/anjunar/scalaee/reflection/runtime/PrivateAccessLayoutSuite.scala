package com.anjunar.scalaee.reflection.runtime

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.spi.*
import com.anjunar.scalaee.reflection.internal.*

/** The runtime half of the layout check of ADR-027 (docs/phase1/annotations-and-private-access.md, milestone 3): the
  * layout the generator recorded in the specification (`x a`) is compared with the accessor's
  * (`ClassMetadata.accessorLayout`) once, when the specification is first decoded; a stale pair fails every operation
  * of the class with a message that shows both, never with a value. Visibility (`x v`) reaches `Member.visibility`.
  */
class PrivateAccessLayoutSuite extends munit.FunSuite:

  private val Str = Type.Class(SymbolId("java/lang/String#"))

  final class Account(private var owner: String):
    def show: String = owner

  private val accountId = "test/Account#"

  private def spec(layout: Option[String]) = ClassSpec(
    id = accountId,
    fullName = "test.Account",
    binaryName = classOf[Account].getName,
    kind = ClassKind.Class,
    runtimeClass = 0,
    typeParameters = Nil,
    parents = Seq(Type.Class(SymbolId("java/lang/Object#"))),
    baseTypes = Seq(Type.Class(SymbolId(accountId)), Type.Class(SymbolId("java/lang/Object#"))),
    annotations = Nil,
    constructors = Nil,
    properties = Seq(
      // A private var with storage (phase 1b: its field follows the rule, so the text has no `x l`).
      PropertySpec(accountId + "owner.", "owner", PropertyKind.Var, Str, 1, 0, 0, Nil, visibility = Visibility.Private, field = Some(FieldSpec())),
      PropertySpec(accountId + "show().", "show", PropertyKind.Def, Str, 1, 1, -1, Nil)
    ),
    methods = Nil,
    accessorLayout = layout
  )

  /** Stands in for a generated class that delegates `owner` to an accessor whose layout is `accessor`. */
  final class AccountMetadata(text: String, accessor: String) extends ClassMetadata:
    override def encoded: Array[String]    = Array[String](text)
    override def classes: Array[Class[?]]  = Array[Class[?]](classOf[Account], classOf[String])
    override def accessorLayout: String    = accessor
    override def get(index: Int, target: AnyRef): Any = (index: @scala.annotation.switch) match
      case 0 => "owner of " + target.asInstanceOf[Account].show
      case 1 => target.asInstanceOf[Account].show
      case _ => noSuchMember(index)

  private def registry(recorded: Option[String], accessor: String): ClassRegistry =
    val text = SpecCodec.encodeClass(spec(recorded))
    val module = new MetadataModule:
      def id: String           = "com_acme_accounts"
      def abiVersion: Int      = Abi.Version
      def index: Array[String] = Array[String](SpecCodec.encodeIndex(Vector(IndexEntry(accountId, "test.Account", classOf[Account].getName, ClassKind.Class, Nil, Seq("java/lang/Object#")))))
      def load(slot: Int): ClassMetadata = new AccountMetadata(text, accessor)
    RegistryAssembly.assemble(Vector(module))

  test("equal layouts: the members dispatch, private ones report their visibility") {
    val d = registry(Some("p0 private owner: java.lang.String rw"), "p0 private owner: java.lang.String rw").bySymbol(SymbolId(accountId)).get
    assertEquals(d.properties.map(p => p.name + " " + p.visibility), Seq("owner Private", "show Public"))
    assertEquals(d.property("owner").get.asInstanceOf[Property[Any, Any]].get(new Account("ann")), "owner of ann")
  }

  test("a stale pair fails on first member access with both layouts, and keeps failing") {
    val d = registry(Some("p0 private owner: java.lang.String rw"), "p0 private client: java.lang.String rw").bySymbol(SymbolId(accountId)).get
    assertEquals(d.fullName, "test.Account") // the index entry alone does not decode the specification
    for _ <- 1 to 2 do
      val e = intercept[MetadataAbiException](d.properties)
      assert(e.getMessage.contains("stale private accessor for test.Account (module 'com_acme_accounts')"), e.getMessage)
      assert(e.getMessage.contains("expects the layout [p0 private owner: java.lang.String rw]"), e.getMessage)
      assert(e.getMessage.contains("was expanded for [p0 private client: java.lang.String rw]"), e.getMessage)
  }

  test("a class without an accessor is not compared, also when its metadata class reports none") {
    val d = registry(None, null).bySymbol(SymbolId(accountId)).get
    assertEquals(d.properties.size, 2)
  }

  test("visibility and the accessor layout round-trip through the codec; a reader without them sees public members") {
    val s    = spec(Some("p0 private owner: java.lang.String rw"))
    val text = SpecCodec.encodeClass(s)
    assertEquals(SpecCodec.decodeClass(Array(text), new TypeFactory, 2, "test"), s)
    assertEquals(text.linesIterator.filter(_.startsWith("x ")).toVector, Vector("x a p0%20private%20owner:%20java.lang.String%20rw", "x v private"))
  }
