package p4

// Phase 4, milestone 3 (docs/phase4/report.md): one member per form of the type model of 6.3, described by the
// generator. The checks (ap0/phase4/checks) compare the type the generator stored for each member with the TypeToken of
// the same written type, so that both sides of the shared conversion are seen to agree, type lambdas, their bound
// parameters and annotated types included.

trait Pet
trait Named
class Dog extends Pet with Named

trait Outer:
  type T

/** Stable paths for path-dependent types. */
object Paths:
  val outer: Outer = new Outer { type T = Int }

trait Box[F[_]]
trait CoBox[F[+_]]
trait PetBox[F[_ <: Pet]]

object Ids:
  opaque type UserId        = Long
  opaque type Tagged[+A] <: A = A
  def of(l: Long): UserId = l

enum Level:
  case Low, High

final class note(text: String, level: Level = Level.Low, tags: Array[String] = Array.empty[String], kind: Class[?] = classOf[Object])
    extends scala.annotation.StaticAnnotation

final class mark extends scala.annotation.StaticAnnotation

final class outerNote(inner: note) extends scala.annotation.StaticAnnotation

object Forms

class Forms:
  def cls: String                                            = ""
  def applied: Map[String, List[Int]]                        = Map.empty
  def param[A](a: A): A                                      = a
  def wildcard: List[? <: Number]                            = Nil
  def wildcardLower: Comparable[? >: Integer]                = null
  def union: Int | String                                    = 1
  def intersection: Pet & Named                              = new Dog
  def singleton: Forms.type                                  = Forms
  def constant: 1                                            = 1
  def stringConstant: "a"                                    = "a"
  def opaque: Ids.UserId                                     = Ids.of(1)
  def opaqueApplied: Ids.Tagged[String]                      = null.asInstanceOf[Ids.Tagged[String]]
  def projection: Outer#T                                    = null.asInstanceOf[Outer#T]
  def path: Paths.outer.T                                    = null.asInstanceOf[Paths.outer.T]
  def lambda: Box[[X] =>> Either[String, X]]                 = null
  def lambdaNested: Box[[X] =>> Map[X, Box[[Y] =>> Either[X, Y]]]] = null
  def lambdaCovariant: CoBox[[X] =>> Either[Int, X]]         = null
  def lambdaBounded: PetBox[[X <: Pet] =>> Map[X, X]]        = null
  def byName(x: => Int): Unit                                = ()
  def repeated(xs: Int*): Unit                               = ()
  def annotated: String @note("x", tags = Array("a", "b"))   = ""
  def annotatedTwice: Int @mark @note("y", Level.High)       = 1
  def annotatedArgument: List[String @mark]                  = Nil
  def annotatedClass: Int @note("z", kind = classOf[String]) = 0
  def annotatedNested: Int @outerNote(new note("n"))         = 0
  def bounded[F[_] <: Iterable[?]](f: F[Int]): Int           = 0
  def refined: Pet { def name: String }                      = null
