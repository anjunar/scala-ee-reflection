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
  *       [--strict true|false]    a run with warnings fails, after writing its output (12.2 reflectionStrict)
  *       [--scope all|annotated]  discovery scope (9.1 reflectionScope; [[Selection]])
  *       [--include <globs>]      comma-separated globs over full class names (reflectionInclude)
  *       [--exclude <globs>]      comma-separated globs over full class names (reflectionExclude)
  *       [--adopt <globs>]        dependency classes to describe in this module, globs over full names (9.1 reflectionAdopt)
  *       [--own-unreadable error|warning]  an unreadable TASTy file of --classes: an error (default, Q-17) or a warning (library classes, corpus run)
  *       [--proxy-shapes <shapes>]  proxy shapes known at assembly (12.2 reflectionProxyShapes; phase 5): shapes separated by
  *                                `;`, the trait names of one shape by `,` (a single class name: that class's shape)
  *       [--platform jvm|js|native]   the platform the module is compiled for (default jvm): a Scala.js
  *                                module is read under -scalajs (ADR-030), and a `@static` field is not readable on Scala.js (R112)
  *       [--signature-skeletons true|false]  Q-7: the type information also holds the skeletons of the classes the
  *                                signatures use (default true since phase 6, decision P1 of phase 4; false: only of
  *                                ancestors without descriptor, the smaller output of before)
  * }}}
  *
  * Since 1.0 these options, their defaults and the two modes are a public contract for build tools other than sbt,
  * versioned as the API (docs/guide/compatibility.md): an option may be added in a minor release, never removed or
  * changed in meaning before the next major one. The diagnostics' codes (R101 to R153) are stable in the same way.
  *
  * The generated code is the same for every platform: the proxy classes are Scala source. Of phase 5's options that
  * told JVM from Scala.js and Scala Native, `--native-image-dir` is gone (generated proxies, milestone 4), and
  * `--platform` serves the reading of Scala.js TASTy (ADR-030, docs/platforms/scalajs-tasty.md) and R112
  * (docs/platforms/scalajs-core.md, milestone 3).
  *
  * A second mode writes the module list of a linked program (9.3, [[ModuleListGenerator]]) from the build manifests of
  * its class path:
  * {{{
  *     com.anjunar.scalaee.reflection.compiler.Main --module-list <dir> --classpath <entries>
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
      if args.contains("--module-list") then moduleList(args.toList)
      else
        val options = parse(args.toList)
        val result  = Generator.generate(options)
        val lines   = (result.summary :: result.diagnostics.map(_.render)).mkString("\n")
        val warnings = result.diagnostics.count(_.severity == "warning")
        // Q-17 (decided 2026-12-02): unreadable TASTy files of the module's own class directory (R111 errors). The run
        // has described the rest and written its output (R4); it fails so that the build stops.
        val errors = result.diagnostics.filter(_.severity == "error")
        if errors.nonEmpty then
          "1|error: " + errors.size + " TASTy file(s) of the module cannot be read, so their classes are not described; " +
            "a clean build of the module repairs a file that incremental compilation left stale (R20). " + result.summary + "\n" +
            result.diagnostics.map(_.render).mkString("\n")
        else if options.strict && warnings > 0 then
          "1|error: strict mode (reflectionStrict): " + warnings + " warnings; " + result.summary + "\n" + result.diagnostics.map(_.render).mkString("\n")
        else "0|" + lines
    catch
      case e: GeneratorException => "1|error: " + e.getMessage
      case e: Throwable =>
        val sw = new java.io.StringWriter
        e.printStackTrace(new java.io.PrintWriter(sw))
        "1|error: " + e + "\n" + sw.toString

  private def moduleList(args: List[String]): String =
    if args.size % 2 != 0 then throw new GeneratorException("options come in pairs: " + args.mkString(" "))
    val map = args.grouped(2).map(p => p.head.stripPrefix("--") -> p(1)).toMap
    map.keys.find(k => k != "module-list" && k != "classpath").foreach(k => throw new GeneratorException("unknown option --" + k + " with --module-list"))
    val classpath = map.getOrElse("classpath", "").split(File.pathSeparator).toList.filter(_.nonEmpty)
    val r = ModuleListGenerator.generate(classpath, Paths.get(map("module-list")), com.anjunar.scalaee.reflection.spi.Abi.Version)
    "0|" + (r.summary +: r.problems.map(_.diagnostic.render)).mkString("\n")

  private def parse(args: List[String]): Options =
    if args.size % 2 != 0 then throw new GeneratorException("options come in pairs: " + args.mkString(" "))
    val map = args.grouped(2).map {
      case List(k, v) if k.startsWith("--") => k.drop(2) -> v
      case other                           => throw new GeneratorException("bad option: " + other.mkString(" "))
    }.toMap
    val known = Set("classes", "classpath", "sources-out", "resources-out", "module-id", "diagnostics", "report", "chunk-size", "dispatch-range", "load-range", "archive", "strict", "scope", "include", "exclude", "adopt", "own-unreadable", "proxy-shapes", "platform", "signature-skeletons")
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
        chunkSize = number(map, "chunk-size").getOrElse(com.anjunar.scalaee.reflection.internal.SpecCodec.MaxChunk),
        dispatchRange = number(map, "dispatch-range").getOrElse(Emitter.DispatchRange),
        loadRange = number(map, "load-range").getOrElse(Emitter.LoadRange)
      ),
      archive = map.get("archive").map(Paths.get(_)),
      strict = choice(map, "strict", "false" -> false, "true" -> true),
      selection = Selection(
        annotated = choice(map, "scope", "all" -> false, "annotated" -> true),
        include = map.get("include").map(Selection.globs).getOrElse(Nil),
        exclude = map.get("exclude").map(Selection.globs).getOrElse(Nil)
      ),
      adopt = map.get("adopt").map(Selection.globs).getOrElse(Nil),
      ownUnreadableIsError = choice(map, "own-unreadable", "error" -> true, "warning" -> false),
      requestedShapes = map.get("proxy-shapes").toList.flatMap(_.split(';').toList).map(_.split(',').toList.map(_.trim).filter(_.nonEmpty)).filter(_.nonEmpty),
      platform = choice(map, "platform", "jvm" -> "jvm", "js" -> "js", "native" -> "native"),
      signatureSkeletons = choice(map, "signature-skeletons", "true" -> true, "false" -> false)
    )

  /** The value of an option that takes one of a few words; the first is the default. */
  private def choice[A](map: Map[String, String], key: String, values: (String, A)*): A =
    map.get(key) match
      case None => values.head._2
      case Some(v) =>
        values.find(_._1 == v).map(_._2).getOrElse(throw new GeneratorException("--" + key + " takes " + values.map(_._1).mkString(" or ") + ": " + v))

  private def number(map: Map[String, String], key: String): Option[Int] =
    map.get(key).map { v =>
      val n = v.toIntOption.getOrElse(throw new GeneratorException("--" + key + " needs a number: " + v))
      if n < 1 || (key == "chunk-size" && n > com.anjunar.scalaee.reflection.internal.SpecCodec.MaxChunk) then throw new GeneratorException("--" + key + " out of range: " + v)
      n
    }
