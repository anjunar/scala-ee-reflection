import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.Keys.*
import sbt.plugins.JvmPlugin
import sbt.util.CacheImplicits.given
import xsbti.HashedVirtualFileRef

/** AP0 build integration of scala-ee-reflection (architecture document 12.1, amended by docs/ap0/sbt-wiring.md).
  *
  * Taken from the sbt-wiring spike (`spikes/sbt-wiring/project/ReflectionPlugin.scala`) with the spike's recommended
  * settings: the class directory of the base configuration is put on the pass's classpath together with its Zinc
  * analysis (the amendment behind A-4), the generator runs in-process in a cached, isolated class loader, the inspector
  * is resolved for the project's Scala version through a hidden tool configuration.
  *
  * One "pass" per base configuration:
  * {{{
  *   Compile / compile ─▶ Reflect / reflectionGenerate ─▶ Reflect / compile ─▶ Compile / packageBin / mappings
  *   Test / compile    ─▶ ReflectTest / reflectionGenerate ─▶ ReflectTest / compile ─▶ Test / packageBin / mappings
  * }}}
  * With `exportJars := true` (the sbt 2 default) the JARs built from those mappings are what the exported products,
  * the Runtime and Test classpaths and downstream projects see.
  */
object ReflectionPlugin extends AutoPlugin:
  override def requires = JvmPlugin
  override def trigger  = noTrigger

  object autoImport:
    /** Hidden configuration that compiles the sources generated for Compile. */
    val Reflect = config("reflect").hide

    /** Hidden configuration that compiles the sources generated for Test. */
    val ReflectTest = config("reflect-test").hide

    /** Hidden tool configuration: the TASTy Inspector of the project's own Scala version. */
    val ReflectTool = config("reflect-tool").hide

    val reflectionGenerate =
      taskKey[Seq[HashedVirtualFileRef]]("Runs the generator; cached on its inputs. Returns the generated files.")

    // Inputs of reflectionGenerate. Each is computed by an uncached task; the cached task hashes the values.
    val reflectionClassDirectory =
      taskKey[HashedVirtualFileRef]("Content-hashed class directory of the base configuration.")
    val reflectionDependencyClasspath =
      taskKey[Seq[HashedVirtualFileRef]]("Dependency classpath of the base configuration.")
    val reflectionGeneratorClasspath =
      taskKey[Seq[HashedVirtualFileRef]]("Generator and reflection-api JARs, without the Scala compiler.")
    val reflectionToolClasspath =
      taskKey[Seq[HashedVirtualFileRef]]("scala3-tasty-inspector and its dependencies for the inspector version.")
    val reflectionInspectorVersion = settingKey[String]("Scala version of the TASTy Inspector; scalaVersion by default.")
    val reflectionModuleId         = settingKey[String]("Module id of the generated metadata module (9.2).")
    val reflectionOutputLayout =
      settingKey[String]("Machine-independent ids of the output directories (part of the cache key).")

    // Not part of the cache key: absolute paths and the execution mode.
    @transient
    val reflectionSourceOutput = settingKey[File]("Directory owned by the generator for Scala sources.")
    @transient
    val reflectionResourceOutput = settingKey[File]("Directory owned by the generator for resources.")
    @transient
    val reflectionDiagnosticsOutput = settingKey[File]("Directory holding the generator's diagnostics file.")
    @transient
    val reflectionFork = settingKey[Boolean]("Run the generator in a forked JVM instead of a cached class loader.")

    /** AP0 measurement (17.5): generator time cold and warm, written to `target/.../reflect-bench/<config>.txt`. */
    @transient
    val reflectionBench = taskKey[Unit]("Times the generator: forked JVM, new class loader, cached class loader.")

    /** AP0-R prototype (docs/ap0r/prototype.md): the execution backend the module's metadata is built for. */
    val reflectionBackend = settingKey[ReflectionBackend]("Execution backend: ReflectionBackend.Static (generated dispatchers, default) or ReflectionBackend.Dynamic (Java reflection).")

    /** AP0-R prototype: with the dynamic backend, enable the members only it can execute (opaque types, F-bounded and
      * higher-kinded type parameters, other signatures outside the static backend's renderable subset, top-level
      * definitions, and private and protected members of classes annotated `@privateAccess`).
      */
    val reflectionDynamicExtensions = settingKey[Boolean]("Dynamic backend: execute members the static backend cannot (opt-in).")

    /** The backend as a plain string, part of the generator's cache key. */
    val reflectionBackendName = settingKey[String]("static or dynamic, derived from reflectionBackend.")

    /** The files the generator wrote into the resource directory, as packaging mappings (dynamic backend). */
    val reflectionResourceMappings = taskKey[Seq[(HashedVirtualFileRef, String)]]("Generated resources with their paths in the JAR.")
  end autoImport

  import autoImport.*

  val MainClass = "anjunar.reflection.compiler.Main"

  /** Module id (architecture document 9.2): `<organization>_<module name>`, lower-cased, every character outside
    * `[a-z0-9_]` replaced by `_`; the test configuration appends `_test`. The generator rejects an id that is not a
    * valid package segment (`[a-z][a-z0-9_]*`) instead of repairing it here.
    */
  def moduleIdOf(organization: String, name: String): String =
    (organization + "_" + name).toLowerCase(java.util.Locale.ROOT).map(c => if (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' then c else '_')

  /** Defaults of the AP0-R prototype. The environment variables let CI and the measurement scripts select the backend
    * without editing the build: SCALA_EE_REFLECTION_BACKEND=dynamic, SCALA_EE_REFLECTION_EXTENSIONS=true. Inside one
    * server: `set ThisBuild / reflectionBackend := ReflectionBackend.Dynamic`.
    */
  override def globalSettings: Seq[Setting[?]] = Seq(
    reflectionBackend :=
      (if sys.env.get("SCALA_EE_REFLECTION_BACKEND").map(_.toLowerCase(java.util.Locale.ROOT)).contains("dynamic") then ReflectionBackend.Dynamic
       else ReflectionBackend.Static),
    reflectionDynamicExtensions := sys.env.get("SCALA_EE_REFLECTION_EXTENSIONS").contains("true")
  )

  override def projectSettings: Seq[Setting[?]] =
    toolSettings ++ pass(Compile, Reflect) ++ pass(Test, ReflectTest) ++ Seq(
      reflectionFork := sys.env.get("SCALA_EE_REFLECTION_FORK").contains("true"),
      reflectionBackendName := reflectionBackend.value.toString.toLowerCase(java.util.Locale.ROOT)
    )

  /** Resolves the TASTy Inspector for the project's Scala version, not for the metabuild's. */
  private def toolSettings: Seq[Setting[?]] = Seq(
    ivyConfigurations ++= Seq(Reflect, ReflectTest, ReflectTool),
    reflectionInspectorVersion := scalaVersion.value,
    libraryDependencies += ("org.scala-lang" % "scala3-tasty-inspector_3" % reflectionInspectorVersion.value % ReflectTool),
    reflectionToolClasspath := Def.uncached {
      Classpaths
        .managedJars(ReflectTool, classpathTypes.value, update.value, fileConverter.value)
        .map(_.data)
        .toVector
    }
  )

  /** All settings of one pass: `cfg` compiles what the generator emits for the classes of `base`. */
  private def pass(base: Configuration, cfg: Configuration): Seq[Setting[?]] =
    inConfig(cfg)(Defaults.configSettings ++ passSettings(base)) ++ Seq(
      // Products of the pass go into the JAR of the base configuration. With the dynamic backend (AP0-R prototype)
      // there is no second pass: only the generated resources go into the JAR, never the classes a static build may
      // have left in the pass's class directory.
      base / packageBin / mappings ++= Def.uncachedTask {
        if (cfg / reflectionBackendName).value == "dynamic" then (cfg / reflectionResourceMappings).value
        else (cfg / packageBin / mappings).value
      }.value
    )

  private def generatorArgs(classDir: Path, deps: Seq[Path], srcOut: Path, resOut: Path, moduleId: String, diagnostics: Option[Path]): Vector[String] =
    Vector(
      "--classes", classDir.toString,
      "--classpath", deps.map(_.toString).mkString(java.io.File.pathSeparator),
      "--sources-out", srcOut.toString,
      "--resources-out", resOut.toString,
      "--module-id", moduleId
    ) ++ diagnostics.toVector.flatMap(d => Vector("--diagnostics", d.toString))

  /** The generator options of the dynamic backend; none for the static one, whose invocation is unchanged. */
  private def backendArgs(backend: String, extensions: Boolean, availability: Path): Vector[String] =
    if backend == "dynamic" then Vector("--backend", "dynamic", "--extensions", extensions.toString, "--availability", availability.toString)
    else Vector.empty

  private def passSettings(base: Configuration): Seq[Setting[?]] = Seq(
    unmanagedSourceDirectories   := Nil,
    unmanagedResourceDirectories := Nil,
    exportJars                   := false,
    bspEnabled                   := false,
    reflectionModuleId := (if base == Compile then moduleIdOf(organization.value, moduleName.value) else moduleIdOf(organization.value, moduleName.value + "_" + base.name)),
    reflectionSourceOutput      := sourceManaged.value,
    reflectionResourceOutput    := resourceManaged.value,
    reflectionDiagnosticsOutput := target.value / "reflect-diagnostics" / configuration.value.name,
    reflectionOutputLayout := {
      val c = fileConverter.value
      Seq(reflectionSourceOutput.value, reflectionResourceOutput.value, reflectionDiagnosticsOutput.value)
        .map(f => c.toVirtualFileRef(f.toPath).id)
        .mkString(";")
    },
    reflectionClassDirectory := Def.uncached {
      val _ = (base / compile).value
      val c = fileConverter.value
      (c.toVirtualFile((base / classDirectory).value.toPath): HashedVirtualFileRef)
    },
    reflectionDependencyClasspath := Def.uncached((base / dependencyClasspath).value.map(_.data).toVector),
    reflectionGenerate := {
      val s         = streams.value
      val c         = fileConverter.value
      val classDir  = reflectionClassDirectory.value
      val deps      = reflectionDependencyClasspath.value
      val generator = reflectionGeneratorClasspath.value
      val tool      = reflectionToolClasspath.value
      val moduleId  = reflectionModuleId.value
      val layout    = reflectionOutputLayout.value
      val srcOut    = (reflectionSourceOutput.value: @scala.annotation.nowarn("msg=transient"))
      val resOut    = (reflectionResourceOutput.value: @scala.annotation.nowarn("msg=transient"))
      val diagOut   = (reflectionDiagnosticsOutput.value: @scala.annotation.nowarn("msg=transient"))
      val fork      = (reflectionFork.value: @scala.annotation.nowarn("msg=transient"))
      val backend   = reflectionBackendName.value
      val extensions = reflectionDynamicExtensions.value
      val diagFile  = diagOut.toPath.resolve(moduleId + ".txt")
      val args = generatorArgs(c.toPath(classDir), deps.map(c.toPath(_)), srcOut.toPath, resOut.toPath, moduleId, Some(diagFile)) ++
        backendArgs(backend, extensions, diagOut.toPath.resolve(moduleId + "-availability.txt"))
      // The dynamic backend writes no sources; the directory must still exist to be declared as an output.
      java.nio.file.Files.createDirectories(srcOut.toPath)
      val runCp      = (generator ++ tool).map(r => (c.toPath(r), r.contentHashStr))
      val t0         = System.nanoTime()
      val (mode, out) = GeneratorRunner.run(runCp, args, fork)
      val ms         = (System.nanoTime() - t0) / 1000000
      val lines      = out.linesIterator.toList
      val report     = lines.headOption.getOrElse("")
      s.log.info(s"reflectionGenerate[$moduleId]: $report in $ms ms ($mode, layout $layout)")
      if report.startsWith("error") then
        lines.drop(1).foreach(l => s.log.error(l))
        sys.error(s"reflection generator failed for $moduleId: $report")
      lines.drop(1).foreach { d =>
        if d.startsWith("warning") then s.log.warn("[reflection] " + d) else s.log.info("[reflection] " + d)
      }
      // Declaring an output directory makes sbt store its content in the action cache, synchronously; for the 1,014
      // generated sources of the synthetic module on Windows that is most of this task's time (docs/phase1/abi2.md, 7.3).
      val td = System.nanoTime()
      Def.declareOutputDirectory(c.toVirtualFile(srcOut.toPath))
      val tdSrc = System.nanoTime()
      Def.declareOutputDirectory(c.toVirtualFile(resOut.toPath))
      Def.declareOutputDirectory(c.toVirtualFile(diagOut.toPath))
      val t1 = System.nanoTime()
      s.log.info(s"reflectionGenerate[$moduleId]: declared the output directories in ${(t1 - td) / 1000000} ms (sources ${(tdSrc - td) / 1000000} ms)")
      val outputs = (GeneratorRunner.listFiles(srcOut.toPath) ++ GeneratorRunner.listFiles(resOut.toPath))
        .map(p => (c.toVirtualFile(p): HashedVirtualFileRef))
      s.log.info(s"reflectionGenerate[$moduleId]: listed ${outputs.size} output files in ${(System.nanoTime() - t1) / 1000000} ms; body ${(System.nanoTime() - t0) / 1000000} ms")
      outputs
    },
    sourceGenerators += Def.task {
      val c   = fileConverter.value
      val dir = reflectionSourceOutput.value.toPath.toAbsolutePath.normalize
      reflectionGenerate.value.map(c.toPath(_).toAbsolutePath.normalize).filter(_.startsWith(dir)).map(_.toFile)
    }.taskValue,
    resourceGenerators += Def.task {
      val c   = fileConverter.value
      val dir = reflectionResourceOutput.value.toPath.toAbsolutePath.normalize
      reflectionGenerate.value.map(c.toPath(_).toAbsolutePath.normalize).filter(_.startsWith(dir)).map(_.toFile)
    }.taskValue,
    // Class directory of base (with its Zinc analysis, sbt-wiring.md 4.8) + dependency classpath of base + whatever
    // is mapped into this configuration (reflection-api). Never `base / exportedProducts`: with exportJars that is the
    // JAR, which contains the products of this pass, so it would be a cycle.
    dependencyClasspath := Def.uncached {
      val c            = fileConverter.value
      val dir          = reflectionClassDirectory.value
      val analysisFile = c.toVirtualFile((base / compileAnalysisFile).value.toPath)
      val classDir     = Seq(Classpaths.analyzed(dir, analysisFile))
      val baseDeps     = (base / dependencyClasspath).value
      val own          = internalDependencyClasspath.value ++ externalDependencyClasspath.value
      (classDir ++ baseDeps ++ own).distinctBy(_.data.id)
    },
    // `compile` of the base configuration also runs generation and this pass, so that errors in generated code
    // surface on `compile` and not only on `package`, `run` or `test`. With the dynamic backend (AP0-R prototype) the
    // pass compiles nothing and the compiler is not invoked: only the generator runs.
    compile := Def.uncached(Def.uncachedTask {
      if reflectionBackendName.value == "dynamic" then
        val _ = reflectionGenerate.value
        (sbt.internal.inc.Analysis.Empty: xsbti.compile.CompileAnalysis)
      else compile.value
    }.triggeredBy(base / compile).value),
    reflectionResourceMappings := Def.uncached {
      val c   = fileConverter.value
      val dir = reflectionResourceOutput.value.toPath.toAbsolutePath.normalize
      reflectionGenerate.value.flatMap { r =>
        val p = c.toPath(r).toAbsolutePath.normalize
        if p.startsWith(dir) then Some((r, dir.relativize(p).toString.replace('\\', '/'))) else None
      }
    },
    reflectionBench := {
      val s        = streams.value
      val c        = fileConverter.value
      val classDir = c.toPath(reflectionClassDirectory.value)
      val deps     = reflectionDependencyClasspath.value.map(c.toPath(_))
      val runCp    = (reflectionGeneratorClasspath.value ++ reflectionToolClasspath.value).map(r => (c.toPath(r), r.contentHashStr))
      val moduleId = reflectionModuleId.value
      val backend  = reflectionBackendName.value
      val extensions = reflectionDynamicExtensions.value
      val root     = target.value.toPath.resolve("reflect-bench").resolve(configuration.value.name)
      def once(mode: String): (Long, String) =
        IO.delete(root.resolve("src").toFile)
        IO.delete(root.resolve("res").toFile)
        val args = generatorArgs(classDir, deps, root.resolve("src"), root.resolve("res"), moduleId, None) ++
          backendArgs(backend, extensions, root.resolve("availability.txt"))
        val t0   = System.nanoTime()
        val out = mode match
          case "fork"   => GeneratorRunner.run(runCp, args, fork = true)._2
          case "fresh"  => GeneratorRunner.runFresh(runCp, args)
          case "cached" => GeneratorRunner.run(runCp, args, fork = false)._2
        val ms = (System.nanoTime() - t0) / 1000000
        if out.startsWith("error") then sys.error(out)
        (ms, out.linesIterator.next())
      val fork   = once("fork")
      val fresh  = once("fresh")
      val warmUp = (1 to 3).map(_ => once("cached"))
      val warm   = (1 to 5).map(_ => once("cached")._1).sorted
      val report = Seq(
        s"module $moduleId: ${fresh._2}",
        s"cold, forked JVM (JVM start + class loading + run):  ${fork._1} ms",
        s"cold, new class loader in the sbt server:           ${fresh._1} ms",
        s"warm-up, cached class loader:                       ${warmUp.map(_._1).mkString(", ")} ms",
        s"warm, cached class loader, 5 runs (sorted):         ${warm.mkString(", ")} ms; median ${warm(2)} ms"
      )
      report.foreach(l => s.log.info("[bench] " + l))
      IO.write(root.resolve("bench.txt").toFile, report.mkString("", "\n", "\n"))
    }
  )
end ReflectionPlugin

/** Runs the generator in a cached class loader or in a forked JVM. */
object GeneratorRunner:
  import java.net.URLClassLoader
  import scala.collection.concurrent.TrieMap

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

  private def newLoader(key: String, cp: Seq[(Path, String)]): URLClassLoader =
    // Copy the jars to a content-addressed location: on Windows an open URLClassLoader locks its
    // jars, which would make the generator's own packageBin or `clean` fail.
    val dir = Path.of(sys.props("java.io.tmpdir"), "scala-ee-reflection", "loaders", Integer.toHexString(key.hashCode))
    val urls = cp.zipWithIndex.map { case ((p, hash), i) =>
      val target = dir.resolve(s"$i-${hash.takeRight(16).filter(_.isLetterOrDigit)}-${p.getFileName}")
      if !Files.exists(target) then
        Files.createDirectories(dir)
        val tmp = Files.createTempFile(dir, "copy", ".tmp")
        Files.copy(p, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        try Files.move(tmp, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        catch case _: java.nio.file.FileAlreadyExistsException => Files.deleteIfExists(tmp)
      target.toUri.toURL
    }
    // Parent is the platform loader: nothing of sbt's own Scala version leaks into the generator.
    new URLClassLoader(urls.toArray, ClassLoader.getPlatformClassLoader)

  /** The inspector and the compiler are not meant to run concurrently in one loader (ADR-002); runs are serialised. */
  private def runInProcess(loader: ClassLoader, args: Seq[String]): String = loader.synchronized {
    val thread   = Thread.currentThread
    val previous = thread.getContextClassLoader
    thread.setContextClassLoader(loader)
    try
      val m   = loader.loadClass(ReflectionPlugin.MainClass).getMethod("run", classOf[Array[String]])
      val out = m.invoke(null, args.toArray).asInstanceOf[String]
      val (code, report) = out.span(_ != '|')
      if code == "0" then report.drop(1) else "error: " + report.drop(1)
    finally thread.setContextClassLoader(previous)
  }

  def runForked(cp: Seq[Path], args: Seq[String]): String =
    val javaExe = Path.of(sys.props("java.home"), "bin", "java").toString
    // Java argument file: avoids the Windows command-line length limit for long class paths.
    def q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    val argFile      = Files.createTempFile("reflection-generator", ".args")
    try
      val lines = Seq("-cp", cp.mkString(java.io.File.pathSeparator), ReflectionPlugin.MainClass) ++ args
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

/** The execution backend a module's reflection metadata is built for (AP0-R prototype, docs/ap0r/prototype.md).
  *
  *  - `Static`: generated dispatchers compiled in the second pass (ABI 2, ADR-024); the default.
  *  - `Dynamic`: no second pass and no generated class; the generator writes the ABI 2 specifications, the JVM
  *    binding of every member (checked against the class files) and the native-image registrations as resources, and
  *    `reflection-backend-dynamic` executes through cached Java reflection.
  */
enum ReflectionBackend:
  case Static, Dynamic
