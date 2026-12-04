package startup

import com.anjunar.scalaee.reflection.*

/** Phase 6b, 14.4 "Application start-up" and "Registry bootstrap": time to first descriptor in a module of `--classes N`
  * classes (written by `scripts/GenerateSynthetic.java --large-module N`: `big.p000.C00000` and on, two properties and a
  * method each), on a cold JVM, a JVM with an AOT cache (JEP 483/514) and in a native image (project/Startup.scala).
  * Measured from the first line of `main`: the registry bootstrap (discovery, module classes, index decode and merge),
  * the first descriptor of the class in the middle of the module with its members, the first construction and call.
  * `--empty` is the empty program of 14.4's baseline: the same class path and launcher, `main` returns at once.
  * Not described itself (`reflectionExclude`).
  */
object Main:

  def main(args: Array[String]): Unit =
    if args.contains("--empty") then return
    val start    = System.nanoTime()
    val registry = Reflection.registry
    val booted   = System.nanoTime()
    val n        = args.indexOf("--classes") match
      case -1 => 0
      case i  => args(i + 1).toInt
    val middle = n / 2
    val name   = "big.p" + pad(middle / 100, 3) + ".C" + pad(middle, 5)
    registry.find(name) match
      case Some(found) =>
        val d       = found.asInstanceOf[ClassDescriptor[Any]]
        val members = d.properties.size + d.methods.size + d.constructors.size
        val first   = System.nanoTime()
        val inst    = d.primaryConstructor.get.newInstance(7L, "n")
        val result  = d.methodsNamed("greet").head.invoke(inst, "p")
        val invoked = System.nanoTime()
        println("startup: " + registry.modules.map(m => m.id + " (" + m.classes.size + ")").mkString(", ") + "; " + name + " " + members + " members, greet -> " + result)
        System.err.println("# registry bootstrap: " + (booted - start) / 1000 + " us")
        System.err.println("# time to first descriptor with members: " + (first - start) / 1000 + " us")
        System.err.println("# first invocation: " + (invoked - start) / 1000 + " us")
      case None =>
        println("startup: " + name + " not described (" + registry.modules.size + " modules)")
        System.err.println("# registry bootstrap: " + (booted - start) / 1000 + " us")

  private def pad(i: Int, width: Int): String =
    val s = i.toString
    "0" * (width - s.length) + s
