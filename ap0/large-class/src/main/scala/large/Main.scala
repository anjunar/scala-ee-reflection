package large

import anjunar.reflection.*

/** Size limits of architecture document 10.7: a class with 1,000 members (`large.Wide`, written by
  * `scripts/GenerateSynthetic.java --large-class`) builds, and its registry loads on the JVM. Every member is reached
  * through the split dispatch methods: every getter, every setter, every method and every annotation instance.
  */
object Main:

  def main(args: Array[String]): Unit =
    val start      = System.nanoTime()
    val descriptor = Reflection.registry.find("large.Wide").getOrElse(sys.error("large.Wide is not described")).asInstanceOf[ClassDescriptor[Any]]
    val properties = descriptor.properties
    val methods    = descriptor.methods
    val loaded     = System.nanoTime()
    val wide       = descriptor.primaryConstructor.get.newInstance()
    var checked    = 0
    var failures   = Vector.empty[String]
    def expect(ok: Boolean, what: => String): Unit =
      checked += 1
      if !ok then failures :+= what

    properties.foreach { p =>
      val n = p.name.drop(1).toInt
      if p.name.startsWith("v") then
        expect(p.get(wide) == n, "get " + p.name)
        p.setAny(wide, n + 1)
        expect(p.get(wide) == n + 1, "set " + p.name)
      else expect(p.get(wide) == p.name.drop(1), "get " + p.name)
    }
    methods.foreach { m =>
      val n = m.name.drop(1).toInt
      expect(m.invoke(wide, 1, "y") == "y" + (1 + n), "invoke " + m.name)
    }
    val annotations = properties.flatMap(_.annotations) ++ methods.flatMap(_.annotations)
    annotations.foreach { a =>
      val mark = a.instance.map(_.asInstanceOf[Mark])
      expect(mark.exists(m => "m" + "%04d".format(m.weight) == m.name), "annotation instance " + a)
    }
    val done = System.nanoTime()

    println(
      "large.Wide: " + properties.size + " properties (" + properties.count(_.isWritable) + " writable), " + methods.size +
        " methods, " + annotations.size + " annotation instances; " + checked + " dispatch checks, " + failures.size + " failed"
    )
    failures.take(5).foreach(f => println("FAILED: " + f))
    System.err.println("# registry and members of large.Wide: " + (loaded - start) / 1000 + " us; all dispatch checks: " + (done - loaded) / 1000 + " us")
    if failures.nonEmpty || properties.size + methods.size != 1000 then System.exit(1)
