# Spike: what ABI 2 needs to run on Scala.js and Scala Native

| | |
|---|---|
| Date | 2026-12-01 |
| Scope | Before the pending SPI decisions of phase 1 (`docs/phase1/abi2.md` 7.1): what the ABI 2 code of Scala EE Reflection needs to run on Scala.js and Scala Native, for the core API (descriptors, construct, get, set, invoke, annotations), without JDK proxies |
| Environment | Windows 11, Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1) for sbt and the JVM runs, sbt 2.1.2, Scala 3.9.0, Scala.js 1.23.0, Scala Native 0.5.13, Node.js v26.4.0. LLVM 23.1.6 was installed during the spike, at the user's request (`winget install --id LLVM.LLVM --exact`); the Scala Native work before that ran with a clang stub (section 2) |
| Base | branch `claude/abi2-encoded-specs-0ca551` at `86063bd` (ABI 2; `master` does not contain `docs/phase1/abi2.md`) |
| Branch | `claude/platforms-spike`; spike `spikes/scala-js-native/` (its `README.md` reproduces every result); evidence `docs/platforms/evidence/` |
| Status | Scala.js and Scala Native: compiled, linked, run and measured on Windows. Not done: Linux, Scala Native release mode beyond the sizes of 6.3 |

Marks: **[V]** verified by me in this spike (evidence named), **[D]** taken from documentation or published sources (named),
**[A]** assumed. Everything outside `spikes/scala-js-native/` and `docs/platforms/` is unchanged.

## 1. Result and recommendation

**ABI 2 runs on Scala.js and Scala Native with one change: discovery.** The generated metadata, unchanged, compiles and
links for both, for the AP0 fixture (golden files) and for the synthetic module of 1,112 classes [V]. The only JVM-only API
in `reflection-api` and `reflection-runtime` that stops linking is `java.util.ServiceLoader` (two call sites) [V]. With
`ServiceLoader` behind a small per-platform seam, the AP0 conformance main passes 10 of 10 checks on Node.js and as a Scala
Native executable [V].

* **Scala.js:** its 12 result lines, the 6 registry lines of check 09 and the 162 lines of the registry dump are
  byte-identical to the JVM's, in `fastLinkJS` and in `fullLinkJS`. The full registry dump of the synthetic module (61,361
  lines) differs from the JVM's in exactly one line, a constant type printed as `10f` instead of `10` [V].
* **Scala Native:** the same lines are identical except where a class name of an array appears: Scala Native has one class
  for all arrays of references, `scala.scalanative.runtime.ObjectArray`, and calls an `Array[Int]` `IntArray`. That changes
  2 of 162 fixture dump lines (and so the digest of check 09) and 3 of 61,361 synthetic dump lines; nothing else differs,
  including numbers and constant types [V]. Scala Native's link-time `ServiceLoader` cannot find more than one module: it
  reads one `META-INF/services` file per service for the whole class path and loads only providers listed in the build
  configuration [V].

**Size** (synthetic module, 1,112 described classes, growth per class with metadata) [V]:

| | Scala.js `fullLinkJS` | Scala.js with Closure | Scala Native `release-fast` | Scala Native debug | Native image (`abi2.md` 7.4) |
|---|---|---|---|---|---|
| growth | 4.6 KB (0.25 KB gzip) | 2.4 KB (0.19 KB gzip) | 5.3 KB | 7.0 KB | 11.8 KB |
| of which application code made reachable | 1.2 KB | 0.3 KB | 0.6 KB | 1.3 KB | about 5.8 KB |
| of which encoded text | 1.1 KB | 1.1 KB | 2.0 KB (UTF-16) | 2.0 KB | about 1.2 KB |
| of which code and data of the metadata | 2.3 KB | 1.0 KB | 2.7 KB | 3.7 KB | about 4.7 KB |

**Recommendation: keep ABI 2 and make five changes in phase 1, before the SPI is frozen.** None of them costs the JVM anything.

1. **Discovery behind a seam, plus a generated module list.** Replace the two direct `ServiceLoader` calls with one
   internal `Discovery` object per platform (section 4). The JVM and the native image keep `ServiceLoader` per module,
   unchanged. On Scala.js and Scala Native the build of a linked program (application or test configuration) generates
   one class with a fixed name, `anjunar.reflection.generated.Modules extends spi.ModuleList`, that instantiates every
   module on its class path with `new`; the runtime looks it up, and the runtime provider, by name through the platform's
   reflective instantiation (`@EnableReflectiveInstantiation`, `Reflect.lookupInstantiatableClass`). Add `ModuleList` to
   the SPI now.
2. **Keep `java.lang.reflect` out of `MetadataModule`.** The planned `newProxyInstance(shape, InvocationHandler)` of
   architecture document 10.1 links on Scala.js and Scala Native only as long as no shared code calls it [V]. Put proxy
   entry points in a separate, JVM-only SPI class.
3. **`Type.Constant` must carry its kind.** It identifies the constant's type by the run-time class of the boxed value,
   which Scala.js does not keep: `1`, `1.toByte`, `1.0` and `1.0f` are one value there, so constant types become equal,
   intern to one instance and print as `1f` [V].
4. **Decide 7.1 "dispatch on `AnyRef` without bridges" for it**: the bridges exist on every platform (Scala.js: 4,120
   forwarding methods, 281 bytes per class; Scala Native: one extra function per dispatch method) [V]. The second
   decision, one dispatch method with an operation code, is platform-neutral; decide it on JVM grounds.
5. **Write down the platform semantics** that cannot be made identical: on Scala.js the numeric argument check of 10.3 is
   weaker (`3.0` is accepted for an `Int` parameter), class names of boxed numbers in messages differ, and in
   `fullLinkJS` the casts of generated code are not checked, so the runtime's validation is the only check; on Scala
   Native the element type of an array parameter is not checked (`Array[String]` accepts an `Array[UUID]`), and array
   class names differ [V].

