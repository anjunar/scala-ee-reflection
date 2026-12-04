package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.{AnnotationSite, AnnotationValue, ClassKind, MethodModifiers, Modifiers, PropertyKind, Type, Variance, Visibility}

/** The specification model of one described class (architecture document 4.2 item 3, 10.9, ADR-024).
  *
  * Pure data: strings, numbers, [[com.anjunar.scalaee.reflection.Type]] values and positions. It holds no `Class` value; a run-time
  * class is a position in the class-token array of the generated class ([[com.anjunar.scalaee.reflection.spi.ClassMetadata.classes]]), so the generator
  * builds the model without loading application classes, and the runtime resolves positions against the array of the
  * metadata class it loaded. The generator builds this model, writes it with [[SpecCodec]] into string constants, and
  * the runtime reads it back with the same codec; nothing else creates it.
  *
  * The classes are immutable case classes with structural equality, so that "decoding an encoded model gives an equal
  * model" is a plain `==`. Sequences are immutable; their implementation is not part of the model.
  *
  * Members are listed in declaration order. Only members declared by the class itself are listed (ADR-012); only
  * public members are described (ADR-008).
  *
  * @param id             `SymbolId` of the class or object; equal to the module index entry
  * @param fullName       Scala full name (`com.acme.domain.User`)
  * @param binaryName     JVM binary name (`com.acme.app.Conformance$` for an object)
  * @param kind           kind of the declaration
  * @param runtimeClass   position of the described class in [[com.anjunar.scalaee.reflection.spi.ClassMetadata.classes]]: `classOf[C]`, `classOf[C[?]]`
  *                       for a generic class, `classOf[O.type]` for an object
  * @param typeParameters type parameters of the class, in order; `Type.Param(id, i)` refers to element `i`
  * @param parents        declared parents as the compiler reports them, in order (including the implicit
  *                       `java/lang/Object#` or superclass the compiler inserts)
  * @param baseTypes      every base type in linearisation order as seen from this class, starting with the class
  *                       applied to its own type parameters (or `Type.Singleton(id)` for an object)
  * @param annotations    class-level annotations as written on the class, in source order (8.5); compiler-internal
  *                       annotations (`scala.annotation.internal`) and Java annotations excluded
  * @param constructors   public constructors; the primary constructor first
  * @param properties     public properties: `val`, `var`, parameterless `def` (7.4)
  * @param methods        public methods other than property accessors, including overloads, in declaration order
  * @param accessorLayout the layout of the class author's private accessor (ADR-027), as `PrivateLayout.render` computed
  *                       it from TASTy; defined exactly when the class derives `PrivateAccess`. The runtime compares it
  *                       with `ClassMetadata.accessorLayout` once per class. Encoded as an `x a` record (format 2).
  * @param copiedAnnotations class-level annotations of base classes that have no descriptor (8.7, ADR-025), copied at
  *                       build time with `source` naming the base class, in linearisation order and source order
  *                       within one base class; annotations whose class carries `@notInherited` are not copied.
  *                       Encoded as `x c` records (an addition within format 2).
  * @param newArray       whether the metadata class implements [[com.anjunar.scalaee.reflection.spi.ClassMetadata.newArray]] (7.2): for a class, trait or enum
  *                       that is the element type of an array in a described signature of its module, or carries
  *                       `@com.anjunar.scalaee.reflection.annotation.arrays`; never for objects. Encoded as `x y` (format 2).
  * @param enumCases      the cases of an enum, in declaration order (their ordinals; 7.4, milestone 3d). Encoded as `x n`
  *                       records (format 2).
  * @param sealedChildren `SymbolId`s of the direct children of a sealed class or trait that the module describes, in the
  *                       compiler's order (`Symbol.children`): classes, traits and objects; singleton enum cases are values,
  *                       not classes, and are not listed (7.2; phase 1b). Encoded as an `x h` record (format 2).
  * @param carriedMetaAnnotations the meta-annotations (8.5; phase 2) of annotation classes without descriptor that the
  *                       module uses, which the generator stores once per module, in the specification of the first
  *                       class (by slot) that needs them: each with `source` naming the annotation class whose class
  *                       annotation it is, in source order per annotation class. The module index names the carrier
  *                       ([[MetaAnnotationEntry]]). Encoded as `x k` records (format 2).
  * @param javaStatics    the synthetic companion of a Java class (7.4; phase 2): kind `Object`, its members are the
  *                       static members of the Java class; it has no instance, and its members ignore their target.
  *                       Encoded as an `x j` record (format 2).
  */
