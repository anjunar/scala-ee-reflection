package com.anjunar.scalaee.reflection.sbt

import java.nio.file.Path

import _root_.sbt.*
import _root_.sbt.Keys.*
import _root_.sbt.plugins.JvmPlugin
import _root_.sbt.util.CacheImplicits.given
import xsbti.HashedVirtualFileRef

// Explicit: `_root_.sbt.*` brings sbt's own package `internal` into scope, which a bare `internal.X` would name.
import com.anjunar.scalaee.reflection.sbt.internal.{FirstRead, GeneratorRunner, OutputArchive, PluginInfo, ReflectionReport}

/** The sbt plugin of Scala EE Reflection (architecture document 12.1, 12.2): `sbt-scala-ee-reflection`.
  *
  * {{{
  *   // project/plugins.sbt
  *   addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % "<version>")
  *   // build.sbt
  *   lazy val domain = project.enablePlugins(ScalaEeReflectionPlugin)
  * }}}
  *
  * One "pass" per base configuration:
  * {{{
  *   Compile / reflectionBaseCompile ─▶ Reflect / reflectionGenerate ─▶ Reflect / compile ─▶ Compile / products
  *   Test / reflectionBaseCompile    ─▶ ReflectTest / reflectionGenerate ─▶ ReflectTest / compile ─▶ Test / products
  * }}}
  * `Compile / compile` is `Compile / reflectionBaseCompile` (sbt's compilation) followed by `Reflect / compile`, so a
  * plain `compile` fails when generation or the second pass fails (Q-17).
  * With `exportJars := true` (the sbt 2 default) the JARs built from those mappings are what the exported products,
  * the Runtime and Test classpaths and downstream projects see.
  *
  * Enabling the plugin adds `scala-ee-reflection-api` to the project's compile classpath (generated code and the
  * directives `@reflect`, `@unreflected`, `derives PrivateAccess` need it), `scala-ee-reflection-runtime` to its
  * run-time classpath (on Scala.js and Scala Native to the compile classpath, which their linkers read), each for the
  * project's platform, and resolves the generator `scala-ee-reflection-compiler` together with the TASTy Inspector of the
  * project's own Scala version in the hidden tool configuration `ReflectTool`; all three in the plugin's own version
  * (`reflectionVersion`). A build that compiles the framework itself, as this repository does, turns that off with
  * `reflectionManagedDependencies := false` and supplies the generator through `reflectionGeneratorClasspath`.
  *
  * Extracted in phase 3 from the build code `project/ReflectionPlugin.scala` of AP0 and phase 1, which came from the
  * sbt-wiring spike (`docs/ap0/sbt-wiring.md`): the class directory of the base configuration is put on the pass's
  * classpath together with its Zinc analysis (the amendment behind A-4), the generator runs in-process in a cached,
  * isolated class loader, the inspector is resolved for the project's Scala version through a hidden tool configuration.
  *
  * Since 1.0 the keys of `autoImport`, the configurations, `reflectionBaseCompile`, `moduleIdOf` and the task order
  * above are a public contract for the plugins of downstream frameworks, versioned as the API
  * (docs/guide/framework-authors.md, docs/guide/compatibility.md). The package `sbt.internal` (generator runner,
  * output archive, report, build constants) and [[reflectionBench]] are not (review finding F11 of
  * docs/phase6/freeze.md). The plugin is not triggered: a project enables it with `enablePlugins` (Q-41).
  */
