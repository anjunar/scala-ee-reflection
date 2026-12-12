# Scala EE Reflection 1.0: user guide

Scala EE Reflection describes the classes of a Scala 3 build at build time and gives the program a registry of those
descriptions at run time: classes, constructors, properties, methods, parameters, annotations with typed instances,
sealed hierarchies, enums, Scala types with conformance, and generated proxies for frameworks. Nothing at run time uses
`java.lang.reflect`, so the same program runs on the JVM, in a GraalVM native image without reflection configuration,
on Scala.js and on Scala Native.

This guide is for application developers. Framework authors read [framework-authors.md](framework-authors.md) next;
the supported versions and the compatibility promise are in [compatibility.md](compatibility.md); every public name of
1.0 is listed in [api-1.0.md](api-1.0.md). The design behind it is [docs/ARCHITECTURE.md](../ARCHITECTURE.md); section
numbers below (9.1, 12.2, ...) refer to it.

## 1. How it works

1. sbt compiles the project as usual.
2. The plugin runs the generator over the project's own TASTy files (the TASTy Inspector of the project's Scala
   version). It writes Scala sources: one metadata class per described class and one module class per build module.
3. A second compilation of the same configuration compiles those sources; the classes go into the project's JAR next to
   the application's classes.
4. At run time the first use of `Reflection` assembles the registry from every metadata module on the class path
   (`java.util.ServiceLoader` on the JVM and in a native image; a module list that the plugin generates for the linked
   program on Scala.js and Scala Native). A class's metadata is decoded when its descriptor is first used.

`compile` includes steps 2 and 3, so a failed generation fails `compile`. Nothing has to be registered by hand.

## 2. Setting up a build

sbt 2.1 and Scala 3.9 (LTS) or 3.10 ([compatibility.md](compatibility.md)).

```scala
// project/plugins.sbt
addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % "1.1.0")

// build.sbt
lazy val domain = project.enablePlugins(ScalaEeReflectionPlugin)
```

The plugin is not triggered automatically: every project that should be described enables it. Enabling it adds
`scala-ee-reflection-api` to the compile class path and `scala-ee-reflection-runtime` to the run-time class path (on
Scala.js and Scala Native both to the compile class path, which their linkers read), each for the project's platform,
and resolves the generator in the plugin's own version.

A Scala.js or Scala Native project enables the platform plugin as well; nothing else changes:

```scala
lazy val web = project.enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
lazy val cli = project.enablePlugins(ScalaNativePlugin, ScalaEeReflectionPlugin)
```

The samples [samples/hello](../../samples/hello), [samples/hello-js](../../samples/hello-js) and
[samples/hello-native](../../samples/hello-native) are complete builds of this kind.

The plugin leaves the TASTy files of the generated `$$Reflection` classes out of the project's JAR: nothing at run time
reads them. MiMa and TASTy-MiMa do, and fail on such a JAR (`NoSuchFileException: ...$$Reflection.tasty`). A project
whose JAR they check sets, since 1.1.0:

```scala
lazy val domain = project.enablePlugins(ScalaEeReflectionPlugin).settings(reflectionKeepGeneratedTasty := true)
```

## 3. Reading the registry

```scala
import com.anjunar.scalaee.reflection.*

final class Greeting(val language: String, var text: String):
  def greet(name: String): String = text + ", " + name + "!"

val greeting: ClassDescriptor[Greeting] = Reflection.of[Greeting]
val hello    = greeting.constructors.head.newInstance("en", "Hello")
val text     = greeting.property("text").flatMap(_.typed[String]).get   // Property[Greeting, String]
text.get(hello)                                                          // "Hello"
text.set(hello, "Hi")
greeting.methodsNamed("greet").head.invoke(hello, "world")               // "Hi, world!"
```

The entry points are on `Reflection`:

| Call | Result |
|---|---|
| `Reflection.of[T]` | the descriptor of `T`'s class; `UnknownTypeException` if it is not described |
| `Reflection.find[T]` | the same as an `Option` |
| `Reflection.ofInstance(value)` | the descriptor of a value's class (an enum case gives its enum; an intercepted instance or class proxy gives the bean class) |
| `Reflection.typeOf[T]` | the canonical `Type` of `T` as written at the call site |
| `Reflection.registry` | the `ClassRegistry`: every class, lookup by name, symbol or `Class`, annotation and subtype queries, type information, the modules found, the proxy factory, assembly warnings |

A `ClassDescriptor[T]` has the class's kind, modifiers, companion, enclosing and nested classes, sealed children, type
parameters, super and base types, constructors, properties, methods and fields (with `declared` for the declared ones
only), annotations, `isInstance` and `newArray`.

