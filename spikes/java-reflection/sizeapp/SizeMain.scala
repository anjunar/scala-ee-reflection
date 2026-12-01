package sizeapp

/** Part 3: the program of the executable-size comparison. It references no application class: whatever of the synthetic
  * module ends up in the image got there through the generated registrations and metadata resources. It activates the
  * reflection backend (addendum 3a: the marker type of conditional registrations).
  */
object SizeMain:
  def main(args: Array[String]): Unit =
    rt.ReflectionBackend.activate()
    SizeRun.run("backend activated")

/** The same program without the reflection backend's marker: conditional registrations must cost nothing here. */
object SizeMainNoBackend:
  def main(args: Array[String]): Unit = SizeRun.run("backend never activated")

object SizeRun:
  def run(mode: String): Unit =
    println(mode)
    val t0 = System.nanoTime()
    val reg =
      try rt.Registry.load(getClass.getClassLoader)
      catch case e: Throwable => { println("registry: " + e.getClass.getName + ": " + e.getMessage.takeWhile(_ != '.')); return }
    val t1 = System.nanoTime()
    println("modules " + reg.modules.map(m => m.id + ":" + m.classes.size).mkString(",") + ", registry " + (t1 - t0) / 1000 + " us")
    if reg.classNames.contains("synth.p5.C0501") then
      try
        val d = reg.describe("synth.p5.C0501")
        val c = d.constructor.newInstance(1L, "x", Map.empty[String, List[Int]], None)
        val r = d.methodWith("greet", "scala.Predef.String", "scala.Int").invoke(c, "hi", 2)
        val t2 = System.nanoTime()
        println("first descriptor, construction and call: " + r + ", " + (t2 - t1) / 1000 + " us")
      catch case e: Throwable => println("call: " + e.getClass.getName + ": " + String.valueOf(e.getMessage).takeWhile(_ != '.'))
