package com.anjunar.scalaee.reflection.sbt.internal

import java.nio.file.{Files, Path}

/** The text of `reflectionReport` (architecture document 12.2, 12.5; phase 3): put together from what the generator
  * returns for a run with `--report`, its summary, its diagnostics and the decoded model, and from the sizes of the
  * generated sources and class files. No extraction or emission happens here.
  *
  * Internal to the plugin and its build (review finding F11 of docs/phase6/freeze.md): not part of the public contract
  * of docs/guide/framework-authors.md, may change in any release.
  */
object ReflectionReport:

  /** Diagnostic codes by section (12.5). R103 lists Java annotations; phase 2 adds what it reports about them. */
  private val ClassesLeftOut  = Set("R104", "R111", "R113", "R114", "R122")
  private val MembersLeftOut  = Set("R101", "R105", "R108", "R109", "R110", "R112")
  private val JavaAnnotations = Set("R103")

  def render(moduleId: String, configuration: String, generatorOutput: String, model: String, sources: Seq[Path], classFiles: Seq[Path]): String =
    val lines       = generatorOutput.linesIterator.toVector
    val summary     = lines.headOption.getOrElse("")
    val diagnostics = lines.drop(1).filter(_.nonEmpty)
    def code(d: String): String = d.split(' ').lift(1).getOrElse("")
    def section(title: String, ds: Seq[String]): Seq[String] =
      Seq("", s"## $title (${ds.size})") ++ (if ds.isEmpty then Seq("  none") else ds.map("  " + _))
    val described = model.linesIterator.filter(_.startsWith("class ")).map("  " + _.stripPrefix("class ")).toVector
    def bytes(ps: Seq[Path]): Long = ps.map(p => Files.size(p)).sum
    val sourceLines = sources.map(p => Files.readAllLines(p).size.toLong).sum
    val encoded     = """encoded-bytes=(\d+)""".r.findFirstMatchIn(summary).map(_.group(1).toLong).getOrElse(0L)
    val perClass    = if described.isEmpty then "" else " (" + String.format(java.util.Locale.ROOT, "%.1f", bytes(classFiles).toDouble / described.size) + " bytes per described class)"
    val header = Seq(
      s"# Reflection report: module $moduleId ($configuration)",
      s"generator: $summary"
    )
    val size = Seq(
      "",
      "## Metadata size",
      s"  encoded specifications and module index: $encoded characters",
      s"  generated sources: ${sources.size} files, $sourceLines lines, ${bytes(sources)} bytes",
      s"  generated class files: ${classFiles.size} files, ${bytes(classFiles)} bytes$perClass"
    )
    (header ++
      (Seq("", s"## Described classes (${described.size})") ++ (if described.isEmpty then Seq("  none") else described)) ++
      section("Classes not described, with the reason", diagnostics.filter(d => ClassesLeftOut(code(d)))) ++
      section("Members described but not invocable, readable, writable, updatable or with defaults, with the reason", diagnostics.filter(d => MembersLeftOut(code(d)))) ++
      section("Java annotations, not part of the model (ADR-022)", diagnostics.filter(d => JavaAnnotations(code(d)))) ++
      section("Other diagnostics", diagnostics.filter(d => !ClassesLeftOut(code(d)) && !MembersLeftOut(code(d)) && !JavaAnnotations(code(d)))) ++
      size ++
      Seq("", "## Decoded model (10.9)", model)).mkString("\n")