final case class ClassSpec(
    id: String,
    fullName: String,
    binaryName: String,
    kind: ClassKind,
    runtimeClass: Int,
    typeParameters: Seq[TypeParameterSpec],
    parents: Seq[Type],
    baseTypes: Seq[Type],
    annotations: Seq[AnnotationSpec],
    constructors: Seq[ConstructorSpec],
    properties: Seq[PropertySpec],
    methods: Seq[MethodSpec],
    copiedAnnotations: Seq[AnnotationSpec] = Nil,
    accessorLayout: Option[String] = None,
    newArray: Boolean = false,
    modifiers: Modifiers = Modifiers.Empty,
    enumCases: Seq[EnumCaseSpec] = Nil,
    sealedChildren: Seq[String] = Nil,
    carriedMetaAnnotations: Seq[AnnotationSpec] = Nil,
    javaStatics: Boolean = false
)

/** The declared storage behind a property of kind `Val`, `Var` or `LazyVal` (7.3 `Field`; phase 1b). Mutability and
  * laziness follow from the property's kind. A field has no dispatch entry of its own: its value is read and written
  * through its property.
  *
  * @param isStatic    a JVM static field: a `val` or `var` of an object annotated `@scala.annotation.static`
  * @param annotations positions, ascending, in the property's `annotations` of the occurrences written on the field
  *                    itself (8.4): for a constructor `val` or `var` usually none, because an annotation written on
  *                    the parameter stays on the parameter (E-2); for a `val` or `var` of the class body all of them
  */
final case class FieldSpec(isStatic: Boolean = false, annotations: Seq[Int] = Nil)

/** One case of an enum (7.4, 10.1; milestone 3d).
  *
  * @param name      the case's name
  * @param index     dispatch index for [[com.anjunar.scalaee.reflection.spi.ClassMetadata.enumCase]] for a singleton case (`case Red`), `-1` for a case with
  *                  parameters, which is a class
  * @param caseClass `SymbolId` of the class of a case with parameters (`p/Color.Rgb#`), `None` for a singleton case
  */
final case class EnumCaseSpec(name: String, index: Int, caseClass: Option[String])

/** A type parameter of a class or of a method. Method type parameters are always `Invariant`.
  *
  * @param lowerBound  `scala/Nothing#` if not declared
  * @param upperBound  `scala/Any#` if not declared
  * @param annotations annotations written on the type parameter, in source order, of site `TypeParameter` (8.1; phase
  *                    2). Encoded as `x g` records: of the class before its first member, of a method after its block.
  */
final case class TypeParameterSpec(name: String, variance: Variance, lowerBound: Type, upperBound: Type, annotations: Seq[AnnotationSpec] = Nil)

/** A public constructor.
  *
  * @param id         `SymbolId` of the constructor: ``com/acme/domain/User#`<init>`().``, overloads disambiguated as
  *                   methods are
  * @param index      dispatch index for [[com.anjunar.scalaee.reflection.spi.ClassMetadata.construct]]: the position in `ClassSpec.constructors`, or `-1`
  *                   if the constructor is not invocable (abstract class, signature outside the renderable subset)
  * @param primary    `true` for the primary constructor
  * @param notInvocable why no dispatch case exists; defined exactly when `index` is `-1` (10.3)
  * @param visibility   `Public`, or `Private`/`Protected` for a member reached through the class author's private
  *                     accessor (ADR-027); encoded as an `x v` record after the member's block (format 2)
  * @param defaultsIndex dispatch index for [[com.anjunar.scalaee.reflection.spi.ClassMetadata.constructWithDefaults]]: `index` itself if the generated class
  *                     has a case that fills omitted arguments from the default getters, `-1` otherwise (no parameter
  *                     has a default, more than [[com.anjunar.scalaee.reflection.spi.ClassMetadata.MaxDefaultParameters]] parameters, a private member, or
  *                     not invocable). Encoded with the parameters' defaults as an `x f` record (format 2).
  */
