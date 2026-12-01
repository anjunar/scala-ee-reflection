# AP0 piece 1: API, runtime and conformance with hand-written metadata

| | |
|---|---|
| Date | 2026-12-01 |
| Scope | AP0 piece 1 of 4 (architecture document, section 17): `reflection-api`, `reflection-runtime`, fixtures, hand-written metadata, conformance main, native image, forbidden-API check |
| Environment | Windows 11, Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2 (all runs in this report used launcher 2.1.1; the machine has since moved to launcher 2.1.2, with which the Git Bash thin-client failure of 5.10 persists), Scala 3.9.0, MSVC 19.44 |
| Status | All ten checks pass on the JVM and in the native image; result lines identical; forbidden-API scan and agent trace pass |

**Requirement 1 (automatic discovery) is simulated in this piece.** The metadata of both fixture modules is written by hand in the shape the generator will emit. Nothing in the runtime lists a class, but the classes in the metadata were chosen by a person, not discovered from `.tasty` files. The conformance output says so in check 01.

## 1. Result

| # | Requirement (17.4) | JVM | Native image |
|---|---|---|---|
| 1 | Discover a compiled Scala class automatically | PASS (simulated, see above) | PASS (simulated) |
| 2 | Extract type information and annotations | PASS | PASS |
| 3 | Resolve a parameterized property type | PASS | PASS |
| 4 | Constructor invoker | PASS | PASS |
| 5 | Property getter and setter | PASS | PASS |
| 6 | Method invoker | PASS | PASS |
| 7 | Register generated metadata automatically | PASS | PASS |
| 8 | Resolve the class by name and annotation | PASS | PASS |
| 9 | Identical tests on JVM and native image | PASS: result lines byte-identical, registry dumps identical | PASS |
| 10 | No run-time reflection or class-path scanning | PASS: bytecode scan, agent trace | PASS: `--exact-reachability-metadata`, no metadata file |

"Done" criteria of the brief:

