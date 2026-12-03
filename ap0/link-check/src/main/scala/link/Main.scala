package link

import java.util.UUID

import com.anjunar.scalaee.reflection.*
import com.acme.domain.{Entity, Repository, User}

import ap0.dump.RegistryDump

/** The link check of phase 3 (architecture document 13.7, decision on Q-29). Linked with fastLinkJS and nativeLink, it
  * reaches the whole public API through the registry dump of 9.4 and calls through the generated dispatchers; run on
  * the JVM, on Node.js and as a Scala Native executable, it prints lines that the build compares. No line prints the
  * class name of a number or of an array, nor number formatting, which differ between the platforms (13.7).
  */
object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    println("modules: " + registry.modules.map(m => m.id + " (ABI " + m.abiVersion + ")").mkString(", "))
    val user  = Reflection.of[User]
    val ada   = user.constructors.head.newInstance(new UUID(0L, 1L), "ada", Map("roles" -> Some(List("admin"))))
    val name  = user.property("name").get.asInstanceOf[Property[User, String]]
    println("get: " + name.get(ada))
    name.set(ada, "grace")
    println("set: " + ada.name)
    val greet = user.methodsNamed("greet").find(_.parameters.map(_.tpe) == Seq(Reflection.typeOf[String])).get
    println("invoke: " + greet.invoke(ada, "hello"))
    println("annotatedWith[Entity]: " + registry.annotatedWith[Entity].map(_.fullName).mkString(", "))
    println("subtypesOf[Repository[?]]: " + registry.subtypesOf[Repository[?]].map(_.fullName).mkString(", "))
    // Phase 5 (13.7): proxy shapes and their lookups are platform-neutral. Since the generated proxies, proxies are
    // created and called on every platform as well; the phase-5 suite does that on Scala.js and Scala Native
    // (phase5Platforms, docs/proxies/generated-proxies.md, milestone 5).
    val proxies = registry.proxies
    println("proxy shapes: " + proxies.shapes.map(_.interfaces.map(_.fullName).mkString("[", ", ", "]")).mkString(" "))
    println("proxyShape of link.GreetingImpl: " + Reflection.of[GreetingImpl].proxyShape.map(_.interfaces.map(_.fullName).mkString("[", ", ", "]")).getOrElse("none"))
    println("proxyability of com.acme.domain.User: " + proxies.proxyability(user).fold(identity, s => "shape " + s.id))
    println("isProxy(ada): " + proxies.isProxy(ada))
    println("registry dump:")
    RegistryDump.lines(registry).foreach(println)
