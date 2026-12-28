package framework

import com.anjunar.scalaee.reflection.annotation.reflect

@reflect
final class Entity(val table: String = "") extends scala.annotation.StaticAnnotation

@reflect
trait Definition[A]
