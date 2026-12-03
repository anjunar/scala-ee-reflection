package sample

import com.anjunar.scalaee.reflection.{Property, Reflection}

/** Reads the registry the build generated, in a Scala Native executable: no registration, no reflection. The same lines as on the JVM. */
object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    println("modules: " + registry.modules.map(m => m.id + " (ABI " + m.abiVersion + ")").mkString(", "))
    println("classes: " + registry.classes.map(_.fullName).mkString(", "))
    val greeting = Reflection.of[Greeting]
    println("annotatedWith[Label]: " + registry.annotatedWith[Label].map(_.fullName).mkString(", ") + " " + greeting.annotation[Label].map(_.text).mkString)
    val hello = greeting.constructors.head.newInstance("en", "Hello")
    val text  = greeting.property("text").get.asInstanceOf[Property[Greeting, String]]
    println("text = " + text.get(hello))
    text.set(hello, "Hi")
    println("greet = " + greeting.methodsNamed("greet").head.invoke(hello, "world"))
