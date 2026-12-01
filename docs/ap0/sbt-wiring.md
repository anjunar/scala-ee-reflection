# AP0 piece 2 — sbt build wiring spike

Status: done, 2026-12-01. Spike code: [`spikes/sbt-wiring/`](../../spikes/sbt-wiring/). Source of truth for the design: [ARCHITECTURE.md](../ARCHITECTURE.md), sections 4.1, 9.2, 12 and 14.3.

Environment: Windows 11, Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2 (newest 2.1.x; the runs started with the 2.1.1 launcher, which the machine has since replaced by 2.1.2), Scala 3.9.0 and 3.10.1, munit 1.3.6. All runs used the sbt thin client against one sbt server per run, with a spike-local action cache (`SBT_LOCAL_CACHE=spikes/sbt-wiring/.sbt-cache`).

## 1. Result in brief

* **The hidden-configuration wiring works on sbt 2.1.2.** A cached `reflectionGenerate` task feeds a hidden configuration `Reflect` that Zinc compiles incrementally; its products go into the module's JAR and are found through `ServiceLoader`. The fallback of 12.1 (the generator compiles its own output) is not needed. The same function wires test classes (`ReflectTest`).
* **One part of the proposed wiring in 12.1 is wrong.** Putting the Compile class directory on the `Reflect` classpath as a plain directory makes Zinc ignore every later change of the class files in it. Scenario 5 then ends with `NoSuchMethodError: 'double spike.lib.Track.length()'`. Attaching the Compile analysis to that classpath entry, which is exactly what sbt does between projects, fixes it: Zinc then treats the class directory like an upstream project and invalidates the generated sources through name hashing.
* **A-3 confirmed. A-4 refuted for the wiring as written in 12.1, confirmed with the amended wiring for the tested case. A-6 confirmed** for the Quotes API the spike generator uses, and the tool configuration is necessary: the 3.9.0 inspector rejects 3.10.1 TASTy.
* All ten scenarios pass with the final wiring, each run from a clean state by the scripts of section 2 (results in section 5). The 1,000-class timing (section 6) shows that an incremental edit is dominated by whole-module extraction, not by the second compilation pass.

## 2. How to reproduce

From PowerShell (the sbt thin client cannot start or reach its server from Git Bash on this machine, see 4.7):

```powershell
spikes/sbt-wiring/scripts/run-scenarios.ps1     # scenarios 1–8 and 10 → evidence/summary.txt
spikes/sbt-wiring/scripts/run-scenario9.ps1     # Scala 3.10.1 and the negative control
spikes/sbt-wiring/scripts/scenario5.ps1 -Mode none   # the A-4 failure of the 12.1 wiring; also -Mode analysis | stamp
spikes/sbt-wiring/scripts/run-timings.ps1       # evidence/timings.txt
```

Each script starts by shutting the spike's sbt server down and deleting `target/`, `project/target/`, `project/project/`, `.bsp/` and the spike-local action cache (`scripts/reset.ps1`), and restores the fixture to its baseline at the end. Logs, file snapshots (SHA-256 and mtime of every compiled and generated file) and diffs are written to `spikes/sbt-wiring/evidence/`.

Layout of the spike:

| Path | Content |
|---|---|
| `project/ReflectionPlugin.scala` | The wiring, as an AutoPlugin (section 3) |
| `build.sbt` | Projects `spi`, `generator`, `lib`, `app`, the synthetic `big`, and the stand-ins for what the real plugin would resolve itself |
| `spi/` | `spike.Marker`, the service interface (stand-in for `MetadataModule`) |
| `generator/` | Dummy generator, Scala 3.9.0, real mechanics: TASTy Inspector, deterministic output, owns and prunes its output directories |
| `lib/`, `app/` | Fixture: a value class `Meters`, `Track(name, length: Meters)`, superclass `Vehicle`, `Obsolete`, a trait, an object, a private class; `app.Car extends Vehicle`; a munit suite in `lib/src/test` |
| `scenarios/` | The file versions the scenario scripts swap in |
| `scripts/` | Scenario, timing and reset scripts |

## 3. The final wiring

### 3.1 Pipeline

```text
Compile / compile ──▶ Reflect / reflectionGenerate ──▶ Reflect / compile ──▶ Compile / packageBin / mappings
                       (cached in the sbt 2 action cache)                       │
Test / compile ─────▶ ReflectTest / reflectionGenerate ─▶ ReflectTest / compile ─▶ Test / packageBin / mappings
                                                                                │
           exportJars = true (sbt 2 default): packageInternal / packageBin JARs are built from these mappings
           ──▶ Compile and Test exported products, Runtime and Test classpaths, downstream projects
```

`Reflect / compile` is also triggered by `Compile / compile`, so a plain `compile` runs generation and the second pass and reports errors in generated code.

### 3.2 Code

The complete file is [`spikes/sbt-wiring/project/ReflectionPlugin.scala`](../../spikes/sbt-wiring/project/ReflectionPlugin.scala). The plugin object, unabridged:

