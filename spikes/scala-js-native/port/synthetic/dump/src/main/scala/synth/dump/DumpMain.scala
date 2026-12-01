package synth.dump

import anjunar.reflection.Reflection

/** Spike: the registry dump of docs/phase1/abi2.md for the synthetic module, on standard output (one line per dump
  * line, then the summary with the digests), so that the JVM's and Node.js's dumps can be compared.
  */
object DumpMain:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    ap0.dump.RegistryDump.lines(registry).foreach(println)
    println("# " + ap0.dump.RegistryDump.summary(registry))
