# AP0-R pre-study: Scala semantics from TASTy, execution through Java reflection

Throwaway spike behind `docs/ap0r/prestudy.md` (variant B). Standalone: scala-cli and plain JDK tools, no dependency on
the repository's `reflection-*` modules, nothing published. Windows, PowerShell, Oracle GraalVM 25.3.4.1 as `JAVA_HOME`
with `native-image` on the `PATH`, scala-cli 1.16.0, Scala 3.9.0.

| Directory | Content |
|---|---|
| `fixture/` | The corpus of Part 1 and the domain of Part 2 (package `fx`), one scala-cli module |
| `fixture2/` | The second module of Part 2, point 8 (package `fy`) |
| `generator/` | TASTy Inspector generator (public `Quotes` API): derives a JVM reference per member, runs the verifier, writes the metadata resources, the module index, `reachability-metadata.json` and the mapping matrix |
| `verifier/Verify.java` | Checks every reference against the class files with `java.lang.classfile` (Java, because Scala 3.9.0 crashes on that API, docs/ap0/runtime-half.md 5.6) |
| `runtime/rt.scala` | Minimal runtime: resolves members only from the metadata (`Class.forName`, `getDeclaredMethod`/`Constructor`/`Field`), caches them, validates arguments, adapts value classes and `Unit` |
| `conformance/Main.scala` | The conformance program of Part 2, identical result lines on JVM and native image |
| `conformance/ProxyMain.scala` | Point 9 in isolation, for the registration ablation |
| `bench/Bench.java` | Part 3, cost per call |
| `sizeapp/`, `synthetic/` | Part 3, executable size with the synthetic module of `scripts/GenerateSynthetic.java` |
| `build.ps1`, `ablate.ps1`, `size.ps1` | The commands below |

Everything is written to `out/` (ignored by git); the evidence copied from there is in `docs/ap0r/evidence/`.

## Reproduce

From PowerShell in this directory:

```powershell
.\build.ps1 generate   # compile fixture and fixture2, generator + verifier, three JARs
.\build.ps1 jvm        # conformance on HotSpot -> out\jvm.txt
.\build.ps1 native     # conformance image with --exact-reachability-metadata -> out\native.txt
.\build.ps1 compare    # result lines of JVM and native image (lines starting with # are diagnostics)
.\ablate.ps1           # point 8 class-path order and point 9 registration ablation -> out\ablate\<variant>\
.\size.ps1             # Part 3: synthetic module, generator on 1,103 classes, four size images -> out\size\
```

Part 3 per-call numbers (`bench`):

```powershell
scala-cli compile bench runtime --server=false --jar out/jars/fixture.jar
$cp = (scala-cli compile bench runtime --server=false --jar out/jars/fixture.jar --print-class-path | Select-Object -Last 1).Trim()
java -cp $cp bench.Bench
java -cp $cp bench.Bench first
native-image -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -cp $cp bench.Bench -o out/bench/bench
out\bench\bench.exe
out\bench\bench.exe first
```

From Git Bash the same works with `scala-cli.bat` and `--server=false`; `native-image` is `native-image.cmd` there.

## Generator command line

```text
generate <module-id> <classes-dir> <resources-out> <report-out> <Verify.java>
         [--index <resource>] [--json-dir <dir>] [--no-registrations] [--no-resources] [--no-class-resources]
         [--no-proxy-shapes] [--omit-members-of <prefix>]
```

The last two exist only for the ablation of Part 2, point 9.