```scala
object ReflectionPlugin extends AutoPlugin:
  override def requires = JvmPlugin
  override def trigger = noTrigger

  object autoImport:
    val Reflect = config("reflect").hide            // compiles what is generated for Compile
    val ReflectTest = config("reflect-test").hide   // compiles what is generated for Test
    val ReflectTool = config("reflect-tool").hide   // TASTy Inspector of the project's Scala version

    val reflectionGenerate =
      taskKey[Seq[HashedVirtualFileRef]]("Runs the generator; cached on its inputs. Returns the generated files.")
    // Inputs of reflectionGenerate. Each is computed by an uncached task; the cached task hashes the values.
    val reflectionClassDirectory = taskKey[HashedVirtualFileRef]("Content-hashed class directory of the base configuration.")
    val reflectionDependencyClasspath = taskKey[Seq[HashedVirtualFileRef]]("Dependency classpath of the base configuration.")
    val reflectionGeneratorClasspath = taskKey[Seq[HashedVirtualFileRef]]("Generator artifact(s), without the Scala compiler.")
    val reflectionToolClasspath = taskKey[Seq[HashedVirtualFileRef]]("scala3-tasty-inspector and its dependencies.")
    val reflectionInspectorVersion = settingKey[String]("Scala version of the TASTy Inspector; scalaVersion by default.")
    val reflectionModuleId = settingKey[String]("Module id of the generated metadata module.")
    val reflectionOutputLayout = settingKey[String]("Machine-independent ids of the output directories (part of the cache key).")
    // Not part of the cache key: absolute paths and the execution mode.
    @transient val reflectionSourceOutput = settingKey[File]("Directory owned by the generator for Scala sources.")
    @transient val reflectionResourceOutput = settingKey[File]("Directory owned by the generator for resources.")
    @transient val reflectionFork = settingKey[Boolean]("Run the generator in a forked JVM instead of a cached class loader.")
    val reflectionClassDirectoryTracking = settingKey[String]("analysis (default) | stamp | none")
  end autoImport

  import autoImport.*

  override def projectSettings: Seq[Setting[?]] =
    toolSettings ++ pass(Compile, Reflect) ++ pass(Test, ReflectTest) ++ Seq(
      reflectionFork := sys.env.get("SPIKE_FORK").contains("true"),
      reflectionClassDirectoryTracking := sys.env.getOrElse("SPIKE_TRACKING", "analysis"),
    )

  private def toolSettings: Seq[Setting[?]] = Seq(
    ivyConfigurations ++= Seq(Reflect, ReflectTest, ReflectTool),
    reflectionInspectorVersion := sys.env.getOrElse("SPIKE_INSPECTOR", scalaVersion.value),
    libraryDependencies += ("org.scala-lang" % "scala3-tasty-inspector_3" % reflectionInspectorVersion.value % ReflectTool),
    reflectionToolClasspath := Def.uncached {
      Classpaths.managedJars(ReflectTool, classpathTypes.value, update.value, fileConverter.value).map(_.data).toVector
    },
  )

  private def pass(base: Configuration, cfg: Configuration): Seq[Setting[?]] =
    inConfig(cfg)(Defaults.configSettings ++ passSettings(base)) ++ Seq(
      base / packageBin / mappings ++= (cfg / packageBin / mappings).value,
    )

  private def passSettings(base: Configuration): Seq[Setting[?]] = Seq(
    unmanagedSourceDirectories := Nil,
    unmanagedResourceDirectories := Nil,
    exportJars := false,
    bspEnabled := false,
    reflectionModuleId := (if base == Compile then name.value else s"${name.value}-${base.name}"),
    reflectionSourceOutput := sourceManaged.value,
    reflectionResourceOutput := resourceManaged.value,
    reflectionOutputLayout := {
      val c = fileConverter.value
      Seq(reflectionSourceOutput.value, reflectionResourceOutput.value).map(f => c.toVirtualFileRef(f.toPath).id).mkString(";")
    },
    reflectionClassDirectory := Def.uncached {
      val _ = (base / compile).value
      val c = fileConverter.value
      (c.toVirtualFile((base / classDirectory).value.toPath): HashedVirtualFileRef)
    },
    reflectionDependencyClasspath := Def.uncached((base / dependencyClasspath).value.map(_.data).toVector),
    reflectionGenerate := {
      val s = streams.value
      val c = fileConverter.value
      val classDir = reflectionClassDirectory.value
      val deps = reflectionDependencyClasspath.value
      val generator = reflectionGeneratorClasspath.value
      val tool = reflectionToolClasspath.value
      val moduleId = reflectionModuleId.value
      val layout = reflectionOutputLayout.value
      val srcOut = (reflectionSourceOutput.value: @scala.annotation.nowarn("msg=transient"))
      val resOut = (reflectionResourceOutput.value: @scala.annotation.nowarn("msg=transient"))
      val fork = (reflectionFork.value: @scala.annotation.nowarn("msg=transient"))
      val args = Vector(
        "--classes", c.toPath(classDir).toString,
        "--classpath", deps.map(c.toPath(_).toString).mkString(java.io.File.pathSeparator),
        "--sources-out", srcOut.toString,
        "--resources-out", resOut.toString,
        "--module-id", moduleId,
      )
      val runCp = (generator ++ tool).map(r => (c.toPath(r), r.contentHashStr))
      val t0 = System.nanoTime()
      val (mode, report) = GeneratorRunner.run(runCp, args, fork)
      val ms = (System.nanoTime() - t0) / 1000000
      s.log.info(s"reflectionGenerate[$moduleId]: $report in $ms ms ($mode, layout $layout)")
      if report.startsWith("error") then sys.error(s"reflection generator failed: $report")
      Def.declareOutputDirectory(c.toVirtualFile(srcOut.toPath))
      Def.declareOutputDirectory(c.toVirtualFile(resOut.toPath))
      (GeneratorRunner.listFiles(srcOut.toPath) ++ GeneratorRunner.listFiles(resOut.toPath))
        .map(p => (c.toVirtualFile(p): HashedVirtualFileRef))
    },
    sourceGenerators += Def.task {
      val c = fileConverter.value
      val dir = reflectionSourceOutput.value.toPath.toAbsolutePath.normalize
      reflectionGenerate.value.map(c.toPath(_).toAbsolutePath.normalize).filter(_.startsWith(dir)).map(_.toFile)
    }.taskValue,
    resourceGenerators += Def.task {
      val c = fileConverter.value
      val dir = reflectionResourceOutput.value.toPath.toAbsolutePath.normalize
      reflectionGenerate.value.map(c.toPath(_).toAbsolutePath.normalize).filter(_.startsWith(dir)).map(_.toFile)
    }.taskValue,
    dependencyClasspath := Def.uncached {
      val c = fileConverter.value
      val dir = reflectionClassDirectory.value
      val analysisFile = c.toVirtualFile((base / compileAnalysisFile).value.toPath)
      val stampRoot = target.value.toPath.resolve("reflect-classpath-stamp").resolve(configuration.value.name)
      val classDir: Seq[Attributed[HashedVirtualFileRef]] = reflectionClassDirectoryTracking.value match
        case "analysis" => Seq(Classpaths.analyzed(dir, analysisFile))
        case "stamp" =>
          val marker = ClasspathStamp.marker(stampRoot, dir.contentHashStr)
          Seq(Attributed.blank(dir), Attributed.blank(c.toVirtualFile(marker): HashedVirtualFileRef))
        case "none" => Seq(Attributed.blank(dir))
        case other => sys.error(s"reflectionClassDirectoryTracking: unknown mode $other")
      val baseDeps = (base / dependencyClasspath).value
      val own = internalDependencyClasspath.value ++ externalDependencyClasspath.value
      (classDir ++ baseDeps ++ own).distinctBy(_.data.id)
    },
    compile := Def.uncached(compile.triggeredBy(base / compile).value),
  )
end ReflectionPlugin
```