final case class ConstructorSpec(
    id: String,
    index: Int,
    primary: Boolean,
    clauses: Seq[ParameterClause],
    annotations: Seq[AnnotationSpec],
    notInvocable: Option[String] = None,
    visibility: Visibility = Visibility.Public,
    defaultsIndex: Int = -1
):
  /** Parameters of all clauses, flattened: the order in which dispatch arguments are passed. */
  def parameters: Seq[ParameterSpec] = ParameterClause.flatten(clauses)

/** A public method.
  *
  * @param id             `SymbolId`, overloads disambiguated in declaration order: `greet().`, `greet(+1).`
  * @param index          dispatch index for [[com.anjunar.scalaee.reflection.spi.ClassMetadata.invoke]]: the position in `ClassSpec.methods`, or `-1` if
  *                       the method is not invocable (inline method, signature outside the renderable subset)
  * @param typeParameters the method's own type parameters; `Type.Param(id, i)` refers to element `i`
  * @param clauses        parameter clauses in order; a method declared with `()` has one clause without parameters
  * @param returnType     declared result type, normalised
  * @param annotations    annotations as written on the method, in source order
  * @param notInvocable   why no dispatch case exists; defined exactly when `index` is `-1` (10.3)
  * @param overrides      `SymbolId`s of the members this method overrides, in the order of the compiler's override chain
  *                       (`Symbol.allOverriddenSymbols`, the linearisation order of their owners): every overridden
  *                       member whose owner has a descriptor, and the others only where annotations were copied from
  *                       them (8.7, ADR-025). The runtime reads the annotations of a described one from its descriptor.
  *                       Encoded as an `x o` record.
  * @param copiedAnnotations annotations of overridden members whose owner has no descriptor, copied at build time, each
  *                       with `source` naming the overridden member, in the order of `overrides`. Encoded as `x d`.
  * @param defaultsIndex  dispatch index for [[com.anjunar.scalaee.reflection.spi.ClassMetadata.invokeWithDefaults]], as for constructors (`x f`)
  * @param inheritedFrom  the `SymbolId` of the ancestor without descriptor that declares the method, which the generator
  *                       flattened into this, its first described subclass (7.4, ADR-012; milestone 3b); encoded `x i`
  */
final case class MethodSpec(
    id: String,
    name: String,
    index: Int,
    typeParameters: Seq[TypeParameterSpec],
    clauses: Seq[ParameterClause],
    returnType: Type,
    annotations: Seq[AnnotationSpec],
    notInvocable: Option[String] = None,
    overrides: Seq[String] = Nil,
    copiedAnnotations: Seq[AnnotationSpec] = Nil,
    visibility: Visibility = Visibility.Public,
    defaultsIndex: Int = -1,
    modifiers: MethodModifiers = MethodModifiers.Empty,
    inheritedFrom: Option[String] = None
):
  /** Parameters of all clauses, flattened: the order in which dispatch arguments are passed. */
  def parameters: Seq[ParameterSpec] = ParameterClause.flatten(clauses)

/** One parameter clause of a constructor or method. Generated dispatch code passes `using` clauses explicitly with
  * `using` and `implicit` clauses in plain parentheses.
  */
final case class ParameterClause(kind: ClauseKind, parameters: Seq[ParameterSpec])

object ParameterClause:
  def flatten(clauses: Seq[ParameterClause]): Seq[ParameterSpec] =
    if clauses.size == 1 then clauses.head.parameters
    else
      val b = Vector.newBuilder[ParameterSpec]
      clauses.foreach(c => b ++= c.parameters)
      b.result()

/** Modifier of a parameter clause. */
enum ClauseKind:
  case Plain, Using, Implicit

