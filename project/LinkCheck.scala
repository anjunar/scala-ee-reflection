import java.nio.charset.StandardCharsets.UTF_8

import scala.jdk.CollectionConverters.*
import scala.sys.process.*

import sbt.*
import sbt.Keys.*
import sbt.util.Logger

import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.{fastLinkJS, scalaJSLinkerOutputDirectory}
import scala.scalanative.sbtplugin.ScalaNativePlugin.autoImport.nativeLink

/** Phase 3, milestone 7 (architecture document 13.7, decision on Q-29): the link check. The program ap0LinkCheck is
  * linked with fastLinkJS and nativeLink (the build fails if anything it reaches is missing on a platform) and run on the
  * JVM, on Node.js and as a Scala Native executable. Its lines must be equal on all three; a difference fails the check
  * and is listed in `target/.../ap0/link-check/summary.txt`.
  */
object LinkCheck {

  @transient val linkCheck = taskKey[Unit]("Links the link-check program for Scala.js and Scala Native, runs it on the JVM, Node.js and natively, and compares the lines")

  private def run(label: String, command: Seq[String], out: File, log: Logger): Seq[String] = {
    val stdout = new StringBuilder
    val stderr = new StringBuilder
    val t0     = System.nanoTime()
    val code   = Process(command).!(ProcessLogger(l => stdout ++= l ++= "\n", l => stderr ++= l ++= "\n"))
    val ms     = (System.nanoTime() - t0) / 1000000
    IO.write(out / s"$label.txt", stdout.toString, UTF_8)
    IO.write(out / s"$label-stderr.txt", stderr.toString, UTF_8)
    log.info(s"[link-check] $label: exit $code, ${stdout.count(_ == '\n')} lines, $ms ms")
    if (code != 0) sys.error(s"link check: $label exited with $code; see ${out / s"$label-stderr.txt"}")
    stdout.toString.linesIterator.toVector
  }

