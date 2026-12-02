package ap0.dump

import com.anjunar.scalaee.reflection.*

/** Phase 3, milestone 6 (architecture document 19, phase 3; R12): with the runtime and no metadata module on the class
  * path, the registry is empty, and a lookup fails with a message that says that no module was found and names the
  * plugin. Run on the JVM and in a native image (`noModuleLookup`); the lines are compared.
  */
object NoModule:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    println("registry without metadata modules: " + registry.classes.size + " classes, " + registry.modules.size + " modules")
    try
      val d = Reflection.of[java.util.UUID]
      println("lookup: unexpectedly found " + d.fullName)
    catch
      case e: UnknownTypeException =>
        val m = e.getMessage
        println(
          "lookup: UnknownTypeException; says that no module was found: " + m.contains("no metadata module was found") +
            "; names the plugin: " + (m.contains("sbt-scala-ee-reflection") && m.contains("enablePlugins(ScalaEeReflectionPlugin)"))
        )
