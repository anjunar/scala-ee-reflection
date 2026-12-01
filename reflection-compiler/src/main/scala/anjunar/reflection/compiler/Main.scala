package anjunar.reflection.compiler

import java.io.File
import java.nio.file.Paths

/** Command-line entry point of the generator (architecture document 12.4).
  *
  * {{{
  *   java -cp <generator>:<reflection-api>:<scala3-tasty-inspector and its dependencies> \
  *     anjunar.reflection.compiler.Main \
  *       --classes <dir>          class directory of the module
  *       --classpath <entries>    dependency classpath of the module, File.pathSeparator-separated (may be empty)
  *       --sources-out <dir>      directory for generated Scala sources (owned by the generator)
  *       --resources-out <dir>    directory for generated resources (owned by the generator)
  *       --module-id <id>         module id, [a-z][a-z0-9_]*
  *       [--diagnostics <file>]   diagnostics, one per line
  * }}}
  *
  * The inspector must be the one of the Scala version that compiled the module (A-6). The generator owns both output
  * directories: it rewrites only files whose content changes and deletes everything it did not generate. Exit code 0
  * on success, 1 on failure; the report is printed on standard output, diagnostics after it.
  *
  * Build tools that run the generator in-process call [[run]], which never calls `System.exit`.
  */
object Main:

  def main(args: Array[String]): Unit =
    val out  = run(args)
    val code = out.takeWhile(_ != '|')
    println(out.drop(code.length + 1))
    if code != "0" then System.exit(1)

  /** Runs the generator and returns `"<exit code>|<report>"`; the report's first line is the summary, every further
    * line one diagnostic.
    */
  def run(args: Array[String]): String =
    try
      val result = Generator.generate(parse(args.toList))
      "0|" + (result.summary :: result.diagnostics.map(_.render)).mkString("\n")
    catch
      case e: GeneratorException => "1|error: " + e.getMessage
      case e: Throwable =>
        val sw = new java.io.StringWriter
        e.printStackTrace(new java.io.PrintWriter(sw))
        "1|error: " + e + "\n" + sw.toString

  private def parse(args: List[String]): Options =
    if args.size % 2 != 0 then throw new GeneratorException("options come in pairs: " + args.mkString(" "))
    val map = args.grouped(2).map {
      case List(k, v) if k.startsWith("--") => k.drop(2) -> v
      case other                           => throw new GeneratorException("bad option: " + other.mkString(" "))
    }.toMap
    val known = Set("classes", "classpath", "sources-out", "resources-out", "module-id", "diagnostics")
    map.keys.find(k => !known(k)).foreach(k => throw new GeneratorException("unknown option --" + k))
    def required(k: String) = map.getOrElse(k, throw new GeneratorException("missing option --" + k))
    Options(
      classes = Paths.get(required("classes")),
      classpath = required("classpath").split(File.pathSeparator).toList.filter(_.nonEmpty),
      sourcesOut = Paths.get(required("sources-out")),
      resourcesOut = Paths.get(required("resources-out")),
      moduleId = required("module-id"),
      diagnostics = map.get("diagnostics").map(Paths.get(_))
    )
