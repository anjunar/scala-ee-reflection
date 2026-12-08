# 1.1.0, RR-V7: per-class reach on Scala.js, a design note

Scala EE Validation's RR-V7 asks that on Scala.js a described class's metadata be linked only where the program reaches
the class, not through a module index that reaches every described class. This note is the design spike of 1.1.0's
plan (`plan.md`, M4, decision P6). It answers whether an opt-in path stays within ABI 4 and how much it would gain.
Nothing of it is built in 1.1.0 (section 6).

## 1. What links a class's metadata today

On Scala.js the registry finds its modules through the generated `ModuleList`, the one class of a program that
`Reflect.lookupInstantiatableClass` finds by its fixed name (`ReflectivelyInstantiable`, 13.7). The module list
constructs every module class. A module class's `load(slot)` is a switch with one case per described class:

```scala
override def load(slot: Int): ClassMetadata =
  (slot: @switch) match
    case 0 => (new com.acme.domain.`Entity$$Reflection`(): AnyRef).asInstanceOf[ClassMetadata]
    case 1 => (new com.acme.domain.`Repository$$Reflection`(): AnyRef).asInstanceOf[ClassMetadata]
    ...
```

Each case is a static reference, so the linker keeps every metadata class of every module. Each metadata class keeps
what its code names: the class tokens (`classes`), the dispatchers (`construct`, `get`, `set`, `invoke`, and with them
the members they call), and the annotation instances (`new Constraint(validatedBy = Array(classOf[NotBlankValidator]))`,
and with them the classes they name). The same holds in a native image and with Scala Native, whose reachability
analysis follows the same references. On the JVM nothing is linked, so per-class reach is a question for the closed-world
platforms only.

## 2. The potential

**Validation's numbers** (its draft, E-V34, `reach-experiments.txt`; a form that uses `@NotBlank` and `@Min`,
`fullLinkJS`, growth over the form without Validation, `gzip -9`):

| Variant | Growth | Against "every built-in" |
|---|---:|---:|
| Every built-in linked, as Validation decided | +97,721 B | |
| A: only `@NotBlank`'s and `@Min`'s validators named in `validatedBy` | +81,764 B | −15,957 B (−16.3 %) |
| A and B: only `@NotBlank` and `@Min` described at all | +71,874 B | **−25,847 B (−26.5 %)** |

Variant A and B is what per-class reach would give Validation: −25,847 B gzipped, about a quarter of its growth, with no
change to Validation's ADR-V04 (a constraint class names its validators in `validatedBy`, so its validators come with its
metadata). Variant A alone is not open to Validation: a built-in must name its validators where its metadata reaches.

**Reflection's own figure** (14.4, E-48; `jsSize`, the synthetic module's 1,112 small classes): a described class adds
4,507 B raw to `fullLinkJS`, 237 B with gzip and 113 B with brotli; 3,290 B raw of it is metadata, 1,217 B the
application code the dispatchers make reachable. A program that reaches k of a module's n described classes would save
about (n − k) times that. Validation's built-ins cost much more each than the synthetic module's classes, because each
brings its validators, messages and what they use (`java.util.regex`, `java.math`).

## 3. Alternatives

**(a) `Reflection.of[T]` references `T`'s metadata statically, the index stays for discovery** (the example of the
request). `TypeToken.derived[T]` is an inline macro expanded at the call site, so `of[T]` could name
``T$$Reflection``. Three obstacles:

1. It gains nothing while the index's `load(slot)` names every metadata class: the linker keeps them through the index
   anyway. The index must stop naming them, which is (b).
2. A call site in `T`'s own module cannot name ``T$$Reflection``: the call site is compiled in the first pass, the
   metadata class is generated from that pass's TASTy and compiled in the second (12.1). Only downstream modules could.
3. Validation does not reach its built-ins through `of[T]`. It reaches them through the annotation occurrences in the
   application's metadata (`registry.bySymbol(annotation.annotationType)`), which a static `of[T]` never sees.

