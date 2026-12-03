package app

import com.anjunar.scalaee.reflection.Reflection
import lib.{Circle, Shape}

/** Runs on Node.js. Numbers are printed as integers: Scala.js prints 12.0 as 12 (13.7). */
object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    println("modules: " + registry.modules.map(_.id).mkString(", "))
    println("classes: " + registry.classes.map(_.fullName).mkString(", "))
    val circle = Reflection.of[Circle]
    val c      = circle.constructors.head.newInstance(2.0)
    val area   = circle.property("area").get.get(c).asInstanceOf[Double]
    val scaled = circle.methodsNamed("scaled").head.invoke(c, 2.0).asInstanceOf[Circle]
    println("area: " + area.toInt + ", scaled radius: " + scaled.radius.toInt)
    println("lookup: " + registry.find("lib.Circle").map(_.fullName).mkString + ", subtypesOf[Shape]: " + registry.subtypesOf[Shape].map(_.fullName).mkString(", "))