What a user writes, in [`build.sbt`](../../spikes/sbt-wiring/build.sbt):

```scala
lazy val reflected = Seq(
  scalaVersion := processedScala,   // 3.9.0, or 3.10.1 for scenario 9
  // The real plugin resolves its generator artifact; here it is the sibling project's jar.
  reflectionGeneratorClasspath := Def.uncached(Seq((generator / Compile / packageBin).value)),
)

lazy val lib = project
  .enablePlugins(ReflectionPlugin)
  .dependsOn(spi % "reflect->compile;runtime->compile")   // stands in for reflection-api % Reflect, reflection-runtime % Runtime
  .settings(reflected)
```

### 3.3 The parts, one by one

**Configurations.** `Reflect` and `ReflectTest` are hidden (`.hide`), extend nothing and get the complete compile machinery from `inConfig(cfg)(Defaults.configSettings)`: `compile`, `products`, `packageBin / mappings`, `sourceManaged`, `resourceManaged`, Zinc analysis and so on. They must be in `ivyConfigurations`, because `classpathConfiguration` and the inter-project classpath of a configuration are looked up in the `update` report. With that, a configuration mapping such as `spi % "reflect->compile"` puts `spi` on the `Reflect` classpath only; the real plugin will do the same with a library dependency on `reflection-api % Reflect`. Unmanaged source and resource directories are emptied, so the pass compiles generated sources only. Paths follow from the configuration name: `target/out/jvm/scala-<v>/<project>/src_managed/reflect`, `resource_managed/reflect`, `reflect-classes`, `reflect-zinc`.

**Tool configuration.** `ReflectTool` resolves `scala3-tasty-inspector_3` for `reflectionInspectorVersion`, which defaults to the project's `scalaVersion`. `Classpaths.managedJars(ReflectTool, …)` turns the update report into the class path. The generator artifact is compiled once against 3.9.0 with the inspector as a `Provided` dependency, so its JAR contains only its own classes and the Scala compiler comes entirely from `ReflectTool`.

**The cached task `reflectionGenerate`.** Defined with `:=`, which in sbt 2 creates a cached task unless the key or the body opts out (4.1). Its cache key is the hash of every `.value` it reads that is not `@transient`, plus a hash of the task's source text:

| Input | Key | Hashed as |
|---|---|---|
| Contents of the class directory | `reflectionClassDirectory` | `fileConverter.toVirtualFile(dir)` yields a `MappedDirectory` whose hash combines the hashes of all files below it |
| Dependency classpath | `reflectionDependencyClasspath` | `HashedVirtualFileRef` per entry (id and content hash); with `exportJars` the upstream modules are JARs |
| Generator | `reflectionGeneratorClasspath`, `reflectionToolClasspath` | content hashes of the generator JAR and of every inspector JAR |
| Settings | `reflectionModuleId`, `reflectionOutputLayout` | strings; the layout uses `${OUT}/…` ids, so the key is machine-independent |
| Not hashed | `streams`, `fileConverter`, `reflectionSourceOutput`, `reflectionResourceOutput`, `reflectionFork` | `@transient`; the warning sbt prints for transient inputs is silenced with `@nowarn("msg=transient")` |