**(b) Referenced linking, an opt-in per library module.** A module built with the option (say
`reflectionLinking := Linking.Referenced`, name to be decided) writes a `load(slot)` that names no metadata class: it
reads a table of suppliers, one per slot, empty at first. Every module whose metadata names a class of such a module
(an annotation occurrence, a member's signature, a base class) registers a supplier for it
(`() => new NotBlank$$Reflection`), and the registration is a static reference in its generated code. The linker then
keeps exactly the metadata of the classes other modules' metadata names: for Validation, the built-ins the form's model
uses, and their validators with them. The index stays complete, so discovery (`registry.classes`, `find`, annotation
queries over index entries) sees every class. Registrations run at registry bootstrap, before any lookup, so what is
linked does not depend on the order of first accesses.

**(c) Reflective instantiation per metadata class** (`@EnableReflectiveInstantiation` and a lookup by name in
`load(slot)`). The linker keeps every class marked for reflective instantiation, so nothing is gained.

**(d) A linker plugin or an IR transformation** that drops unreferenced cases of `load(slot)`. The linker cannot know which
slots a program will ask for at run time (`find(name)`), so it would need the same "referenced" rule as (b), and a
plugin of the Scala.js linker is outside Reflection's toolchain (sbt plugin, generator, runtime). Rejected.

## 4. Within ABI 4?

(b) is the only alternative that gains anything. Measured against 1.x's compatibility rules
(`docs/guide/compatibility.md`):

| Part of (b) | What it needs | Allowed in a minor release? |
|---|---|---|
| A `load(slot)` that reads a supplier table | Generated code only; the SPI's `MetadataModule.load` stays as it is | Yes |
| The registration of suppliers by other modules | Either generated code of module A calling the generated module class of module B, a cross-module contract the SPI does not cover today, or a new SPI entry point in the runtime (`MetadataModule` gains a member with an implementation) | Yes as an SPI addition ("additions follow the generator"); a module that uses it must carry `x r 1.2` so that a 1.1 runtime rejects it at start-up instead of misreading it |
| The flag in the index that says a module links by reference, and the slots other modules need | An additive index record (`x` with a new sub-tag); the generator must read the indexes of the modules on its class path, which it does not do today | Yes (additive record) |
| A described class whose metadata is not linked | A new state the API must report: `ClassDescriptor` operations on such a class fail with a new exception, and an index entry tells whether its metadata is linked (`isLinked`, a member with an implementation) | Additive API, but it changes what a consumer of an opted-in module observes, so only behind the opt-in |
| The option itself | A new plugin key and generator option | Yes (additive) |

So (b) fits ABI 4 formally: the ABI version stays 4, the SPI only grows, the format only gains records, and `x r`
protects older runtimes. It is not small: the generator writes a second form of the module class and the registrations,
and reads upstream indexes; the runtime gains the supplier table, the bootstrap order and the "not linked" state; the
API gains that state; the plugin gains a key; every closed-world platform needs checks (`jsConformance`, the native
image, Scala Native); and 9.1, 10.9, 13.7 and 14.4 change. That is a milestone of its own, comparable to 1.1.0's
three features together.

## 5. What Validation can do with 1.0 already

A module's metadata is linked whole, so the unit of reach is the module. Validation can split its built-ins into
several modules (for example text, numbers and temporal constraints), and an application depends on the modules whose
built-ins it uses. Only those are linked: the module list constructs every module on the program's class path, so a
module the application depends on is linked whole whether or not it uses it. That needs no change in Reflection; its cost is more artifacts and a fixed part per module (the module class, its
index and its type document; not measured).

## 6. Recommendation and decision

**Not built in 1.1.0** (decided by recommendation, plan decision P6): (b) stays within ABI 4 but is not small, and it
needs two owner decisions first: (i) the SPI addition for registrations (an SPI entry point in the runtime, preferred
over a cross-module contract between generated module classes, because the runtime's contract is versioned and the
generated classes' is not), and (ii) the "described, not linked" state in the API, opt-in per module.
Proposed for a later minor release (1.2.0) as an opt-in for library modules on the closed-world platforms (Scala.js,
native image, Scala Native), measured against Validation's variant A and B (+71,874 B) as the target.
