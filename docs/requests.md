# Requests from the Scala EE family

What the family's other members have asked of Scala EE Reflection since the freeze of 1.0, and where each stands.
The Anjunar stack audit found these requests recorded only by the members that made them, or only on unmerged
branches (its F-AS1); its plan's A-R3 records them here. CDI's RR-1 to RR-30, which 1.0 met or decided, are in the
architecture document, 11.9.

Read on 2026-12-08: CDI `master` (`docs/ARCHITECTURE.md`, section 14), the JSON mapper `master` `777ac67`
(`docs/ARCHITECTURE.md`, 8.3 and 20.4; `docs/j0/report.md`), JAX-RS `master` `846fd5b` (`docs/ARCHITECTURE.md`, 9.4 and
17.4; `docs/rs0/report.md`, `docs/rs1/report.md`), Servlet `1.0.x` `15349d1` (`docs/ARCHITECTURE.md`, 17.4;
`docs/s5/report.md`), the ORM `master` `2785633` (`docs/ARCHITECTURE.md`, 10.4) and `f1a18b0` (WP13), Validation `master` `afa06ba`
(`docs/ARCHITECTURE.md`, 9.2), Scala EE UI `master` `64a3a4f` (`docs/evidence/E-UI18-ember-and-stack-editor.md`). The ids are the requesters' own.

States: **met** (in a release or on a branch named), **planned** (an item of the stack plan, with its line), **open**
(recorded, not planned), **not needed** (the requester withdrew it or found another way).

## CDI

| Id | Request | Why | State |
|---|---|---|---|
| RR-31 | Type information for the wrapper classes of primitives (`java.lang.Integer` and the others, with `Number` and `Comparable`) without a signature that names them | `Int` and `java.lang.Integer` are one bean type (CDI S §2.2.1); a Java bound of a required wildcard (`? <: Number`) must be checked against the wrapper, which Scala signatures never name (CDI E-C30 F6) | Open |
| RR-33 | The proxy shape of a type argument: a parameter of type `InterceptionFactory[T]` requests the shape of `T` as `@proxiedResult` does for a result type, and for a class `T` its S5 | Today only another request registers that shape (a normal-scoped producer of `T`, a `@Delegate` of `T`, a scope or binding on `T`'s class, `cdiProxyShapes`); otherwise CDI reports C207 (CDI E-C33) | Open |
| RR-34 | The per-class metadata classes (`<Class>$$Reflection`) initialisable at image build time without the application's packages: named for the image builder, for example by a generated `native-image.properties` with `--initialize-at-build-time` for exactly those classes, or placed in a package of Reflection's | Under CDI's ADR-C18 the image builder refuses the descriptors the container's definitions hold unless their packages are initialised at build time, so an application must initialise its own packages at build time (CDI E-C44) | Open |
| RR-35 | A JAR of a described module that MiMa can read: generated class files without the TASTy attribute where the plugin leaves their TASTy files out (Q-18), or a setting that keeps those files for a module whose compatibility is checked | MiMa reads the TASTy file a class file names and fails without it (`NoSuchFileException: …$$Reflection.tasty`); every member keeps the files with a setting of its own in its `apiCheck` (CDI E-C52) | Met for 1.1.0 on `master` (A-R2): the plugin's setting `reflectionKeepGeneratedTasty` keeps the generated classes' TASTy files in the JAR (`reflection/basic`) |

## The JSON mapper

| Id | Request | Why | State |
|---|---|---|---|
| RR-J1 | The documented order of `properties`, own members before inherited ones; joins Validation's RR-V4 | The mapper writes properties in Reflection's order | Met for 1.0.2 on `1.0.x` with RR-V4 (`c3d1f5d`) |
| RR-J2 | The construction of annotations reachable per annotation class that a program asks for, not for every described class at once | Reading `@JsonProperty` keeps Validation's `@Constraint` construction, and with it 39 of its 58 validators, in a browser bundle (mapper F-J3) | Not needed: the owner accepted the cost on 2026-12-08 (the mapper's XR-J6, its alternative, not made either) |
| RR-J3 | The TASTy inspector stopped on a Scala.js source that calls `js.JSON.stringify` (R111): a reproduction, and a fix or a documented limit | Mapper F-J13; Servlet keeps its Node.js engine out of described modules for the same reason | Met in 1.0.1: ADR-030, a Scala.js module's TASTy is read under `-scalajs` (`0f3c37d`) |

## JAX-RS