  def run(jvmClasspath: Seq[File], mainClass: String, jsMain: File, nativeExecutable: File, jars: Seq[File], out: File, log: Logger): Unit = {
    IO.createDirectory(out)
    // 9.2: the module list is part of the linked program only, never of a JAR.
    val withList = jars.filter { jar =>
      val zip = new java.util.zip.ZipFile(jar)
      try zip.getEntry("com/anjunar/scalaee/reflection/generated/Modules.class") != null
      finally zip.close()
    }
    if (withList.nonEmpty) sys.error("link check: a JAR contains the module list: " + withList.mkString(", "))
    log.info(s"[link-check] ${jars.size} JARs of the Scala.js and Scala Native projects hold no module list")
    val javaExe = file(sys.props("java.home")) / "bin" / "java"
    val argFile = out / "jvm.args"
    IO.write(argFile, Seq("-cp", jvmClasspath.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator), mainClass).map(a => "\"" + a.replace("\\", "\\\\") + "\"").mkString("\n"))
    val jvm    = run("jvm", Seq(javaExe.getAbsolutePath, "@" + argFile.getAbsolutePath), out, log)
    val js     = run("js", Seq("node", jsMain.getAbsolutePath), out, log)
    val native = run("native", Seq(nativeExecutable.getAbsolutePath), out, log)
    // 13.7: the class names of arrays are not compared across platforms. On Scala Native every reference array has the
    // class scala.scalanative.runtime.ObjectArray (and Array[Int] IntArray, ...), on the JVM and Scala.js `[L...;`. The
    // registry dump prints the run-time class of every parameter; an array class name is replaced by <array> on every
    // platform, and the lines this touched are counted.
    val ArrayClass = """runtimeClass=(\[+[A-Z][^ ]*|scala\.scalanative\.runtime\.[A-Za-z]*Array)""".r
    def normalise(lines: Seq[String]): (Seq[String], Int) = {
      val out = lines.map(l => ArrayClass.replaceAllIn(l, "runtimeClass=<array>"))
      (out, out.zip(lines).count { case (a, b) => a != b })
    }
    val (jvmN, jvmArrays)       = normalise(jvm)
    val (jsN, jsArrays)         = normalise(js)
    val (nativeN, nativeArrays) = normalise(native)
    def diff(label: String, other: Seq[String]): Seq[String] =
      (0 until math.max(jvmN.size, other.size)).collect {
        case i if jvmN.lift(i) != other.lift(i) => s"$label line ${i + 1}: jvm ${jvmN.lift(i).getOrElse("<none>")} | $label ${other.lift(i).getOrElse("<none>")}"
      }
    val differences = diff("js", jsN) ++ diff("native", nativeN)
    val identicalRaw = Seq("js" -> js, "native" -> native).collect { case (l, o) if o == jvm => l }
    // Phase 5 (13.7, docs/platforms/spike.md 7) and generated proxies (docs/proxies/generated-proxies.md, milestone 2):
    // a proxy is a class the generator writes in Scala source, the same on every platform, so the JAR of a Scala.js or
    // Scala Native program may hold a module's generated `Proxies` class; it is listed. What stays excluded is the JDK's
    // proxy API: neither platform links java.lang.reflect.Proxy (Scala.js names it jl_reflect_Proxy in its output, Scala
    // Native would fail to link it), and no JAR carries native-image metadata, which generated proxies do not need.
    val jsText      = IO.read(jsMain, UTF_8)
    val jsProxyRefs = Seq("jl_reflect_Proxy", "jl_reflect_InvocationHandler").map(n => n -> n.r.findAllMatchIn(jsText).size)
    def jarsWith(p: String => Boolean): Seq[File] = jars.filter { jar =>
      val zip = new java.util.zip.ZipFile(jar)
      try zip.entries().asScala.exists(e => p(e.getName))
      finally zip.close()
    }
    val withMetadata = jarsWith(_.contains("META-INF/native-image/"))
    val withProxies  = jarsWith(_.endsWith("/Proxies.class"))
    val proxyFree    = jsProxyRefs.forall(_._2 == 0) && withMetadata.isEmpty
    val summary = Seq(
      s"Link check (13.7, Q-29): ${jsMain.getName} (fastLinkJS) on Node.js, ${nativeExecutable.getName} (nativeLink), JVM",
      s"lines: jvm ${jvm.size}, js ${js.size}, native ${native.size}",
      s"js: ${js.headOption.getOrElse("")}",
      s"native: ${native.headOption.getOrElse("")}",
      s"array class names replaced (13.7): jvm $jvmArrays, js $jsArrays, native $nativeArrays lines; identical to the JVM without the replacement: ${if (identicalRaw.isEmpty) "none" else identicalRaw.mkString(", ")}",
      s"module list in a JAR: none of ${jars.map(_.getName).mkString(", ")}",
      s"proxies (phase 5, generated proxies): references in the Scala.js output: ${jsProxyRefs.map((n, c) => n + " " + c).mkString(", ")}; JARs with native-image metadata: ${if (withMetadata.isEmpty) "none" else withMetadata.map(_.getName).mkString(", ")}; JARs with generated proxy classes: ${if (withProxies.isEmpty) "none" else withProxies.map(_.getName).mkString(", ")}",
      if (differences.isEmpty && proxyFree) "result: PASS, the lines of all three are identical" else s"result: FAIL, ${differences.size} differing lines"
    ) ++ differences
    IO.write(out / "summary.txt", summary.mkString("", "\n", "\n"), UTF_8)
    summary.foreach(l => log.info("[link-check] " + l))
    if (differences.nonEmpty) sys.error("link check: the platforms print different lines; see " + (out / "summary.txt"))
    if (!proxyFree) sys.error("link check: the JDK's proxy API or native-image metadata reached a Scala.js or Scala Native program; see " + (out / "summary.txt"))
  }

  /** The root's `linkCheck` (phase 3, milestone 7; 13.7, Q-29): link and run the link-check program on Scala.js and
    * Scala Native, and on the JVM for the expected lines.
    */
  lazy val settings: Seq[Setting[?]] = Seq(
    linkCheck := {
      val conv   = fileConverter.value
      val jvmCp  = (LocalProject("ap0LinkCheck") / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _      = (LocalProject("ap0LinkCheckJS") / Compile / fastLinkJS).value
      val jsDir  = (LocalProject("ap0LinkCheckJS") / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val native = (LocalProject("ap0LinkCheckNative") / Compile / nativeLink).value
      val jars = Seq(
        (LocalProject("ap0LinkCheckJS") / Compile / packageBin).value,
        (LocalProject("ap0LinkCheckDomainJS") / Compile / packageBin).value,
        (LocalProject("ap0LinkCheckNative") / Compile / packageBin).value,
        (LocalProject("ap0LinkCheckDomainNative") / Compile / packageBin).value
      ).map(j => conv.toPath(j).toFile)
      LinkCheck.run(jvmCp, "link.Main", jsDir / "main.js", conv.toPath(native).toFile, jars, target.value / "ap0" / "link-check", streams.value.log)
    }
  )
}
