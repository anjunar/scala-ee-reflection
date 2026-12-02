package com.anjunar.scalaee.reflection.spi

import com.anjunar.scalaee.reflection.{AnnotationValue, ClassKind, MethodModifiers, Modifiers, PropertyKind, Type, Variance, Visibility}

/** The specification model of one described class (architecture document 4.2 item 3, 10.9, ADR-024).
  *
  * Pure data: strings, numbers, [[com.anjunar.scalaee.reflection.Type]] values and positions. It holds no `Class` value; a run-time
  * class is a position in the class-token array of the generated class ([[ClassMetadata.classes]]), so the generator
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
  * @param runtimeClass   position of the described class in [[ClassMetadata.classes]]: `classOf[C]`, `classOf[C[?]]`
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
  * @param newArray       whether the metadata class implements [[ClassMetadata.newArray]] (7.2): for a class, trait or enum
  *                       that is the element type of an array in a described signature of its module, or carries
  *                       `@com.anjunar.scalaee.reflection.annotation.arrays`; never for objects. Encoded as `x y` (format 2).
  * @param enumCases      the cases of an enum, in declaration order (their ordinals; 7.4, milestone 3d). Encoded as `x n`
  *                       records (format 2).
  * @param sealedChildren `SymbolId`s of the direct children of a sealed class or trait that the module describes, in the
  *                       compiler's order (`Symbol.children`): classes, traits and objects; singleton enum cases are values,
  *                       not classes, and are not listed (7.2; phase 1b). Encoded as an `x h` record (format 2).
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
    sealedChildren: Seq[String] = Nil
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
  * @param index     dispatch index for [[ClassMetadata.enumCase]] for a singleton case (`case Red`), `-1` for a case with
  *                  parameters, which is a class
  * @param caseClass `SymbolId` of the class of a case with parameters (`p/Color.Rgb#`), `None` for a singleton case
  */
final case class EnumCaseSpec(name: String, index: Int, caseClass: Option[String])

/** A type parameter of a class or of a method. Method type parameters are always `Invariant`.
  *
  * @param lowerBound `scala/Nothing#` if not declared
  * @param upperBound `scala/Any#` if not declared
  */
final case class TypeParameterSpec(name: String, variance: Variance, lowerBound: Type, upperBound: Type)

/** A public constructor.
  *
  * @param id         `SymbolId` of the constructor: ``com/acme/domain/User#`<init>`().``, overloads disambiguated as
  *                   methods are
  * @param index      dispatch index for [[ClassMetadata.construct]]: the position in `ClassSpec.constructors`, or `-1`
  *                   if the constructor is not invocable (abstract class, signature outside the renderable subset)
  * @param primary    `true` for the primary constructor
  * @param notInvocable why no dispatch case exists; defined exactly when `index` is `-1` (10.3)
  * @param visibility   `Public`, or `Private`/`Protected` for a member reached through the class author's private
  *                     accessor (ADR-027); encoded as an `x v` record after the member's block (format 2)
  * @param defaultsIndex dispatch index for [[ClassMetadata.constructWithDefaults]]: `index` itself if the generated class
  *                     has a case that fills omitted arguments from the default getters, `-1` otherwise (no parameter
  *                     has a default, more than [[ClassMetadata.MaxDefaultParameters]] parameters, a private member, or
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
  * @param index          dispatch index for [[ClassMetadata.invoke]]: the position in `ClassSpec.methods`, or `-1` if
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
  * @param defaultsIndex  dispatch index for [[ClassMetadata.invokeWithDefaults]], as for constructors (`x f`)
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
  * @param runtimeClass position in [[ClassMetadata.classes]] of the erased class used for argument validation (10.3):
  *                     `classOf[Int]` (the primitive `int`) for `Int`, `classOf[Map[?, ?]]` for `Map[String, Int]`
  * @param annotations  annotations as written on the parameter, in source order
  * @param copiedAnnotations annotations of the parameter at the same position (clause, index within the clause) of
  *                     overridden methods whose owner has no descriptor, each with `source` naming that method (8.7),
  *                     in the order of the method's `overrides`. Encoded as `x e` records after the method's block.
  * @param hasDefault   the parameter declares a default value (7.4, 10.3); encoded in the executable's `x f` record
  */
final case class ParameterSpec(
    name: String,
    tpe: Type,
    runtimeClass: Int,
    annotations: Seq[AnnotationSpec],
    copiedAnnotations: Seq[AnnotationSpec] = Nil,
    hasDefault: Boolean = false
)

/** A public property.
  *
  * @param id           `SymbolId` of the getter (`com/acme/domain/User#name.`)
  * @param tpe          type as seen from the declaring class
  * @param runtimeClass position in [[ClassMetadata.classes]] of the erased class of the value
  * @param getter       dispatch index for [[ClassMetadata.get]]: the position in `ClassSpec.properties`
  * @param setter       dispatch index for [[ClassMetadata.set]]: the same position if writable, `-1` otherwise
  * @param annotations  annotations on the field or getter, on a user-written setter paired with a parameterless `def`,
  *                     and on the primary-constructor parameter of the same name (8.4), merged in source order
  * @param overrides    `SymbolId`s of the members the getter overrides, as for [[MethodSpec.overrides]] (`x o`)
  * @param copiedAnnotations annotations of overridden members whose owner has no descriptor, as for methods (`x d`)
  * @param updater      dispatch index for [[ClassMetadata.update]]: the same position if the property is a parameter of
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
    constructorParameter: Int = -1
)

/** One annotation occurrence.
  *
  * @param annotationType `SymbolId` of the annotation class
  * @param names          names of the explicitly written arguments, in parameter order (8.1, F4 of the AP0 report)
  * @param values         values of those arguments, parallel to `names`
  * @param instance       index for [[ClassMetadata.annotationInstance]], or `-1` if no instance can be generated.
  *                       Numbered from 0 across the class in this order: class annotations; for each constructor its
  *                       annotations, then those of its parameters; for each property its annotations; for each method
  *                       its annotations, then those of its parameters; then the copied annotations (8.7): those of the
  *                       class; for each property its copies; for each method its copies, then those of its parameters.
  * @param source         empty for an annotation written on the element itself; for a copied annotation the `SymbolId`
  *                       of the element that declares it: a base class, or an overridden member (for a parameter, the
  *                       overridden method)
  */
final case class AnnotationSpec(annotationType: String, names: Seq[String], values: Seq[AnnotationValue], instance: Int, source: String = "")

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
  */
final case class IndexEntry(
    id: String,
    fullName: String,
    binaryName: String,
    kind: ClassKind,
    annotations: Seq[String],
    baseClasses: Seq[String],
    copiedAnnotations: Seq[String] = Nil
)

/** A decoded module index: the entries in slot order, and the annotation classes used in the module's specifications
  * whose class carries `com.anjunar.scalaee.reflection.annotation.notInherited` (8.7): their occurrences stay declared-only. The
  * registry merges the sets of all modules. Encoded as an `x n` record before the first entry.
  */
final case class ModuleIndex(entries: Vector[IndexEntry], notInherited: Seq[String])