/** A parameter of a constructor or method.
  *
  * @param tpe          declared type, normalised (6.6)
  * @param runtimeClass position in [[com.anjunar.scalaee.reflection.spi.ClassMetadata.classes]] of the erased class used for argument validation (10.3):
  *                     `classOf[Int]` (the primitive `int`) for `Int`, `classOf[Map[?, ?]]` for `Map[String, Int]`
  * @param annotations  annotations as written on the parameter, in source order
  * @param copiedAnnotations annotations of the parameter at the same position (clause, index within the clause) of
  *                     overridden methods whose owner has no descriptor, each with `source` naming that method (8.7),
  *                     in the order of the method's `overrides`. Encoded as `x e` records after the method's block.
  * @param hasDefault   the parameter declares a default value (7.4, 10.3); encoded in the executable's `x f` record
  * @param defaultValue the default as a structural value, read from the default getter's body where it is in the
  *                     supported subset of 8.6; recorded only for the primary constructor of an annotation class, so
  *                     that `Annotation.values` can name the defaults of omitted arguments (8.1, 8.3; phase 2).
  *                     Encoded as an `x w` record after the constructor's block.
  * @param rejectsNull  the parameter's token is a value class (a class extending `AnyVal` other than a primitive),
  *                     reached through aliases, opaque types or a type parameter's upper bound: the runtime rejects
  *                     `null` for it as for a primitive, which a cast would otherwise unbox silently to the underlying
  *                     type's zero (10.3; phase 6). Encoded in the executable's `x N` record.
  */
final case class ParameterSpec(
    name: String,
    tpe: Type,
    runtimeClass: Int,
    annotations: Seq[AnnotationSpec],
    copiedAnnotations: Seq[AnnotationSpec] = Nil,
    hasDefault: Boolean = false,
    defaultValue: Option[AnnotationValue] = None,
    rejectsNull: Boolean = false
)

/** A public property.
  *
  * @param id           `SymbolId` of the getter (`com/acme/domain/User#name.`)
  * @param tpe          type as seen from the declaring class
  * @param runtimeClass position in [[com.anjunar.scalaee.reflection.spi.ClassMetadata.classes]] of the erased class of the value
  * @param getter       dispatch index for [[com.anjunar.scalaee.reflection.spi.ClassMetadata.get]]: the position in `ClassSpec.properties`
  * @param setter       dispatch index for [[com.anjunar.scalaee.reflection.spi.ClassMetadata.set]]: the same position if writable, `-1` otherwise
  * @param annotations  annotations on the field or getter, on a user-written setter paired with a parameterless `def`,
  *                     and on the primary-constructor parameter of the same name (8.4), merged in source order
  * @param overrides    `SymbolId`s of the members the getter overrides, as for [[MethodSpec.overrides]] (`x o`)
  * @param copiedAnnotations annotations of overridden members whose owner has no descriptor, as for methods (`x d`)
  * @param updater      dispatch index for [[com.anjunar.scalaee.reflection.spi.ClassMetadata.update]]: the same position if the property is a parameter of
  *                     the case class's public `copy` (immutable update, 7.4), `-1` otherwise. Encoded as `x u` (format 2).
  * @param notReadable  why the generated class has no getter case for the property (its type, or the class's type
  *                     parameters, are outside the renderable subset; docs/phase1/completion.md, milestone 8); the runtime
  *                     raises `NotInvocableException` with it. Encoded as `x r` (format 2).
  * @param field        the declared storage behind a `val`, `var` or `lazy val` (7.3; phase 1b); `None` for a `def` and
  *                     for a `val` without storage (abstract or `inline`). Encoded as `x l` where it differs from the
  *                     rule the codec derives it by ([[SpecCodec]]).
  * @param constructorParameter position, in the flattened parameters of the primary constructor (`ClassSpec.constructors`,
  *                     the one with `primary`), of the parameter this property is the `val` or `var` of (7.3
  *                     `Property.constructorParameter`; phase 1b); `-1` for none, also where the primary constructor
  *                     is not described. Encoded as `x p` where it differs from the derived rule.
  * @param rejectsNull  the property's token is a value class: `setAny` and `updatedAny` reject `null` (10.3; phase 6).
  *                     Encoded as an `x N` record after the property's records.
  */