**Not recommended:** Scala.js module initializers as the discovery mechanism (they work [V], but only on Scala.js), and
`ServiceLoader` on Scala Native (needs the module list anyway, plus build configuration, and works around a defect).
The architecture document's N6 ("the design does not preclude Scala.js and Scala Native") holds for ABI 2 as built; it
would no longer hold with 9.3 step 1 and 10.1 as written (sections 4 and 7).

## 2. Question 1: toolchain

| | Result | Mark |
|---|---|---|
| Scala.js for Scala 3.9.0 | **1.22.0 or later.** Scala 3.9.0's Scala.js standard library `org.scala-js:scalajs-scalalib_2.13:3.9.0` depends on `scalajs-javalib:1.22.0` (its POM in the local Coursier cache); the linker must be at least the IR version it reads. Used 1.23.0, the latest (Maven Central, 2026-11-15) | [V] POM; [V] works |
| sbt plugin for sbt 2 | `org.scala-js:sbt-scalajs_sbt2_3` 1.22.0 and 1.23.0 on Maven Central. `addSbtPlugin("org.scala-js" % "sbt-scalajs" % "1.23.0")` loads in sbt 2.1.2 | [V] |
| Scala Native for Scala 3.9.0 | **0.5.12 or later.** `nscplugin_3.9.0` exists for 0.5.12 and 0.5.13, `scala3lib_native0.5_3` and `scalalib_native0.5_3` as `3.9.0+0.5.12` and `3.9.0+0.5.13` | [V] Maven Central |
| sbt plugin for sbt 2 | `org.scala-native:sbt-scala-native_sbt2_3` 0.5.11 to 0.5.13. 0.5.13 loads in sbt 2.1.2, in the same build as sbt-scalajs | [V] |
| Cross-building in sbt 2 | sbt 2.1.2 has `projectMatrix` with `jvmPlatform`, `jsPlatform` and `nativePlatform` built in: a three-platform matrix builds and runs (`matrixDemo/run`, `matrixDemoJS/run`, `matrixDemoNative/compile`; platform sources in `src/main/scalajs`, …). `sbt-crossproject` with its Scala.js and Scala Native variants is published for sbt 2 as 1.4.0. The spike's own projects are plain projects with shared source directories | [V] (`phase3-generator-and-matrix.txt`, `q1-toolchain.txt`) |
| scala-cli | Not used: the TypeToken macro must be compiled before its callers, which wants separate modules, and the sbt answer is what phase 3 needs | — |
| clang/LLVM | Scala Native needs LLVM/Clang (16 or newer recommended); on Windows also the Visual Studio "Desktop development with C++" workload, which this machine has (native-image uses it) [D] Scala Native `docs/user/setup.md`. Not installed at the start; LLVM 23.1.6 installed during the spike at the user's request; it works with Scala Native 0.5.13 and the MSVC linker | [V] |

