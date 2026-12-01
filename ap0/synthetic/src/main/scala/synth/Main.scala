package synth

import anjunar.reflection.*

/** Time to first descriptor for the synthetic module (architecture document 17.5, 14.4).
  *
  * Measured from the first line of `main`: registry bootstrap (provider lookup, `ServiceLoader`, index merge of all
  * modules), then the first descriptor of a class in the middle of the module with its members materialised and one
  * call through each dispatcher. Without generated metadata on the classpath (the "without metadata" native image)
  * the registry is empty and the program says so; it is built only to compare executable size and build time.
  */
object Main:

  def main(args: Array[String]): Unit =
    val start      = System.nanoTime()
    val registry   = Reflection.registry
    val booted     = System.nanoTime()
    val descriptor = registry.find("synth.p5.C0500")
    val members    = descriptor.map(d => d.properties.size + d.methods.size + d.constructors.size).getOrElse(0)
    val first      = System.nanoTime()
    println("synthetic module: " + registry.classes.size + " described classes in modules " + registry.modules.map(_.id).mkString(", "))
    descriptor match
      case Some(d) =>
        val c        = d.asInstanceOf[ClassDescriptor[Any]]
        val instance = c.primaryConstructor.get.newInstance(500L, "five hundred", Map.empty[String, List[Int]], None)
        val greeting = c.method("greet", Reflection.typeOf[String], Reflection.typeOf[Int]).get.invoke(instance, "x", 2)
        // AP0-R prototype: first invocation = first construction and first method call, from the start of main.
        System.err.println("# first invocation (construct C0500, call greet(String, Int)): " + (System.nanoTime() - start) / 1000 + " us")
        c.property("score").get.setAny(instance, 1.5)
        val score    = c.property("score").get.get(instance)
        val tag      = c.annotations.head.values
        println("C0500: " + members + " members; greet(String, Int) -> " + greeting + "; score -> " + score + "; @Tag " + tag)
      case None => println("C0500: not described (no metadata on the classpath)")
    System.err.println("# registry bootstrap: " + (booted - start) / 1000 + " us")
    System.err.println("# time to first descriptor with members (" + members + " members of C0500): " + (first - start) / 1000 + " us")
    // Equivalence oracle (docs/phase1/abi2.md): `--dump <file>` writes the full registry dump.
    if args.length == 2 && args(0) == "--dump" then System.err.println("# " + ap0.dump.RegistryDump.write(registry, args(1)))
