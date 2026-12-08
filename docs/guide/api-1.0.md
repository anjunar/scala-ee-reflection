# Scala EE Reflection 1.0: API inventory

The public surface of 1.0.0, frozen by the 1.0 freeze ([docs/phase6/freeze.md](../phase6/freeze.md), work item 1).
Everything listed here follows the rule of [compatibility.md](compatibility.md); MiMa and TASTy-MiMa check the
libraries against 1.0.0 (`scripts/verify-compatibility.ps1`). Every element has its Scaladoc in the sources; this file
names them, it does not repeat them.

Legend: **[impl]** the library implements it, so it may gain members in a minor release, each with an implementation
(compatibility.md; tests use the test kit's `Stubs` instead of implementing it); **[user]** frameworks implement it, so
it never gains an abstract member before 2.0; **[closed]** an enum or case class whose cases and fields are fixed within
1.x, so that pattern matches over it stay exhaustive and keep their arity; **[result]** a final class (not a case
class) that the library returns: read its accessors, it may gain fields in a minor release (review finding F5 of
docs/phase6/freeze.md).

No public method or constructor that may still evolve takes a default argument: a later parameter comes as an overload
or a field of an options class (review finding F6). `@proxied` is the documented exception (see its package).

## Artifacts

| Artifact | Platforms | Public |
|---|---|---|
| `com.anjunar %% scala-ee-reflection-api` | JVM, Scala.js (`_sjs1`), Scala Native (`_native0.5`) | the packages below; `spi` as SPI |
| `com.anjunar %% scala-ee-reflection-runtime` | JVM, Scala.js, Scala Native | nothing: the service `spi.ReflectionProvider` it registers |
| `com.anjunar %% scala-ee-reflection-testkit` | JVM, Scala.js, Scala Native | package `testkit` |
| `com.anjunar %% scala-ee-reflection-compiler` | JVM | the command line of `Main` only |
| `com.anjunar % sbt-scala-ee-reflection` (`_sbt2_3`) | sbt 2 | `ScalaEeReflectionPlugin` as listed below |

## Package `com.anjunar.scalaee.reflection`

### Entry points

- `object Reflection`: `registry`, `of[T]`, `find[T]`, `ofInstance(value)`, `typeOf[T]`
- `trait ClassRegistry extends TypeLookup` **[impl]**: `classes`, `find(name)`, `findObject(name)`, `bySymbol(id)`,
  `resolve[T]`, `forClass(cls)`, `annotatedWith[A]`, `declaredAnnotatedWith[A]`, `metaAnnotatedWith[A]`,
  `memberAnnotatedWith[A]`, `memberMetaAnnotatedWith[A]`, `subtypesOf[T]`, `subtypeCandidates(tpe)`, `typeInfo(symbol)`,
  `unify(beanType, requiredType)`, `packageOf(name)`, `modules`, `warnings` (new in 1.0, Q-42), `proxies`
- `final class ModuleInfo` **[result]**: `id`, `abiVersion`, `classes`, `equals`, `hashCode`, `toString`
- `final class SubtypeCandidate` **[result]**: `descriptor`, `conformance`, `equals`, `hashCode`, `toString`
- `final class TypeToken[T](val tpe: Type)`: `equals`, `hashCode`, `toString`; `object TypeToken`: `apply[T]`,
  `inline given derived[T]` (macro)
- `opaque type SymbolId = String`; `object SymbolId`: `apply(value)`; extensions `value`, `isType`, `isTerm`,
  `isPackage`, `simpleName`, `fullName`, `packageName`

### Descriptors

- `trait ClassDescriptor[T] extends AnnotatedElement` **[impl]**: `id`, `name`, `fullName`, `binaryName`,
  `packageName`, `kind`, `modifiers`, `companion`, `enclosing`, `nested`, `sealedChildren`, `runtimeClass`,
  `typeParameters`, `tpe`, `superTypes`, `baseTypes`, `typeArgumentsOf[B]`, `baseType(base)`, `isSubclassOf(other)`,
  `constructors`, `primaryConstructor`, `properties`, `property(name)`, `methods`, `methodsNamed(name)`, `fields`,
  `declared`, `method(name, parameterTypes*)`, `resolveMethod(name, arguments)`, `isInstance(value)`, `newArray(length)`,
  `proxyShape`
- `trait TraitDescriptor[T]`, `trait ObjectDescriptor[T]` (`instance`, `companionClass`), `trait EnumDescriptor[T]`
  (`cases`, `valueOf(name)`), `trait EnumCase[T]` (`name`, `ordinal`, `value`, `caseClass`) **[impl]**
- `trait DeclaredMembers[T]` **[impl]**: `constructors`, `properties`, `property`, `methods`, `methodsNamed`, `fields`
- `trait Member extends AnnotatedElement` **[impl]**: `id`, `name`, `declaringClass`, `isInherited`, `visibility`
- `trait Property[T, V] extends Member` **[impl]**: `tpe`, `runtimeClass`, `kind`, `isWritable`, `isReadable`, `get`,
  `set`, `setAny`, `isUpdatable`, `updated`, `updatedAny`, `constructorParameter`, `typed[W]`
- `trait Field[T, V] extends Member` **[impl]**: `tpe`, `isMutable`, `isLazy`, `isStatic`
- `trait Executable extends Member` **[impl]**: `parameters`, `parameterLists`, `typeParameters`, `invocability`
- `trait Constructor[T] extends Executable` **[impl]**: `isPrimary`, `newInstance(args*)`, `newInstanceWith(arguments)`
- `trait Method[T] extends Executable` **[impl]**: `returnType`, `modifiers`, `overridden`, `invoke(target, args*)`,
  `invokeWith(target, arguments)`
- `trait Parameter extends AnnotatedElement` **[impl]**: `name`, `index`, `tpe`, `runtimeClass`, `hasDefault`,
  `isByName`, `isRepeated`
- `trait TypeParameter extends AnnotatedElement` **[impl]**: `name`, `index`, `variance`, `lowerBound`, `upperBound`,
  `ref`
- `final class Arguments`: `positional`, `named`, `and(name, value)`, `toString`; `object Arguments`: `apply(values*)`,
  `named(values*)`, `of(positional, named)`, `Omitted` (the positional value that takes the parameter's default)
- **[result]** `final class Modifiers`: `isAbstract`, `isFinal`, `isSealed`, `isCase`, `isOpen`, `isValueClass`,
  `equals`, `hashCode`, `toString`, with `Modifiers.Empty`; `final class MethodModifiers`: `isAbstract`, `isFinal`,
  `isOverride`, `isInline`, `isExtension`, `isInfix`, `equals`, `hashCode`, `toString`, with `MethodModifiers.Empty` (both bit sets since 1.0; review
  finding F5); `final class ParameterList`: `kind`, `parameters`, `equals`, `hashCode`, `toString`
- **[closed]** `enum ParameterListKind`
  (`Regular`, `Using`, `Implicit`); `enum Invocability` (`Invocable`, `NotInvocable(reason)`); `enum Visibility`
  (`Public`, `Protected`, `Private`); `enum ClassKind` (`Class`, `Trait`, `Object`, `Enum`, `EnumCase`, `JavaClass`,
  `JavaInterface`, `JavaEnum`, `JavaRecord`; `JavaAnnotation` removed in 1.0, Q-36); `enum PropertyKind` (`Val`, `Var`,
  `LazyVal`, `Def`, `JavaBean`, `JavaRecordComponent`, `JavaField`)

### Annotations

- `trait AnnotatedElement` **[impl]**: `declaredAnnotations`, `annotations`, `annotation[A]`, `annotationsOf[A]`,
  `findAnnotation[A]`, `isAnnotated[A]`
- `trait Annotation` **[impl]**: `annotationType`, `data`, `site`, `targets`, `values`, `isExplicit(name)`,
  `metaAnnotations`, `instance`, `source`, `isInherited`
- **[closed]** `final case class AnnotationData(annotationType, names, values)`; `enum AnnotationValue` (`Bool`,
  `Integral`, `Floating`, `Str`, `ClassRef`, `EnumCase`, `Arr`, `Nested`, `Unevaluated`); `enum IntegralWidth` (`Byte`,
  `Short`, `Char`, `Int`, `Long`); `enum AnnotationSite` (`Class`, `Constructor`, `ConstructorParameter`, `Field`,
  `Getter`, `Setter`, `Method`, `Parameter`, `Type`, `TypeParameter`; `Type` is reserved: 1.0 produces no occurrence
  with it, Q-36)

### Types and conformance

- `enum Type` **[closed]**: `Class`, `Applied`, `Param`, `Wildcard`, `Union`, `Intersection`, `Singleton`, `Constant`,
  `Opaque`, `Member`, `Lambda`, `Bound`, `ByName`, `Repeated`, `Annotated`, `Unsupported`; members `show`,
  `classSymbol`, `typeArguments`, `substitute`, `=:=` (structural equality), `conformsTo`, `<:<` (`conformsTo(...).isYes`),
  `baseType`, `equals`, `hashCode`, `toString`; `object Type`: `AnySymbol`, `NothingSymbol`, `unbounded`, `seq`,
  `constant` (overloads per constant kind), `union`, `intersection`, `canonicalKey`, `show`, `mentions`
- **[closed]** `enum ConstantKind`, `final case class TypeParameterInfo(name, variance, lowerBound, upperBound)`,
  `enum Variance` (`Invariant`, `Covariant`, `Contravariant`)
- `enum Conformance` **[closed]**: `Yes`, `No`, `Unknown(reason)`; `isYes`, `isNo`, `isUnknown`, `&&`, `||`
- `sealed abstract class TypeInfo` (`symbol`, `parameters`) with `TypeInfo.ClassInfo` **[result]** (`symbol`, `kind`,
  `level`, `typeParameters`, `parents`, `baseTypes`, `modifiers`; a final class since 1.0, review finding F5: match it
  with a type pattern `case c: TypeInfo.ClassInfo`) and the **[closed]** case classes `OpaqueInfo(symbol,
  typeParameters, upperBound, underlying)`, `AliasInfo(symbol, typeParameters, alias)`, `ValueInfo(symbol, widened)`;
  `enum TypeInfoLevel` (`Skeleton`, `Full`)
- `trait TypeLookup` **[impl]**: `typeInfo`, `typeParameter`; `object TypeLookup`: `empty`, `of(infos)`,
  `of(infos, parameters)`
- `enum TypeMatch` **[closed]**: `Matched(bindings)`, `Mismatched(reason)`, `Undecided(reason)`; `isMatched`
- `object TypeAlgebra`: `AnySymbol`, `NothingSymbol`, `NullSymbol`, `ObjectSymbol`, `MatchableSymbol`, `AnyValSymbol`,
  `SingletonSymbol`, `PairSymbol`, `builtIn(symbol)` (a lookup since 1.0, no longer the map), `conforms`, `equivalent`,
  `baseType`, `asSeenFrom`, `substitute`, `matchType`

### Private access and source positions

- `abstract class PrivateAccess[T]`: `layout`, and `construct`, `get`, `set`, `invoke` (called by generated code only);
  `object PrivateAccess`: `derived` (`derives PrivateAccess`), `checked`, `noSuchMember` (generated code)
- `final class SourcePosition` **[result]**: `file`, `line`, `column`, `equals`, `hashCode`, `toString`;
  `object SourcePositions`: `resource(moduleId)`, `parse(text, source)`

### Exceptions

`class ReflectionException` (open: the base of all), and the final `UnknownTypeException`,
`ReadOnlyPropertyException`, `MemberNotFoundException`, `AmbiguousOverloadException`, `ArgumentCountException`,
`ArgumentTypeException`, `AnnotationInstanceUnavailable`, `MetadataAbiException`, `RegistryConflictException`,
`NotInvocableException`, `UnregisteredProxyShapeException`. Their messages are not part of the API.

## Package `com.anjunar.scalaee.reflection.annotation`

Scala annotations, read at build time: `reflect`, `unreflected`, `arrays`, `notInherited`,
`proxied(optional = false, delegating = true, intercepted = true)`, `proxiedResult(optional = false)`,
`proxiedParameter(optional = false)`, `proxiedConstructor`. The type class `PrivateAccess` (`derives PrivateAccess`) is
the fourth kind of directive.

The defaults of `@proxied` stay (decided by the main session on review finding F6): named arguments are how an
annotation is written. A parameter a later release adds to it comes with a secondary constructor of the 1.0 arity,
because code generated for typed instances calls `new proxied(a, b, c)`; MiMa checks that the constructor stays.

## Package `com.anjunar.scalaee.reflection.intercept`

- `trait TargetSource[+T]` **[user]**: `target()`; `object TargetSource`: `fixed(value)`
- `trait Interceptor` **[user]**: `aroundInvoke(context)`
- `trait ProxyHandler` **[user]**: `invoke(proxy, member, arguments)`
- `trait InvocationContext` **[impl]**: `target`, `member`, `parameters`, `proceed()`, `proceedWith(parameters)`,
  `proceedToTarget()`, `attributes`
- `trait ProxyFactory` **[impl]**: `shapes`, `shapeOf`, `proxyability`, `shapeFor`, `newProxy(shape, source,
  interceptors)`, `newProxy(shape, source, interceptors, objectMethods)`, `newProxy(shape, source, interceptors,
  options)`, `newTargetless(shape, handler)`, `newTargetless(shape, handler, options)`, `isProxy`, `proxyShapeOf`,
  `classShape`, `interceptable`, `newIntercepted(cls, arguments, interceptors)`, `newIntercepted(cls, arguments,
  interceptors, options)` (overloads in place of default arguments since 1.0, review finding F6)
- `final class ProxyOptions` (new in 1.0): `objectMethods`, `withObjectMethods(objectMethods)`, `equals`, `hashCode`,
  `toString`; `object ProxyOptions`: `Default` (`Identity`). Target-less proxies and intercepted instances take
  `Identity` only
- `final class ProxyShape(val id, val interfaces)`: `toString`
- `enum ObjectMethods` **[closed]**: `Identity`, `Target`, `TargetToString`

## Package `com.anjunar.scalaee.reflection.testkit` (new in 1.0)

`object TestKit` (`member`, `describe`), `final class RecordedCall` **[result]** (`member`, `parameters`, `name`,
`equals`, `hashCode`, `toString`), `sealed abstract class CallLog` (`calls`, `callsTo`, `clear`),
`final class RecordingInterceptor`, `final class StubHandler` with `object StubHandler` (`apply`, `byName`),
`final class SwitchableTargetSource[T]` (`target`, `set`, `unset`, `resolutions`) with `object SwitchableTargetSource`
(`apply`, `empty`), `object InterceptorChain` (`run(member, parameters, interceptors)(terminal)` and
`run(member, parameters, interceptors, target)(terminal)`), `object Stubs` (`annotation`, `parameter`, `method`,
`property`, each with and without annotations: hand-built API values for tests, review finding F4). It replaces phase
5's `ProxyTesting`, which was removed with the JDK proxies. Its tests run on the JVM and on Scala.js.

## SPI: package `com.anjunar.scalaee.reflection.spi`

Called by generated code and implemented by the runtime; binary-stable within 1.x, versioned with the ABI
(`spi.Abi.Version = 4`; `spi.Abi.release`, the release of the api, which the runtime compares with its own: review
finding F1); no API for applications or frameworks: `Abi`, `MetadataModule`, `ReflectionProvider`,
`ReflectivelyInstantiable`, `ModuleList`, `ClassMetadata`, `ByNameCall`, `DefaultArguments`, `ProxyModule`,
`ProxyHandle`, `GeneratedProxy`, `InterceptedProxy`. Generated code links only to `ClassMetadata`, `MetadataModule`,
`ProxyModule`, `ProxyHandle`, `GeneratedProxy`, `InterceptedProxy`, `ByNameCall`, `DefaultArguments`, `ModuleList`
(the module list generated for Scala.js and Scala Native) and (outside `spi`) `PrivateAccess`. The specification codec `SpecCodec`, the specification records of `Specs.scala` (`ClassSpec`,
`PropertySpec`, ..., `PositionSpec`) and `TypeFactory` moved to `internal` in 1.0 (review finding F3): generated code
passes the encoded text, never these classes. The text formats the codec reads are part of the ABI
(`FormatVersion`), and a 1.0 reader skips what a later 1.x writer adds (compatibility.md).

## Not public

`com.anjunar.scalaee.reflection.internal` (macro implementations, the specification codec, the platform seam of
discovery), `private[reflection]` members, the runtime's classes, the generator's classes, message texts.

## sbt plugin

`com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin` (`requires JvmPlugin`, not triggered: Q-41).

| Key (`autoImport`) | Type | Default |
|---|---|---|
| `reflectionScope` | `SettingKey[ReflectionScope]` (`ReflectionScope.All`, `Annotated`) | `All` |
| `reflectionInclude`, `reflectionExclude` | `SettingKey[Seq[String]]` | `Nil` |
| `reflectionAdopt` | `SettingKey[Seq[String]]` | `Nil` |
| `reflectionProxyShapes` | `SettingKey[Seq[Seq[String]]]` | `Nil` |
| `reflectionStrict` | `SettingKey[Boolean]` | `false` |
| `reflectionKeepGeneratedTasty` (since 1.1.0, RR-35) | `SettingKey[Boolean]` | `false` |
| `reflectionModuleList` | `SettingKey[Boolean]` | `true` where `platform` is not `jvm` |
| `reflectionReport` | `TaskKey[File]` | |
| `reflectionGenerate` | `TaskKey[HashedVirtualFileRef]` (the archive) | |
| `reflectionOutputs` | `TaskKey[Seq[File]]` | |
| `reflectionVersion` | `SettingKey[String]` | the plugin's version |
| `reflectionManagedDependencies` | `SettingKey[Boolean]` | `true` |
| `reflectionClassDirectory`, `reflectionDependencyClasspath`, `reflectionGeneratorClasspath`, `reflectionToolClasspath` | `TaskKey[...]` of `HashedVirtualFileRef` | |
| `reflectionInspectorVersion` | `SettingKey[String]` | `scalaVersion` |
| `reflectionModuleId` | `SettingKey[String]` | `moduleIdOf(organization, moduleName)`, `_test` appended for `Test` |
| `reflectionGeneratorOptions`, `reflectionOutputLayout` | `SettingKey[...]` | |
| `reflectionSourceOutput`, `reflectionResourceOutput`, `reflectionDiagnosticsOutput`, `reflectionArchive` | `SettingKey[File]` | |
| `reflectionFork` | `SettingKey[Boolean]` | `false` (environment `SCALA_EE_REFLECTION_FORK=true`) |

Configurations `Reflect`, `ReflectTest`, `ReflectTool`, `ReflectLink`, `ReflectLinkTest`; outside `autoImport`
`ScalaEeReflectionPlugin.reflectionBaseCompile` and `ScalaEeReflectionPlugin.moduleIdOf(organization, name)`; the task
order of [framework-authors.md, section 5](framework-authors.md#5-the-sbt-plugin-as-a-public-contract).
Not public (review finding F11): the package `com.anjunar.scalaee.reflection.sbt.internal` (`GeneratorRunner`,
`OutputArchive`, `ReflectionReport`, `PluginInfo`, 6b's `FirstRead`) and the measurement task `reflectionBench`, which is outside
`autoImport` since 1.0. The deprecated `ScalaEeReflectionPlugin.MainClass` was removed in 1.0. The plugin fails a build
whose resolved `scala-ee-reflection-api` or `-runtime` is not of `reflectionVersion` (review finding F1).

## Generator command line

`com.anjunar.scalaee.reflection.compiler.Main` (also `Main.run(args)`, in-process, returning `"<exit code>|<report>"`):

| Option | Default |
|---|---|
| `--classes <dir>`, `--classpath <entries>`, `--sources-out <dir>`, `--resources-out <dir>`, `--module-id <id>` | required |
| `--diagnostics <file>`, `--report <file>`, `--archive <file>` | none |
| `--chunk-size <n>` | 65535 (maximum) |
| `--dispatch-range <n>` | 64 |
| `--load-range <n>` | 512 |
| `--strict true\|false` | `false` |
| `--scope all\|annotated` | `all` |
| `--include <globs>`, `--exclude <globs>`, `--adopt <globs>` | none |
| `--own-unreadable error\|warning` | `error` |
| `--proxy-shapes <shapes>` | none |
| `--platform jvm\|js\|native` | `jvm` |
| `--signature-skeletons true\|false` | `true` |

Second mode: `--module-list <dir> --classpath <entries>`. Exit code 0 on success, 1 on failure.

## Resources and system properties

| Name | Meaning |
|---|---|
| `META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule` | the module classes of a JAR |
| `META-INF/services/com.anjunar.scalaee.reflection.spi.ReflectionProvider` | the runtime |
| `META-INF/com/anjunar/scalaee/reflection/<module id>.manifest` | the build manifest (9.2), read by later generator runs |
| `META-INF/com/anjunar/scalaee/reflection/<module id>.positions` | source positions (`SourcePositions`) |
| system property `com.anjunar.scalaee.reflection.strict=true` | a `RegistryConflict` is an error instead of a warning; in a native image whose registry is initialised at build time the image build's value applies, and a conflict is an error unless it is `false` (user guide 7, review finding F9) |
| system property `com.anjunar.scalaee.reflection.debug` | the generator prints stack traces of extraction failures (diagnostic aid, not public) |

## Diagnostic codes

Severity as the generator reports it; the code and its meaning are stable, the message text is not.

| Code | Meaning |
|---|---|
| R101 | member described but not invocable: its signature is outside the renderable subset |
| R102 | annotation argument outside the supported subset: structural value kept, no typed instance |
| R103 | Java annotation skipped (ADR-022) |
| R104 | inner class of class instances not described (classes nested in objects are) |
| R105 | property type cannot be rendered for its setter: described read-only |
| R108 | the companion's `PrivateAccess` cannot be used; private members stay undescribed |
| R109 | an executable's defaults cannot be filled by generated code |
| R110 | a case-class property cannot be updated through `copy` |
| R111 | class or TASTy file unreadable; an error for the module's own classes (Q-17): `clean` repairs a stale file |
| R112 | property described without a getter (higher-kinded class, context function type; a `@static` field on Scala.js) |
| R113 | class without a writable class literal: not described |
| R114 | experimental class: not described |
| R115 | `@reflect` annotation class is not a `StaticAnnotation` or has a parameter that is not a public `val` (error) |
| R116 | member of a Java class outside the Java support |
| R117 | private or protected member with a framework annotation in a class without `PrivateAccess`: not described, so no framework sees it (since 1.0.2) |
| R118 | class that carries `@reflect`, or is otherwise a root of the `Annotated` scope, but is not public: not described, so no framework finds it; make it public (since 1.1.0) |
| R120 | annotations of an ancestor copied from another version of it than on this class path (or no hash) |
| R121 | build manifest on the class path unreadable |
| R122 | classes or members outside the selection (scope, include, exclude, `@unreflected`) |
| R123 | class named by `reflectionAdopt` not adopted: a manifest lists it |
| R130 | class requests a proxy but implements no proxyable trait |
| R131 | trait or Java interface not proxyable |
| R132 | requested shape rejected (conflicting member keys) |
| R133 | proxy-requesting annotation on a method no trait of the shape declares: not intercepted |
| R134 | reserved (defined, never reported since generated proxies pass every exception unchanged) |
| R135 | `reflectionProxyShapes` entry names nothing on the class path |
| R136 | `@proxiedResult` on a member whose result type has no proxyable trait |
| R137 | `@proxiedParameter` on a parameter whose type has no proxyable trait |
| R138 | class requests a proxy but gets no delegating class proxy (S5) |
| R139 | class requests a proxy but gets no intercepted subclass (S4) |
| R150 | self-invocations that a delegating proxy does not intercept |
| R151 | proxies of a `Serializable` type are not serializable |
| R152 | Java interface adopted with a class `reflectionAdopt` names |
| R153 | `reflectionAdopt` names a class that does not exist |

R106 and R107 belonged to the removed dynamic backend (ADR-026) and are not reused; R118, R119, R124 to R129, R140
to R149 and R154 onwards are free for later minor releases.