**Installing what Scala Native needs.** `winget install --id LLVM.LLVM --exact` installs the official
`LLVM-<version>-win64.msi` from the LLVM releases on GitHub, machine-wide, after an administrator prompt (winget checks the
installer's SHA256) [V]. Winget offers 20.x to 23.1.6; Scala Native 0.5.13 sets no upper version bound, only a minimum of 6
and a warning below 16 [V, `Discover.scala`]. Then `clang` must be on the `PATH` or `LLVM_BIN` set to LLVM's `bin`
directory [D]; a shell started before the installation needs `LLVM_BIN` (`C:/Program Files/LLVM/bin`) [V]. The spike's
build uses the real clang when Scala Native's discovery finds one and the stub otherwise. `java.util.zip` would also need
zlib on Windows [D]; the spike does not use it.

**How the Scala Native part was first done without clang.** `nativeConfig` pointed at `tools/no-clang/clang.cmd`, a stub
that answers `clang --version` and fails on every other call. The toolchain then runs NIR linking (which reports every
missing class and method), the optimiser and LLVM IR generation, and stops at the first `clang -c` [V]. The link-level
results of sections 3 and 4 come from that stage; the run and size results from the stage with LLVM.

## 3. Question 2: compile and link

Stage "orig" compiled and linked the unchanged sources; stage "port" the copies with the changes of section 4. Scala.js
type-checks against the host JDK, so nothing fails to compile; what is missing fails at link time, and only if reachable
[V] (`q2-orig-scalajs-link.txt`). A main that reaches the runtime provider, the conformance main and the codec's writer
made all of it reachable.

### 3.1 What fails

| File:line (main build) | API | Scala.js | Scala Native | Replacement |
|---|---|---|---|---|
| `reflection-api/.../Reflection.scala:3, 34` | `ServiceLoader.load(classOf[ReflectionProvider]).iterator()` | link error [V] | links; finds the provider only if listed in `nativeConfig` [V] | `Discovery.reflectionProviders()` (section 4) |
| `reflection-runtime/.../RuntimeProvider.scala:3, 56-60` | `ServiceLoader.load(classOf[MetadataModule]).stream()`, `ServiceLoader.Provider.type()/get()`, `java.util.stream.Stream` | link error [V] | links; loads at most the modules of one service file [V] | `Discovery.metadataModules()` |
| `ap0/app/.../Conformance.scala:156` | `System.exit` | link error [V] | links [V] | throw after the result line (port) |
| `ap0/registry-dump/.../RegistryDump.scala:3-4, 28-30` | `java.nio.file.Files`, `Path` | link error [V] | links [V] | print the lines; the caller decides (port) |
| `ap0/synthetic/.../synth/Main.scala:35` | `RegistryDump.write` (file) | link error [A: same call as above] | — | separate dump main |
| planned, 10.1 | `MetadataModule.newProxyInstance(shape, h: java.lang.reflect.InvocationHandler)` | links while nothing calls it; link error as soon as shared code calls it (`InvocationHandler`, `Proxy` do not exist) [V] | the same: "Unknown type java.lang.reflect.InvocationHandler" once called [V] | a separate, JVM-only SPI class (section 7) |

Only the first two concern the framework; the rest is the fixture. Scala Native's javalib has `ServiceLoader`,
`java.util.stream`, `java.nio.file` and `System.exit`, so the unchanged code passed NIR linking and its check
(`q2-q3-orig-scala-native-link.txt`) [V].

### 3.2 What links and behaves the same

Checked by linking and by the identical conformance lines and registry dumps of section 5 [V]:

| Area (main build) | APIs | Result |
|---|---|---|
| Concurrency: `RuntimeProvider.scala:39`, `Registry.scala:3, 18`, runtime `Descriptors.scala:29, 35` | `ConcurrentHashMap`, `AtomicReferenceArray`, `@volatile`, `synchronized` | in both javalibs; single-threaded on Scala.js. Scala Native disabled multithreading itself ("initial class loading has not detected any usage of system threads") |
| Class-initialisation idiom: `Reflection.scala:29-31` (`ProviderHolder`), registry created on first use | Scala `object` initialisation | lazy on first access on Scala.js and Scala Native, as on the JVM (the registry is assembled on the first `Reflection.registry`). Thread safety of object initialisation under Scala Native multithreading not checked [A: same guarantee as the JVM] |
| Codec, `SpecCodec.scala` | `toCharArray`, `String.hashCode`, `java.lang.StringBuilder`, `Long.parseLong`, `Double.parseDouble`, `Float.parseFloat`, `Integer.toHexString`, `java.util.HashMap` | decoding identical (both dumps); the checksum and the reader work unchanged |
| Class tokens, `ClassMetadata.classes`, `Registry.forClass` | class literals, `Class.getName`, `isInstance`, `cast`; array classes (`[Ljava.lang.String;`) and primitive classes (`int`) | `getName` gives the JVM binary name on Scala.js, also after `fullLinkJS` (probe P01, dump); on Scala Native too, except for arrays (3.3) |
| Generated code | `@switch` matches, typed array literals, `asInstanceOf`, `new` of application classes, annotation instances, `classOf[O.type]` | compiles unchanged for both platforms: AP0 golden files and 1,014 generated files of the synthetic module |
| Fixture | `java.util.UUID`, `scala.compiletime.testing.typeCheckErrors`, `MurmurHash3`, `System.nanoTime` | work |

### 3.3 What links but behaves differently

Not link errors, but code that relies on JVM boxing or JVM array classes (section 5.2 has the measurements). Scala Native
behaves like the JVM in all rows but the last [V].

| File:line (main build) | Code | On Scala.js |
|---|---|---|
| `reflection-api/.../Type.scala:160-165, 167-176` | `constantText` matches `Float` before `other`; `sameElements` compares with `java.util.Objects.equals` "to keep `Constant(1)` and `Constant(1L)` apart" | `Constant(1)`, `Constant(1.toByte)`, `Constant(1.0)` and `Constant(1.0f)` are equal and print as `1f` |
| `reflection-api/.../spi/SpecCodec.scala:262-272` | the writer picks the constant's tag by matching `Byte`, `Short`, ... on the boxed value | writes `K b 1` for an `Int` 1 and `K f 2.5` for a `Double`; irrelevant at run time (only the generator writes), relevant for any JS-side tool that writes specifications |
| `reflection-runtime/.../Descriptors.scala:270-276, 281-291` | `Validation.value`: `Primitives.boxed(cls).isInstance(v)`; messages with `v.getClass.getName` | `3.0` and `3.toByte` pass for an `Int` parameter; `getClass` of a number names the smallest box (`1` is a `java.lang.Byte`, `1.5` a `java.lang.Float`) |
| every `asInstanceOf` in generated code (`args(0).asInstanceOf[...]`, the bridges' casts of `target`) | casts | `fastLinkJS`: a bad cast is an `UndefinedBehaviorError`; `fullLinkJS`: not checked at all (probe P21 to P23) |
| `Validation.value` for array parameters; class tokens of arrays in `ClassMetadata.classes` | `runtimeClass.isInstance(v)`, `getName` | Scala.js: as the JVM. **Scala Native:** every array of references has the class `scala.scalanative.runtime.ObjectArray` (`Array[Int]` is `IntArray`), so `Array[String]` accepts an `Array[UUID]` and its name differs (probe P25, P26) |

## 4. Question 3: discovery

### 4.1 The mechanisms

| Mechanism | JVM | Native image | Scala.js | Scala Native | Notes |
|---|---|---|---|---|---|
| `ServiceLoader`, one provider per module (ABI 2 today) | yes | yes (13.2) | **absent** (javalib 1.22.0 and 1.23.0) [V] | **at most one module**: link time, one service file per service, providers must be listed in `nativeConfig` [V] | |
| Generated module list + `Reflect.lookupInstantiatableClass` of its fixed name | not available (`scala.scalajs.reflect` is JS-only; the portable-scala-reflect JVM variant uses `Class.forName`, forbidden by ADR-007) | as JVM | **yes** [V], also `fullLinkJS` | **yes** [V] (conformance and synthetic module run) | the spike's choice |
| Generated module list + Scala.js module initializers (one `ModuleInitializer` per module in the linker configuration) | — | — | yes, and they run before `main` [V] | no such mechanism | |
| Generated module list passed explicitly (`Reflection.using(Modules)` or similar) | yes | yes | yes | yes | ordinary code; costs G5 (zero configuration) one line in every application and test |
| Class-path scanning | excluded by G3 | | | | |

**`ServiceLoader` on Scala Native in detail** [V], `q2-q3-orig-scala-native-link.txt`, `q3-discovery.txt`: the linker
replaces `ServiceLoader.load(classOf[S])` by a list built at link time. It contains only providers that are listed in
`nativeConfig.withServiceProviders` *and* appear in the `META-INF/services/S` file it read. It reads one file per service
for the whole class path: `ClassLoader.FromDisk` merges the class-path entries with `.toMap`, so the last JAR's file wins
(sources of `tools_3` 0.5.13, quoted in `q3-discovery.txt`). With every provider of the AP0 fixture listed, only the
runtime's anchor was loaded; both generated modules came out as `UnknownConfigEntry`. The same parser does not skip `#`
comment lines, which it reports as providers `NotFoundOnClasspath`. Per-module service files therefore cannot work on
Scala Native 0.5.13, whatever the plugin configures. Both are defects against the `ServiceLoader` contract that could be
reported upstream (section 9).

**Scala.js module initializers** [V], `q3-discovery.txt`: with two initializers that each register a module, `main` saw
both modules, registration ran before `main`, in `fastLinkJS` and `fullLinkJS`. The build must still know every module
on the class path (the same knowledge the module list needs) and configure the linker of every linked program, and the
mechanism exists on Scala.js only.

### 4.2 Choice

**Two mechanisms, chosen at compile time by platform directory, behind one seam:**

* JVM and native image: `ServiceLoader` per module, as ABI 2 does today (ADR-005 unchanged there).
* Scala.js and Scala Native: one generated module list per linked program, found by `Reflect.lookupInstantiatableClass`.

One mechanism for all four targets would be the explicit list passed by the application; it trades G5 for uniformity and
is the fallback if the fixed name proves awkward (several linked programs in one build, section 9). The module list itself
is the same generated class on every platform, so the build can generate it everywhere and the JVM can ignore it.

What the spike implemented (`spikes/scala-js-native/port/`, diff against the unchanged copy in commit `f7ad984`):

| Piece | Where | What |
|---|---|---|
| `spi/ModuleList` | `port/api/shared/.../spi/ModuleList.scala` | `abstract class ModuleList extends ReflectivelyInstantiable { def modules: Array[MetadataModule] }`; fixed name `anjunar.reflection.generated.Modules` |
| `spi/Discovery`, `ReflectivelyInstantiable` | `port/api/{jvm,js,native}/.../spi/Discovery.scala` | JVM: `ServiceLoader` for both provider types, the anchor skipped by `Provider.type().getName`. Scala.js and Scala Native: `@EnableReflectiveInstantiation` on the marker trait (inherited), `Reflect.lookupInstantiatableClass` of `anjunar.reflection.runtime.RuntimeProvider` and of the module list; absent list = empty registry |
| `ReflectionProvider` | `MetadataModule.scala` | `extends ReflectivelyInstantiable` |
| `ProviderHolder.load`, `RegistryAssembly.assemble()` | `Reflection.scala`, `RuntimeProvider.scala` | call `Discovery`; no other change |
| the generated list | `port/fixture/aggregate/`, `port/synthetic/aggregate/` | written by hand in the form the generator would emit |

Only two classes per program are instantiable by name; the module classes are reached statically through `new`, so the
linkers' reachability analysis sees them as before (9.5). `Reflect` is a lookup in a table the linker builds from
annotated classes, not class loading; ADR-007's list of allowed mechanisms would gain it for these two fixed names.

**Build side (phase 3).** The plugin generates the module list for every project and configuration that is linked:
`Compile` of an application, `Test` of every project, with the modules taken from the build manifests (9.2) of the
class path at build time (no run-time scanning). Library JARs must not contain one. Whether sbt-scalajs and
sbt-scala-native let a plugin add a source to the linked program only, or whether it is compiled into the project and
excluded from `packageBin`, is open (section 9).

## 5. Question 4: run

### 5.1 The AP0 conformance main

`q4-conformance-jvm-vs-scalajs.txt`, `q4-conformance-scala-native.txt` [V]: on the JVM, on Node.js after `fastLinkJS` and
after `fullLinkJS`, and as a Scala Native executable (debug mode):

| | JVM | Scala.js `fastLinkJS` | Scala.js `fullLinkJS` | Scala Native |
|---|---|---|---|---|
| checks | 10 passed | 10 passed | 10 passed | 10 passed |
| result lines (12) | — | identical | identical | identical except the digest in check 09 (`8a45ccd3`) |
| check 09 registry lines (6) and registry dump (162 lines) | registry digest `cff413fd`, dump class section `f0208f5a`, full `a662ed28` (as `abi2.md`) | identical | identical | 2 lines differ: `runtimeClass` of `main(args: Array[String])` is `scala.scalanative.runtime.ObjectArray`, not `[Ljava.lang.String;` |

Check 07 still prints "through ServiceLoader" on Scala.js and Scala Native: the text is a literal of the fixture.

The synthetic module's registry dump, the oracle of `abi2.md` 4, run on the JVM and on Node.js (`fastLinkJS`,
`q5-scalajs-dump-diff.txt`) [V]: the JVM run reproduces the ABI 2 baseline exactly (61,361 lines, class section
`dd7e06a5`, full `b47d3e73`), so the spike's generation is ABI 2's. Node.js differs in one line:

```text
< property synth/edge/Limits.Max. ... tpe=Constant(10) ... toString=property synth.edge.Limits.Max: 10 lookup=true
> property synth/edge/Limits.Max. ... tpe=Constant(10) ... toString=property synth.edge.Limits.Max: 10f lookup=true
```

The synthetic main's output lines are identical on both.

On Scala Native (`q5-scala-native-dump-diff.txt`) [V] the synthetic main prints the JVM's lines as well, and the dump differs
in 3 of 61,361 lines, all array class names: `args: Array[String]` (`ObjectArray`) and the edge class's
`xs: Array[Int]` (`IntArray`) and `ys: Array[String]` (`ObjectArray`). The constant type of `Limits.Max` prints as `10`, as
on the JVM.

### 5.2 Differences and their causes

The probe `port/fixture/probe/.../PlatformProbe.scala` exercises what the fixture does not (`q4-probe.txt`) [V]. **Scala
Native gives the JVM's line for every probe except P01, P25 and P26 (array classes) and the wording of the messages of
P21 and P23** (the same exception classes); the table therefore compares the JVM with Scala.js and adds Scala Native only
where it differs.

| Probe | JVM | Scala.js | Cause |
|---|---|---|---|
| P01 `classOf[...].getName` (class, `int`, `[Ljava.lang.String;`, `Conformance$`) | binary names | **identical**, also `fullLinkJS`. Scala Native: identical except `scala.scalanative.runtime.ObjectArray` for `Array[String]` | Scala.js keeps class names in its type data |
| P02 `getClass.getName` of `1`, `1000`, `1.5`, `1.0`, `()` | `Integer`, `Integer`, `Double`, `Double`, `scala.runtime.BoxedUnit` | `Byte`, `Short`, `Float`, `Byte`, `java.lang.Void` | numbers are JavaScript numbers; `getClass` reports the smallest type that holds the value; `()` is `undefined` |
| P03 `Integer.isInstance(3.0)`, `Byte.isInstance(3)`, `Double.isInstance(3)`, `Float.isInstance(1.5)` | all `false` | all `true`; `Float.isInstance(0.1)` and `Long.isInstance(3)` `false` | as P02; `Long` is a separate class on Scala.js |
| P04 `classOf[Int].isInstance(1)` | `false` | `false` | same; the runtime compares through the boxes (`Primitives.boxed`) on both |
| P05, P06 `greet(Int)` with `3.0` / `3.toByte` | `ArgumentTypeException` | **accepted**, returns `"BobBobBob"` | `Validation.value` relies on P03 |
| P07 `greet(Int)` with `3.5` | rejected: "got java.lang.Double" | rejected: "got java.lang.Float" | P02 in the message |
| P08, P09 with `3L`, `'c'` | rejected | rejected, same message | `Long` and `Char` are boxed objects on Scala.js |
| P10 `setAny(name, 1)` | "got java.lang.Integer" | "got java.lang.Byte" | P02 |
| P12, P13 `1.0.toString`, `0.1f.toString`, `1e21`, `1e-7`, `100.0` | `1.0`, `0.1`, `1.0E21`, `1.0E-7`, `100.0` | `1`, `0.10000000149011612`, `1e+21`, `1e-7`, `100` | JavaScript number formatting; `Float` is a `Double` rounded to float precision |
| P14 `Type.Constant(1 / 1b / 1L / 1.0 / 1.0f / 'a' / 2.5).show` | `1 1 1L 1.0 1.0f 'a' 2.5` | `1f 1f 1L 1f 1f 'a' 2.5f` | `Type.scala:164` matches `Float` first; every number that fits a float is a `Float` |
| P15 `Constant(1) == Constant(1.0)` etc. | `false` | `true` (except against `1L`) | `Objects.equals` on JavaScript numbers |
| P16 `TypeToken[1.0].tpe` | `Constant(1.0)` | `Constant(1)` | the macro's constant is a JavaScript number at run time |
| P17 `AnnotationValue.Floating(1.0)` | `Floating(1.0,false)` | `Floating(1,false)` | number formatting; the `isFloat` flag survives |
| P18 encoding a specification with seven constant types | seven records `K i 1`, `K b 1`, `K j 1`, `K d 1.0`, `K f 1.0`, `K c 97`, `K d 2.5` | four: `K b 1`, `K j 1`, `K c 97`, `K f 2.5` | the encoder's type table merges equal types (P15), the tag comes from P02 |
| P19, P20 decode | the JVM's text decodes to a model `==` the original on both | on Scala.js the decoded constants print `1f` | P14 |
| P20b interning of the seven decoded constants | 7 instances | 4 instances | P15 |
| P21 to P23 bad cast, array index, `null.length` | `ClassCastException`, `ArrayIndexOutOfBoundsException`, `NullPointerException` | `fastLinkJS`: `UndefinedBehaviorError` wrapping them; `fullLinkJS`: **no exception** (`null`, `undefined`, `null`). Scala Native: the JVM's exceptions, shorter messages | Scala.js semantics: checked in development, unchecked in production by default |
| P25 `getName` of `Array[Int]`, `Array[String]`, `Array[UUID]`, `Array[Array[String]]` | `[I`, `[Ljava.lang.String;`, `[Ljava.util.UUID;`, `[[Ljava.lang.String;` | identical. **Scala Native:** `IntArray`, `ObjectArray`, `ObjectArray`, `ObjectArray` (package `scala.scalanative.runtime`) | Scala Native has one array class per primitive type and one for all references |
| P26 `classOf[Array[String]] == classOf[Array[UUID]]`; `Array[String]` `isInstance` an `Array[UUID]` | `false`, `false` | identical. **Scala Native:** `true`, `true` | as P25: `Validation.value` accepts an `Array[UUID]` for an `Array[String]` parameter, like an erased type argument (10.3) |

**What follows for the framework.** P14 to P20 are a defect of the type model on Scala.js and should be fixed (section 7,
change 3). P02 to P10 are Scala.js semantics that the runtime cannot hide: `3` and `3.0` are the same value there. The
"no numeric widening" rule of 10.3 holds on Scala.js only for `Long` and `Char`; a conformance check must not test it on
Scala.js, and messages should not be compared across platforms where they name the class of a number. P21 to P23 mean that
on Scala.js in production the runtime's argument validation is the only check before generated code casts; generated code
must not rely on a `ClassCastException`. P25 and P26 mean that on Scala Native the element type of an array parameter is
as unchecked as a generic type argument, and that array class names must not be compared across platforms.

## 6. Question 5: size

### 6.1 Method

As `abi2.md` 7.4, with the JavaScript output in place of the native executable (`q5-scalajs-size.txt`) [V]:

* The synthetic module from `scripts/GenerateSynthetic.java` (1,000 classes) written into the spike's `target/`
  (identical to the committed `ap0/synthetic` sources apart from line endings), plus `synth/edge` and the synthetic main;
  its metadata generated by the main build's generator, unchanged, over the JVM-compiled module: 1,112 described classes,
  1,014 files, 1.13 MB of encoded text. Its JVM dump has the ABI 2 digests (5.1), so it is ABI 2's metadata.
* Four programs, `fullLinkJS` with Scala.js 1.23.0's defaults (one file, `NoModule`, the built-in minifier, no Closure
  Compiler): **bare** (`synth.Main`, no metadata), **reach** (`synth.reach.Main`, no metadata, calls every member the
  dispatchers call), **meta** (`synth.Main` with metadata), and new, **meta-reach** (`synth.reach.Main` with metadata).
  With metadata every member the reach main calls is reachable already, so meta-reach minus meta is the reach main's own
  code, the correction `abi2.md` 7.4 could only estimate. All four run on Node.js; bare and reach print 0 described
  classes, meta and meta-reach 1,112.
