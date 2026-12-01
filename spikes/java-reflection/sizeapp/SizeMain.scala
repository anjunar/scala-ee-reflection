package sizeapp

/** Part 3: the program of the executable-size comparison. It references no application class: whatever of the synthetic
  * module ends up in the image got there through the generated registrations and metadata resources.
  */
object SizeMain:
  def main(args: Array[String]): Unit =
    val t0 = System.nanoTime()
    val reg = rt.Registry.load(getClass.getClassLoader)
    val t1 = System.nanoTime()
    println("modules " + reg.modules.map(m => m.id + ":" + m.classes.size).mkString(",") + ", registry " + (t1 - t0) / 1000 + " us")
    if reg.classNames.contains("synth.p5.C0501") then
      val d = reg.describe("synth.p5.C0501")
      val c = d.constructor.newInstance(1L, "x", Map.empty[String, List[Int]], None)
      val r = d.methodWith("greet", "scala.Predef.String", "scala.Int").invoke(c, "hi", 2)
      val t2 = System.nanoTime()
      println("first descriptor, construction and call: " + r + ", " + (t2 - t1) / 1000 + " us")
