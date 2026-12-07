package app

import com.anjunar.scalaee.reflection.Reflection
import lib.{Circle, Shape}

import scala.scalajs.js

/** Runs on Node.js. Numbers are printed as integers: Scala.js prints 12.0 as 12 (13.7).
  *
  * The call of `js.JSON.stringify` is the regression of ADR-030 (docs/platforms/scalajs-tasty.md): its parameter
  * `space: Int | String` is a pseudo-union pickled by Scala 2, which the generator reads only under -scalajs; without
  * it this file is unreadable (R111) and the build stops.
  */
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
    println("json: " + js.JSON.stringify(js.Array(area.toInt, scaled.radius.toInt)))
