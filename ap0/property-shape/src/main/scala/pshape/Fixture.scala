package pshape

import scala.annotation.StaticAnnotation
import scala.annotation.meta.getter

/** Property-shaped members (docs/platforms/scalajs-core.md, milestone 4): members whose type is a container with a type
  * argument, `val name: Property[String]`, as the Property Framework declares them. This fixture has the shape only and
  * no dependency on that framework: its own container class, described like any other class.
  */
final class Property[T](private var current: T):
  def get: T              = current
  def set(value: T): Unit = current = value
  override def toString: String = "Property(" + current + ")"

object Property:
  def apply[T](value: T): Property[T] = new Property(value)

final class Label(val value: String) extends StaticAnnotation
final class Required extends StaticAnnotation

/** Every shape a property-shaped member takes in a class: a constructor `val` (annotated on the parameter), body `val`s
  * (annotated on the field and, with `@getter`, on the accessor), a `var`, a `lazy val`, a parameterless `def`, and type
  * arguments that are applied types themselves.
  */
class Person(@Label("given name") val name: Property[String]):
  @Required val age: Property[Int]                         = Property(42)
  @(Label @getter)("labels") val tags: Property[List[String]] = Property(List("a", "b"))
  var nickname: Property[Option[String]]                   = Property(None)
  lazy val score: Property[Double]                         = Property(1.5)
  def display: Property[String]                            = Property(name.get + " (" + age.get + ")")
  val nested: Property[Property[Boolean]]                  = Property(Property(true))

/** A container whose type argument is the class's type parameter, and a subclass that fixes it. */
class Box[A](val content: Property[A])

final class IntBox(start: Int) extends Box[Int](Property(start))
