package sample

import com.anjunar.scalaee.reflection.Reflection

/** Reads the registry the build generated: no registration, no reflection. */
object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    println("modules: " + registry.modules.map(m => m.id + " (ABI " + m.abiVersion + ")").mkString(", "))
    println("classes: " + registry.classes.map(_.fullName).mkString(", "))
    val greeting = Reflection.of[Greeting]
    val hello    = greeting.constructors.head.newInstance("en", "Hello")
    val text     = greeting.property("text").get
    println("text = " + text.get(hello))
    greeting.property("text").get.asInstanceOf[com.anjunar.scalaee.reflection.Property[Greeting, String]].set(hello, "Hi")
    println("greet = " + greeting.methodsNamed("greet").head.invoke(hello, "world"))
