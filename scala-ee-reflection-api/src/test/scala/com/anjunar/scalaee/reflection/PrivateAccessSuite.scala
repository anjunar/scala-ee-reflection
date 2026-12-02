package com.anjunar.scalaee.reflection

/** `PrivateAccess.derived` (ADR-027; docs/phase1/annotations-and-private-access.md, milestone 3): the layout the shared
  * function computes, dispatch through the expanded accessor, and the macro's refusals.
  */
final class Ledger private (private var owner: String, val currency: String) derives PrivateAccess:
  private val opened: Long                    = 7L
  private def this()                          = this("nobody", "EUR")
  protected def hint: String                  = owner.take(1)
  private def scaled(factor: Int): String     = owner * factor
  private def first[A <: AnyRef](xs: List[A]): A = xs.head

final class Cell[A] private (private var value: A):
  def peek: A = value

object Cell:
  val access: PrivateAccess[Cell[Any]] = PrivateAccess.derived

class PrivateAccessSuite extends munit.FunSuite:

  private val ledger: PrivateAccess[Ledger] = Ledger.derived$PrivateAccess

  test("the layout lists constructors, properties and methods with their visibility, as PrivateLayout renders them") {
    assertEquals(
      ledger.layout,
      "c0 private <init>(scala.Predef.String, scala.Predef.String): com.anjunar.scalaee.reflection.Ledger; c1 private <init>(): com.anjunar.scalaee.reflection.Ledger; " +
        "p0 private owner: scala.Predef.String rw; p1 private opened: scala.Long r; p2 protected hint: scala.Predef.String r; " +
        "m0 private scaled(scala.Int): scala.Predef.String; m1 private first[A](scala.collection.immutable.List[A]): A"
    )
  }

  test("construct, get, set and invoke reach the private members; a private val has no setter") {
    val l = ledger.construct(0, Array[Any]("ann", "CHF")).asInstanceOf[Ledger]
    assertEquals(ledger.get(0, l), "ann")
    ledger.set(0, l, "bob")
    assertEquals((ledger.get(0, l), ledger.get(1, l), ledger.get(2, l)), ("bob", 7L, "b"))
    assertEquals(ledger.invoke(0, l, Array[Any](2)), "bobbob")
    assertEquals(ledger.invoke(1, l, Array[Any](List("x", "y"))), "x")
    assertEquals(ledger.get(0, ledger.construct(1, new Array[Any](0)).asInstanceOf[AnyRef]), "nobody")
    intercept[IndexOutOfBoundsException](ledger.set(1, l, 8L))
  }

  test("a generic class through the val form, applied to the upper bound") {
    val c = Cell.access.construct(0, Array[Any]("v")).asInstanceOf[Cell[Any]]
    Cell.access.set(0, c, 3)
    assertEquals(c.peek, 3)
    assertEquals(Cell.access.layout, "c0 private <init>[A](A): com.anjunar.scalaee.reflection.Cell[A]; p0 private value: com.anjunar.scalaee.reflection.Cell#A rw")
  }

  test("refusals: outside the companion (checked before anything else of the class), for a trait") {
    val outside = scala.compiletime.testing.typeCheckErrors("com.anjunar.scalaee.reflection.PrivateAccess.derived[com.anjunar.scalaee.reflection.Ledger]")
    assert(outside.exists(_.message.contains("must be expanded in the companion object of com.anjunar.scalaee.reflection.Ledger")), outside.toString)
    val elsewhere = scala.compiletime.testing.typeCheckErrors("object Holder { val a = com.anjunar.scalaee.reflection.PrivateAccess.derived[com.anjunar.scalaee.reflection.Cell[?]] }")
    assert(elsewhere.exists(_.message.contains("must be expanded in the companion object of com.anjunar.scalaee.reflection.Cell")), elsewhere.toString)
    val forTrait = scala.compiletime.testing.typeCheckErrors("trait Named; object Named { val a = com.anjunar.scalaee.reflection.PrivateAccess.derived[Named] }")
    assert(forTrait.exists(_.message.contains("is a trait; private access is for classes")), forTrait.toString)
  }
