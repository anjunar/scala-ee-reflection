package app

import com.anjunar.scalaee.reflection.Reflection

object Main:
  def main(args: Array[String]): Unit =
    val names    = Reflection.registry.classes.map(_.fullName)
    val expected = args.headOption.toSeq.flatMap(_.split(',')).filter(_.nonEmpty)
    println("described: " + names.mkString(", "))
    if names != expected then
      System.err.println("expected: " + expected.mkString(", "))
      System.exit(1)
