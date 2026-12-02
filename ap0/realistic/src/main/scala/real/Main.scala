package real

import com.anjunar.scalaee.reflection.*

/** The realistic module of phase 1b (docs/phase1/phase1b.md, Q-34): its sources are written by
  * `scripts/GenerateRealistic.java` at build time; this main is the counterpart of `synth.Main`.
  *
  * Measured from the first line of `main`: registry bootstrap, then the first descriptor of an entity in the middle of
  * the module with its members materialised, and one construction and call. Every entry point of 10.1 and of phase 1b
  * is reachable from here (`newInstanceWith`, `invokeWith`, `updatedAny`, `newArray`, `fields`, `typed`,
  * `constructorParameter`, `sealedChildren`, and the registry dump), so that the native measurement is the worst case of
  * docs/phase1/completion.md 3. `--dump <file>` writes the registry dump; `--stats` prints the sizes of the described
  * classes. Without metadata on the class path the registry is empty and the program says so.
  */
object Main:

  def main(args: Array[String]): Unit =
    val start      = System.nanoTime()
    val registry   = Reflection.registry
    val booted     = System.nanoTime()
    val descriptor = registry.find("real.p44.Customer").orElse(registry.find("real.p00.Customer"))
    val members    = descriptor.map(d => d.properties.size + d.methods.size + d.constructors.size).getOrElse(0)
    val first      = System.nanoTime()
    println("realistic module: " + registry.classes.size + " described classes in modules " + registry.modules.map(_.id).mkString(", "))
    descriptor match
      case Some(d) =>
        val c        = d.asInstanceOf[ClassDescriptor[Any]]
        val pkg      = d.packageName
        val address  = registry.find(pkg + ".Address").get.asInstanceOf[ClassDescriptor[Any]]
        val home     = address.primaryConstructor.get.newInstanceWith(Arguments("Main Street", "1", "Town", "12345"))
        val customer = c.primaryConstructor.get.newInstanceWith(Arguments(1L, "Ann", "ann@example.org", home))
        val renamed  = c.methodsNamed("rename").head.invoke(customer, "Bea")
        // First invocation = first construction and first method call, from the start of main.
        System.err.println("# first invocation (construct Address and Customer with defaults, call rename): " + (System.nanoTime() - start) / 1000 + " us")
        val name     = c.property("name").get
        val score    = c.methodsNamed("score").head.invokeWith(customer, Arguments())
        val updated  = name.updatedAny(customer, "Eve")
        val homes    = address.newArray(2).length
        val typed    = name.typed[String].map(_.get(renamed))
        val param    = c.property("email").get.constructorParameter.map(p => p.name + "#" + p.index)
        val event    = registry.find(pkg + ".Events.Event").orElse(registry.find("real.p00.Events.Event"))
        val children = event.map(_.sealedChildren.map(_.name).mkString(","))
        val entity   = c.annotations.headOption.map(_.values)
        println(
          "Customer: " + members + " members, " + c.fields.size + " fields; rename -> " + typed + "; score() -> " + score + "; updated name -> " +
            name.get(updated) + "; Address.newArray(2) -> " + homes + "; email is parameter " + param + "; Event children " + children + "; @Entity " + entity
        )
      case None => println("Customer: not described (no metadata on the classpath)")
    System.err.println("# registry bootstrap: " + (booted - start) / 1000 + " us")
    System.err.println("# time to first descriptor with members (" + members + " members of Customer): " + (first - start) / 1000 + " us")
    if args.length == 2 && args(0) == "--dump" then System.err.println("# " + ap0.dump.RegistryDump.write(registry, args(1)))
    // The sizes of the described classes (ap0.dump.Stats, shared with the synthetic module).
    if args.length == 1 && args(0) == "--stats" then ap0.dump.Stats.lines(registry).foreach(println)
