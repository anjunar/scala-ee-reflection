package ap0.dump

import com.anjunar.scalaee.reflection.Reflection

/** `--dump <file>`: the registry dump of 9.4 of whatever is on the class path, or linked into the program, with no check
  * around it. The Scala.js conformance (docs/platforms/scalajs-core.md, milestone 3) runs it on the JVM with the class
  * path of a check program and on Node.js in the same program linked for Scala.js, and compares the files.
  */
object DumpMain:
  def main(args: Array[String]): Unit =
    args.toList match
      case "--dump" :: file :: Nil => println(RegistryDump.write(Reflection.registry, file))
      case _                       => System.err.println("usage: ap0.dump.DumpMain --dump <file>")
