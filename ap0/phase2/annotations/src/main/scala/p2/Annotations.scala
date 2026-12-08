package p2

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.annotation.reflect

// Phase 2 fixture (architecture document 8.1 to 8.6; docs/phase2/report.md): annotation classes for every argument form
// of 8.6, defaults, nested and repeated annotations, stereotypes with a cycle.

enum Level:
  case Low, High

sealed trait Mode
object Mode:
  case object Strict extends Mode
case object Lax extends Mode

object Limits:
  final val Max = 10
  val NotConstant = 11

/** A framework annotation (8.2): the generator enforces `StaticAnnotation`, `val` parameters and the argument subset. */
@reflect final class Column(val name: String = "col", val length: Int = 255, val nullable: Boolean = true) extends StaticAnnotation

final class Tag(val value: String) extends StaticAnnotation
final class Many(val values: String*) extends StaticAnnotation
final class Arrays(val ints: Array[Int], val names: Array[String] = Array.empty) extends StaticAnnotation
final class Lvl(val level: Level = Level.Low) extends StaticAnnotation
final class Obj(val mode: Mode) extends StaticAnnotation
final class Entity(val weight: Int = 1, val level: Level = Level.Low, val name: String = "e") extends StaticAnnotation
final class Note(val text: String, val entity: Entity) extends StaticAnnotation
final class Notes(val entities: Array[Entity]) extends StaticAnnotation
final class Cls(val c: Class[?] = classOf[String]) extends StaticAnnotation
final class Calc(val n: Int = Limits.NotConstant) extends StaticAnnotation
final class Dyn(val s: String) extends StaticAnnotation
final class Timed(val unit: java.util.concurrent.TimeUnit) extends StaticAnnotation
final class Prims(val c: Char, val b: Byte, val s: Short, val l: Long, val f: Float, val d: Double, val z: Boolean) extends StaticAnnotation

// Stereotypes (8.5, 9.4): Repository -> Service -> Stereotype; a cycle CycleA <-> CycleB.
final class Stereotype extends StaticAnnotation
@Stereotype final class Service(val name: String = "") extends StaticAnnotation
@Service("repositories") final class Repository extends StaticAnnotation
@CycleB final class CycleA extends StaticAnnotation
@CycleA final class CycleB extends StaticAnnotation

// Overloaded constructors (docs/phase2/report.md, addendum): `scala.specialized` takes a group in its primary
// constructor and is written through a secondary one (`@specialized(Int, Long)`). A typed instance is generated only for
// a call of the primary constructor that its named arguments select unambiguously; the rest is reported (R102).
final class Over(val group: String) extends StaticAnnotation:
  def this(parts: Int*) = this(parts.mkString("+"))
  def this() = this("none")
final class Twin(val n: Int) extends StaticAnnotation:
  def this(n: String) = this(n.length)
final class Wide(val x: Any) extends StaticAnnotation:
  def this(x: String) = this(("s:" + x): Any)
final class Curried(val a: Int)(val b: Int) extends StaticAnnotation
final class Holds(val inner: Over) extends StaticAnnotation
// 1.1.0 (the ORM's finding): an annotation widened after 1.0 keeps its 1.0 shape as a secondary constructor, so
// `@Widened("x")` calls `this(name)`, the alternative without defaults; `-1` shows which constructor built the instance.
final class Widened(val name: String, val length: Int = 255) extends StaticAnnotation:
  def this(name: String) = this(name, -1)
// The same where neither alternative is more specific: Scala drops the one with defaults.
final class Measured(val label: String = "", val size: Int = 0) extends StaticAnnotation:
  def this(size: Int) = this("measured", size)