**Properties** unite a `val` or `var` with its getter, setter and primary-constructor parameter (7.2). `get`, `set` and
`setAny` read and write; `updated` makes a copy of a case-class instance with the property changed. `typed[W]` gives the
property with its value type when `W` is that type (equality of canonical types; conformance is `Type.conformsTo`).
Because `Property` is a common name, a program that also has its own `Property` imports this one under another name:

```scala
import com.anjunar.scalaee.reflection.{Property as MemberProperty, *}
```

**The order of properties** (a promise since 1.0.2; the order is the same in 1.0.0 and 1.0.1, which did not document it).
`declared.properties` lists the properties a class declares, in this order:

1. the primary constructor's `val` and `var` parameters, clause by clause, as written (every parameter of a case
   class's first clause is a `val`; a parameter without `val` or `var` is no property);
2. the members of its body as written: `val`, `var`, `lazy val` and parameterless `def`, whatever the kind, each in its
   place (`def x_=(v)` next to `def x` makes `x` writable and adds nothing). With `derives PrivateAccess` its private
   and protected properties are included, each in its place;
3. the members flattened into it from ancestors without a descriptor (7.4: a library trait, a qualified-private trait):
   ancestor by ancestor in linearisation order, each one's members as written, without those the class or a nearer
   ancestor overrides.

`properties` lists the same, then the properties of each described base class and trait in linearisation order,
nearest first, so that `class C extends A, B` lists `C`'s, then `B`'s, then `A`'s. Each base contributes its own
`declared.properties` in their order (an ancestor without a descriptor that a described base extends is flattened into
that base, and its members come with it), without its private members and without a property that one listed before
overrides or has the name of. A base reached twice (a diamond) contributes once, at its place in the linearisation.
The members of `Any`, `AnyRef`, `Object` and `Product` are never listed.

```scala
open class Entity(val id: Long):
  val createdBy: String = "system"
  def label: String     = "entity " + id

trait Timestamped:
  val created: Long = 0L

class Article(val title: String, val body: String, id: Long) extends Entity(id), Timestamped:
  override def label: String = "article " + title

Reflection.of[Article].declared.properties.map(_.name)   // title, body, label
Reflection.of[Article].properties.map(_.name)            // title, body, label, created, id, createdBy
```

A Java class declares its record components first, in the order of the canonical constructor, then its bean
properties (`getX()`, `isX()` for a `boolean`) in the order of the methods in its class file, then its public fields
in the order of the fields there; javac writes both in declaration order. Its static fields are the properties of its
companion, in the same order. Members of Java ancestors without a descriptor are not flattened.

The order is decided by the generator from the module's TASTy and class files when it runs, and the runtime adds the
inherited properties by the same rule on every platform, so it is the same on the JVM, in a native image, on Scala.js
and on Scala Native, and from one build of the same sources to the next. `property(name)` is the first property of
`properties` with that name. The phase-1 checks 52 and 53 and the phase-2 check 26 pin this order
(`ap0/phase1/src/main/scala/p1/Order.scala`, `ap0/phase2/java/src/main/java/p2j/Reading.java`); a 1.x release does not
change it ([compatibility.md](compatibility.md)).

**Constructors and methods** take their arguments as `Any*` (`newInstance`, `invoke`) or as `Arguments`
(`newInstanceWith`, `invokeWith`), which also passes arguments by name and leaves out those with defaults:

```scala
greeting.methodsNamed("greet").head.invokeWith(hello, Arguments.named("name" -> "world"))
```

`resolveMethod(name, arguments)` picks the overload whose parameters accept the arguments; `method(name, types*)` the one
with exactly those parameter types. Wrong arguments raise `ArgumentCountException` or `ArgumentTypeException`; a member
whose signature the generator cannot call is described but raises `NotInvocableException` (its `invocability` says why).

**Exceptions** of constructors and methods arrive unchanged: no wrapper.

## 4. What is described

By default every public class of a project with the plugin is described (`reflectionScope := ReflectionScope.All`,
ADR-018). A build that wants smaller output describes only roots and what they reach:

```scala
reflectionScope := ReflectionScope.Annotated     // @reflect roots, meta-annotated classes, and what their signatures reach
reflectionInclude := Seq("com.acme.domain.**")    // globs over full class names: * within a segment, ** across
reflectionExclude := Seq("com.acme.domain.internal.**")
```

