package com.anjunar.scalaee.reflection.sbt.internal

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

/** Runs the generator (`com.anjunar.scalaee.reflection.compiler.Main`, architecture document 12.4) in a cached class
  * loader or in a forked JVM (12.1, "Generator process").
  *
  * In-process by default: a `URLClassLoader` built from the generator JAR, `scala-ee-reflection-api` and the
  * `scala3-tasty-inspector` of the module's Scala version, whose parent is the platform loader, so that nothing of the
  * metabuild's Scala leaks in. Loaders are cached by the content hashes of their JARs. On Windows a loader works on
  * copies of the JARs, because an open loader locks them.
  *
  * Internal to the plugin and its build (review finding F11 of docs/phase6/freeze.md): not part of the public contract
  * of docs/guide/framework-authors.md, may change in any release.
  */
object GeneratorRunner:
  import java.net.URLClassLoader
  import scala.collection.concurrent.TrieMap

  val MainClass = "com.anjunar.scalaee.reflection.compiler.Main"

  private val loaders = TrieMap.empty[String, URLClassLoader]

  /** `cp` pairs each class path entry with its content hash. Returns (mode, output). */
  def run(cp: Seq[(Path, String)], args: Seq[String], fork: Boolean): (String, String) =
    if fork then ("forked", runForked(cp.map(_._1), args))
    else
      val key    = cp.map(_._2).mkString(",")
      val cached = loaders.contains(key)
      val loader = loaders.getOrElseUpdate(key, newLoader(key, cp))
      // keep the cache small: one loader per generator/inspector combination in use
      if loaders.size > 4 then
        loaders.keys.filterNot(_ == key).take(loaders.size - 4).foreach(k => loaders.remove(k).foreach(_.close()))
      (if cached then "class loader, cached" else "class loader, new", runInProcess(loader, args))

  /** Runs once in a new class loader that is closed afterwards (cold run inside a warm JVM). */
  def runFresh(cp: Seq[(Path, String)], args: Seq[String]): String =
    val loader = newLoader(cp.map(_._2).mkString(","), cp)
    try runInProcess(loader, args)
    finally loader.close()

  // Serialised: generators of several modules start in parallel and would copy the same jars at once. On Windows the
  // second move onto a jar another loader already holds open fails with AccessDeniedException, not with
  // FileAlreadyExistsException (seen once the annotation fixture added two more generating modules,
  // docs/phase1/annotations-and-private-access.md).
  private def newLoader(key: String, cp: Seq[(Path, String)]): URLClassLoader = synchronized {
    // Copy the jars to a content-addressed location: on Windows an open URLClassLoader locks its
    // jars, which would make the generator's own packageBin or `clean` fail.
    val dir = Path.of(sys.props("java.io.tmpdir"), "scala-ee-reflection", "loaders", Integer.toHexString(key.hashCode))
    val urls = cp.zipWithIndex.map { case ((p, hash), i) =>
      val target = dir.resolve(s"$i-${hash.takeRight(16).filter(_.isLetterOrDigit)}-${p.getFileName}")
      if !Files.exists(target) then
        Files.createDirectories(dir)
        val tmp = Files.createTempFile(dir, "copy", ".tmp")
        Files.copy(p, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        // Content-addressed: a file already at `target` (another server's loader) has the same bytes.
        try Files.move(tmp, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        catch
          case _: java.nio.file.FileAlreadyExistsException => Files.deleteIfExists(tmp)
          case e: java.nio.file.AccessDeniedException =>
            Files.deleteIfExists(tmp)
            if !Files.exists(target) then throw e
      target.toUri.toURL
    }
    // Parent is the platform loader: nothing of sbt's own Scala version leaks into the generator.
    new URLClassLoader(urls.toArray, ClassLoader.getPlatformClassLoader)
  }

  /** The inspector and the compiler are not meant to run concurrently in one loader (ADR-002); runs are serialised. An
    * exception that escapes the generator's own error handling (a class missing from the loader, for example) is
    * unwrapped and reported with its message, not as a reflective `InvocationTargetException` (12.1).
    */
  private def runInProcess(loader: ClassLoader, args: Seq[String]): String = loader.synchronized {
    val thread   = Thread.currentThread
    val previous = thread.getContextClassLoader
    thread.setContextClassLoader(loader)
    try
      val m   = loader.loadClass(MainClass).getMethod("run", classOf[Array[String]])
      val out = m.invoke(null, args.toArray).asInstanceOf[String]
      val (code, report) = out.span(_ != '|')
      val text = report.drop(1)
      if code == "0" then text else if text.startsWith("error") then text else "error: " + text
    catch
      case e: java.lang.reflect.InvocationTargetException =>
        val cause = Option(e.getCause).getOrElse(e)
        "error: the generator failed with " + cause.getClass.getName + ": " + cause.getMessage
      case e: ReflectiveOperationException =>
        "error: the generator could not be started (" + e.getClass.getName + ": " + e.getMessage + "); is " + MainClass + " on the generator class path?"
      case e: LinkageError =>
        "error: the generator could not be loaded (" + e.getClass.getName + ": " + e.getMessage + ")"
    finally thread.setContextClassLoader(previous)
  }

  def runForked(cp: Seq[Path], args: Seq[String]): String =
    val javaExe = Path.of(sys.props("java.home"), "bin", "java").toString
    // Java argument file: avoids the Windows command-line length limit for long class paths.
    def q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    val argFile      = Files.createTempFile("reflection-generator", ".args")
    try
      val lines = Seq("-cp", cp.mkString(java.io.File.pathSeparator), MainClass) ++ args
      Files.write(argFile, lines.map(q).asJava)
      val proc = new ProcessBuilder(javaExe, "@" + argFile.toString).redirectErrorStream(true).start()
      val out  = new String(proc.getInputStream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
      val code = proc.waitFor()
      if code == 0 then out.linesIterator.filterNot(_.startsWith("WARNING")).mkString("\n") else s"error: exit $code: $out"
    finally Files.deleteIfExists(argFile)

  def listFiles(root: Path): Vector[Path] =
    if !Files.isDirectory(root) then Vector.empty
    else
      val s = Files.walk(root)
      try s.iterator.asScala.filter(Files.isRegularFile(_)).toVector.sortBy(_.toString)
      finally s.close()
end GeneratorRunner