The inputs are produced by small uncached tasks (`Def.uncached`), which is the general pattern: anything that reads the file system to compute a value must be uncached, or the cache would return a stale value for an unchanged key. Outputs are declared with `Def.declareOutputDirectory` for both output directories; the task returns the generated files as `Seq[HashedVirtualFileRef]` (sbt 2 refuses `File` or `Path` results of cached tasks at compile time). On a cache hit sbt restores both directories from the cache and returns the stored list; the generator does not run.

**Source and resource generators.** `sourceGenerators` and `resourceGenerators` are still `Seq[Task[Seq[File]]]` in sbt 2. Two uncached `Def.task` wrappers split the result of `reflectionGenerate` by output directory. Generated resources must lie under `managedResourceDirectories` (sbt 2 checks this), hence `resourceManaged` of the pass. sbt 2 does not copy resources into the class directory: `products` is the class directory plus the resource directories, which is why the services file reaches the JAR without a copy step.

**Classpath of the pass.** Class directory of the base configuration, the base configuration's `dependencyClasspath`, and what is mapped into the pass itself. Never `base / exportedProducts` or `base / fullClasspath`: with `exportJars` those are the JAR, which contains the products of this pass, a cycle. The class directory entry carries the base configuration's Zinc analysis (`Classpaths.analyzed`). This is the point where the proposal of 12.1 had to change; section 4.8 explains why, and section 5 shows the three variants.

**Packaging.** `base / packageBin / mappings ++= (cfg / packageBin / mappings).value` is the only hook needed. In sbt 2 with `exportJars := true` (the default, verified: `show lib/exportJars` → `true`), `Compile` and `Test` export `packageInternal` (`lib_3.jar`, no version, so a version bump does not invalidate caches) and `Runtime` exports the versioned `packageBin` (`lib_3-0.1.0-SNAPSHOT.jar`). Both are built from `packageBin / mappings`. Verified classpaths (`evidence/classpaths.log`):

```text
lib / Reflect / dependencyClasspath   lib/classes (carries the Compile analysis; `show` does not print attributes),
                                      scala3-library_3-3.9.0.jar, scala-library.jar, spi/spi_3.jar
lib / Compile / exportedProducts      lib/lib_3.jar
lib / Runtime / fullClasspath         lib/lib_3-0.1.0-SNAPSHOT.jar, spi/spi_3-0.1.0-SNAPSHOT.jar, scala3-library, scala-library
lib / Test / fullClasspath            lib/lib_3-tests.jar, spi/spi_3.jar, lib/lib_3.jar, scala3-library, scala-library, munit and its dependencies
app / Runtime / fullClasspath         app/app_3-0.1.0-SNAPSHOT.jar, lib/lib_3-0.1.0-SNAPSHOT.jar, spi/spi_3-0.1.0-SNAPSHOT.jar, scala3-library, scala-library
lib / Reflect / products              lib/reflect-classes, lib/resource_managed/reflect
```

With `exportJars := false` the mappings alone would not reach the classpaths; `Compile / exportedProducts` would also need the `Reflect` products. That variant was not wired or tested (section 8).

**`compile` triggers the pass.** `cfg / compile := (cfg / compile).triggeredBy(base / compile)`: `sbt compile` runs generation and the second pass, as 12.1 draws it. Without it, generation happens only when something needs the JAR (`package`, `run`, `test`, a downstream compile).

**Generator runner** (`GeneratorRunner` in the same file). In-process by default: a `URLClassLoader` over the generator JAR and the inspector JARs, parent = platform class loader, so nothing of the metabuild's Scala leaks in; cached in the sbt server, keyed by the content hashes of those JARs, at most four loaders kept. The JARs are first copied to a content-addressed directory under `java.io.tmpdir`, because an open `URLClassLoader` locks its JARs on Windows and would block rebuilding the generator JAR and `clean`. The generator is called through its static `run(String[]): String`, so it never calls `System.exit` inside sbt. Forked alternative (`reflectionFork`, environment `SPIKE_FORK=true` in the spike): `java @argfile -cp … spike.generator.Main …`, with a Java argument file because of the Windows command-line limit.

**Generator** ([`generator/src/main/scala/spike/generator/Main.scala`](../../spikes/sbt-wiring/generator/src/main/scala/spike/generator/Main.scala)). Command-line contract `--classes --classpath --sources-out --resources-out --module-id`. Enumerates `.tasty` files, `TastyInspector.inspectAllTastyFiles(tastyFiles, Nil, classDir :: classpath)`, a `TreeAccumulator` that collects `ClassDef` symbols and does not descend into `DefDef` and `ValDef`, keeps public top-level classes and traits that are not `Synthetic` or `Module`, and lists their public fields with `fieldMembers` (inherited ones included, which scenario 6 needs). It writes `<pkg>/<X>$$Reflection.scala` per class, `spike/generated/<module>/Module.scala` and `META-INF/services/spike.Marker`: sorted, `\n`, UTF-8, no timestamps, no absolute paths. It rewrites a file only when its bytes differ, deletes a file before writing it (a file restored from the action cache can be a link into the cache), prunes files and empty directories it did not generate, and emits nothing for a module without classes.

## 4. What we learned about sbt 2.1

### 4.1 Declaring a cached task

