# Reading a Scala.js module's TASTy under `-scalajs` (ADR-030, 1.0.1)

Found by Scala EE UI (its UI8, cross-repository request XR-UI10): the generator could not read a Scala.js module that
calls `js.JSON.stringify`. The owner approved the change in this repository on 2026-12-07. Not pushed.

Markers as in `scalajs-core.md`: **[V]** verified in this work, with the evidence named; **[D]** from documentation or
the compiler's sources; **[A]** assumed, not tested. Evidence is in `scalajs-tasty-evidence/` (user paths replaced by
`<home>`, `<temp>`).

Toolchain: Windows 11, JDK 25.0.4.1, sbt 2.1.2, Scala 3.9.0, Scala.js 1.23.0, Node.js 26.

## 1. The failure

The site of Scala EE UI compiles, then `reflectionGenerate` stops on one of its files:

```
undefined: scala.scalajs.js.JSON.stringify # -1: TermRef(TermRef(TermRef(ThisType(TypeRef(NoPrefix,module class scalajs)),object js),object JSON),stringify) at readTasty
error R111 app/AppHead.tasty: the classes of this TASTy file of the module are not described: the TASTy inspector cannot read it
```

R111's text suggests a stale file (R20). A clean build does not help: the file is not stale.

## 2. The cause

A Scala.js module is compiled with `-scalajs`. Under that option Scala 3 reads Scala 2's pseudo-union `js.|[A, B]`
as the union `A | B` and erases it as Scala 2 does (`Scala2Unpickler`, the branch on `ctx.settings.scalajs`) **[D]**.
`scalajs-library` is compiled by Scala 2, and `js.JSON.stringify`'s parameter `space: Int | String` is such a
pseudo-union, so the reference to it in the module's TASTy carries the signature the compiler computed under
`-scalajs`. The generator read the file through `TastyInspector.inspectAllTastyFiles`, which runs `-from-tasty` without
`-scalajs`: `js.|` stays a class, the overload's signature differs, and the reference cannot be resolved **[V]**.

Every TASTy file of a Scala.js module that references a Scala 2 member whose signature holds a pseudo-union is
affected; in `scalajs-library` that is `JSON.stringify`, `Promise#then` (section 7) and the other facades with `|`
or `js.UndefOr` parameters **[A]** for the others. JVM and Scala Native modules are not: their compiler runs without
the option.

Proof (`scalajs-tasty-evidence/from-tasty.txt`) **[V]**: the compiler of Scala 3.9.0 reads the site's `AppHead.tasty`
with `-from-tasty` and the site's class path, stopping after `readTasty`: one error without `-scalajs`, none with it.
Scala EE UI's probe (`docs/ui8/evidence/xr-ui10` there) shows the same on three small objects: a call of
`js.JSON.parse` reads either way, the two calls of `js.JSON.stringify` only under `-scalajs`.

## 3. The fix

The generator reads a module as its compiler wrote it (`Inspection`, called by `Generator.inspect`):

* On the JVM and on Scala Native nothing changes: the public `TastyInspector.inspectAllTastyFiles`, as before.
* On Scala.js (`--platform js`, which the plugin has passed since the Scala.js core for R112) the generator runs the
  TASTy inspector's own driver with `-scalajs` added. `TastyInspector` takes no compiler options, so `Inspection`
  holds a copy of that driver: `-from-tasty` reading, then one phase that hands the compilation units to the
  inspector, the same phases, settings and class path as `scala.tasty.inspector.TastyInspector` of Scala 3.9.0, whose
  source is the same in 3.10.1 **[V]** (compared from the sources JARs).

The generated code does not change: the same model, the same output. `--platform` keeps its meaning, "the platform the
module is compiled for"; it now also chooses how the module is read.

## 4. What it costs: compiler internals on Scala.js

ADR-002 and 4.3 say the generator uses two public compiler entry points, `TastyInspector` and `Quotes`, and no compiler
internals. The copied driver uses internal classes of `dotty.tools.dotc` (`Driver`, `TASTYCompiler`, `ReadTasty`,
`TASTYRun`, `QuotesCache`, `QuotesImpl`), which carry no compatibility promise across minor releases. The exception is
kept narrow (ADR-030):

* only Scala.js modules take that path; the JVM and Scala Native keep the public one;
* the driver is the inspector's own, unchanged but for its arguments, so it changes when the inspector's does, and a
  Scala version whose inspector differs shows in the scripted test `reflection/scalajs`, which CI runs with Scala 3.9.0
  and, in `scala-next`, with 3.10.1 **[D]** (14.1);
* the generator is compiled against 3.9.0 and runs on the inspector of the module's Scala version (12.1): a later
  compiler that changed one of those classes would fail the Scala.js path with a linkage error, not silently.

The way out is upstream: an overload of `inspectAllTastyFiles` that takes compiler options. The draft of that issue,
for the owner to file, is section 6. Once a Scala version has it, `Inspection` calls it there and the copy goes.

## 5. Verification

