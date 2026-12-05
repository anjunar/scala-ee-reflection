import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.Keys.*
import sbt.util.Logger

import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.autoImport.*

/** Corpus run (architecture document 19, phase 1; R2, R13; docs/phase1/completion.md, milestone 8).
  *
  * The generator processes every TASTy file of a library JAR as adopted types (9.1): the `.tasty` entries are copied
  * into a class directory of their own and the generator's command line runs over it with the library and its
  * dependencies on the class path, in a forked JVM. The generated sources are then compiled with the Scala compiler of
  * the build (forked, `dotty.tools.dotc.Main`) against `scala-ee-reflection-api` and the same class path. Members outside the
  * renderable subset are reported, not emitted; the report counts the diagnostics per code and reason.
  */
object Ap0Corpus {

  @transient val corpusRun = taskKey[Unit]("Generator over the Scala 3 standard library and two large libraries; the generated code must compile")

  final case class Library(label: String, jar: File)

  private def isWindows: Boolean = sys.props("os.name").toLowerCase.contains("windows")

  private def javaExe: String = {
    val home = sys.env.get("JAVA_HOME").filter(h => new File(h).isDirectory).getOrElse(sys.props("java.home"))
    new File(home, if (isWindows) "bin/java.exe" else "bin/java").getAbsolutePath
  }