final case class PropertySpec(
    id: String,
    name: String,
    kind: PropertyKind,
    tpe: Type,
    runtimeClass: Int,
    getter: Int,
    setter: Int,
    annotations: Seq[AnnotationSpec],
    overrides: Seq[String] = Nil,
    copiedAnnotations: Seq[AnnotationSpec] = Nil,
    visibility: Visibility = Visibility.Public,
    updater: Int = -1,
    notReadable: Option[String] = None,
    inheritedFrom: Option[String] = None,
    field: Option[FieldSpec] = None,
    constructorParameter: Int = -1,
    rejectsNull: Boolean = false
)

/** One annotation occurrence.
  *
  * @param annotationType `SymbolId` of the annotation class
  * @param names          names of the explicitly written arguments, in parameter order (8.1, F4 of the AP0 report)
  * @param values         values of those arguments, parallel to `names`
  * @param instance       index for [[com.anjunar.scalaee.reflection.spi.ClassMetadata.annotationInstance]], or `-1` if no instance can be generated.
  *                       Numbered from 0 across the class in this order: class annotations; for each constructor its
  *                       annotations, then those of its parameters; for each property its annotations; for each method
  *                       its annotations, then those of its parameters; then the copied annotations (8.7): those of the
  *                       class; for each property its copies; for each method its copies, then those of its parameters.
  *                       Phase 2 appends, after the copies: the annotations of the class's type parameters; for each
  *                       method those of its type parameters; then the carried meta-annotations of the class.
  * @param source         empty for an annotation written on the element itself; for a copied annotation the `SymbolId`
  *                       of the element that declares it: a base class, or an overridden member (for a parameter, the
  *                       overridden method); for a carried meta-annotation the annotation class it is written on
  * @param site           where the occurrence sits (8.1, 8.4; phase 2). The decoder derives it from the record's place
  *                       (class, constructor, constructor parameter, method, parameter, type parameter; a copy: the
  *                       kind of element it was copied into), and for a property's own annotations from the rule
  *                       [[SpecCodec]] states; an `x s` record states the sites of a property whose annotations differ
  *                       from it. The generator sets every site, the round trip proves the rule.
  * @param targets        `SymbolId`s of Scala's target meta-annotations written on the annotation type at the use site
  *                       (`@(Column @field @getter)`), in source order (8.4, A-8; phase 2). Encoded as `x t` and `x q`.
  * @param constructor    `SymbolId` of the constructor the occurrence calls when it is not the annotation class's primary
  *                       one (`@Weight(kilos = 2.0)` calling `def this(kilos: Double)`), empty for the primary constructor
  *                       or a call the generator could not resolve. The runtime merges the known defaults of this
  *                       constructor into `values` (8.1; P8 of phase 2, built in phase 6). Encoded as `x K`.
  */
final case class AnnotationSpec(
    annotationType: String,
    names: Seq[String],
    values: Seq[AnnotationValue],
    instance: Int,
    source: String = "",
    site: AnnotationSite = AnnotationSite.Class,
    targets: Seq[String] = Nil,
    constructor: String = ""
)

