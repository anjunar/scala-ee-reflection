package sample

import scala.annotation.StaticAnnotation

/** A Scala annotation, read structurally and as a typed instance. */
final class Label(val text: String) extends StaticAnnotation

@Label("greeting")
final class Greeting(val language: String, var text: String):
  def greet(name: String): String = text + ", " + name + "!"