| Criterion | Status |
|---|---|
| `sbt compile` clean | Yes: no warnings, no errors (see 5.10 for the "N errors" counter in sbt's summary line, which is not a build error) |
| Conformance main passes all ten checks on the JVM | Yes |
| Native executable builds without metadata files under `--exact-reachability-metadata` and prints the same result lines | Yes; no JAR on the classpath contains `META-INF/native-image` |
| Forbidden-API check passes | Yes, 0 violations |
| Report with real outputs | This document |

The two bets of section 1 that AP0 had to prove for this piece hold for the AP0 shape:

* **A-1**: modules compiled from Scala are found through `ServiceLoader` in a native image built with `--exact-reachability-metadata` and without metadata files, for both provider interfaces (`ReflectionProvider`, `MetadataModule`).
* **A-2**: the generated-code shape (indexed `switch` dispatch, class literals, typed array literals, no lambdas) behaves identically on the JVM and in the native image.

No call into the Scala standard library raised `MissingReflectionRegistrationError` in the native run. The standard library does perform reflective field lookups for its own `VarHandle`-based lazy vals (`ArraySeq$.emptyImpl$lzy1`, `BigDecimal$.cache$lzy1`, recorded by the agent, 4.5); the native run needed no metadata for them.

## 2. What exists

```text
anjunar-reflection/
├── build.sbt                     root build, sbt 2.1.2, Scala 3.9.0, com.anjunar, 0.1.0-SNAPSHOT
├── project/
│   ├── build.properties          sbt.version=2.1.2
│   ├── Ap0.scala                 JVM run, native build and run, comparison, agent trace (build code)
│   ├── ForbiddenApiScan.scala    rules and report of the forbidden-API check (build code)
│   └── ClassFileReferences.java  reads class files with java.lang.classfile (build code, Java, see 5.6)
├── reflection-api/               anjunar.reflection, .spi, .internal.quoted
├── reflection-runtime/           anjunar.reflection.runtime + META-INF/services/...ReflectionProvider
├── reflection-compiler/          project definition and empty source tree (piece 3)
├── ap0/
│   ├── domain/                   com.acme.domain: Entity, Repository[T], User, UserRepository
│   ├── domain-metadata/          hand-written golden metadata for ap0/domain (module ap0_domain)
│   ├── app/                      com.acme.app: AuditEntry, Conformance (main)
│   ├── app-metadata/             hand-written golden metadata for ap0/app (module ap0_app)
│   └── native/                   run-time assembly: depends on app, both metadata projects, runtime
└── docs/ap0/runtime-half.md      this report
```

| sbt project | Depends on | Content |
|---|---|---|
| `reflectionApi` | Scala library | Public API: `Reflection`, `ClassRegistry`, `ClassDescriptor`, `ObjectDescriptor`, `TypeParameter`, `Member`, `Property`, `Executable`, `Constructor`, `Method`, `Parameter`, `Annotation`, `AnnotatedElement`, `AnnotationValue`, `AnnotationData`, `ClassKind`, `PropertyKind`, `Variance`, `SymbolId`, `Type`, `TypeParameterInfo`, `TypeToken`, `ModuleInfo`, exceptions. SPI: `Abi`, `MetadataModule`, `ModuleIndex`, `IndexEntry`, `ReflectionProvider`, `ClassMetadata`, `TypeFactory`, `ClassSpec`, `TypeParameterSpec`, `ConstructorSpec`, `ParameterSpec`, `PropertySpec`, `MethodSpec`, `AnnotationSpec`. Compile time: `TypeConversion`, `TypeTokenMacro`, `TypeLifter`. Compiled with `-java-output-version 17` (ADR-015). |
| `reflectionRuntime` | api | `RuntimeProvider` (registered service), registry assembly, `InterningTypeFactory`, lazily loading descriptors, argument validation. `-java-output-version 17`. |
| `reflectionCompiler` | api, `scala3-tasty-inspector` 3.9.0 (`Provided`) | Empty. |
| `ap0Domain` | none | Fixture of 17.3, one file per top-level class. |
| `ap0DomainMetadata` | domain, api | `Entity$$Reflection`, `Repository$$Reflection`, `User$$Reflection`, `UserRepository$$Reflection`, `anjunar.reflection.generated.ap0_domain.Module`, service file. |
| `ap0App` | domain, api | `AuditEntry` (annotated with the domain's `@Entity`, refers to `User`), `object Conformance` (main). |
| `ap0AppMetadata` | app, api | `AuditEntry$$Reflection`, `Conformance$$$Reflection` (in `Conformance$$Reflection.scala`), `anjunar.reflection.generated.ap0_app.Module`, service file. |
| `ap0Native` | app, both metadata projects, runtime | No sources. `run` (forked), `jvmConformance`, `nativeImage`, `nativeConformance`, `nativeCompare`, `agentTrace`. |
| root | aggregates all | `forbiddenApiCheck`. |

Application code (`ap0App`) compiles against `reflection-api` only; the runtime and the metadata projects reach it only on the run-time classpath of `ap0Native` (5.2, ADR-004, ADR-020). Size: api and runtime 1,669 lines of Scala including Scaladoc; fixtures 240 lines; hand-written metadata 578 lines for six classes.

## 3. How to run

On this machine, from Git Bash, sbt must be started in server mode: the sbt 2 thin client fails to start its server, and the error shows the launcher path cut at its first space (5.10). Run from the project root:

```text
sbt --server compile                     # everything
sbt --server ap0Native/run               # conformance main on the JVM (forked)
sbt --server forbiddenApiCheck           # ADR-007 bytecode scan; report in target/out/jvm/scala-3.9.0/anjunar-reflection/ap0/forbidden-api-scan.txt
sbt --server ap0Native/agentTrace        # 13.5 JVM agent trace, restricted to framework and application callers
sbt --server ap0Native/nativeCompare     # JVM run, native build, native run, comparison
```

`nativeCompare` writes everything to `target/out/jvm/scala-3.9.0/ap0-native/ap0/`: `jvm-stdout.txt`, `jvm-stderr.txt`, `native-image.args`, `native-image-build.log`, `ap0-conformance.exe`, `native-stdout.txt`, `native-stderr.txt`, `compare.txt`. The native build is

```text
native-image -cp <run-time classpath of ap0Native, 9 JARs> -J-Xmx8g --exact-reachability-metadata
             -H:+ReportExceptionStackTraces -o .../ap0-conformance com.acme.app.Conformance
```

passed through an argument file. No `--no-fallback`, no metadata file, no `-H:` configuration directory. The classpath is the project JARs (sbt 2 exports JARs), `scala3-library_3-3.9.0.jar` and the Scala 3.9.0 `scala-library.jar`; none of them contains `META-INF/native-image`.

All AP0 tasks are side-effecting; their keys are `@transient`, which makes sbt 2 run them on every call (verified by running each twice in one session).

## 4. Results

### 4.1 Conformance output

Standard output of the JVM run and of the native run. The two files are byte-identical (`compare.txt`: `result lines identical: true`); this is the native one:

```text
AP0 conformance suite (anjunar-reflection, runtime half)
[PASS] 01 discover compiled classes: 6 classes: AuditEntry, Conformance, Entity, Repository, User, UserRepository (SIMULATED: the metadata is hand-written, not generated)
[PASS] 02 type information and annotations: User is a Class extending Object with properties id, name, tags; @Entity(table = "users") structural and typed
[PASS] 03 parameterized types: tags: Map[String, Option[List[String]]] equals TypeToken; UserRepository as Repository[?]: [User]; TypeToken[List[A]] with A = User from scope: List[User]; without a token in scope: compile error
[PASS] 04 constructor invocation: com.acme.domain.User.<init>(id: UUID, name: String, tags: Map[String, Option[List[String]]]) -> User(name = Alice); one argument -> ArgumentCountException: com.acme.domain.User.<init>(id: UUID, name: String, tags: Map[String, Option[List[String]]]): expected 3 argument(s), got 1
[PASS] 05 property getter and setter: name read "Alice", wrote "Bob"; writing id -> ReadOnlyPropertyException: property com.acme.domain.User.id is read-only
[PASS] 06 method invocation: greet(String) -> "Hello Bob"; greet(Int) -> "BobBobBob"; greet(Int) with "3" -> ArgumentTypeException: com.acme.domain.User.greet(times: Int): parameter 'times' expects int, got java.lang.String; with null -> ArgumentTypeException
[PASS] 07 automatic registration: 2 metadata modules through ServiceLoader: ap0_app (ABI 1, 2 classes), ap0_domain (ABI 1, 4 classes)
[PASS] 08 lookup by name and annotation: find(com.acme.domain.User) ok; annotatedWith[Entity] = [AuditEntry, User]; ofInstance, subtypesOf[Repository[?]] and findObject ok
[PASS] 09 identical behaviour on JVM and native image: registry digest cff413fd over 6 classes; the JVM and native result lines are compared by ap0Native/nativeCompare
[PASS] 10 no run-time reflection or class-path scanning: checks 01-09 raised no reflection error; static proof: forbiddenApiCheck; native proof: this program as a native image built with --exact-reachability-metadata and no metadata file
RESULT: 10 passed, 0 failed
```

Standard error of the same runs (not compared; timings differ by platform):

```text
JVM:    # registry bootstrap (ServiceLoader, index merge): 76294 us
        # time to first descriptor with members (5 members of User): 98311 us
native: # registry bootstrap (ServiceLoader, index merge): 955 us
        # time to first descriptor with members (5 members of User): 1008 us
```

`compare.txt`:

```text
JVM exit code 0, wall 244 ms; native exit code 0, wall 29 ms
result lines identical: true
```

Check 09 hashes a dump of every descriptor (identity, kind, binary and run-time class name, type parameters, `tpe`, parents, base types, annotations, constructors, properties and methods with their types and run-time classes). The dump itself goes to standard error; JVM and native dumps are identical as well.

Check 03 includes the negative macro case: `scala.compiletime.testing.typeCheckErrors("def f[A] = anjunar.reflection.TypeToken[List[A]]")` must return exactly the macro's own error. The compiler evaluates it when `Conformance` is compiled.

### 4.2 Native build

| Measure | Value |
|---|---|
| Native build time (`native-image` own report) | 16.4 s, 29.5 s, 19.6 s and 16.1 s in four builds; the slow one ran while the parallel session was building (CPU load 9 instead of 13 to 15) |
| Wall time of the build task | 18.9 s, 31.7 s, 22.1 s, 18.3 s |
| Executable size | 14,544,896 bytes (13.87 MiB): code 6.66 MiB, image heap 6.81 MiB; identical in all builds |
| Peak RSS of the builder | 1.97 to 2.14 GiB (`-J-Xmx8g`) |
| Reachable | 4,154 types, 4,472 fields, 19,887 methods |
| Registered for reflection by Native Image itself | 92 types, 57 fields, 339 methods (JDK internals, the launcher, `ServiceLoader` providers; no metadata file is involved) |
| Warnings | `The build process encountered 2 warnings.` Native Image counts them but does not print them in non-interactive output; a build report (`--emit build-report`) did not show them either. Not identified. |
| Security report | `Binary includes Java deserialization.` Cause not investigated; the scan finds no Java serialization in api, runtime or metadata. Every Scala `object` has a `writeReplace` to `ModuleSerializationProxy`, which is a likely source. |

### 4.3 Time to first descriptor

Measured in the main with `System.nanoTime`, from the first line of `main` to after `Reflection.of[User]` plus the first access to its members (which loads `User$$Reflection` and builds its `ClassSpec`). Registry bootstrap is `Reflection.registry` alone (provider lookup, two `ServiceLoader` iterations, index merge). Eight JVM runs and seven native runs, all cold processes (four per platform from the build task, the rest standalone):

| | Registry bootstrap | First descriptor with members | Process wall time |
|---|---|---|---|
| JVM (HotSpot, GraalVM 25.3.4.1, no AOT cache) | 74 to 104 ms | 96 to 130 ms | 244 to 309 ms |
| Native image | 0.95 to 1.20 ms | 0.99 to 1.28 ms | 28 to 50 ms |

Process wall time is measured by the build task with `ProcessBuilder`. The highest JVM values come from runs while the native image was being built in parallel. On the JVM most of the 75 ms is class loading and initialisation of the framework, the Scala collections and `ServiceLoader`; the six-class registry itself is negligible. These are single-machine numbers for six classes; the 1,000-class measurement of 17.5 belongs to piece 4.

### 4.4 Forbidden-API scan

`sbt forbiddenApiCheck` reads every class file of `reflection-api`, `reflection-runtime` and both metadata projects with the JDK Class-File API and checks class constants, field and method references, name-and-type and method-type descriptors and the descriptors of the class's own members against ADR-007 and 13.1:

```text
Forbidden-API scan (ADR-007, architecture section 13.5)
reflection-api          120 class files,   8931 references checked, 125 invokedynamic constants (classes with lambdas: 6, with indy string concatenation: 14)
reflection-runtime       24 class files,   3644 references checked,  78 invokedynamic constants (classes with lambdas: 10, with indy string concatenation: 8)
ap0-domain-metadata       5 class files,    616 references checked,   0 invokedynamic constants (classes with lambdas: 0, with indy string concatenation: 0); generated code: must be 0
ap0-app-metadata          3 class files,    328 references checked,   0 invokedynamic constants (classes with lambdas: 0, with indy string concatenation: 0); generated code: must be 0
note: reflection-api: anjunar/reflection/ProviderHolder$ uses java.util.ServiceLoader (allowed for the two provider interfaces, ADR-007)
note: reflection-runtime: anjunar/reflection/runtime/RegistryAssembly$ uses java.util.ServiceLoader (allowed for the two provider interfaces, ADR-007)
[14 lines "exempt (compile time only): reflection-api: anjunar/reflection/internal/quoted/TypeLifter$ -> ..." elided here, see below]
result: PASS (0 violations, 14 exempt findings)
```

Forbidden: `java.lang.reflect.*` (including `Proxy` and `Array`); `VarHandle`; calls on `MethodHandles.Lookup` and `MethodHandles.lookup`/`privateLookupIn`/`publicLookup`; `sun.misc.Unsafe`, `jdk.internal.misc.Unsafe`; `ObjectInputStream`, `ObjectOutputStream`; `java.io.File*`, `java.nio.file.*`, `java.util.jar.*`, `java.util.zip.*`, `URLClassLoader`, `java.lang.module.*`; `Class.forName`, the introspecting `Class` methods, `Class.newInstance`, `Class.getResource*`; `ClassLoader.loadClass`/`findClass`/`defineClass`/`getResource*`; `scala.reflect.ClassTag` (13.1 rule 3); `scala.runtime.LazyVals` (13.1 rule 2); `scala.reflect.Selectable`; `scala.Enumeration`. Generated code additionally: no `invokedynamic` at all (ADR-006) and no `ServiceLoader`. `ServiceLoader` in api and runtime is listed as a note.

The 14 exempt findings are all in `anjunar.reflection.internal.quoted.TypeLifter$`: the `given ToExpr[Type]` there is an alias given, which compiles to a lazy val (5.3). That package runs only inside the compiler (ADR-007 does not restrict build-time code), so the findings are listed, not counted.

The scan found a real violation during development: an alias `given Ordering[SymbolId]` in `SymbolId` had compiled to a `VarHandle`-based lazy val. It was removed.

### 4.5 Agent trace (13.5, JVM row)

`sbt ap0Native/agentTrace` runs the conformance main under `native-image-agent` with a caller filter that keeps only accesses whose caller is in `anjunar.reflection.**` or `com.acme.**` (framework, metadata, fixtures). Recorded:

```json
{
  "resources": [
    { "glob": "META-INF/services/anjunar.reflection.spi.MetadataModule" },
    { "glob": "META-INF/services/anjunar.reflection.spi.ReflectionProvider" }
  ]
}
```

Exactly the two provider interfaces' service files and no reflection, JNI or serialization entry. The task fails if anything else is recorded.

Without the caller filter (agent defaults) the trace additionally contains the three provider classes (instantiated by `ServiceLoader`), `Conformance.main` and `String[]` (the launcher), `Boolean.getBoolean` (JNI), `java.lang.ClassValue`, and the fields `scala.collection.immutable.ArraySeq$.emptyImpl$lzy1` and `scala.math.BigDecimal$.cache$lzy1`: the Scala 3.9 standard library's lazy vals look their own fields up through `MethodHandles.Lookup.findVarHandle`. The native run needed no metadata for them (presumably Native Image folds these constant lookups at build time; the mechanism was not verified). They are reflection in the standard library, not in the framework.

### 4.6 `TypeToken` macro

Verified in addition to the conformance checks (scratch build against the api JAR):

| Expression | `tpe` |
|---|---|
| `TypeToken[Int \| String]`, `TypeToken[String \| Int]` | equal: `Union(String, Int)` |
| `TypeToken[(Int \| String) \| Long]` | `Union(String, Int, Long)`, flattened |
| `TypeToken[String]`, `TypeToken[AnyRef]` | `Class(java/lang/String#)`, `Class(java/lang/Object#)` (dealiased) |
| `TypeToken[Option[?]]`, `TypeToken[Seq[? <: CharSequence]]` | `Applied(Option, Wildcard(Nothing, Any))`, `Applied(immutable.Seq, Wildcard(Nothing, CharSequence))` |
| opaque `ids.UserId` | `Opaque(_empty_/ids.UserId#)`, not dealiased |
| `TypeToken[Pos.type]`, `TypeToken["x"]`, `TypeToken[42L]` | `Singleton(_empty_/Pos.)`, `Constant("x")`, `Constant(42L)` |
| `Int => String`, `(Int, String)`, `Array[Int]` | `Function1[Int, String]`, `Tuple2[Int, String]`, `Array[Int]` |
| `Comparable[String] & Serializable` | `Intersection(Serializable, Comparable[String])` |
| `Box[List]` | `Applied(Box, Class(immutable.List))` after eta-reduction (5.7) |
| `{ def x: Int }` | `Unsupported(refinement ...)` |
| `def composed[A: TypeToken, B: TypeToken] = TypeToken[Map[A, B \| Int]]` with `B = Long \| Int` | `Map[String, Union(Int, Long)]`: the union from scope is re-normalised at run time |
| `def f[A] = TypeToken[List[A]]`, `def g[A] = TypeToken[A]` | compile error: ``Cannot derive TypeToken[List[A]]: A is an abstract type and no TypeToken[A] is in scope. Add a context bound `A: TypeToken` or a `(using TypeToken[A])` parameter.`` No recursion. |

The shared conversion was also run from a TASTy Inspector over the fixture's `.tasty` files (scratch script, not part of the build). It produced exactly the parents, base types, member types and symbols written into the hand-written metadata; that is how the golden files were checked against the compiler's view.

## 5. Findings

### 5.1 Scala 3.9 compiles string interpolation to `invokedynamic`

With a JDK 9+ target, `s"..."` and string concatenation compile to `invokedynamic` with the bootstrap `StringConcatFactory.makeConcatWithConstants`. Every class that builds a message therefore has `java/lang/invoke/MethodHandles$Lookup` in its constant pool (bootstrap signature and `InnerClasses`), without performing any lookup. A scan that forbids the class name flags almost every class. The scan forbids calls on `Lookup` instead (5.12, P1). For generated code it follows that it must not interpolate strings; the SPI provides `noSuchMember` and `noSuchSlot` so that it never needs to.

### 5.2 `@switch` and small matches

`(index: @switch) match` with one or two `Int` cases plus the default compiles to comparisons; from three cases on to a `tableswitch`. Scala 3.9.0 gives no warning in either case, so the generator can always emit the annotation.

### 5.3 Alias givens are lazy vals

`given x: T = expr` without parameters compiles to a lazy val (`LazyVals`, `VarHandle`, `MethodHandles.lookup().findVarHandle`), which 13.1 rule 2 forbids in runtime and generated code. The scan caught one in `SymbolId`. Runtime and generated code must not contain alias givens (P2).

### 5.4 Typed array literals need no `ClassTag`

`_root_.scala.Array[E](...)`, including the empty `Array[E]()`, compiles to `anewarray` without any `ClassTag` (checked with `javap` and by the scan, which forbids `ClassTag` references). The runtime avoids `ArrayOps.map`, `toArray`, `Array.empty[T]`, `ArraySeq.from` and `Arrays.copyOf`, which need a `ClassTag` or reach `java.lang.reflect.Array`.

### 5.5 `ServiceLoader` with Scala providers in a native image

Both provider interfaces work with `--exact-reachability-metadata` and no metadata file: `RuntimeProvider` (a Scala class in `reflection-runtime`) and the two `Module` classes. Provider classes are Scala `final class`es with the default constructor; abstract classes as service types (`MetadataModule`, `ReflectionProvider`) work as well as interfaces.

### 5.6 The Class-File API from Scala 3.9.0 crashes the compiler

Scala 3.9.0 build code calling `ClassModel.methods()` failed: the compiler's class-file reader reports cyclic references among `jdk.internal.classfile.impl.*` (`BufferedMethodBuilder`, `MethodModel`) and then an `AssertionError: failure to resolve inner class` from `ClassfileParser` while it looks for import suggestions. The scan therefore reads class files in a small Java class (`project/ClassFileReferences.java`) whose signatures contain no Class-File API types; Scala calls it. ADR-016 has the generator use `java.lang.classfile`; the generator should isolate that code in Java sources the same way (P12).

### 5.7 What the compiler reports, and what the generator has to filter

From a TASTy Inspector run over the fixture (Scala 3.9.0):

* Every class carries `@scala.annotation.internal.SourceFile("...")`. Internal annotations must be dropped.
* `final class Entity(val table: String = "")` has a synthetic companion `Entity$` (flags `Synthetic | Module`) holding `$lessinit$greater$default$1` and a private `writeReplace`. Not described (7.4).
* `var name` appears as a `ValDef` with `Mutable | ParamAccessor` and, separately, as a `DefDef` `name_=` with `FieldAccessor | Mutable | ParamAccessor`. The setter must be folded into the property, not listed as a method.
* `Entity`'s parents are `scala.annotation.Annotation` and `scala.annotation.StaticAnnotation` (the compiler inserts the trait's superclass); its base classes are `Entity, StaticAnnotation, Annotation, Object, Matchable, Any`. A class extending only a trait (`UserRepository`) has parents `Object, Repository[User]`.
* Private members of an object (`private def check`) carry `Private | PrivateLocal | Local`.
* Class type parameters are found with `declaredTypes.filter(_.isTypeParam)`; `T` of `Repository` carries `Deferred | Local | Param | Private | PrivateLocal`.
* An unapplied type constructor argument (`List` in `Box[List]`) is reported as the eta-expansion `[A] =>> List[A]`. The conversion eta-reduces it to `Class(scala/collection/immutable/List#)`.
* `Symbol.info` is `@experimental` in 3.9.0; use `This(cls).tpe.memberType(sym)` and `baseType`.

### 5.8 The `TypeToken` recursion guard needs no experimental API

Inside the macro, `Expr.summon[TypeToken[A]]` for an abstract `A` finds a context-bound token if one is in lexical scope; otherwise it finds the companion's inline `derived` given. The summoned tree is then an unexpanded call to `derived`, so the macro detects it by symbol and reports its own error before any second expansion. `Implicits.searchIgnoring` is not needed.

### 5.9 Native Image and the Scala standard library

The runtime uses `Vector`, `ArrayBuffer` (`sortBy`), immutable and mutable `HashMap`, `Map.updated`, Scala 3 enums, case classes (`productElement`, `toString`), `MurmurHash3.caseClassHash`, `ConcurrentHashMap`, `AtomicReferenceArray`, `@volatile` with `synchronized`, lambdas and string interpolation. None of it needed metadata. The only reflective accesses of the standard library that the agent saw are its own lazy vals (4.5).

### 5.10 sbt 2.1.2 on this machine

* The thin client (default in sbt 2) fails from Git Bash: `Failed to start server: Cannot run program "C:/Program Files" ... CreateProcess error=5`; the path of the sbt installation (`C:\Program Files (x86)\sbt`) is cut at its first space. `sbt --server` (server in the foreground, no client) works. The parallel session reports that the thin client works from PowerShell but not from Git Bash (`docs/ap0/sbt-wiring.md`, 4.9); this session ran sbt from Git Bash only.
* Side-effecting tasks need `@transient` keys (or `Def.uncached`); otherwise sbt 2 caches them.
* sbt's summary line sometimes ends in `N errors` (`cache 0%, 34 onsite tasks, 1 error`) without any `[error]` line. In sbt's `ActionCache` this counts tasks whose result could not be stored in the cache ("Skipping cache storage due to error", logged at debug level only). It is not a build failure; the cause was not investigated here.
* In sbt 2 build code `File ** "*.class"` needs the `sbt.io.syntax` import; `java.nio.file.Files.walk` is used instead.

### 5.11 Primitive run-time classes

`ParameterSpec.runtimeClass` of an `Int` parameter is `classOf[Int]`, the primitive class `int`. `int.class.isInstance(x)` is false for every value, so validation maps primitive classes to their boxes by comparing class literals and rejects `null` for them. Messages print `int`, as the JDK does.

### 5.12 Lambdas in framework code

ADR-006 forbids lambdas in generated code; 2.3 restricts the "no run-time class generation" claim to classes the framework itself generates. The api and the runtime use lambdas (16 classes) and string concatenation (22 classes); on HotSpot each lambda makes the JDK spin a hidden class on first use. The scan reports the counts; it enforces zero only for generated code. Whether the runtime should avoid lambdas too is a decision for the architecture (P3).

## 6. Deviations from the architecture document

| # | Document | Implemented | Reason |
|---|---|---|---|
| D1 | 10.1: `trait MetadataModule`; 5.2: `ReflectionProvider` | `abstract class` for both | Methods can be added with a default later without breaking generated code compiled against the old ABI; `invokevirtual` instead of `invokeinterface`. `ServiceLoader` accepts abstract classes. |
| D2 | 9.2: module index as chunked string constants | `ModuleIndex(entries: Array[IndexEntry])`, one `IndexEntry` per class | Allowed by the brief. Readable and diffable; a string encoding can be added later as another constructor path. |
| D3 | 9.3: "run-time class to slot" | Index holds binary names; `forClass` uses `Class.getName` | Class literals in the index would load every application class at bootstrap; names load nothing. |
| D4 | 4.4: `PropertySpec(..., getter = 0, setter = -1)` without a rule | Explicit rules: separate index spaces per operation; getter = position, setter = position or -1; numbering of annotation instances across the class | The doc's example implies but does not state them (P10). |
| D5 | 10.1: `ClassMetadata` with `update`, `…WithDefaults`, `newArray`, `newProxy` | `spec`, `construct`, `get`, `set`, `invoke`, `instance`, `annotationInstance`, `noSuchMember` | 17.7 puts copy-based update and default arguments out of scope; `newArray` is not needed by any check. These can be added with an ABI version step. `newProxy` will not be added: proxies are to be JDK interface proxies (see 6.1). |
| D6 | 6.3: `Annotated(underlying, annotations: Seq[Annotation])`; 8.1: `AnnotationValue.Nested(Annotation)` | `Seq[AnnotationData]`, `Nested(AnnotationData)`; `AnnotationData(annotationType, names, values)` is a case class | `Annotation` (8.1) carries a typed instance and is a trait; `Type` must compare structurally (P4). |
| D7 | 7.2, 9.4 | AP0 subset of the API; added `ClassRegistry.bySymbol`, `TypeToken.apply`, structural `equals` on `TypeToken`, `ModuleInfo(id, abiVersion, classes)` | `Reflection.find` needs a lookup by symbol; `ModuleInfo` is not defined in the doc. Left out per 17.7: modifiers, visibility, fields, parameter lists, invocability, nested and companion links, enums, `resolveMethod`, `declared`, `newArray`, `proxy`, `typeInfo`, `metaAnnotatedWith`. |
| D8 | 9.4: `subtypesOf[Repository[User]]` by conformance | Class-based; if `T` has type arguments other than `?`, the base type must equal `T` | No type algebra in AP0 (17.7). |
| D9 | 9.3: descriptor materialised on first access to its slot | Two levels: a descriptor shell (from the index) on first access to the slot, the metadata class and `ClassSpec` on first access to members | `registry.classes` "forces nothing" (9.4) yet returns descriptors with names and kinds. |
| D10 | 7.2: `baseTypes` "linearisation" | Starts with the class itself (`Repository[T]`, `Conformance.type` for an object) and includes `Object`, `Matchable`, `Any` | Mirrors the compiler's `baseClasses` (P7). |
| D11 | 9.2: `<Class>$$Reflection` | `<simple binary name>$$Reflection`; `object Conformance` gives `Conformance$$$Reflection` | Objects and companions need distinct names (P8). |
| D12 | 7.5 | Exceptions raised by AP0 only: `ReflectionException`, `UnknownTypeException`, `ReadOnlyPropertyException`, `ArgumentCountException`, `ArgumentTypeException`, `AnnotationInstanceUnavailable`, `MetadataAbiException`, `RegistryConflictException` | Brief: "the exceptions of 7.5 that AP0 raises". |
| D13 | 10.5: instantiate type parameters to upper bounds | Done: `ClassMetadata[Repository[Any]]` | As specified; recorded because the doc's example has no generic class. |
| D14 | 17.2: `ap0/native` builds and runs the executable | Also two projects `ap0/domain-metadata` and `ap0/app-metadata` for the hand-written metadata | Brief, item 5: keep them swappable for generated code. `ap0/native` is the only project that sees them. |
| D15 | 17.2: fixture and app also built with Scala 3.10.1 | Not done | The brief fixes Scala 3.9.0 for this piece. |
| D16 | 17.4 check 9 | The main prints a digest of the whole registry; the comparison is done by `ap0Native/nativeCompare` | A process cannot compare itself with the other platform. |
| D17 | 17.3: `app` adds "one class of its own" | `AuditEntry`, annotated with the domain's `@Entity`, plus `object Conformance` (the main), which is described as a public top-level object | Exercises cross-module annotation lookup (`annotatedWith[Entity]` spans both modules) and `ObjectDescriptor`. |
| D18 | 6.3: `Lambda(parameters: Seq[TypeParameterInfo], body)` | Kept, `TypeParameterInfo(name, variance, lowerBound, upperBound)`; the conversion never produces it except through eta-reduction | Parameter binding inside lambdas is unspecified (P5). |
| D19 | Brief: forbidden-API check "a test or task" | Task `forbiddenApiCheck` in build code, plus a second task `ap0Native/agentTrace` | The agent trace is the JVM row of 13.5 and part of 17.4 requirement 10. |

### 6.1 Architecture changes announced after this piece was built

Two changes were announced by the architecture session on 2026-12-01, after the implementation above; `docs/ARCHITECTURE.md` is being updated accordingly.

| Change | State of this piece |
|---|---|
| Proxies become JDK interface proxies (`java.lang.reflect.Proxy`) instead of generated proxy classes; nothing proxy-related goes into `ClassMetadata` or the SPI, and AP0 leaves proxies out entirely. | Already the case: the SPI has no `newProxy` and no proxy type; no proxy code exists. `java.lang.reflect.Proxy` remains forbidden by the scan through the `java/lang/reflect/` rule; it is to be allowed later only inside the runtime's proxy factory. |
| ADR-022: only Scala annotations are modelled; `Annotation` has no `origin` field; no Java-annotation handling. | Already the case: `Annotation` was implemented without `origin` (and without `site` and `metaAnnotations`, see D7), and nothing reads Java annotations. The Scaladoc of `Annotation` now cites ADR-022. `ClassKind` still lists the Java class kinds of 7.2, including `JavaAnnotation`; they describe classes, not annotation occurrences, and are not produced by AP0. Whether `JavaAnnotation` is still needed under ADR-022 is for the architecture to decide. |

## 7. Proposed corrections to the architecture document

The document was not edited. Proposals, by section:

| # | Section | Problem | Proposal |
|---|---|---|---|
| P1 | ADR-007 | "lookups through `MethodHandles.Lookup`" can be read as "any reference to `Lookup`". Every class with a lambda or (Scala 3.9, JDK 9+ target) a string interpolation references `Lookup` in its bootstrap signature. | Forbid calls on `MethodHandles.Lookup` and calls of `MethodHandles.lookup`, `privateLookupIn`, `publicLookup`; state that bootstrap signatures are not lookups. |
| P2 | 13.1 rule 2 | Alias givens without parameters compile to lazy vals (5.3). | "No `lazy val` and no alias `given` without parameters; use `given … with` or a `val` in an object." |
| P3 | 2.3, ADR-006, 13.1 | Whether framework code (api, runtime) may use lambdas and indy string concatenation is not stated; on HotSpot both make the JDK spin hidden classes. | Decide explicitly. AP0 allows both in framework code and reports counts; generated code must contain no `invokedynamic` at all, which also rules out string interpolation there. |
| P4 | 6.3, 8.1 | `Type.Annotated` and `AnnotationValue.Nested` hold `Annotation`, which has a typed instance; `Type` cannot compare structurally then. | Introduce the structural `AnnotationData(annotationType, names, values)`; `Annotation` exposes it. |
| P5 | 6.3 | `Lambda` parameters have no owner `SymbolId` for `Param(owner, index)`, and with names in `TypeParameterInfo` equality is not alpha-equivalence. | Reference lambda parameters by index relative to the lambda (de Bruijn style) and leave names out of equality. |
| P6 | 6.6 rule 3 | "Canonical order" of union and intersection members is undefined. | Define it. AP0 orders by a canonical rendering with full `SymbolId`s (`Type.canonicalKey`). |
| P7 | 7.2 | `baseTypes` "linearisation": unclear whether it includes the class itself and `Object`/`Matchable`/`Any`. | Include both, as the compiler's `baseClasses` does (AP0 behaviour). |
| P8 | 9.2, ADR-004 | `<Class>$$Reflection` does not cover objects or companion pairs. | `<simple binary name>$$Reflection` in the file `<top-level class>$$Reflection.scala`. |
| P9 | 5.4, 9.2 | Derivation of the module id is unspecified. | `[a-z][a-z0-9_]*` from sbt `moduleName`, lower-cased, other characters replaced by `_`; equal to the module class's last package segment. Uniqueness across organisations is then not guaranteed; consider including the organisation. |
| P10 | 4.4, 10.1 | Index conventions, the type argument `T` of `ClassMetadata` for generic classes, the order of local type values, and the numbering of annotation instances are not specified. | Adopt the rules in the Scaladoc of `anjunar.reflection.spi` (summarised in section 8). |
| P11 | 4.4 | The example uses `import _root_.anjunar.reflection.spi.*`, `ClassSpec(...)` without `new`, an unrooted `classOf`, and `t.cls(...)` with `t` as the factory name. | Show the AP0 shape: no imports, `new`, `_root_.scala.Predef.classOf`, factory parameter `types`, locals `t<n>`. |
| P12 | ADR-016, 3.1 | Calling `java.lang.classfile` from Scala 3.9.0 can crash the compiler (5.6). | Put Class-File API code in Java sources inside `reflection-compiler`. |
| P13 | 13.5 | The agent row does not say how to restrict recording to framework calls. | Caller filter `{"rules":[{"excludeClasses":"**"},{"includeClasses":"anjunar.reflection.**"},{"includeClasses":"<application packages>.**"}]}`; expected result: exactly the two `META-INF/services` resources (4.5). Note that the Scala standard library itself performs reflective `VarHandle` lookups for its lazy vals, which the agent records without the filter. |
| P14 | 6.9, 10.3 | "validates every argument with `parameter.runtimeClass.isInstance`" fails for primitive parameters, whose class is `int`. | State that primitive classes are compared through their boxes (5.11). |
| P15 | 9.3 | Index entry "run-time class" would load application classes at bootstrap. | Use binary names (D3). |
| P16 | 9.4 | `ModuleInfo` is used but not defined; a lookup by `SymbolId` is missing. | `ModuleInfo(id, abiVersion, classes)`; `ClassRegistry.bySymbol(SymbolId)`. |
| P17 | 17.2 | The layout has no place for golden metadata and does not say what `ap0/native` depends on. | Add the metadata projects (or the generated configuration) and the dependency list of `ap0/native` (2). |
| P18 | 17.4 | Check 9 cannot be decided inside the program. | Say that the harness compares the outputs; the program contributes a digest of its registry. |
| P19 | 16.3, 1 | A-1 and A-2 are still marked as assumptions. | Mark as verified for the AP0 shape on Windows with GraalVM 25.3.4.1; Linux pending. |
| P20 | 12.1, E-17 | sbt 2's thin client does not start its server from Git Bash when sbt is installed under a path with spaces; side-effecting tasks must opt out of the task cache. | Record both in the build-integration notes. |
| P21 | 13.2 / security | Native Image reports "Binary includes Java deserialization" for an image whose framework code does no serialization. | Investigate in phase 6 (likely `ModuleSerializationProxy` from Scala objects' `writeReplace`). |

## 8. For the generator: the exact shape of the metadata files

The golden files are `ap0/domain-metadata/src/main/{scala,resources}` and `ap0/app-metadata/src/main/{scala,resources}`. Generating for `ap0/domain` and `ap0/app` should reproduce them byte for byte. The normative description is the Scaladoc of `anjunar.reflection.spi` (`MetadataModule`, `ClassMetadata`, `ClassSpec` and the other specs, `TypeFactory`); the rules below are what the golden files follow in addition.

### 8.1 Files and names

* Per module: `anjunar/reflection/generated/<module id>/Module.scala` with `final class Module extends _root_.anjunar.reflection.spi.MetadataModule`, and `META-INF/services/anjunar.reflection.spi.MetadataModule` containing `anjunar.reflection.generated.<module id>.Module` and a final newline. Module ids: `ap0_domain`, `ap0_app` (from `ap0-domain`, `ap0-app`).
* Per described class: `<package path>/<top-level class>$$Reflection.scala`, holding `final class` `` `<simple binary name>$$Reflection` `` for the class, its companion object and nested classes. `object Conformance` gives the class `` `Conformance$$$Reflection` `` in `Conformance$$Reflection.scala`.
* Header, two lines: `// GENERATED by anjunar-reflection, ABI 1. Do not edit.` and `// Source: <path of the .tasty file relative to the class directory, with '/'>` (module files: `// Source: module <id>`). Then `package <package>`, a blank line, the class.
* Files end with a newline, use `\n`, UTF-8, two-space indentation, Scala 3 braceless syntax (`:` after the class header).

### 8.2 What is described

* Every public top-level class, trait and object of the module; not: compiler-synthesised companions (`Synthetic | Module`), private or `private[this]` members, the `name_=` setter as a method, `writeReplace`, default getters, constructors of traits and objects.
* Class-level annotations without `scala.annotation.internal.*`.
* Properties: public `val`/`var` (including constructor `val`/`var`) and public `def`s without any parameter clause (`PropertyKind.Def`), in declaration order. Methods: the other public `def`s, in declaration order.
* `parents`: the types of `ClassDef.parents` as the compiler reports them. `baseTypes`: `This(cls).tpe.baseClasses.map(This(cls).tpe.baseType)`, self first. `IndexEntry.baseClasses`: the `SymbolId`s of `baseClasses` without the class itself. `IndexEntry.annotations`: annotation class `SymbolId`s of the class-level annotations, one per occurrence.
* Types through `anjunar.reflection.internal.quoted.TypeConversion` (`TypeConversion[quotes.type](quotes)` in the Inspector), symbols through its `symbolId`.

### 8.3 Module class

```scala
  override def id: _root_.java.lang.String = "<module id>"

  override def abiVersion: _root_.scala.Int = 1

  override def index: _root_.anjunar.reflection.spi.ModuleIndex =
    new _root_.anjunar.reflection.spi.ModuleIndex(
      _root_.scala.Array[_root_.anjunar.reflection.spi.IndexEntry](
        new _root_.anjunar.reflection.spi.IndexEntry(
          id = ..., fullName = ..., binaryName = ..., kind = ..., annotations = ..., baseClasses = ...   // one argument per line
        ),
        ...
      )
    )

  override def load(slot: _root_.scala.Int): _root_.anjunar.reflection.spi.ClassMetadata[?] =
    (slot: @_root_.scala.annotation.switch) match
      case 0 => new _root_.com.acme.domain.`Entity$$Reflection`()
      ...
      case _ => noSuchSlot(slot)
```

Entries sorted by `SymbolId` in `String.compareTo` order; slot = position.

### 8.4 Metadata class

* `extends _root_.anjunar.reflection.spi.ClassMetadata[T]` with `T` = the class applied to the upper bounds of its type parameters (`Repository[_root_.scala.Any]`) or `O.type` for an object.
* `spec(types: _root_.anjunar.reflection.spi.TypeFactory)` first binds every distinct `Type` to `val t<n>` (from `t0`), in order of first use while walking the `ClassSpec` arguments in parameter order (type parameter bounds, parents, base types, annotation values, constructors with their parameters, properties, methods with parameters then return type), post-order (`t8 = List`, `t9 = applied(t8, t5)`). It then returns `new _root_.anjunar.reflection.spi.ClassSpec(...)`.
* Every spec object is built with `new` and named arguments in declaration order, one argument per line, each nesting level indented by two spaces, closing parenthesis on its own line.
* Arrays: `_root_.scala.Array[E](...)` with `E` rooted. Arrays of spec objects (`new …`): one element per line. Arrays of strings, `t<n>` locals and `AnnotationValue`s: inline on one line regardless of length. Empty arrays: `_root_.scala.Array[E]()`.
* `runtimeClass`: `_root_.scala.Predef.classOf[C]`, with `?` for every type parameter (`classOf[_root_.scala.collection.immutable.Map[?, ?]]`), the primitive (`classOf[_root_.scala.Int]`), arrays with their element type (`classOf[_root_.scala.Array[_root_.java.lang.String]]`), objects as `O.type`.
* Dispatch methods appear in the order `construct`, `get`, `set`, `invoke`, `annotationInstance`, `instance`, each only if the class has a case for it, separated by blank lines. Signatures fully rooted, e.g. `override def get(index: _root_.scala.Int, target: _root_.com.acme.domain.User): _root_.scala.Any =`, body on the next line: `(index: @_root_.scala.annotation.switch) match`, one `case n =>` per index in ascending order, `case _ => noSuchMember(index)` last.
* A case body that fits a single call with at most one argument stays on the `case` line; a constructor call with two or more arguments puts each argument on its own line under `case n =>`.
* Casts: `args(i).asInstanceOf[<declared parameter type, rendered fully rooted with its type arguments>]`, setters `value.asInstanceOf[...]`. Calls by name, as in source: `target.greet(...)`, `target.name = ...`, `new _root_.com.acme.domain.User(...)`, `target.describe` for a parameterless `def`.
* Annotation instances: `new <annotation class>(<explicit arguments as written, named>)`, e.g. `new _root_.com.acme.domain.Entity(table = "users")`.
* `instance` for objects: `override def instance: _root_.com.acme.app.Conformance.type = _root_.com.acme.app.Conformance`.
* No string interpolation, no lambdas, no `lazy val`, no alias `given`, no imports. The forbidden-API scan enforces zero `invokedynamic` in generated classes.

## 9. Not done, open

* Discovery is simulated (requirement 1). The real proof needs the generator (piece 3).
* Runs on Windows only; 17.6 also requires Linux.
* The measurements of 17.5 that concern the generator, the second compilation pass and a 1,000-class module belong to pieces 3 and 4.
* Concurrency (L5), Scala 3.10.1 cross-build of the fixture (17.2) and the AOT-cache configuration (13.6) are not part of this piece.
* The two unprinted native-image warnings (4.2) and the cause of the "Java deserialization" security note are not identified.
* The positive `TypeToken` cases of 4.6 were checked in a scratch build; only check 03's cases and the negative case are part of the conformance main.
