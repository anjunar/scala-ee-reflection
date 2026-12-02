package lib

import com.anjunar.scalaee.reflection.Reflection

/** Exits with 1 unless the registry describes exactly the classes named in the argument (comma-separated). */
object Check:
  def main(args: Array[String]): Unit =
    val names    = Reflection.registry.classes.map(_.fullName).filter(_ != "lib.Check")
    val expected = args.headOption.toSeq.flatMap(_.split(',')).filter(_.nonEmpty)
    println("classes: " + names.mkString(", "))
    if names != expected then
      System.err.println("expected " + expected.mkString(", "))
      System.exit(1)
