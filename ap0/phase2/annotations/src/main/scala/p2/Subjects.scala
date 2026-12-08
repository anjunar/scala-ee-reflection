package p2

import scala.annotation.meta.*

/** Sites (8.1, 8.4) and Scala's target meta-annotations (A-8): where each occurrence sits in TASTy (phase 2 report). */
class Holder[@Tag("class-tparam") A](
    @Tag("ctor-plain") val a: Int,
    @(Tag @field)("ctor-field") val b: Int,
    @(Tag @getter)("ctor-getter") val c: Int,
    @(Tag @param)("ctor-param") val d: Int,
    @(Tag @field @getter)("ctor-field-getter") val e: Int,
    @(Tag @setter)("ctor-setter") var f: Int,
    @Tag("plain-param") h: Int
):
  @Tag("ctor2") def this(x: Int) = this(x, x, x, x, x, x, x)
  @Tag("body-plain") val i: Int = 1
  @(Tag @getter)("body-getter") val k: Int = 1
  @(Tag @setter)("body-setter") var l: Int = 1
  @Tag("body-var") var m: Int = 1
  @Tag("lazy") lazy val o: Int = 1
  @Tag("def") def n: Int = h
  @Tag("setter-def") def n_=(v: Int): Unit = ()
  @Tag("method") def method[@Tag("method-tparam") T](@Tag("mparam") x: T): T = x

trait Shape:
  @Tag("abstract-val") val area: Double

/** Every argument form of 8.6, defaults, repetition, Unevaluated, a Scala standard annotation and a Java one. */
class Args:
  @Column def a0: Int = 0
  @Column(length = 10) def a1: Int = 0
  @Column(nullable = false, name = "nm") def a1b: Int = 0
  @Many("x", "y") def a2: Int = 0
  @Many() def a2b: Int = 0
  @Arrays(Array(1, 2, 3), Array("p", "q")) def a3: Int = 0
  @Arrays(ints = Array()) def a3b: Int = 0
  @Lvl(Level.High) def a4: Int = 0
  @Lvl() def a4b: Int = 0
  @Obj(Mode.Strict) def a5: Int = 0
  @Obj(Lax) def a5b: Int = 0
  @Note("n", new Entity(level = Level.High, weight = 3)) def a6: Int = 0
  @Note("n2", Entity(name = "z")) def a6b: Int = 0
  @Notes(Array(new Entity(1), new Entity(level = Level.High, weight = 2))) def a7: Int = 0
  @Cls(classOf[List[Int]]) def a8: Int = 0
  @Cls() def a8b: Int = 0
  @Calc(Limits.Max) def a9: Int = 0
  @Calc(Limits.NotConstant) def a10: Int = 0
  @Dyn(System.getProperty("user.dir")) def a11: Int = 0
  @Timed(java.util.concurrent.TimeUnit.SECONDS) def a12: Int = 0
  @Prims('c', 1, 2, 3L, 1.5f, 2.5, true) def a13: Int = 0
  @Tag("r1") @Tag("r2") @Lvl(Level.High) @Tag("r3") def repeated: Int = 0
  @deprecated("old", "1") def a14: Int = 0
  @java.lang.Deprecated def a15: Int = 0
  def a16(@java.lang.Deprecated @Tag("p") x: Int): Int = x

/** Overloaded annotation constructors (addendum): a typed instance only where the generated `new A(name = value)` selects
  * the constructor the use site called; `@specialized` on type parameters as in the standard library (the corpus run).
  */
class Overloads[@specialized(Int, Long) @Over(1, 2) A]:
  @Over("g") def o1: Int = 0
  @Over(1, 2) def o2: Int = 0
  @Over() def o3: Int = 0
  @Twin(3) def o4: Int = 0
  @Twin("abc") def o5: Int = 0
  @Wide("w": Any) def o6: Int = 0
  @Curried(1)(2) def o7: Int = 0
  @Holds(new Over(1, 2)) def o8: Int = 0
  @Holds(new Over("h")) def o9: Int = 0
  @Widened("x") def o10: Int = 0
  @Widened("y", 10) def o11: Int = 0
  @Measured(size = 5) def o12: Int = 0
  @Measured(label = "l") def o13: Int = 0
  def m[@specialized(Int) T](x: T): T = x
  def n[@specialized U](x: U): U = x

// Stereotypes (8.5, 9.4).
@Service("orders") class OrderService
@Repository class OrderRepository
@CycleA class Cyclic
@Stereotype class Direct
@p2lib.LibMarker("y") class UsesLib
class Unmarked