* `key := { … }` on a task key creates a **cached** task. `Def.task { … }` and `Def.uncachedTask` create uncached ones, `Def.cachedTask { … }` a cached one; `key := Def.uncached(…)` opts a definition out. A key can opt out for good with `@cacheLevel(include = Array.empty)` on its `val`; `@transient` on a key's `val` excludes that key from the cache key of every task that reads it (`streams`, `state`, `fileConverter`, `target`, `classDirectory`, `sources` and many more are marked like this in `Keys`).
* Every `.value` read in a cached task is an input and needs a `HashWriter`, the result needs a `JsonFormat` and a `ClassTag`. `import sbt.util.CacheImplicits.given` provides them for `HashedVirtualFileRef`, `VirtualFile`, collections and strings. A `File` or `Path` **result** is a compile error with a clear message; a `File` **input** is accepted and hashed as path plus content hash (machine-dependent, so avoid it).
* The cache key also contains a hash of the task body's source text: editing the task invalidates it.
* Wrong result: a cached task that reads the file system directly (instead of through a hashed input) returns stale results for an unchanged key. Inputs that come from the file system must be computed by uncached tasks.

### 4.2 Declared outputs

* `Def.declareOutput(vf: VirtualFile)` for files, `Def.declareOutputDirectory(ref: VirtualFileRef)` for directories. Both must appear syntactically in the cached task's body (the macro rewrites them). A declared directory is packed into `<dir>.sbtdir.zip` next to it, with a manifest of file hashes, and stored in the content-addressed store.
* On a hit the zip is unpacked with **sync semantics**: missing files are restored, changed ones replaced, files not in the manifest deleted.
* Outputs must lie below `rootOutputDirectory` (`target/out` of the build); otherwise the task runs but is not cached ("Cannot cache task because its output files are outside the output directory").
* Restored files are symbolic links into the store where the OS allows it. On this machine (Windows without Developer Mode) sbt falls back to copies. Any code that rewrites an output in place must delete it first, or it would write through the link into the cache.
* The local action cache is global by default (`%LOCALAPPDATA%\sbt\v2` on Windows; `SBT_LOCAL_CACHE`, `-Dsbt.global.localcache`). A fresh checkout therefore gets cache hits from earlier builds of the same inputs. `clean` marks the project's scopes so that the next command runs the tasks again instead of restoring them (`ActionCache.invalidateScope`).

### 4.3 Converting between virtual files and paths