| Check | Result |
|---|---|
| `scalaEeReflectionCompiler/compile` | compiles |
| Scripted test `reflection/scalajs` with the new regression (`app.Main` calls `js.JSON.stringify`, the linked program prints `json: [12,4]`), generator without the fix | fails with R111 on `app/Main.tasty` (`scalajs-tasty-evidence/scripted-red.txt`) |
| The same with the fix | passes: compile, both linkers, Node.js prints `json: [12,4]` (`scalajs-tasty-evidence/scripted-green.txt`, part 2) |
| `sbtScalaEeReflection/scripted`, all twelve tests, with the fix | eleven pass; `reflection/scalanative` failed before the generator ran, because that shell had no clang (part 1) |
| `reflection/scalanative` again with `LLVM_BIN` set | passes: the Native platform reads TASTy through the public `TastyInspector` as before (part 3) |
| From-tasty check of the cause: `dotc -from-tasty` on the site's `AppHead.tasty`, without and with `-scalajs` | without: the same `undefined: ... at readTasty`; with: no error (`scalajs-tasty-evidence/from-tasty.txt`) |
| Scala EE UI's site against the `1.0.1-SNAPSHOT` in `~/.ivy2/local` | `reflectionGenerate` reads every file, the site links, and its server answers every route with 200 (scala-ee-ui, `docs/ui8/report.md`) |
| `scripts/verify-compatibility.ps1`, 1.0.1-SNAPSHOT against the tag v1.0.0 (2026-12-08) | MiMa and TASTy-MiMa pass for the api, the test kit and the plugin, on the JVM and on Scala.js: the fix changes no API (`scalajs-tasty-evidence/compatibility-1.0.1.txt`) |
| `scripts/verify-abi-compat.ps1` with `-Abi4Commit v1.0.0` (2026-12-08) | every check passes: the runtime of 1.0.1 accepts, decodes (1274 of 1274 classes) and runs the generated code of 1.0.0's modules, the ABI is still 4, and ABI 3 modules are still rejected (`scalajs-tasty-evidence/abi-1.0.1.txt`) |

## 6. Upstream issue draft (for the owner to file at scala/scala3)

**Title:** TastyInspector: let callers pass compiler options, such as `-scalajs`

**Body:** `scala.tasty.inspector.TastyInspector.inspectAllTastyFiles(tastyFiles, jars, dependenciesClasspath)` builds the
compiler's arguments itself (`-from-tasty -Yretain-trees -classpath …`). TASTy of a Scala.js module cannot be read
that way when it references a Scala 2 member whose signature holds `scala.scalajs.js.|`: the compiler of the module
ran with `-scalajs`, under which `Scala2Unpickler` reads `js.|[A, B]` as `A | B`, and the reference's signature
follows; without the option the reference is undefined at `readTasty`
(`undefined: scala.scalajs.js.JSON.stringify # -1: TermRef(...)`).

Reproduction: a Scala.js 1.23.0 project on Scala 3.9.0 with
`object StringifyDefaults { def run(): String = js.JSON.stringify(js.Dynamic.literal()) }`; inspect its
`StringifyDefaults.tasty` with `TastyInspector.inspectTastyFiles` and the project's class path: the inspector reports
the error and returns `false`. `dotc -from-tasty -scalajs` with the same class path reads it without error.

Proposal: an overload `inspectAllTastyFiles(tastyFiles, jars, dependenciesClasspath, compilerOptions: List[String])`,
or a parameter with a default, whose options are added to the arguments. Tools that read TASTy of other platforms
(Scala.js today) could then read it as it was written, without copying the inspector's driver.

## 7. F-B1: `js.Promise#then` (2026-12-08)

Found by Scala EE ORM's browser module (its `docs/browser/report.md`, finding F-B1): with the plugin 1.0.0, a Scala.js
module that calls `js.Promise#then` stops in `reflectionGenerate` with "undefined: opened.then" and R111. The ORM
called `toFuture` instead; the owner asked for the fix before the family's release, with 1.0.1.

**The cause is section 2's** **[V]**. `then` is declared by Scala 2 in `scalajs-library`, overloaded, and its
parameters hold pseudo-unions: `onFulfilled: js.Function1[A, B | js.Thenable[B]]` and
`onRejected: js.UndefOr[js.Function1[scala.Any, B | js.Thenable[B]]]`, where `js.UndefOr[A]` is `A | Unit`. The
reference in the module's TASTy carries the overload's signature as computed under `-scalajs`, so it resolves only
when the file is read under that option. ADR-030's fix covers it: nothing in the generator changes.

Evidence:

| Check | Result |
|---|---|
| A probe project (`<temp>/fb1`): one Scala.js module with the plugin, whose `main` calls `opened.then(...)` on a `js.Promise[String]`, as the ORM did; the plugin 1.0.0, the release | fails as in the ORM: `undefined: opened.then # -1: TermRef(TermRef(NoPrefix,val opened),then) at readTasty`, R111 (`scalajs-tasty-evidence/f-b1-probe.txt`) |
| The same probe with the plugin 1.0.1-SNAPSHOT, after a clean | reads the file, links, and prints `then: source` (same file) |
| The scripted test `reflection/scalajs` with the regression of F-B1: `app.Main` calls `then` twice, once leaving `onRejected` to its default and once passing it; both linker outputs must print `then: 8` last | passes (`scalajs-tasty-evidence/scripted-then-green.txt`) |
| `sbtScalaEeReflection/scripted`, all twelve tests, with `LLVM_BIN` set | all twelve pass, `reflection/scalanative` included |

What changes for users: a Scala.js module that calls `then`, or any other member of `scalajs-library` whose
parameters are pseudo-unions, is read with 1.0.1; with 1.0.0 it is not, and `toFuture` is the way around it there.
