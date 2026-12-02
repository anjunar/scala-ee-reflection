package big

import com.anjunar.scalaee.reflection.*

/** Size limits of architecture document 10.7: a module with 10,000 classes (written by
  * `scripts/GenerateSynthetic.java --large-module`) builds, and its registry loads on the JVM. The index is decoded
  * from many string constants and the loader switch spans many ranges; the first, a middle and the last class are
  * materialised and invoked.
  */
object Main:

  def main(args: Array[String]): Unit =
    val start    = System.nanoTime()
    val registry = Reflection.registry
    val booted   = System.nanoTime()
    val count    = registry.classes.size
    val names    = Seq("big.p000.C00000", "big.p050.C05000", "big.p099.C09999")
    val results = names.map { name =>
      val d        = registry.find(name).getOrElse(sys.error(name + " is not described")).asInstanceOf[ClassDescriptor[Any]]
      val instance = d.primaryConstructor.get.newInstance(7L, "n")
      val greeting = d.methodsNamed("greet").head.invoke(instance, "p")
      val id       = d.property("id").get.get(instance)
      val same     = registry.forClass(d.runtimeClass).exists(_ eq d)
      d.name + " greet -> " + greeting + ", id -> " + id + ", forClass " + same
    }
    val done = System.nanoTime()
    println("big: " + count + " described classes in modules " + registry.modules.map(m => m.id + " (" + m.classes.size + ")").mkString(", "))
    results.foreach(r => println("big: " + r))
    System.err.println("# registry bootstrap: " + (booted - start) / 1000 + " us")
    System.err.println("# three descriptors with members, invoked: " + (done - booted) / 1000 + " us")
    if count < 10000 || results.exists(!_.endsWith("forClass true")) then System.exit(1)