| Id | Request | Why | State |
|---|---|---|---|
| RR-RS1 | A `val` of a stable object whose type is a final class as an argument of a `@reflect` annotation (R102 today) | `@UseView(BlogPost.full)`; the form with an object that holds the view works meanwhile (JAX-RS F-RS0-1) | Open; not needed by JAX-RS, recorded for after 1.0 by its owner's decision (its E-RS4) |
| RR-RS2 | The TASTy inspector fails on a call of `js.Promise#then` with its static type in a Scala.js module (R111) | JAX-RS F-RS0-10; its `fetch` engine calls it dynamically | Met in 1.0.1 by ADR-030; a regression test on `1.0.x` (`510ca35`, F-B1) |
| RR-RS3 | A described class names its members that carry annotations but are not described (a private or protected resource method of a class without `PrivateAccess`), so that a framework can report them | Such a method is not seen, and the class deploys without it (JAX-RS C74, F-RS1-4) | Met at build time for 1.0.2 on `1.0.x` (`5eebce7`, the stack audit's F-AS23): warning R117 names each such member that carries a framework annotation; CDI reports it as C134. Not in the run-time API |

## Servlet

| Id | Request | Why | State |
|---|---|---|---|
| RR-S1 | A property whose setter takes another type than its getter returns (`def characterEncoding: Option[String]` with `def characterEncoding_=(encoding: String)`) gets a descriptor that does not compile: the generated setter call casts to the getter's type | Servlet's request uses `setCharacterEncoding` instead until then; `ServletResponse`'s `contentType_=` and `contentLength_=` keep the shape under `@unreflected` (Servlet S5, E-S15). Setters are paired with getters by name only (`Extractor.scala`, `pairedSetters`) **[I]** | Met for 1.1.0 on `master` (A-R2): a setter is paired only when the getter's type conforms to its parameter type; otherwise the property is read-only and the setter a method of its own, also in proxies (`reflection/setter-types`) |

## The ORM

| Id | Request | Why | State |
|---|---|---|---|
| (positions) | `ormValidate`'s findings name class and member, "not yet a source position" (ORM 10.4, E-O25, E-O26) | Diagnostics placed in the source and in an IDE, as CDI's are | Nothing to build: Reflection 1.0 records positions (the side file `<module>.positions` and `SourcePositions`, 9.2, CDI's RR-12), which `cdiValidate` uses; parameters have none (16.6). The ORM's to take up |
| (secondary constructors) | A typed instance for an annotation written through a secondary constructor with arguments: `@Column("x")` calls the 1.0 shape `this(name)` kept beside a widened primary constructor `(name, length = 255, ...)` | Each such occurrence had no instance (R102), so `annotation[Column]` missed it and every `@Column("x")` would have vanished; the ORM's WP13 added `@Length`, `@Precision` and `@UniqueAcrossTenants` instead (`f1a18b0`), reported through the coordinator on 2026-12-08 | Met for 1.1.0 on `master` (plan M6): an instance through any public secondary constructor that generated code selects; one with a repeated parameter still has none |

## Scala EE UI

| Id | Request | Why | State |
|---|---|---|---|
| F-UI18-2 | A class marked `@reflect` and declared `private[pkg]` is described, or the build says why not | It compiled without a word and had no descriptor at run time; the Anjunar stack's editor code made three such classes public (UI's E-UI18, the stack plan's A-U4) | Met for 1.1.0 on `master` (plan M7): warning R118 names such a class, and any other root of the `Annotated` scope that is not public, with the fix; non-public classes stay undescribed (7.4) |

## Validation

| Id | Request | State |
|---|---|---|
| RR-V1 | In `reflectionScope := Annotated`, a class is a root also when one of its members or constructor parameters carries an annotation whose class carries `@reflect` | Met for 1.1.0 on `master` (built on `claude/loving-faraday-6fc495`, M2; merged in `16a38ec`, A-R2) |
| RR-V2 | `Type.Annotated` for annotated type arguments, with a renderer, so that `List[String @NotBlank]` is invocable and updatable | Met for 1.1.0 on `master` (M1: annotated types render as their underlying type; merged in `16a38ec`) |
| RR-V3 | Annotations on the constructor parameters of annotation classes | Met in 1.0 |
| RR-V4 | `properties` in declaration order, inherited members by a documented rule | Met for 1.0.2 on `1.0.x` (`c3d1f5d`), documented and pinned on every platform |
| RR-V5 | Static conformance of a declared `Type` to a validator's value class | The algebra exists since phase 4 (`Type.conformsTo`, 6.8); Validation's build check does not use it yet, which is Validation's to take up |
| RR-V6 | Published artifacts record the git revision they were built from | Met for 1.0.2 on `1.0.x` (`346dd4c`, `46aa96f`): `Git-Revision` in every JAR's manifest |
| RR-V7 | On Scala.js, a described class's metadata is linked only where the program reaches the class (per-class reach) | Open: a design note on `claude/loving-faraday-6fc495` (M4), not built |
| RR-V8 | A class's first `runtimeClass`, `properties` and effective `annotations`, cold on the JVM, within a small part of Validation's 5 ms per class | Met for 1.1.0 on `master` (M3: no closures on the first-read path, measured; merged in `16a38ec`) |

The changes on `1.0.x` reached `master` with the merge `1f46b03`, those of `claude/loving-faraday-6fc495` with `16a38ec` (A-R2).