* Divisor 1,112. Sizes raw, gzip level 9 and brotli quality 11 (`tools/sizes.js`).

### 6.2 Results

| Bytes | bare | reach | meta | meta-reach |
|---|---|---|---|---|
| raw | 830,144 | 2,460,145 | 5,942,849 | 6,272,490 |
| gzip -9 | 130,333 | 271,033 | 407,036 | 435,585 |
| brotli 11 | 95,137 | 156,216 | 226,193 | 239,028 |

| Per described class | raw | gzip | brotli |
|---|---|---|---|
| **growth with metadata** (meta − bare) | **4,598 B** | **249 B** | **118 B** |
| of which application code made reachable (reach − bare − reach main's own 329,641 B) | 1,169 B | 101 B | 43 B |
| of which metadata | 3,428 B | 148 B | 74 B |
| … encoded specifications and index (string literals) | 1,079 B | | |
| … code and class data of the metadata classes, module class and module list | 2,349 B | | |

(Compressed shares are differences of compressed sizes, so approximate.) For comparison, native image (`abi2.md` 7.4):
11.8 KB per class growth, of which about 5.9 KB metadata.

Inside the 1,112 metadata classes of the `fullLinkJS` output (`tools/bridges.js`, 3.60 MB, 3,239 B per class): the encoded
specification 1,003 B, 9.4 methods per class, of which 3.7 are bridges that only forward (281 B per class), the class
headers and type data 446 B. A generated class in the output is printed in `q5-scalajs-size.txt`.

**Readings.** The JavaScript output carries the encoded text one byte per character, like the native image heap, and it
compresses well: 1.1 MB of text and 2.6 MB of dispatch code become about 0.16 MB with gzip. Most of the raw growth is the
dispatch code, about twice the text; per class (2.3 KB) it is about what the native image spends on machine code for the
same dispatchers (`abi2.md` 7.4: 2.3 KB per class). The application code that only metadata makes reachable is real
on Scala.js: without metadata the optimiser removes all 1,000 classes (bare has 2 of the `synth` classes left), with
metadata every member that any dispatcher calls stays. This is the R7 cost the discovery scope `Annotated` (9.1) addresses.

**With the Google Closure Compiler** (the same four programs, `withClosureCompiler(true)`; deprecated since Scala.js 1.21
and off by default, so a stand-in for any external minifier or bundler) [V], `q5-scalajs-size.txt`:

| Per described class | raw | gzip | brotli |
|---|---|---|---|
| growth with metadata (2,931,966 − 279,988 bytes) | 2,385 B | 190 B | 93 B |
| of which application code made reachable | 253 B | 46 B | 21 B |
| of which metadata | 2,132 B | 144 B | 72 B |
| … encoded specifications and index | 1,087 B | | |
| … code and class data | 1,045 B | | |

Closure removes most of the code (application code shrinks to about a fifth, dispatch code to less than half) but cannot
shrink the encoded text, which becomes half of the metadata. Compressed, the two variants are within about 30 % of each
other: 0.2 KB per class with gzip, 0.1 KB with brotli. A browser bundle with 1,000 described classes therefore grows by
roughly 0.2 MB on the wire and 2.4 to 4.6 MB uncompressed, of which 1.1 MB is specification text.

### 6.3 Scala Native

The same four programs as Windows executables, LLVM 23.1.6, immix GC, no LTO (`q5-scala-native-size.txt`) [V]. Each ran:
bare and reach print 0 described classes, meta and meta-reach 1,112.

| Bytes | bare | reach | meta | meta-reach |
|---|---|---|---|---|
| debug mode (the default) | 3,316,736 | 5,308,416 | 11,139,584 | 11,679,232 |
| `release-fast` | 2,679,808 | 3,712,000 | 8,580,608 | 8,950,784 |

| Per described class | debug | `release-fast` |
|---|---|---|
| **growth with metadata** (meta − bare) | **7,035 B** | **5,307 B** |
| of which application code made reachable (reach − bare − reach main's own code) | 1,306 B | 595 B |
| of which metadata | 5,729 B | 4,711 B |
| … encoded specifications and index (UTF-16, see below) | 2,036 B | 2,036 B |
| … code and data of the metadata classes | 3,693 B | 2,675 B |

**Scala Native stores string literals as UTF-16** [V] (`tools/native-strings.js`): the 1,112 specifications take
2,099,648 bytes and the index 164,344 bytes in the executable, two bytes per character of the ASCII text, where the native
image and the JavaScript output need one. At 2.0 KB per class the encoded text is 43 % of the release-mode metadata.

Release mode is what an application ships: 5.3 KB per class against 11.8 KB in the native image (`abi2.md` 7.4) and
2.4 to 4.6 KB raw in JavaScript. Scala Native's whole-program optimiser keeps far less application code reachable
(0.6 KB per class, native image about 5.8 KB); the metadata itself costs about as much as in the native image (4.7 against
about 5.9 KB, `abi2.md` 7.4 corrected), of which more is text and less is code.

What the linker reports for the four programs (debug mode, counts after its optimiser;
`q5-scala-native-reachability.txt`) [V]:

| | bare | reach | meta | meta-reach |
|---|---|---|---|---|
| classes | 1,233 | 2,357 | 3,494 | 3,497 |
| methods | 6,357 | 12,740 | 25,212 | 25,440 |

Registry bootstrap of the synthetic main (five runs each, informative): `release-fast` 1.23 to 1.33 ms with the 1,112-class
index, 0.04 to 0.05 ms without; debug 2.93 to 2.98 ms and 0.06 ms (measured while other builds ran); native image 1.70 ms
and 0.94 ms (`abi2.md` 7.6). Decoding the index costs about 1.2 ms in release mode, against 0.8 ms in the native image.

The reach main's own code is 3 classes and 228 methods (540 KB in the debug executable). So the application code made
reachable is about 1,121 classes and 6,155 methods, and the metadata about 1,140 classes and 12,700 methods: 11.4 methods
per described class (every method the metadata adds; the JavaScript figure of 9.4 counts only the methods of the metadata
classes).

## 7. Question 6: the SPI decisions

| Decision (`abi2.md` 7.1) | Scala.js | Scala Native | Assessment |
|---|---|---|---|
| Dispatch on `AnyRef` without bridges | a bridge per overridden dispatch method (`construct__I__AO__O` beside `construct__I__AO__Lsynth_p5_C0501`, …), 3.7 per class: 281 B per class in `fullLinkJS`, 6 % of the growth [V] | the bridges exist as functions in the LLVM IR (`get(int, Object)` beside `get(int, User)`) [V]; machine-code cost not measured | **Decide it.** Saves on every platform, removes nothing either needs; the cast moves into the method (one `asInstanceOf` per dispatch method). Its only cost, a cast that now happens inside generated code instead of in the bridge, is the same on all platforms |
| One dispatch method with an operation code | three fewer method headers and default cases per class, one more outer switch; a few percent at most [A: estimate from the output above, not measured] | fewer functions; not measured | **Platform-neutral.** Decide on JVM grounds (class-file budget, typer cost). One caution: JavaScript engines optimise very large functions less well [A], so keep the range splitting of 10.7 if methods are merged |
| `MetadataModule` shape | an abstract class with a public no-argument constructor works with `new` from the module list and with reflective instantiation [V] | the same [V] | keep; see the changes below |

**What to change now, so that phase 1 does not close the door** (the five changes of section 1):

1. **Discovery seam and `ModuleList`** (section 4): one internal `Discovery` per platform; the two `ServiceLoader` call
   sites move there. On the JVM this is a refactoring without behaviour change [V: JVM conformance and dump identical to
   ABI 2]. `ModuleList` goes into the SPI with its fixed name and the rule "generated once per linked program, never in a
   library JAR". It is ABI (generated code extends it), so it belongs in ABI 2's SPI before the freeze; the JVM ignores it.
2. **Proxies out of `MetadataModule`.** 10.1 plans `newProxyInstance(shape: Int, handler: java.lang.reflect.InvocationHandler)`
   on `MetadataModule`. On Scala.js and Scala Native that signature links only while no shared code calls it [V]
   (`q2-proxy-signature.txt`); the runtime's shared core could never call it, and every Scala.js and Scala Native build
   would carry generated overrides that refer to classes the platform does not have. Instead: a separate SPI class for
   proxy shapes (for example `spi.ProxyShapes`, one generated subclass per module that has shapes, found through
   `ServiceLoader`) in a JVM-only part of the SPI. Its generator output is JVM-only as well.
3. **`Type.Constant` with an explicit kind** (`Constant(value, kind)`, as `AnnotationValue.Integral` already carries its
   width): equality, interning, `show` and the codec writer then no longer depend on boxed run-time classes. The text
   format already carries the kind (`K i 1`, `K d 1.0`); only the model loses it. It is public API, so before 1.0.
4. **Dispatch on `AnyRef` without bridges**: decide it (table above); it saves on every platform.
5. **The platform semantics in 10.3 and in the conformance rules**: numeric arguments on Scala.js, class names in
   messages, unchecked casts in `fullLinkJS`; conformance lines must not print number formatting or boxed class names
   where they differ (the AP0 lines already avoid both [V]).

Unchanged and fine on all platforms [V]: encoded text in string constants (ADR-024; resources would not exist on Scala.js),
the class-token array, the index as `Array[String]`, the dispatch methods as `@switch` code, the `AnyRef` cast of the
loader cases, the no-lambda and no-`ClassTag` rules of 13.1 (harmless off the JVM).

## 8. Findings

**PF1. Scala.js has no `java.util.ServiceLoader`** (javalib 1.22.0 and 1.23.0) [V]. Without a seam, `Reflection.registry`
does not link.

**PF2. Scala Native's `ServiceLoader` reads one service file per service, and none without configuration** [V]: the last
`META-INF/services/S` on the class path wins (`.toMap` in `ClassLoader.FromDisk`), providers must also be listed in
`nativeConfig.withServiceProviders`, and `#` comment lines are taken for provider names. One service file per module cannot
work there.

**PF3. Generated code is portable as it is.** ABI 2's generated sources compile unchanged for Scala.js and Scala Native and
behave identically on Scala.js (fixture and 1,112-class module) [V]. The rules of 13.1 made it so; no generated construct
needed a change.

**PF4. `Type.Constant` depends on boxed run-time classes** [V]: on Scala.js constant types of different kinds become equal
and print wrongly; the synthetic dump's one differing line.

**PF5. Numeric argument validation is weaker on Scala.js** [V]: `3.0` and `3.toByte` are accepted for `Int`.

**PF6. In `fullLinkJS`, bad casts, bad indexes and `null` dereferences do not throw** [V] (Scala.js's default production
semantics). Generated code depends on the runtime's validation being complete.

**PF7. The proxy signature planned for `MetadataModule` (10.1) is a latent link failure** on Scala.js and Scala Native [V].

**PF8. sbt 2 caches a task under a key that ignores values its body captures** [V]: a helper `def program(main: String) =
Compile / mainClass := Some(main)` gave every project the first project's main class, silently; `Def.uncached` fixes it.
Phase 3's plugin will set tasks from parameters; it needs the same care. (Found because the "reach" program came out
byte-identical to "bare".)

**PF9. Scala.js 1.23's `fullLinkJS` is not Closure-compressed by default**: the output keeps its layout; only property and
method names are shortened (`withMinify(true)`); Closure support is deprecated since 1.21 [V]. Raw sizes therefore depend on
the minifier (4.6 KB against 2.4 KB per class); compressed sizes hardly do (0.25 against 0.19 KB with gzip).

**PF10. The "reach" program of `abi2.md` 7.4 transfers to Scala.js**: the optimiser does not fold the generated guard
`args.length == 99` (with a guard it cannot know, the output was 2,461,168 bytes; with the generated one 2,460,145) [V]. A
fourth program, metadata plus the reach main, measures the reach main's own code directly instead of estimating it:
329,641 bytes, 13 % of the reach program. The same fourth program would sharpen the native-image numbers of 7.4.

**PF11. Bare settings in an sbt 2 `build.sbt` apply to every subproject** [V]: a task defined as a bare setting ran once per
project, 51 times in parallel, when invoked from the implicit root (`phase3-generator-and-matrix.txt`). The spike now sets
its tasks on an explicit root that aggregates nothing. Relevant for phase 3's plugin and its documentation.

**PF12. Scala Native has one class for all arrays of references** (`scala.scalanative.runtime.ObjectArray`, and
`IntArray` etc. for primitives) [V]: array parameters are validated without their element type, and array class names
differ from the JVM's. It is the only difference the conformance main and the synthetic dump show on Scala Native.

**PF13. Scala Native stores the encoded text as UTF-16** [V]: two bytes per character, 2.0 KB per class for the
specifications and the index, 43 % of the metadata in `release-fast`. ADR-024's text format costs twice as much there as in
the native image or in JavaScript. Not a reason to change the format now (the release-mode total, 5.3 KB per class, is
under half the native image's); if it matters later, the alternative ADR-024 names (a binary encoding behind the same two
methods) or a byte-oriented literal would halve it.

## 9. Open issues

* **Scala Native on Linux and macOS, and in release mode for everything but sizes.** The runs here are Windows; the
  conformance main, the probe and the dumps ran in debug mode with the immix GC; no Scala Native test ran under
  multithreading.
* **Build integration of the module list** (phase 3): generating it for every linked configuration, from the class path's
  manifests, keeping it out of published JARs; and what happens with two linked programs in one project (main and test
  are separate configurations, so separate lists [A]).
* **The generator in a Scala.js-only or Scala Native-only project.** Settled in part: run over the Scala.js and over the
  Scala Native compilation of `ap0/domain`, with those projects' own class paths, the unchanged generator wrote exactly
  ABI 2's golden files (sources, service file, `model.txt`) [V] (`phase3-generator-and-matrix.txt`). So one generator,
  on the JVM, serves every platform, and a cross-built module generates once per platform or once in total with the same
  result. Not tried: platform-specific members (`js.Any`, `@JSExport`, Scala Native pointers) in described classes.
* **Scala Native multithreading**: object initialisation and the registry under threads are unverified [A].
* **Upstream reports** worth filing: Scala Native `ServiceLoader` merging service files and comment lines (PF2).
* **Unit as an argument**: `()` has class `java.lang.Void` on Scala.js (P02); a dispatch call with a `Unit` parameter was not
  tested.
* **Bundle size with `Annotated` scope** for real applications, and with an external minifier or bundler.
* **Scala.js's WebAssembly back end** (`ESFeatures.useWebAssembly`, present in 1.23.0's configuration) was not tried; nothing
  in the generated code should depend on the back end [A].
