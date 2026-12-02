package app

import com.anjunar.scalaee.reflection.Reflection
import lib.Circle

object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    val modules  = registry.modules.map(_.id)
    val names    = registry.classes.map(_.fullName)
    println("modules: " + modules.mkString(", "))
    println("classes: " + names.mkString(", "))
    val circle = Reflection.of[Circle]
    val c      = circle.constructors.head.newInstance(2.0)
    val area   = circle.property("area").get.get(c)
    val scaled = circle.methodsNamed("scaled").head.invoke(c, 2.0).asInstanceOf[Circle]
    println("area: " + area + ", scaled radius: " + scaled.radius)
    val ok = modules == Seq("com_example_app", "com_example_lib") &&
      names == Seq("app.Main", "lib.Circle", "lib.Shape") && area == 12.0 && scaled.radius == 4.0
    if !ok then
      System.err.println("unexpected registry")
      System.exit(1)