/** What the registry needs to know about a class without loading its metadata class: one entry of the module index
  * (9.2, 9.3).
  *
  * @param id          `SymbolId` of the class or object, for example `com/acme/domain/User#`
  * @param fullName    Scala full name, `com.acme.domain.User`; for an object the name without `$`
  * @param binaryName  JVM binary name as returned by `Class.getName`: `com.acme.domain.User`, `com.acme.app.Conformance$`
  * @param kind        kind of the declaration
  * @param annotations `SymbolId`s of the class-level annotations as written, in source order, one per occurrence
  * @param baseClasses `SymbolId`s of all base classes in linearisation order, excluding the class itself and
  *                    including `java/lang/Object#`, `scala/Matchable#` and `scala/Any#` where the compiler reports them
  * @param copiedAnnotations `SymbolId`s of the annotation classes copied from base classes without descriptor
  *                    ([[ClassSpec.copiedAnnotations]]), one per occurrence, so that `annotatedWith` (9.4) needs no
  *                    class specification. Encoded as an `x c` record after the entry.
  * @param adopted     the class is a dependency class that this module adopted (9.1, `reflectionAdopt`), not one of
  *                    its own; the registry prefers the owning module's descriptor and resolves adopted duplicates by
  *                    `fingerprint` (9.6). Encoded, with the fingerprint, as an `x a` record after the entry.
  * @param fingerprint structural fingerprint of an adopted class: 16 lower-case hex digits of a 64-bit hash of its
  *                    encoded class specification, equal for two modules that adopted the same version of the class
  *                    with the same generator; empty for a class of the module's own
  * @param proxyable   the class is a trait or Java interface that a generated proxy can implement with Scala semantics
  *                    intact (11.4; phase 5, generated proxies). Encoded as an `x p` record after the entry.
  * @param notProxyable why a trait or Java interface is not proxyable (11.4; CDI requirement RR-4), for the runtime's
  *                    `proxyability`. Encoded as an `x q` record after the entry. Neither is set for other classes.
  * @param notDelegable why a class of the module that requests a proxy has no delegating class proxy (S5; generated
  *                    proxies, milestone 3), for the runtime's `classShape`. Encoded as an `x u` record after the entry.
  * @param notInterceptable why a class of the module that requests a proxy has no intercepted subclass (S4), for the
  *                    runtime's `interceptable`. Encoded as an `x v` record after the entry.
  * @param memberAnnotations `SymbolId`s of the annotation classes of the effective annotations (8.7) of the class's
  *                    described constructors, properties and methods and of their parameters, each once, sorted (phase
  *                    6a, CDI requirement RR-24), so that `memberAnnotatedWith` needs no class specification. Encoded as
  *                    an `x M` record after the entry; a reader of before skips it.
  */
final case class IndexEntry(
    id: String,
    fullName: String,
    binaryName: String,
    kind: ClassKind,
    annotations: Seq[String],
    baseClasses: Seq[String],
    copiedAnnotations: Seq[String] = Nil,
    adopted: Boolean = false,
    fingerprint: String = "",
    proxyable: Boolean = false,
    notProxyable: Option[String] = None,
    notDelegable: Option[String] = None,
    notInterceptable: Option[String] = None,
    memberAnnotations: Seq[String] = Nil
)

/** A decoded module index: the entries in slot order, and the annotation classes used in the module's specifications
  * whose class carries `com.anjunar.scalaee.reflection.annotation.notInherited` (8.7): their occurrences stay declared-only. The
  * registry merges the sets of all modules. Encoded as an `x n` record before the first entry.
  *
  * `proxyShapes` are the proxy shapes the module registers (11.4; phase 5): those its classes and traits request through
  * annotations meta-annotated `@proxied`, and those declared with `reflectionProxyShapes`. Shape `n` is case `n` of the
  * module's generated `ProxyModule`, each with the members its generated proxy class overrides. Encoded as `x s` and
  * `x t` records before the first entry. A shape whose single interface is a class is the class's delegating proxy
  * (S5; generated proxies, milestone 3).
  *
  * `intercepted` are the module's classes with an intercepted subclass (S4): entry `n` is case `n` of the generated
  * `ProxyModule.newIntercepted`. Encoded as `x i` and `x t` records after the shapes, before the first entry.
  *
  * `membersIndexed`: the module records the annotation classes on its classes' members ([[IndexEntry.memberAnnotations]];
  * phase 6a, CDI requirement RR-24), so that an entry without them has none. Encoded as an `x w` record before the first
  * entry. A module generated before phase 6a has no such record: the registry reads its classes' specifications instead.
  *
  * `requiresRelease`: the earliest release, `major.minor`, whose reader the module needs (1.0, review finding F2); empty
  * when the index has no `x r` record. A reader of an earlier release rejects the module with a `MetadataAbiException`.
  */