* **Exceptions and messages**: an `UndefinedBehaviorError` in `fastLinkJS` is fatal by design; the conformance suite should
  not provoke one on Scala.js.

## 10. Deviations from the brief and from the architecture document

| | Brief or document | Done | Why |
|---|---|---|---|
| D1 | "Use scala-cli if simpler" | sbt 2 only | the macro needs a separate module; the sbt answer is needed anyway |
| D2 | Scala Native "as far as it goes without linking (compilation, NIR)"; "do not install anything" | first also NIR linking, optimisation and LLVM IR generation, via a clang stub; then, after the user asked for it, LLVM 23.1.6 installed and everything run and measured | the NIR linker is where missing JVM APIs and the `ServiceLoader` behaviour show; the installation was the user's decision |
| D3 | "the conformance checks of `ap0/app` that do not involve proxies" | all ten checks, plus the registry dump | AP0's checks involve no proxies |
| D4 | 9.3 step 1, ADR-005: discovery through `ServiceLoader` | per-platform seam | PF1, PF2 |
| D5 | 10.1: `newProxyInstance` on `MetadataModule` | not adopted; separate JVM-only SPI class proposed | PF7 |
| D6 | 6.3: `Type.Constant(value)` | `Constant(value, kind)` proposed | PF4 |

## 11. Reproduction