* `fileConverter.value` (`@transient`) is a `MappedFileConverter` with roots such as `${OUT}`, `${BASE}`, `${CSR_CACHE}`, `${SBT_BOOT}`.
* `toPath(ref)` resolves any `VirtualFileRef`, including refs deserialised from the cache. `toVirtualFile(path)` returns a content-hashed `VirtualFile`; for a directory it returns a `MappedDirectory` whose hash combines all files below it, so it is usable as a "directory contents" input. `toVirtualFileRef(path).id` gives the portable `${OUT}/…` form.
* `HashedVirtualFileRef.contentHashStr` is a SHA-256; classpath entries are `Attributed[HashedVirtualFileRef]` (`.data`, `Attributed.blank`, `Classpaths.analyzed(ref, analysisFile)`, which stores the analysis file's id under `Keys.analysis`).

### 4.4 Source generators and custom configurations

* `sourceGenerators` and `resourceGenerators` keep their sbt 1 type and work in a custom configuration. `managedSources` stamps the generated files by content hash, and `managedResources` fails if a generated resource is outside `managedResourceDirectories`.
* `inConfig(C)(Defaults.configSettings)` is enough to get a working compile configuration; `C` must be in `ivyConfigurations`. A configuration that extends nothing does not see `Compile`; its classpath has to be set explicitly.
* `triggeredBy` works across configurations and is the way to make `compile` run the pass without a task cycle.
* sbt's own compile is a cached task: on a hit it restores the class directory and the analysis from the action cache. This also applies to `Reflect / compile` (section 4.8 on what that means for correctness).

### 4.5 Packaging and classpaths

* `exportJars` is `true` by default. `Compile`/`Test` export `packageInternal` (unversioned JAR), `Runtime` exports `packageBin`; both read `packageBin / mappings`. Downstream projects compile and run against JARs.
* `run` forks by default ("running (fork) spike.app.Main").

### 4.6 Generator isolation

`ServiceLoader`, TASTy Inspector and the compiler work inside a `URLClassLoader` whose parent is the platform class loader, called from an sbt 2 task. The loader stays warm in the server between commands. Since the metabuild runs on its own Scala 3 version, the isolation is required, not optional.

### 4.7 Windows

* `sbt --client` from Git Bash fails to start the server ("Cannot run program "C:/Program Files"") and fails to connect to a running one, with launcher 2.1.1 and still with launcher 2.1.2; from PowerShell it works. The scripts are therefore PowerShell.
* If the build definition does not compile, the thin client prints the error and then waits for the full server start timeout ("sbt server did not start within 300 seconds") before it gives up.
* On every command after the first, the action cache fails to re-sync `spi_3.jar` and `lib_3.jar` ("Der Prozess kann nicht auf die Datei zugreifen …", visible with `debug`; summarised as "N errors" in the `[success]` line). The JARs are held open by the server. sbt then re-runs the packaging tasks ("onsite") instead of restoring them; the JARs are byte-identical, so nothing downstream is invalidated. It also happens for `spi`, which does not use the plugin: it is an sbt 2.1.2 behaviour on Windows, not one of the wiring.

### 4.8 Zinc and the class directory of the base configuration

This is the finding behind A-4. Zinc (`zinc_3` 2.1.1, used by sbt 2.1.2):

1. `ClasspathCache.hashClasspath` hashes a **directory** on the classpath as a constant (`FileHash.of(file, 42)`). Changes inside the directory do not change Zinc's classpath hash.
2. `IncrementalCommon.isLibraryModified` compares the stamps of library class files only when the classpath hash changed. If it did not, a library class counts as changed only if it belongs to an analysis known to the lookup.
3. A directory entry without an analysis attribute therefore is never re-checked. Generated code compiled against `lib/classes` keeps its old bytecode when only the bytecode of a referenced class changes: scenario 5 with `none` logs `[inv] no changes` for `lib / Reflect` and fails at run time.

With `Classpaths.analyzed(dir, compileAnalysisFile)` sbt's `compileIncSetup` gives Zinc the base configuration's analysis for that entry. Zinc records the dependencies of generated code on `lib` classes as **external** dependencies and compares their APIs: `External API change: spike.lib.Meters: modified names …, Meters, …` invalidates `Track$$Reflection`, `Meters$$Reflection` and `Module`, because their used names include `Meters`. This is the mechanism every sbt multi-project build relies on, now applied between two configurations of one project.

The alternative `stamp` also works: an empty marker directory named after the class directory's content hash changes Zinc's classpath hash whenever the directory changes, and Zinc then compares the hash of every class file the generated code depends on (`Invalidating '…/Track.class' because … (farm(af83…)) != … (farm(62ae…))`). It recompiles on any bytecode change of a referenced class, body changes included, and it relies on an implementation detail of Zinc. `analysis` is the recommended mode.

Related observation: in the failing run, sbt cached the stale output of `lib / Reflect / compile` under the input key of that state; reverting `Meters` brought back an earlier key and the correct earlier output. sbt 2 caching makes any incremental-compilation error persistent and, with a remote cache, shareable. Correct invalidation is therefore more important under sbt 2 than under sbt 1, where a `clean` always repaired it.

### 4.9 Unverified

BSP still announces `lib-reflect` compile tasks in its notifications (`build/taskStart … #lib/Reflect`) even with `Reflect / bspEnabled := false`. Whether IDEs import the hidden configurations as build targets was not tested (A-11).

## 5. Scenarios

Final wiring, tracking mode `analysis`, run by `scripts/run-scenarios.ps1` and `scripts/run-scenario9.ps1` from a clean state. "Evidence" names files in `spikes/sbt-wiring/evidence/`.

| # | Scenario | Result | Evidence |
|---|---|---|---|
| 1 | Clean build; `app/run` lists the providers of `lib` and `app` | **Pass.** `providers: app, lib`; `Track via lib: length=12.5m, name=ring`; `Car via app: brand=acme, color=red` | `s1-clean-build.log` |
| 2 | No-op `compile` and `app/run` | **Pass.** No `reflectionGenerate` line, no `compiling` line; all 47 compiled and generated files unchanged in content and mtime | `s2-noop-compile.log`, `s2-noop-run.log`, `s2-diff.txt` |
| 3 | Add a class to `lib` | **Pass.** `reflectionGenerate[lib]: classes=6 written=2 unchanged=6`; diff: `Added.class`, `Added$$Reflection.scala`, `Added$$Reflection.class` added, `Module` changed, 44 files unchanged; `app` lists `spike.lib.Added`. `app`'s generator re-ran (lib JAR changed) and wrote nothing; `app` compiled nothing | `s3-add-class.log`, `s3-diff.txt` |
| 4 | Delete a class | **Pass.** `deleted=1`; `Obsolete.class`, `Obsolete$$Reflection.scala`, `Obsolete$$Reflection.class` removed, `Module.scala` changed; no `Obsolete` in the listing or in the JAR | `s4-delete-class.log`, `s4-diff.txt` |
| 5 | Value class becomes an ordinary class: same text, different bytecode (A-4) | **Pass with `analysis`** (and with `stamp`). `reflectionGenerate[lib]: … written=0`; no generated source changed; `Track$$Reflection.class`, `Meters$$Reflection.class`, `Module.class` recompiled; `Track$$Reflection` now calls `spike/lib/Track.length:()Lspike/lib/Meters;`; `app/run` prints `length=12.5m`. **Fails with `none` (12.1 as written):** `[inv] no changes` for `lib/Reflect`, `NoSuchMethodError: 'double spike.lib.Track.length()'` | `s5-*.log`, `s5-diff.txt`, `s5-bytecode.txt`; `s5-none-*`, `s5-analysis-*`, `s5-stamp-*` |
| 6 | Upstream change: member added to the `lib` superclass | **Pass.** `reflectionGenerate[app]: classes=1 written=1`; `Car$$Reflection.scala` changed; `app/run` prints `brand=acme, color=red, wheels=4` | `s6-upstream-change.log`, `s6-diff.txt` |
| 7 | `lib/package` | **Pass.** `lib_3-0.1.0-SNAPSHOT.jar` contains six generated classes with their TASTy, and `META-INF/services/spike.Marker` = `spike.generated.lib.Module` | `s7-jar-contents.txt` |
| 8 | Regeneration after `clean` is byte-identical | **Pass.** After `clean` the generator ran again (`written=7`) and its output is identical to before (SHA-256). Also after a full reset with an empty action cache and a new server: generated files **and** all class files identical | `s8-compare.txt`, `snap-s8-*.txt` |
| 9 | `lib`, `app` on 3.10.1, generator compiled with 3.9.0 (A-6) | **Pass.** `ReflectTool` resolved `scala3-tasty-inspector_3/3.10.1`; `lib` TASTy 28.10, generator TASTy 28.9; `app/run` and `lib/test` pass. Negative control: with the 3.9.0 inspector the generator fails with `UnpickleException: Forward incompatible TASTy file has version 28.10 … expected stable TASTy from 28.0 to 28.9` | `s9-scala-3.10.1.log`, `s9-tasty-versions.txt`, `s9-negative-inspector-3.9.0.log` |
| 10 | Same wiring for test classes (`ReflectTest`) | **Pass.** `reflectionGenerate[lib-test]: classes=2`; munit suite finds `lib` and `lib-test` through `ServiceLoader` and reads a field of a test-only class through generated code | `s10-test.log` |

Scenario 5 per tracking mode (`scripts/scenario5.ps1 -Mode …`, each from a clean state):

| Mode | Zinc decision for `lib / Reflect` | `app/run` |
|---|---|---|
| `none` (12.1 as written) | `[inv] no changes` | `NoSuchMethodError: 'double spike.lib.Track.length()'` |
| `analysis` (recommended) | `External API change: spike.lib.Meters …` → 3 classes invalidated | correct |
| `stamp` | `Invalidating …/Track.class`, `…/Meters.class` (farm hash differs) → 3 sources | correct |

## 6. Timings

Measured by `scripts/run-timings.ps1` (raw lines in `evidence/timings.txt`, logs `evidence/t-*.log`) on a 28-thread desktop. "Generator" is the time of the generator call as logged by `reflectionGenerate`; "scalac" is Zinc's own "Scala compilation took" figure (debug log); "wall" is the thin client's wall time for the whole command, including sbt's own overhead. The `big` commands ran with debug logging to capture the scalac figures, which inflates their wall times. An IntelliJ BSP import of the root build ran on the same machine at the time, so identical steps vary by up to 2× (compare the two cold builds of `big`). Treat the numbers as indicative.

**Fixture** (`lib` 5 classes, `app` 1 class):

| Step | Generator in cached class loader | Generator forked |
|---|---|---|
| First build after server start | lib 1,308 ms (new loader), app 401 ms; wall 25.3 s | lib 1,181 ms, app 1,237 ms; wall 31.0 s |
| Add a class | lib 147 ms, app 239 ms; wall 4.6 s | lib 1,329 ms, app 1,509 ms; wall 5.6 s |
| Revert it (inputs seen before: cache hit, no generator, no compiler) | wall 4.8 s | wall 5.0 s |
| `clean` + build | lib 108 ms, app 193 ms; wall 4.4 s | lib 1,067 ms, app 1,153 ms; wall 5.5 s |

Across all scenario runs the in-process generator took 0.8–3.7 s on the first call after a server start (class loading of the compiler) and 70–350 ms afterwards. A forked generator pays 1.1–1.5 s on every call.

**Synthetic module `big`** (1,000 classes with three or four fields each, in ten packages):

| Step | Generator | scalac Compile / Reflect | Files compiled Compile / Reflect | Wall |
|---|---|---|---|---|
| First build, loader | 4,780 ms (new loader) | 11.5 s / 6.4 s | 1,000 / 1,001 | 32.7 s |
| First build, forked | 3,269 ms | 6.3 s / 5.2 s | 1,000 / 1,001 | 20.6 s |
| No-op, loader / forked | — | — | — | 5.8 s / 2.9 s |
| `clean` + build, loader | 2,380 ms | 5.1 s / 7.7 s | 1,000 / 1,001 | 24.5 s |
| `clean` + build, forked | 3,152 ms | 3.1 s / 3.5 s | 1,000 / 1,001 | 14.3 s |
| Add a field to one class, loader | 3,171 ms (1,000 classes read, 1 file written) | 0.24 s / 0.23 s | 1 / 1 | 10.9 s |
| Add a field to one class, forked | 2,890 ms | 0.13 s / 0.16 s | 1 / 1 | 5.7 s |
| Revert it (cache hit), loader / forked | — | — | — | 14.4 s / 5.9 s |

What the numbers say:

* **The second pass costs about as much as the first** on a full build of this module: the generated files are about as many and as small as the classes. Real generated code is larger than these classes, so the ratio will be worse; R1 stays open for phase 3 with realistic generated code.
* **An incremental edit is dominated by whole-module extraction.** One changed class costs 0.3–0.5 s of compilation in both passes, but 2.9–3.2 s of generator time, about 3 ms per class, because the generator re-reads every TASTy file of the module. This is the measurement Q-13 (partial extraction) asked for, and A-5 can be judged from it: acceptable at 1,000 classes, linear beyond.
* **Fork or class loader**: at 1,000 classes the difference disappears in the extraction time; on small modules the cached class loader is 5–10 times faster per call. In-process with a cached loader is the better default; forking remains the option for a different JDK.
* **sbt's own overhead is visible**: a no-op on `big` takes 3–6 s (hashing two class directories of 1,000 files each is part of it), and restoring 1,000-file directories from the action cache takes 6–14 s on this machine, where outputs are copied rather than linked.

## 7. Assumptions

**A-3 — A hidden sbt configuration with a cached generator task integrates with sbt 2.1 packaging and classpaths: confirmed.** Scenarios 1–4, 6, 7 and 10. The pieces 12.1 names all exist in sbt 2.1.2 and compose: a custom configuration with `Defaults.configSettings`, source and resource generators, a cached task with declared output directories, `packageBin / mappings` reaching every classpath through `exportJars`. Phase 3 still has to cover `exportJars := false`, BSP and IDE import, and publishing.

**A-4 — Zinc's dependency tracking between the configurations catches changes that alter generated bytecode but not generated text: refuted for the wiring of 12.1 as written; confirmed with the amended wiring for the tested change.** With a plain class directory on the `Reflect` classpath, Zinc never looks at it again (section 4.8) and scenario 5 fails at run time. With the base configuration's analysis attached to that entry, Zinc's ordinary inter-project tracking applies and scenario 5 passes. The amended statement is: "the class directory of the base configuration is put on the pass's classpath together with its Zinc analysis; Zinc's inter-project API tracking then catches such changes". Only the value-class change was tested; the other cases of 14.3 (type aliases, overloads, superclass members) remain for phase 3, now against the amended wiring. R8 stays: the fallback "embed erased signatures in the generated text" would also cover the `none` wiring, at the cost of larger text.

**A-6 — The generator compiled against Scala 3.9 runs unchanged on the inspector of later Scala versions: confirmed for 3.10.1** and for the API the spike generator uses (`TastyInspector.inspectAllTastyFiles`, `TreeAccumulator`, `ClassDef`, `Flags`, `Symbol.fieldMembers`, `primaryConstructor.paramSymss`, `privateWithin`, `fullName`). The real generator uses much more of `Quotes`, so CI on Scala Next stays necessary (as 12.3 says). The negative control shows that running on the project's inspector is not an optimisation but a requirement.

## 8. Recommendation for the real plugin

1. **Take the wiring of section 3 into `project/` of AP0 as it is, in `analysis` mode**, and drop the `none` and `stamp` branches once the AP0 report has recorded them. Amend ARCHITECTURE 12.1: the pass's classpath entry for the class directory carries the Zinc analysis of the base configuration.
2. **Keep one function per pass** (`pass(base, cfg)`), used for `Compile`/`Reflect` and `Test`/`ReflectTest`; module ids `<name>` and `<name>-test`.
3. **Run the generator in-process in a cached class loader** isolated from sbt (platform loader parent, JARs copied to a content-addressed directory), and keep forking as an option for a JDK other than sbt's.
4. **Resolve the inspector through a hidden tool configuration** for the project's `scalaVersion`; never use the metabuild's compiler.
5. **Keep the task's inputs explicit and uncached, the task itself cached**, with outputs declared as directories and returned as `HashedVirtualFileRef`s. Make the generator delete before it writes and prune what it did not generate.
6. **Wire `compile` to trigger the pass** (`triggeredBy`), so errors in generated code surface on `compile`.
7. **Do not take the fallback of 12.1.** It is not needed, and it would give up Zinc's incremental compilation of generated code.
8. For phase 3: `exportJars := false`, BSP/IDE import (A-11), a remote cache, merging of user-provided `META-INF/services` entries, and the rest of the 14.3 scenarios against the amended wiring.

## 9. Open issues

* **`exportJars := false`** is not wired: the mappings do not reach a directory-based classpath. The plugin would add the pass's products to `exportedProducts` (and the `NoTracking`/`IfMissing`/`Versioned` variants) when `exportJars` is off.
* **BSP and IDEs** (A-11): not tested; the hidden configurations still show up in BSP task notifications. IntelliJ IDEA already imports the root build of the repository through BSP (the spike is a separate build and is not imported), so piece 4 can check A-11 there once the wiring has moved into the root build: which targets IntelliJ shows for `Reflect`/`ReflectTest`, and whether an IntelliJ build runs the generator.
* **Windows JAR locking in sbt 2.1.2** (4.7): every command re-runs some packaging tasks. Worth an upstream report with a minimal build.
* **Generator errors**: an exception inside the generator (for example the TASTy version error of the negative control) surfaces as `InvocationTargetException` with a stack trace. The runner should unwrap it and report the generator's message with the module and file.
* **Whole-module work per change**: any change to the class directory or to the dependency classpath re-runs the generator over the whole module, and hashing the class directory reads every file of it on each command (`MappedDirectory`). Section 6 has the numbers; `compileIncremental`'s packed class-directory hash, which sbt already computes, is a cheaper input. Partial extraction is Q-13.
* **Service file collisions**: if a module ships its own `META-INF/services/<MetadataModule>` in `Compile` resources, the two mappings collide in the JAR. Not tested.
* **Cache poisoning** (4.8): with correct invalidation not a concern, but a remote cache would distribute any stale output. Keep scenario 5 in the plugin's scripted tests.
* **Generated TASTy in the JAR**: the `$$Reflection` classes' TASTy files are packaged. Harmless for the generator (it reads only its own module's class directory), but visible to IDEs and to tools that scan TASTy in dependencies.
* **Class loader cache** lives in `java.io.tmpdir/anjunar-reflection-spike/loaders` and is never cleaned up.
* **sbt 1.x** (Q-3): not tried. The caching keys of section 4.1 do not exist there, so a cross-built plugin needs a second implementation of `reflectionGenerate` (sbt 1 `FileFunction.cached` or `Tracked`).