`Annotated` is a size option: on the realistic module of 6b's measurements, with two root concepts marked, it took
37 % off what the metadata adds to a native image (docs/phase6/performance.md, section 7.1). A class that no root
reaches has no descriptor, and the program learns it only at run time (`UnknownTypeException`; R122 is a build info),
so a library that works on any class of its users (properties, validation, serialisation) needs `All`, the default.

| Directive | Effect |
|---|---|
| `@reflect` on an annotation class | the framework annotation: its uses get typed instances; classes carrying it are roots under `Annotated`, and since 1.1.0 also classes with a member that carries it: a constructor parameter, a `val`, `var` or `def`, a method parameter, or a type inside their types (`case class Person(@NotBlank name: String)`, `List[String @NotBlank]`) |
| `@reflect` on a class | the class is a root under `Annotated` |
| `@unreflected` on a class or member | left out whatever the scope (R122, info) |
| `@arrays` on a class | `newArray` is generated for it even where no array of it occurs in a signature |
| `derives PrivateAccess` on a class | its private and protected members are described and callable (ADR-027) |
| `reflectionAdopt := Seq("com.lib.Model")` | dependency classes described in this module (when no manifest of the dependency lists them) |

All of them are Scala annotations in `com.anjunar.scalaee.reflection.annotation` (ADR-022: Java annotations are not
modelled; the generator reports them as R103 and skips them).

Private members are reached only through the class author's accessor:

```scala
final class OrderRecord private () derives PrivateAccess:
  private var id: Long = 0L
```

## 5. Annotations

Annotations are Scala annotations (`extends scala.annotation.StaticAnnotation`). An annotation class marked `@reflect`
must have only public `val` constructor parameters (R115); its occurrences then have typed instances:

```scala
@reflect final class Entity(val table: String = "") extends scala.annotation.StaticAnnotation

@Entity("users") final class User(val name: String)

Reflection.of[User].annotation[Entity].map(_.table)     // Some("users")
Reflection.registry.annotatedWith[Entity]               // every described class carrying it
```

`annotations` is the effective view: the declared annotations, then those inherited from base classes, traits and
overridden members, nearest first (8.7, ADR-025); `declaredAnnotations` only the written ones. An annotation class that
carries `@notInherited` is never inherited. Every occurrence also has its structural form (`Annotation.data`, `values`,
`isExplicit`, `metaAnnotations`), which is available even where no typed instance could be generated (R102).

## 6. Types

`Type` is the canonical form of a Scala type: classes, applied types, type parameters, wildcards, unions,
intersections, singletons, opaque types, type members, type lambdas, by-name and repeated types, annotated types.
`ClassDescriptor.tpe`, `superTypes`, `baseTypes`, `typeArgumentsOf[B]`, and every member's types use it.
`Type.conformsTo` and the registry's `subtypeCandidates` and `unify` answer conformance questions with
`Conformance.Yes`, `No` or `Unknown(reason)`: never a guess (6.5). The type information of classes without a
descriptor (ancestors, types the signatures use) is generated as skeletons and read on the first query that needs it.

## 7. Native images and JVM start-up

A GraalVM native image needs no reflection configuration for the registry or for generated proxies: generated code
calls constructors and members directly, and `ServiceLoader` registrations are found by the image builder. Build the
image from the run-time class path as usual.

**Optional: the registry initialised at image build time (13.4).** With

```text
--initialize-at-build-time=com.anjunar.scalaee.reflection,scala
```

the image builder assembles the registry once and stores it in the image heap: the registry costs no time at start-up
(1 to 2 ms saved at 100 to 1,000 classes; docs/phase6/performance.md, section 5). It is the application's choice, not a
default, because it initialises the whole Scala library at build time: GraalVM then rejects an image in which an object
initialised at build time holds a `java.util.Random` (`scala.util.Random`), a thread or an open resource, and an
application object reached from them needs its own `--initialize-at-run-time`. Without `scala` in the option the
builder rejects the image (the registry is made of Scala collections).

The registry is then assembled by the image build, and what assembly would fail with at start-up fails the build,
naming the error (a missing runtime, a module of another ABI, a conflict of 9.6). The strict property
`com.anjunar.scalaee.reflection.strict` is read by the build too, and has no effect when the image runs: a conflict of
adopted duplicates fails the image build unless the build sets `-Dcom.anjunar.scalaee.reflection.strict=false`, in
which case the warning is printed by the build and kept in `registry.warnings` of the image (review finding F9).

Build-time initialisation is a verified configuration for the GraalVM and Scala versions of
[compatibility.md](compatibility.md), not part of the 1.x compatibility promise (review finding F9 of
docs/phase6/freeze.md): a later GraalVM or Scala release may need further `--initialize-at-run-time` options, and a
release of Scala EE Reflection may change which classes the registry reaches.