`spikes/scala-js-native/README.md` lists every command. Commits on `claude/platforms-spike` (based on `86063bd`):

| Commit | Content |
|---|---|
| `c9d0db6` | sbt 2 build with both plugins; stage "orig": unchanged sources linked for Scala.js and Scala Native |
| `f7ad984` | unchanged copies of api, runtime, conformance main and registry dump (the base of the port's diff) |
| `3552113` | discovery seam; conformance and probe on JVM, Scala.js, Scala Native |
| `0f52f88` | unchanged copy of the synthetic main |
| `dc13e40` | synthetic module and its sizes on Scala.js; module initializers; proxy signature; report draft |
| `c3e6a63` | Closure variant; Scala Native reachability; generator over Scala.js and Scala Native compilations; `projectMatrix` |
| `013584e`, `248428c` | report; commit table |
| `8dfc1ce`, `3b476f5` | real clang when Scala Native finds one; installation instructions checked against winget |
| `9671054` | Scala Native run with LLVM 23.1.6: conformance, probe P25/P26, synthetic dump, debug sizes |
| (next commit) | Scala Native `release-fast` sizes, UTF-16 text, corrected index size in the Scala.js numbers |

`git diff f7ad984 3552113 -- spikes/scala-js-native/port` shows every change the port needed in api, runtime and fixture.
