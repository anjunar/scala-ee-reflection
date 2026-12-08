package app

import com.anjunar.scalaee.reflection.Reflection

class Greeter(val name: String):
  def greeting: String = "hello, " + name

@main def hello(): Unit =
  val names   = Reflection.registry.classes.map(_.fullName)
  println("classes: " + names.mkString(", "))
  val greeter = Reflection.of[Greeter]
  val g       = greeter.constructors.head.newInstance("main")
  val name    = greeter.property("name").get.get(g)
  val ok      = names.contains("app.Greeter") && !names.contains("app.hello") && name == "main"
  if !ok then
    System.err.println("unexpected registry")
    System.exit(1)