**Optional, experimental: a smaller image with many proxies.** The native image's compiler decides per program whether
it inlines the proxy handle's `invoke` into every generated override; where it does, each proxy class is larger, and
the size per class depends on the whole program. An application with many proxies that prefers size may add to its own
image build

```text
-H:+UnlockExperimentalVMOptions
-H:NeverInline=com.anjunar.scalaee.reflection.runtime.proxy.RuntimeHandle.invoke,com.anjunar.scalaee.reflection.runtime.proxy.InterceptedHandle.invoke
```

Measured with GraalVM 25.3 (docs/phase6/performance.md, section 3.5), in bytes of the image per shape or class:

| Program | Without the option | With it |
|---|---|---|
| Trait shapes | 9,019 | 4,137 |
| Trait proxy and delegating class proxy (S5) per class | 21,680 | 13,571 |
| Intercepted subclass (S4) per class | 6,827 | 4,137 |
| All three forms per class | 39,388 | 17,211 |

A call through a trait proxy costs 0.2 to 0.6 ns more, through S4 1.0 to 1.8 ns more. The option is experimental in
GraalVM and its effect depends on the GraalVM version; it names classes of the runtime, which are not public API
([compatibility.md](compatibility.md)), so a release may rename them. It is the application's option, outside the 1.x
compatibility promise: the runtime does not ship it, and a framework must not add it to its JAR.

**On the JVM: JDK 25's AOT cache.** The registry needs nothing special for the JVM's ahead-of-time cache (JEP 483,
514): one training run of the application with `-XX:AOTCacheOutput=app.aot`, then every run with
`-XX:AOTCache=app.aot`. Measured in 6b (docs/phase6/performance.md, sections 2.1 and 3.3), it takes about half off a
cold start with metadata (104 to 131 ms at 100 to 10,000 described classes) and 64 % off the first use of a proxy
shape. The cache belongs to one class path and JDK build; rebuild it when either changes.

## 8. Scala.js and Scala Native

The plugin runs the generator on the JVM over the project's TASTy and compiles the metadata for the platform; for the
linked program it generates the module list the platform's discovery reads (`reflectionModuleList`, on by default on
both platforms). Generated proxies are Scala source and work the same on every platform. Differences:

- Scala.js: a `@static` field of a Scala class is not readable (R112). A JDK class that Scala.js does not implement
  (`java.sql.Connection`) must not be adopted or proxied in a Scala.js module: the generated code would not link, and
  1.0 has no diagnostic for it (`java.io.Closeable` and the other classes Scala.js has work).
- Scala Native: published and linked in CI, with the same conformance suite; it carries no support promise in 1.0
  ([compatibility.md](compatibility.md)).

## 9. Build diagnostics

The generator reports with stable codes (R101 to R153, listed in [api-1.0.md](api-1.0.md#diagnostic-codes)):

```text
[reflection] warning R101 src/main/scala/com/acme/Repo.scala:12:7: com.acme.Repo.find is described but not invocable: ...
```

- `reflectionStrict := true` makes every warning fail the build.
- `reflectionReport` (or `Reflect / reflectionReport`, `ReflectTest / reflectionReport`) writes what was described,
  what was left out and why, and the sizes.
- An unreadable TASTy file of the project itself (R111) fails the build; it is almost always left over by incremental
  compilation, and `clean` repairs it.

At run time the registry reports problems it can live with in `Reflection.registry.warnings` (and on standard error):
in 1.0 only `RegistryConflict`, when two modules adopted the same class from different versions of it. The system
property `com.anjunar.scalaee.reflection.strict=true` makes that an error. A module generated for another ABI is always
rejected with `MetadataAbiException`, whose message names the module and the supported ABI.

## 10. Testing

`scala-ee-reflection-testkit` has test doubles for code that uses interceptors and proxies:

```scala
libraryDependencies += "com.anjunar" %% "scala-ee-reflection-testkit" % "1.1.0" % Test
```

See [framework-authors.md](framework-authors.md#testing-interceptors-and-proxies).

## 11. Limits

- Only what the generator saw at build time is described; classes loaded later (plug-ins loaded from a directory)
  are not, and in a native image there are none (16.6).
- Inner classes of class instances (a class nested in a class or trait) are not described (R104); classes nested in
  objects are.
- Members whose signatures fall outside the renderable subset are described but not invocable (R101), properties not
  writable (R105) or readable (R112).
- Java annotations are not modelled (ADR-022).
