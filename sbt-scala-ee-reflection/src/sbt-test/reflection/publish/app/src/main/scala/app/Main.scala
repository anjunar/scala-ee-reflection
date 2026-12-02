package app

import com.anjunar.scalaee.reflection.Reflection

/** A described subclass of a class of the published module: the published manifest says that lib.Circle has a
  * descriptor, so app's generator refers to it instead of copying its annotations (8.7).
  */
class Ring(radius: Double, val width: Double) extends lib.Circle(radius)

object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    val modules  = registry.modules.map(_.id)
    val ring     = Reflection.of[Ring]
    val inherited = ring.annotations.map(a => a.annotationType.toString + (if a.isInherited then " inherited" else "")).mkString(", ")
    println("modules: " + modules.mkString(", ") + "; Ring annotations: " + inherited)
    val ok = modules == Seq("scalaee_scripted_app", "scalaee_scripted_lib") && ring.declaredAnnotations.isEmpty && ring.annotations.size == 1
    if !ok then System.exit(1)