  /** Runs `main` in a forked JVM with an argument file; returns exit code and output (stdout and stderr merged). */
  private def fork(cp: Seq[File], jvm: Seq[String], main: String, args: Seq[String], argFile: File, log: File): (Int, Seq[String]) = {
    def q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    IO.write(argFile, (jvm ++ Seq("-cp", cp.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator), main) ++ args).map(q).mkString("\n"))
    val pb = new java.lang.ProcessBuilder(javaExe, "@" + argFile.getAbsolutePath).redirectErrorStream(true).redirectOutput(log)
    val exit = pb.start().waitFor()
    (exit, IO.readLines(log))
  }

  /** The reason of a diagnostic, with names and types taken out, so that diagnostics can be counted per kind. */
  def category(line: String): String = {
    val code = line.split(' ').lift(1).getOrElse("?")
    val text = line.split(": ", 2).lift(1).getOrElse(line)
    val reason =
      if (text.contains("is not invocable: ")) {
        val r = text.substring(text.indexOf("is not invocable: ") + "is not invocable: ".length)
        val what = if (text.startsWith("constructor")) "constructor" else "method"
        val kind =
          if (r.startsWith("parameter ")) {
            val unsupported = "<unsupported: ([a-z]+)".r.findFirstMatchIn(r).map(m => " (" + m.group(1) + ")").getOrElse("")
            "parameter type outside the renderable subset" + unsupported
          } else if (r.startsWith("type parameter ") && r.endsWith("has a lower bound and an upper bound")) "method type parameter with both a lower and an upper bound"
          else if (r.startsWith("type parameter bound")) "type parameter bound outside the renderable subset"
          else if (r.startsWith("type parameter ")) "class type parameter with a bound outside the renderable subset"
          else if (r.startsWith("class type parameter ") && r.contains("higher-kinded")) "class type parameter is higher-kinded"
          else if (r.startsWith("result type ")) "result type is a context function type"
          else r
        what + " not invocable: " + kind
      } else if (code == "R112") {
        val r = text.split("is not readable: ", 2).lift(1).getOrElse(text)
        "property not readable: " + (
          if (r.contains("higher-kinded")) "class type parameter is higher-kinded"
          else if (r.contains("context function")) "type is a context function type"
          else r
        )
      } else if (code == "R102") "annotation argument outside the subset (no typed instance)"
      else if (code == "R104") "nested class not described"
      else if (code == "R105") "property read-only: type outside the renderable subset"
      else if (code == "R109") "defaults not fillable: " + text.split(": omitted arguments cannot take their defaults: ").lift(1).map(_.replaceAll("parameter \\S+", "parameter")).getOrElse(text)
      else if (code == "R110") "property not updatable: type outside the renderable subset"
      else if (code == "R111") "not described: could not be read"
      else if (code == "R114") "class not described: experimental definition"
      else if (code == "R113") "class not described: no class literal (higher-kinded type parameter bounded by the class's type parameters)"
      else text.replaceAll("[a-z][\\w$]*(\\.[\\w$]+)+", "<name>")
    code + " " + reason
  }

  def run(libraries: Seq[Library], classpath: Seq[File], apiJar: File, generatorClasspath: Seq[File], compilerClasspath: Seq[File], out: File, log: Logger): Unit = {
    val summary = Seq.newBuilder[String]
    var failed  = false
    summary += "Corpus run of the generator (docs/phase1/completion.md, milestone 8): every TASTy file of each JAR as adopted types"
    for (lib <- libraries) {
      val dir     = out / lib.label
      val classes = dir / "tasty"
      IO.delete(dir)
      IO.createDirectory(classes)
      // 1. The TASTy files of the JAR, as a class directory.
      val zip    = new java.util.zip.ZipFile(lib.jar)
      var tastys = 0
      try zip.entries.asScala.filter(e => !e.isDirectory && e.getName.endsWith(".tasty")).foreach { e =>
        val target = classes / e.getName
        IO.createDirectory(target.getParentFile)
        val in = zip.getInputStream(e)
        try Files.copy(in, target.toPath) finally in.close()
        tastys += 1
      }
      finally zip.close()
      // 2. The generator's command line.
      val moduleId = "corpus_" + lib.label.toLowerCase.replaceAll("[^a-z0-9]", "_")
      val genArgs = Seq(
        "--classes", classes.getAbsolutePath,
        "--classpath", (lib.jar +: classpath).distinct.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator),
        "--sources-out", (dir / "src").getAbsolutePath,
        "--resources-out", (dir / "res").getAbsolutePath,
        "--module-id", moduleId,
        "--diagnostics", (dir / "diagnostics.txt").getAbsolutePath,
        "--report", (dir / "model.txt").getAbsolutePath,
        // The class directory holds library classes: a file the inspector cannot read stays an R111 warning, as for an
        // adopted class (Q-17, decided 2026-12-02).
        "--own-unreadable", "warning"
      ) ++ (
        // Q-7: the skeletons of every class the signatures use are the default since phase 6 (P1);
        // AP0_SIGNATURE_SKELETONS=false measures the type information with ancestors without descriptor only.
        if (sys.env.get("AP0_SIGNATURE_SKELETONS").contains("false")) Seq("--signature-skeletons", "false") else Nil
      )
      val t0 = System.nanoTime()
      val (genExit, genOut) = fork(generatorClasspath, Seq("-Xmx6g", "-Xss16m", "-Dcom.anjunar.scalaee.reflection.debug=true"), "com.anjunar.scalaee.reflection.compiler.Main", genArgs, dir / "generator.args", dir / "generator-output.txt")
      val genMs = (System.nanoTime() - t0) / 1000000
      val genSummary = genOut.find(_.startsWith("classes=")).getOrElse(genOut.find(_.startsWith("error")).getOrElse("no summary"))
      summary += ""
      summary += s"${lib.label}: ${lib.jar.getName}, $tastys TASTy files"
      summary += s"  generator: exit $genExit in $genMs ms: $genSummary"
      if (genExit != 0 || !genSummary.startsWith("classes=")) {
        failed = true
        genOut.filter(l => l.startsWith("error") || l.contains("Exception")).take(10).foreach(l => summary += "    " + l)
      } else {
        // 3. Diagnostics per code and reason.
        val diagnostics = IO.readLines(dir / "diagnostics.txt")
        val counts = diagnostics.groupBy(category).toSeq.map { case (k, v) => (k, v.size) }.sortBy { case (k, n) => (k.take(4), -n, k) }
        summary += s"  diagnostics: ${diagnostics.size}"
        counts.foreach { case (k, n) => summary += f"    $n%6d  $k" }
        // 4. Compile the generated sources.
        val sources = (dir / "src" ** "*.scala").get().map(_.getAbsolutePath).sorted
        IO.write(dir / "sources.txt", sources.map(s => "\"" + s.replace("\\", "\\\\") + "\"").mkString("\n"))
        IO.createDirectory(dir / "compiled")
        val compileArgs = Seq(
          "-d", (dir / "compiled").getAbsolutePath,
          "-classpath", (apiJar +: lib.jar +: classpath).distinct.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator),
          "-nowarn",
          // As the plugin's pass compiles generated code (ReflectionPlugin, Q-35).
          "-Xno-generic-signatures",
          "@" + (dir / "sources.txt").getAbsolutePath
        )
        val t1 = System.nanoTime()
        val (cExit, cOut) = fork(compilerClasspath, Seq("-Xmx6g", "-Xss16m"), "dotty.tools.dotc.Main", compileArgs, dir / "compile.args", dir / "compile-output.txt")
        val cMs    = (System.nanoTime() - t1) / 1000000
        val errors = cOut.filter(_.contains("Error:"))
        val classFiles = (dir / "compiled" ** "*.class").get().size
        summary += s"  compile: exit $cExit in $cMs ms; ${sources.size} generated sources, $classFiles class files, ${errors.size} errors"
        errors.take(20).foreach(e => summary += "    " + e.trim.take(300))
        if (cExit != 0) failed = true
      }
    }
    summary += ""
    summary += s"result: ${if (failed) "FAIL" else "PASS"}"
    val text = summary.result()
    IO.write(out / "corpus.txt", text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[corpus] " + l))
    if (failed) sys.error("corpus run failed; see " + (out / "corpus.txt"))
  }

  /** ap0Corpus's `corpusRun`: the libraries from its dependency classpath, the api JAR, the generator of the golden test
    * and the tool classpath (the compiler) of ap0Domain.
    */
  lazy val settings: Seq[Setting[?]] = Seq(
    corpusRun := {
      val c  = fileConverter.value
      val cp = (Compile / dependencyClasspath).value.map(e => c.toPath(e.data).toFile)
      def jar(prefix: String): File = cp.find(_.getName.startsWith(prefix)).getOrElse(sys.error("no " + prefix + " on the corpus class path"))
      val libraries = Seq(
        Ap0Corpus.Library("scala-library", jar("scala-library")),
        Ap0Corpus.Library("scala3-compiler", jar("scala3-compiler_3")),
        Ap0Corpus.Library("scalatest-core", jar("scalatest-core_3"))
      )
      val api      = c.toPath((LocalProject("scalaEeReflectionApi") / Compile / packageBin).value).toFile
      val compiler = (LocalProject("ap0Domain") / reflectionToolClasspath).value.map(r => c.toPath(r).toFile)
      Ap0Corpus.run(libraries, cp, api, Ap0Golden.goldenGenerator.value.map(_.toFile), compiler, target.value / "ap0" / "corpus", streams.value.log)
    }
  )
}
