package com.anjunar.scalaee.reflection

/** Structural value of an annotation argument (architecture document 8.1). The forms are those of the subset of 8.6;
  * any other argument expression is kept as source text ([[AnnotationValue.Unevaluated]]).
  */
enum AnnotationValue:

  /** A `Boolean` literal. */
  case Bool(value: Boolean)

  /** An integral literal, with the width of its declared type: `Byte`, `Short`, `Char`, `Int` or `Long`. */
  case Integral(value: Long, width: IntegralWidth)

  /** A floating-point literal; `isFloat` for a `Float`, else a `Double`. */
  case Floating(value: Double, isFloat: Boolean)

  /** A `String` literal. */
  case Str(value: String)

  /** `classOf[X]` */
  case ClassRef(tpe: Type)

  /** A case of a Scala or Java enum: the enum's symbol and the case's name. */
  case EnumCase(enumType: SymbolId, name: String)

  /** An array of values or the arguments of a repeated parameter (8.6), in source order. */
  case Arr(elements: Seq[AnnotationValue])

  /** An annotation used as an argument of another. */
  case Nested(annotation: AnnotationData)

  /** An argument expression outside the supported subset (8.6), kept as source text. */
  case Unevaluated(source: String)

/** Where an annotation occurrence sits (architecture document 8.1, 8.4; phase 2): the element the compiler attached it
  * to, refined by Scala's target meta-annotations ([[Annotation.targets]]):
  *
  *  - `Class`: written on a class, trait, object or enum (a meta-annotation: written on an annotation class);
  *  - `Constructor`: written on a constructor;
  *  - `ConstructorParameter`: written on a constructor parameter, a `val` or `var` one included, where it stays by
  *    default (E-2), or targeted there with `@param`;
  *  - `Field`: written on a `val`, `var` or `lazy val` that has storage, or targeted with `@field`;
  *  - `Getter`: written on a parameterless `def` or a `val` without storage, or targeted with `@getter`;
  *  - `Setter`: written on a user-written setter paired with a `def`, or targeted with `@setter` on a `var`;
  *  - `Method`: written on a method;
  *  - `Parameter`: written on a method parameter;
  *  - `Type`: reserved for annotations written on a type. Annotations on types are structural, inside
  *    [[Type.Annotated]], and have no site, so 1.0 produces no occurrence with this site (Q-36);
  *  - `TypeParameter`: written on a type parameter of a class or method.
  *
  * The model reports sites; it does not enforce placement rules (8.4).
  */
enum AnnotationSite:
  case Class, Constructor, ConstructorParameter, Field, Getter, Setter, Method, Parameter, Type, TypeParameter

/** The declared type of an integral annotation argument ([[AnnotationValue.Integral]]). */
enum IntegralWidth:
  case Byte, Short, Char, Int, Long

/** Purely structural annotation occurrence: the annotation class and its explicit arguments, in source order.
  *
  * Used where an annotation must take part in structural equality: inside [[Type.Annotated]] and
  * [[AnnotationValue.Nested]]. The descriptor-level view with a typed instance is [[Annotation]].
  */
final case class AnnotationData(annotationType: SymbolId, names: Seq[String], values: Seq[AnnotationValue])

/** An annotation on a described element: structural data plus, where possible, a typed instance (ADR-011). Only Scala
  * annotations are modelled (ADR-022).
  */
trait Annotation:

  /** The symbol of the annotation class: `com/acme/Entity#`. */
  def annotationType: SymbolId

  /** The structural part (8.1): the annotation class and the arguments written at the use site, by parameter name in
    * the order of the annotation constructor's parameters. Equal occurrences have equal data.
    */
  def data: AnnotationData

  /** Where the occurrence sits (8.1, 8.4). An inherited occurrence keeps the site it has on the element that declares
    * it; one the generator copied from an ancestor without descriptor has the site of the kind of element it was
    * copied into (`Class`, `Getter` for a property, `Method`, `Parameter`).
    */
  def site: AnnotationSite

  /** Scala's target meta-annotations written on the annotation type at the use site, in source order (8.4, A-8):
    * `Seq(scala/annotation/meta/field#)` for `@(Column @field)`. Empty for an occurrence without targets.
    */
  def targets: Seq[SymbolId]

  /** The arguments by parameter name (8.1): those written at the use site, and the defaults of the others where the
    * build could read them (8.3: the annotation class is described and the default is in the subset of 8.6).
    * [[isExplicit]] tells them apart.
    */
  def values: Map[String, AnnotationValue]

  /** `true` if the argument was written at the use site. */
  def isExplicit(name: String): Boolean

  /** The annotations written on the annotation class itself (8.5), in source order, each of site `Class` and with
    * its typed instance where one could be generated: read from the annotation class's descriptor, or, for an
    * annotation class without descriptor, from what the generator stored once per module. Meta-annotations that are
    * Java annotations are not modelled (ADR-022).
    */
  def metaAnnotations: Seq[Annotation]

  /** The typed annotation instance, created on demand by generated code; `None` if none could be generated. */
  def instance: Option[Any]

  /** The class or member that declares this occurrence (8.1, 8.7): the element itself for a declared annotation, a
    * base class or an overridden member for an inherited one; for a parameter, its executable; for a meta-annotation,
    * the annotation class.
    */
  def source: SymbolId

  /** `false` for every element of [[AnnotatedElement.declaredAnnotations]], `true` for the occurrences that
    * [[AnnotatedElement.annotations]] adds from base classes and overridden members.
    */
  def isInherited: Boolean

/** Anything that can carry annotations: classes, members, parameters (7.2, 8.7, ADR-025). */
trait AnnotatedElement:

  /** The annotations written on this element, in source order (8.4: a property unites its field or getter, setter and
    * primary-constructor parameter).
    */
  def declaredAnnotations: Seq[Annotation]

  /** The effective annotations (8.7): the declared ones, then those inherited along the linearisation (classes) or the
    * override chain (members; parameters by position), nearest first. An annotation whose class carries
    * `@notInherited` is never inherited. Argument values of different occurrences are never merged.
    */
  def annotations: Seq[Annotation]

  /** The typed instance of the nearest occurrence of `A` in the effective view. `None` means "not annotated with `A`".
    * @throws AnnotationInstanceUnavailable if the annotation is present but no instance could be generated
    */
  def annotation[A](using TypeToken[A]): Option[A]

  /** The typed instances of every occurrence of `A` in the effective view, nearest first. */
  def annotationsOf[A](using TypeToken[A]): Seq[A]

  /** The structural view of the nearest occurrence of `A` in the effective view. */
  def findAnnotation[A](using TypeToken[A]): Option[Annotation]

  /** Whether the effective view contains `A`. */
  def isAnnotated[A](using TypeToken[A]): Boolean

/** Kind of a described class (7.2). Java classes, interfaces, enums and records of a module's sources have the Java
  * kinds (7.4; phase 2); the static members of a Java class are described on its companion, of kind `Object`. Java
  * annotation types have no kind: Java annotations are not modelled (ADR-022), and the kind `JavaAnnotation` that no
  * build produced was removed at the 1.0 freeze (Q-36).
  */
enum ClassKind:
  case Class, Trait, Object, Enum, EnumCase, JavaClass, JavaInterface, JavaEnum, JavaRecord

/** Kind of a property (7.3, 7.4): a Scala `val`, `var`, `lazy val` or parameterless `def`; a Java bean property, a
  * record component, or a public Java field.
  */
enum PropertyKind:
  case Val, Var, LazyVal, Def, JavaBean, JavaRecordComponent, JavaField