final case class ModuleIndex(
    entries: Vector[IndexEntry],
    notInherited: Seq[String],
    metaAnnotations: Seq[MetaAnnotationEntry] = Nil,
    proxyShapes: Seq[ProxyShapeSpec] = Nil,
    intercepted: Seq[InterceptedSpec] = Nil,
    membersIndexed: Boolean = false,
    requiresRelease: String = ""
)

/** The meta-annotations of an annotation class that has no descriptor (8.5; phase 2), stored once per module that uses
  * it: the annotation classes written on it, for `metaAnnotatedWith` (9.4), and the slot of this module's class whose
  * specification carries their structural data and typed instances ([[ClassSpec.carriedMetaAnnotations]]). An
  * annotation class with a descriptor needs none: its class annotations are its meta-annotations. Encoded as an
  * `x m` record before the first entry of the index.
  *
  * @param annotationType `SymbolId` of the annotation class
  * @param carrier        slot, in this module, of the class that carries the structural data
  * @param metaTypes      `SymbolId`s of the annotation classes of its meta-annotations, one per occurrence, in source order
  */
final case class MetaAnnotationEntry(annotationType: String, carrier: Int, metaTypes: Seq[String])

/** A proxy shape a module registers (11.4; phase 5): the `SymbolId`s of its interfaces, traits or Java interfaces of
  * this module or of others, in canonical order, that is sorted by their JVM binary names. Encoded as an `x s` record of
  * the module index.
  *
  * `members` are the members the shape's generated proxy class overrides, in the order of the index each override passes
  * to [[com.anjunar.scalaee.reflection.spi.ProxyHandle.invoke]] (generated proxies, docs/proxies/generated-proxies.md): member `n` of the shape is
  * `members(n)`. Encoded as an `x t` record after the shape's `x s`.
  */
final case class ProxyShapeSpec(interfaces: Seq[String], members: Seq[ProxyMemberSpec] = Nil)

/** A class of the module with a generated intercepted subclass (S4; generated proxies, milestone 3, decision D1): the
  * `SymbolId` of the class, and the members the subclass intercepts, in the order of the index each override passes to
  * [[com.anjunar.scalaee.reflection.spi.ProxyHandle.invoke]] and the subclass's terminal switch ([[com.anjunar.scalaee.reflection.spi.InterceptedProxy]]) takes. The subclass is constructed
  * with the arguments of the class's primary constructor, or since phase 6a (CDI requirement RR-28) of the constructor
  * `constructor` names, the one a `@proxiedConstructor` annotation chose. Encoded as an `x i` record, then an `x t`
  * record, then for a chosen constructor an `x I` record.
  */
final case class InterceptedSpec(cls: String, members: Seq[ProxyMemberSpec] = Nil, constructor: Option[String] = None)

/** One member of a proxy shape: the described trait or Java interface whose specification lists it (`owner`, a
  * `SymbolId`; for a member of an ancestor without descriptor, the trait it is flattened into), what the override does
  * with it (`kind`: [[ProxyMemberSpec.Invoke]] a method, [[ProxyMemberSpec.Get]] reads a property,
  * [[ProxyMemberSpec.Set]] writes one), and the id of the method or property in the owner's specification. An id rather
  * than a position, because the shape's module need not be the owner's: the runtime looks it up once per shape. Where
  * several traits of a shape declare one member, the declaration of the most specific trait (11.3).
  */
final case class ProxyMemberSpec(owner: String, kind: Int, member: String)

object ProxyMemberSpec:
  final val Invoke = 0
  final val Get    = 1
  final val Set    = 2

/** Where a described class or member is declared (phase 6a, CDI requirement RR-12): one record of a module's source
  * positions ([[SpecCodec.encodePositions]]), a side file for build-time tools that the runtime never reads.
  *
  * @param id     `SymbolId` of the class or member
  * @param file   the source file as the compiler names it (relative to the build's source root where one is set, with
  *               `/`); for a Java class the class file, relative to its class directory
  * @param line   1-based line, `0` where only the file is known (Java classes)
  * @param column 1-based column, `0` where only the file is known
  */
final case class PositionSpec(id: String, file: String, line: Int, column: Int)
