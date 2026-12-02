package com.anjunar.scalaee.reflection.compiler

import java.io.File
import java.nio.file.Paths

/** Command-line entry point of the generator (architecture document 12.4).
  *
  * {{{
  *   java -cp <generator>:<scala-ee-reflection-api>:<scala3-tasty-inspector and its dependencies> \
  *     com.anjunar.scalaee.reflection.compiler.Main \
  *       --classes <dir>          class directory of the module
  *       --classpath <entries>    dependency classpath of the module, File.pathSeparator-separated (may be empty)
  *       --sources-out <dir>      directory for generated Scala sources (owned by the generator)
  *       --resources-out <dir>    directory for generated resources (owned by the generator)
  *       --module-id <id>         module id, [a-z][a-z0-9_]* (organisation and module name, 9.2)
  *       [--diagnostics <file>]   diagnostics, one per line
  *       [--report <file>]        the decoded model of the module, readable and stable (10.9)
  *       [--chunk-size <n>]       longest string constant of encoded text (default and maximum 65535)
  *       [--dispatch-range <n>]   cases per dispatch method before it is split into ranges (default 64)
  *       [--load-range <n>]       cases of the module loader before it is split into ranges (default 512)
  *       [--archive <file>]       every generated file and the diagnostics in one archive (phase 3, [[Archive]])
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
    val known = Set("classes", "classpath", "sources-out", "resources-out", "module-id", "diagnostics", "report", "chunk-size", "dispatch-range", "load-range", "archive")
    map.keys.find(k => !known(k)).foreach(k => throw new GeneratorException("unknown option --" + k))
    def required(k: String) = map.getOrElse(k, throw new GeneratorException("missing option --" + k))
    Options(
      classes = Paths.get(required("classes")),
      classpath = required("classpath").split(File.pathSeparator).toList.filter(_.nonEmpty),
      sourcesOut = Paths.get(required("sources-out")),
      resourcesOut = Paths.get(required("resources-out")),
      moduleId = required("module-id"),
      diagnostics = map.get("diagnostics").map(Paths.get(_)),
      report = map.get("report").map(Paths.get(_)),
      layout = Emitter.Layout(
        chunkSize = number(map, "chunk-size").getOrElse(com.anjunar.scalaee.reflection.spi.SpecCodec.MaxChunk),
        dispatchRange = number(map, "dispatch-range").getOrElse(Emitter.DispatchRange),
        loadRange = number(map, "load-range").getOrElse(Emitter.LoadRange)
      ),
      archive = map.get("archive").map(Paths.get(_))
    )

  private def number(map: Map[String, String], key: String): Option[Int] =
    map.get(key).map { v =>
      val n = v.toIntOption.getOrElse(throw new GeneratorException("--" + key + " needs a number: " + v))
      if n < 1 || (key == "chunk-size" && n > com.anjunar.scalaee.reflection.spi.SpecCodec.MaxChunk) then throw new GeneratorException("--" + key + " out of range: " + v)
      n
    }