object ScalaEeReflectionPlugin extends AutoPlugin:
  override def requires = JvmPlugin
  override def trigger  = noTrigger

  object autoImport:
    /** Hidden configuration that compiles the sources generated for Compile. */
    val Reflect = config("reflect").hide

    /** Hidden configuration that compiles the sources generated for Test. */
    val ReflectTest = config("reflect-test").hide

    /** Hidden tool configuration: the generator and the TASTy Inspector of the project's own Scala version. */
    val ReflectTool = config("reflect-tool").hide

    /** Hidden configurations that compile the module list of the program Compile and Test link (9.3): on Scala.js and
      * Scala Native only, never part of a JAR.
      */
    val ReflectLink     = config("reflect-link").hide
    val ReflectLinkTest = config("reflect-link-test").hide

    val reflectionModuleList =
      settingKey[Boolean]("Generate spi.ModuleList for the linked programs of Compile and Test (9.3); true on Scala.js and Scala Native.")

    val reflectionGenerate =
      taskKey[HashedVirtualFileRef]("Runs the generator; cached on its inputs. Returns the archive of everything it generated.")
    val reflectionOutputs =
      taskKey[Seq[File]]("The generated sources and resources, brought to the content of reflectionGenerate's archive.")

    // 12.2: the plugin surface for application developers.
    val reflectionStrict = settingKey[Boolean]("Generator warnings fail the build (12.2). Default false.")

    /** Keep the TASTy files of the generated `$$Reflection` classes in the module's JAR (since 1.1.0, CDI's RR-35). Q-18
      * leaves them out, since nothing reads them; but MiMa reads the TASTy file a class file names, and fails on a JAR
      * without it. A library whose JAR MiMa or TASTy-MiMa checks sets this to `true`. Default false.
      */
    val reflectionKeepGeneratedTasty =
      settingKey[Boolean]("Keep the TASTy files of the generated $$Reflection classes in the JAR, for MiMa (RR-35). Default false (Q-18).")

    /** Discovery scope (9.1): every public class of the module, or only the roots marked with `@reflect` (on the class,
      * on a base class or trait, or on the class of one of its annotations, also through a chain of meta-annotations),
      * the annotation classes that carry a meta-annotation, and the classes of the module their signatures and their
      * requested proxy shapes reach (CDI RR-5).
      */
    enum ReflectionScope:
      case All, Annotated

    val reflectionScope   = settingKey[ReflectionScope]("Discovery scope (9.1): All (default) or Annotated (@reflect roots and what their signatures reach).")
    val reflectionInclude = settingKey[Seq[String]]("Globs over full class names (* within a segment, ** across); empty means every class (12.2).")
    val reflectionExclude = settingKey[Seq[String]]("Globs over full class names (* within a segment, ** across) never described (12.2).")
    val reflectionAdopt =
      settingKey[Seq[String]]("Dependency classes to describe in this module, globs over full class names (9.1, 12.2); not those a dependency's manifest lists.")
    /** Proxy shapes known only at application assembly (11.4, 12.2; phase 5): each a list of trait or Java interface
      * names (Scala full names), or the name of one class whose shape is meant. Registered in this module, with its
      * generated proxy class, also for traits of other modules.
      */
    val reflectionProxyShapes =
      settingKey[Seq[Seq[String]]]("Proxy shapes known only at assembly (11.4): lists of trait names, or one class name; registered in this module.")
    val reflectionReport =
      taskKey[File]("Writes a report of the module's metadata: described classes, classes and members left out with the reason, Java annotations, sizes, the decoded model (12.2).")

    // Resolution of the framework.
    val reflectionVersion = settingKey[String]("Version of scala-ee-reflection-api, -runtime and -compiler; the plugin's own by default.")
    val reflectionManagedDependencies =
      settingKey[Boolean]("Add api, runtime and generator as library dependencies (default true; false for a build that compiles the framework itself).")

    // Inputs of reflectionGenerate. Each is computed by an uncached task; the cached task hashes the values.
    val reflectionClassDirectory =
      taskKey[HashedVirtualFileRef]("Content-hashed class directory of the base configuration.")
    val reflectionDependencyClasspath =
      taskKey[Seq[HashedVirtualFileRef]]("Dependency classpath of the base configuration.")
    val reflectionGeneratorClasspath =
      taskKey[Seq[HashedVirtualFileRef]]("Generator and scala-ee-reflection-api JARs supplied by the build itself; empty when they are resolved in ReflectTool.")
    val reflectionToolClasspath =
      taskKey[Seq[HashedVirtualFileRef]]("ReflectTool: scala3-tasty-inspector for the inspector version and, when managed, the generator.")
    val reflectionInspectorVersion = settingKey[String]("Scala version of the TASTy Inspector; scalaVersion by default.")
    val reflectionModuleId         = settingKey[String]("Module id of the generated metadata module (9.2).")
    val reflectionGeneratorOptions = settingKey[Seq[String]]("Further generator options derived from the settings (part of the cache key).")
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
    val reflectionArchive = settingKey[File]("The archive of the generator's output: the one declared output of reflectionGenerate.")
    @transient
    val reflectionFork = settingKey[Boolean]("Run the generator in a forked JVM instead of a cached class loader.")
  end autoImport

  import autoImport.*

  /** AP0 measurement (17.5): generator time cold and warm, written to `target/.../reflect-bench/<config>.txt`. A
    * measurement task of this repository, not part of the public contract: outside `autoImport` since 1.0 (review
    * finding F11 of docs/phase6/freeze.md). The measurement scripts run it by name (`ap0App/Reflect/reflectionBench`).
    */
  @transient
  private[sbt] val reflectionBench = taskKey[Unit]("Times the generator: forked JVM, new class loader, cached class loader.")

  /** sbt's own compilation of a base configuration (`Defaults.compileTask`: Zinc, then the stored analysis), under a key
    * of its own. The pass depends on it, and the base configuration's `compile` is this plus the pass (Q-17).
    */
  val reflectionBaseCompile = taskKey[xsbti.compile.CompileAnalysis]("sbt's compilation of the base configuration, without generation and the second pass.")

  /** Module id (architecture document 9.2): `<organization>_<module name>`, lower-cased, every character outside
    * `[a-z0-9_]` replaced by `_`; the test configuration appends `_test`. The generator rejects an id that is not a
    * valid package segment (`[a-z][a-z0-9_]*`) instead of repairing it here.
    */
  def moduleIdOf(organization: String, name: String): String =
    (organization + "_" + name).toLowerCase(java.util.Locale.ROOT).map(c => if (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' then c else '_')

  override def projectSettings: Seq[Setting[?]] =
    toolSettings ++ dependencySettings ++ pass(Compile, Reflect) ++ pass(Test, ReflectTest) ++
      linkPass(Compile, ReflectLink) ++ linkPass(Test, ReflectLinkTest) ++ Seq(
        reflectionFork       := sys.env.get("SCALA_EE_REFLECTION_FORK").contains("true"),
        reflectionStrict     := false,
        reflectionKeepGeneratedTasty := false,
        reflectionScope      := ReflectionScope.All,
        reflectionInclude    := Nil,
        reflectionExclude    := Nil,
        reflectionAdopt      := Nil,
        reflectionProxyShapes := Nil,
        reflectionModuleList := platform.value != Platform.jvm,
        // The report of the main metadata module; `ReflectTest / reflectionReport` for the test configuration's.
        reflectionReport := Def.uncached((Reflect / reflectionReport).value)
      )

  /** The module list of the program that `base` links (9.3, 13.7): generated from the build manifests on the program's
    * class path into `cfg`, a configuration of its own, whose classes are added to `base / fullClasspath`, the class
    * path the Scala.js and Scala Native linkers read, and to nothing that is packaged or exported, so that no library JAR
    * holds a list. On the JVM (and in a native image) `ServiceLoader` finds the modules and nothing is generated.
    */
  private def linkPass(base: Configuration, cfg: Configuration): Seq[Setting[?]] =
    inConfig(cfg)(
      Defaults.configSettings ++ Seq(
        unmanagedSourceDirectories   := Nil,
        unmanagedResourceDirectories := Nil,
        exportJars                   := false,
        bspEnabled                   := false,
        // What the linker sees besides this configuration: the program's own products and its dependencies. Not
        // `base / fullClasspath`, to which this configuration's products are added.
        dependencyClasspath := Def.uncached(((base / exportedProducts).value ++ (base / dependencyClasspath).value).distinctBy(_.data.id)),
        sourceGenerators += Def.task {
          val enabled   = reflectionModuleList.value
          val s         = streams.value
          val c         = fileConverter.value
          val out       = sourceManaged.value.toPath
          val cp        = dependencyClasspath.value.map(e => c.toPath(e.data).toString)
          val generator = reflectionGeneratorClasspath.value ++ reflectionToolClasspath.value
          val fork      = reflectionFork.value
          val label     = thisProject.value.id + "/" + base.name
          if !enabled then Seq.empty[File]
          else
            val runCp = generator.map(r => (c.toPath(r), r.contentHashStr))
            val args  = Vector("--module-list", out.toString, "--classpath", cp.mkString(java.io.File.pathSeparator))
            val (_, result) = GeneratorRunner.run(runCp, args, fork)
            val lines = result.linesIterator.toList
            if lines.headOption.exists(_.startsWith("error")) then sys.error(s"module list of $label: " + result)
            s.log.info(s"reflectionModuleList[$label]: ${lines.headOption.getOrElse("")}")
            lines.drop(1).foreach(l => s.log.warn("[reflection] " + l))
            GeneratorRunner.listFiles(out).map(_.toFile)
        }.taskValue
      )
    ) ++ Seq(
      base / fullClasspath ++= Def.uncached(linkProducts(cfg).value)
    )

  /** The products of a link pass where module lists are generated; nothing, and no compilation, elsewhere. */
  private def linkProducts(cfg: Configuration): Def.Initialize[Task[Seq[Attributed[HashedVirtualFileRef]]]] = Def.taskDyn {
    if reflectionModuleList.value then Def.task((cfg / exportedProducts).value) else Def.task(Seq.empty[Attributed[HashedVirtualFileRef]])
  }

  /** The framework artifacts of the plugin's version, for the project's platform (sbt's `platform` gives `%%` its
    * suffix: `_3`, `_sjs1_3`, `_native0.5_3`): api on the compile classpath; the runtime on the run-time classpath on
    * the JVM, where `ServiceLoader` finds it, and on the compile classpath on Scala.js and Scala Native, whose linkers
    * read `Compile / fullClasspath`, which holds no `Runtime` dependency (docs/platforms/scalajs-core.md, milestone 2).
    */
  private def dependencySettings: Seq[Setting[?]] = Seq(
    reflectionVersion             := PluginInfo.version,
    reflectionManagedDependencies := true,
    reflectionGeneratorClasspath  := Def.uncached(Seq.empty[HashedVirtualFileRef]),
    libraryDependencies ++= {
      if !reflectionManagedDependencies.value then Nil
      else
        val v       = reflectionVersion.value
        val runtime = PluginInfo.organization %% "scala-ee-reflection-runtime" % v
        Seq(
          PluginInfo.organization %% "scala-ee-reflection-api" % v,
          if platform.value == Platform.jvm then runtime % Runtime else runtime,
          // The generator runs on the JVM whatever the project's platform (12.3): `_3`, not `%%`.
          PluginInfo.organization % "scala-ee-reflection-compiler_3" % v % ReflectTool
        )
    }
  )

  /** Resolves the TASTy Inspector for the project's Scala version, not for the metabuild's. */
  private def toolSettings: Seq[Setting[?]] = Seq(
    ivyConfigurations ++= Seq(Reflect, ReflectTest, ReflectTool, ReflectLink, ReflectLinkTest),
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
      // Q-17 (decided 2026-12-02): `compile` of the base configuration is sbt's compilation followed by generation and
      // this pass, and fails when they fail, so that an unreadable TASTy file of the module (R111) or an error in
      // generated code stops a plain `compile` too. Up to phase 3 the pass was triggered by `compile`, and sbt does not
      // fail a command for a failed triggered task (docs/phase3/report.md, 11, item 3). The pass depends on
      // `reflectionBaseCompile`, never on `compile`, which would be a cycle.
      // Review finding F1 of the 1.0 freeze (docs/phase6/freeze.md): api and runtime of one release, checked before
      // anything of the configuration is compiled against an api the runtime does not match. On the class path, which
      // every compilation of the configuration and the generator wait for: in a task body the check would run only
      // after the tasks it names (`.value`), the compilation and the generator among them.
      base / dependencyClasspath := Def.uncached {
        val classpath = (base / dependencyClasspath).value
        val report    = update.value
        val managed   = reflectionManagedDependencies.value
        val expected  = reflectionVersion.value
        if managed then releaseMismatch(report, PluginInfo.organization, expected).foreach(message => sys.error(message))
        classpath
      },
      base / compile := Def.uncached {
        val analysis = (base / reflectionBaseCompile).value
        val _        = (cfg / compile).value
        analysis
      }
    ) ++ inConfig(base)(Seq(reflectionBaseCompile := Def.uncached(Defaults.compileTask.value))) ++ Seq(
      // The products of the pass (its class directory and resources) are products of the base configuration. sbt derives
      // from them the mappings of its JAR (packageBin, packageInternal), which with exportJars := true (the sbt 2 default)
      // is what the exported products, the Runtime and Test classpaths and downstream projects see, and, with exportJars :=
      // false, the exported directories themselves (A-18; phase 3, milestone 5). Up to phase 1 the pass appended its JAR
      // mappings instead, which a directory-based classpath never saw.
      base / products := Def.uncached((base / products).value ++ (cfg / products).value),
      // Q-18 (decided 2026-12-02): the TASTy files of the generated `$$Reflection` classes stay out of the JAR
      // (packageBin, and packageInternal, which takes these mappings). Nothing reads them: no code refers to generated
      // classes, and downstream generators read build manifests (9.2). `Module.tasty` stays: the module list of a
      // Scala.js or Scala Native program refers to the module class (9.3). With exportJars := false the class directory
      // keeps them. `reflectionKeepGeneratedTasty := true` keeps them in the JAR too, for MiMa (RR-35, 1.1.0).
      base / packageBin / mappings := Def.uncached {
        val all = (base / packageBin / mappings).value
        if reflectionKeepGeneratedTasty.value then all else all.filterNot((_, path) => isGeneratedTasty(path))
      }
    )

  /** Review finding F1 of the 1.0 freeze: the message for a build whose resolved `scala-ee-reflection-api` or
    * `-runtime` is not of release `expected` (`reflectionVersion`), as when a framework that requires a newer api evicts
    * the plugin's; `None` if both are of `expected`. The runtime refuses such a pair at start-up; the build says so
    * first, with what to change.
    */
  private[sbt] def releaseMismatch(report: _root_.sbt.librarymanagement.UpdateReport, organization: String, expected: String): Option[String] =
    val resolved = report.configurations.iterator
      .flatMap(_.modules)
      .filterNot(_.evicted)
      .map(_.module)
      .filter(m => m.organization == organization && (m.name.startsWith("scala-ee-reflection-api_") || m.name.startsWith("scala-ee-reflection-runtime_")))
      .map(m => m.name + " " + m.revision)
      .toVector
      .distinct
      .sorted
    val other = resolved.filterNot(_.endsWith(" " + expected))
    if other.isEmpty then None
    else
      Some(
        "Scala EE Reflection: the build resolves " + other.mkString(", ") + ", but reflectionVersion is " + expected +
          ". api and runtime must come from one release (docs/guide/compatibility.md): a dependency probably requires a newer " +
          "api. Set reflectionVersion to that release (and use the sbt plugin of that release), or align the dependency."
      )

  /** The TASTy file of a generated metadata class (`p/C$$Reflection.tasty`), which the JAR leaves out (Q-18). */
  private[sbt] def isGeneratedTasty(path: String): Boolean = path.endsWith("$$Reflection.tasty")

  private[sbt] def generatorArgs(classDir: Path, deps: Seq[Path], srcOut: Path, resOut: Path, moduleId: String, diagnostics: Option[Path], options: Seq[String] = Nil): Vector[String] =
    Vector(
      "--classes", classDir.toString,
      "--classpath", deps.map(_.toString).mkString(java.io.File.pathSeparator),
      "--sources-out", srcOut.toString,
      "--resources-out", resOut.toString,
      "--module-id", moduleId
    ) ++ diagnostics.toVector.flatMap(d => Vector("--diagnostics", d.toString)) ++ options

  private def passSettings(base: Configuration): Seq[Setting[?]] = Seq(
    unmanagedSourceDirectories   := Nil,
    unmanagedResourceDirectories := Nil,
    exportJars                   := false,
    bspEnabled                   := false,
    // Q-35 (docs/rename-q1.md, section 5): no generic signatures in generated classes. Scala 3 writes a `Signature`
    // attribute for every class with a superclass other than Object, so each generated class repeated the SPI's
    // superclass name, plus the signature of `classes`. Only Java compilers and Java reflection read the attribute;
    // generated classes are no API (ADR-004) and nothing reads them reflectively. 107 bytes per class on the synthetic
    // module; behaviour unchanged.
    scalacOptions += "-Xno-generic-signatures",
    // Q-37 (decided in 6c): generated code names the classes and members it describes, deprecated ones included, so it
    // compiled with deprecation warnings, noise in the user's build and an error under `-Werror`. Silenced for this
    // pass only, where every source is generated. A later `-Wconf` takes precedence over the user's earlier ones.
    scalacOptions += "-Wconf:cat=deprecation:s",
    // Phase 6 (docs/phase6/platforms.md, work item 4): on Scala.js the IR of every class records the URI of its source,
    // here an absolute path of the build machine to the generated source, so the IR of the same module differed between
    // machines, checkouts and systems. Relative to the generated-source directory it is the same everywhere. (Scala
    // Native's NIR and the class files' TASTy record no absolute path.)
    scalacOptions ++= {
      if platform.value.startsWith("sjs") then
        val uri = reflectionSourceOutput.value.toURI.toString
        Seq("-scalajs-mapSourceURI:" + (if uri.endsWith("/") then uri else uri + "/"))
      else Nil
    },
    reflectionModuleId := (if base == Compile then moduleIdOf(organization.value, moduleName.value) else moduleIdOf(organization.value, moduleName.value + "_" + base.name)),
    reflectionGeneratorOptions :=
      (if reflectionScope.value == ReflectionScope.Annotated then Seq("--scope", "annotated") else Nil) ++
        (if reflectionInclude.value.nonEmpty then Seq("--include", reflectionInclude.value.mkString(",")) else Nil) ++
        (if reflectionExclude.value.nonEmpty then Seq("--exclude", reflectionExclude.value.mkString(",")) else Nil) ++
        (if reflectionAdopt.value.nonEmpty then Seq("--adopt", reflectionAdopt.value.mkString(",")) else Nil) ++
        // Phase 5 (11.4): shapes declared at assembly. The generated proxies are the same on every platform and need no
        // native-image registration (generated proxies, milestone 4).
        (if reflectionProxyShapes.value.nonEmpty then Seq("--proxy-shapes", reflectionProxyShapes.value.map(_.mkString(",")).mkString(";")) else Nil) ++
        // The platform: a Scala.js module is read under -scalajs (ADR-030), and a `@static` field is not readable on Scala.js (R112).
        (if platform.value == Platform.jvm then Nil else Seq("--platform", if platform.value.startsWith("sjs") then "js" else "native")),
    reflectionReport := Def.uncached {
      val s        = streams.value
      val c        = fileConverter.value
      val _        = compile.value // the generated classes, for their sizes
      val classDir = c.toPath(reflectionClassDirectory.value)
      val deps     = reflectionDependencyClasspath.value.map(c.toPath(_))
      val runCp    = (reflectionGeneratorClasspath.value ++ reflectionToolClasspath.value).map(r => (c.toPath(r), r.contentHashStr))
      val moduleId = reflectionModuleId.value
      val options  = reflectionGeneratorOptions.value
      val dir      = target.value.toPath.resolve("reflection-report").resolve(configuration.value.name)
      val scratch  = dir.resolve("scratch")
      IO.delete(scratch.toFile)
      val model = dir.resolve(moduleId + "-model.txt")
      val args  = generatorArgs(classDir, deps, scratch.resolve("src"), scratch.resolve("res"), moduleId, Some(scratch.resolve("diagnostics.txt")), options) ++
        Vector("--report", model.toString)
      val (_, out) = GeneratorRunner.run(runCp, args, reflectionFork.value)
      if out.startsWith("error") then sys.error(s"reflectionReport[$moduleId]: " + out)
      val report = ReflectionReport.render(
        moduleId,
        configuration.value.name,
        out,
        java.nio.file.Files.readString(model),
        GeneratorRunner.listFiles(reflectionSourceOutput.value.toPath),
        GeneratorRunner.listFiles(classDirectory.value.toPath).filter(_.toString.endsWith(".class"))
      )
      IO.delete(scratch.toFile)
      val file = dir.resolve(moduleId + ".txt").toFile
      IO.write(file, report)
      report.linesIterator.takeWhile(!_.startsWith("## Decoded model")).filter(l => l.startsWith("#") || l.startsWith("  total") || l.startsWith("  ")).take(12).foreach(l => s.log.info(l))
      s.log.info(s"reflectionReport[$moduleId]: $file")
      file
    },
    reflectionSourceOutput      := sourceManaged.value,
    reflectionResourceOutput    := resourceManaged.value,
    reflectionDiagnosticsOutput := target.value / "reflect-diagnostics" / configuration.value.name,
    reflectionArchive           := target.value / "reflect-archive" / (reflectionModuleId.value + ".zip"),
    reflectionOutputLayout := {
      val c = fileConverter.value
      Seq(reflectionSourceOutput.value, reflectionResourceOutput.value, reflectionDiagnosticsOutput.value, reflectionArchive.value)
        .map(f => c.toVirtualFileRef(f.toPath).id)
        .mkString(";")
    },
    reflectionClassDirectory := Def.uncached {
      val _ = (base / reflectionBaseCompile).value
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
      val options   = reflectionGeneratorOptions.value ++ (if reflectionStrict.value then Vector("--strict", "true") else Vector.empty)
      val srcOut    = (reflectionSourceOutput.value: @scala.annotation.nowarn("msg=transient"))
      val resOut    = (reflectionResourceOutput.value: @scala.annotation.nowarn("msg=transient"))
      val diagOut   = (reflectionDiagnosticsOutput.value: @scala.annotation.nowarn("msg=transient"))
      val archive   = (reflectionArchive.value: @scala.annotation.nowarn("msg=transient")).toPath
      val fork      = (reflectionFork.value: @scala.annotation.nowarn("msg=transient"))
      val diagFile  = diagOut.toPath.resolve(moduleId + ".txt")
      val args = generatorArgs(c.toPath(classDir), deps.map(c.toPath(_)), srcOut.toPath, resOut.toPath, moduleId, Some(diagFile), options) ++
        Vector("--archive", archive.toString)
      val runCp      = (generator ++ tool).map(r => (c.toPath(r), r.contentHashStr))
      // Phase 6b (Q-39): file times have at least 100 ns resolution on NTFS and 1 s on some file systems; a second of
      // margin reads a few more files on those, never fewer.
      val since      = java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() - 1000)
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
      // Phase 6b (Q-39): the first read of the files just written, in parallel, before managedSources stamps them.
      val warmed = FirstRead.warm(Seq(srcOut.toPath, resOut.toPath), since)
      s.log.info(s"reflectionGenerate[$moduleId]: first read of ${warmed.files} written files (${warmed.bytes} bytes) in ${warmed.millis} ms")
      // Phase 3 (Q-22): the one declared output is the archive the generator wrote, a single file for sbt to store.
      // Declaring the three directories made sbt pack and hash every generated source synchronously: 9.7 s of a clean
      // build of the synthetic module on Windows (docs/phase1/abi2.md, 7.2). OutputArchive restores the directories from
      // the archive on a cache hit.
      val td  = System.nanoTime()
      val ref = c.toVirtualFile(archive)
      Def.declareOutput(ref)
      OutputArchive.mark(OutputArchive.markerOf(archive), ref.contentHashStr, "generated")
      s.log.info(s"reflectionGenerate[$moduleId]: declared the output archive (${ref.sizeBytes} bytes) in ${(System.nanoTime() - td) / 1000000} ms; body ${(System.nanoTime() - t0) / 1000000} ms")
      (ref: HashedVirtualFileRef)
    },
    // Uncached: brings the output directories to the archive's content, which after a cache hit is what sbt restored.
    reflectionOutputs := Def.uncached {
      val s       = streams.value
      val c       = fileConverter.value
      val ref     = reflectionGenerate.value
      val archive = c.toPath(ref)
      val synced = OutputArchive.sync(
        archive,
        ref.contentHashStr,
        reflectionSourceOutput.value.toPath,
        reflectionResourceOutput.value.toPath,
        reflectionDiagnosticsOutput.value.toPath,
        OutputArchive.markerOf(archive)
      )
      if synced.restored then
        s.log.info(s"reflectionGenerate[${reflectionModuleId.value}]: restored from the cached archive: ${synced.written} files written, ${synced.deleted} deleted")
      (synced.sources ++ synced.resources).map(_.toFile)
    },
    sourceGenerators += Def.task {
      val dir = reflectionSourceOutput.value.toPath.toAbsolutePath.normalize
      reflectionOutputs.value.filter(_.toPath.toAbsolutePath.normalize.startsWith(dir))
    }.taskValue,
    resourceGenerators += Def.task {
      val dir = reflectionResourceOutput.value.toPath.toAbsolutePath.normalize
      reflectionOutputs.value.filter(_.toPath.toAbsolutePath.normalize.startsWith(dir))
    }.taskValue,
    // Class directory of base (with its Zinc analysis, sbt-wiring.md 4.8) + dependency classpath of base + whatever
    // is mapped into this configuration. Never `base / exportedProducts`: with exportJars that is the JAR, which
    // contains the products of this pass, so it would be a cycle.
    dependencyClasspath := Def.uncached {
      val c            = fileConverter.value
      val dir          = reflectionClassDirectory.value
      val analysisFile = c.toVirtualFile((base / compileAnalysisFile).value.toPath)
      val classDir     = Seq(Classpaths.analyzed(dir, analysisFile))
      val baseDeps     = (base / dependencyClasspath).value
      val own          = internalDependencyClasspath.value ++ externalDependencyClasspath.value
      (classDir ++ baseDeps ++ own).distinctBy(_.data.id)
    },
    reflectionBench := {
      val s        = streams.value
      val c        = fileConverter.value
      val classDir = c.toPath(reflectionClassDirectory.value)
      val deps     = reflectionDependencyClasspath.value.map(c.toPath(_))
      val runCp    = (reflectionGeneratorClasspath.value ++ reflectionToolClasspath.value).map(r => (c.toPath(r), r.contentHashStr))
      val moduleId = reflectionModuleId.value
      val root     = target.value.toPath.resolve("reflect-bench").resolve(configuration.value.name)
      def once(mode: String): (Long, String) =
        IO.delete(root.resolve("src").toFile)
        IO.delete(root.resolve("res").toFile)
        val args = generatorArgs(classDir, deps, root.resolve("src"), root.resolve("res"), moduleId, None)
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
end ScalaEeReflectionPlugin
