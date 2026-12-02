package com.anjunar.scalaee.reflection

/** Structural value of an annotation argument (architecture document 8.1). */
enum AnnotationValue:
  case Bool(value: Boolean)
  case Integral(value: Long, width: IntegralWidth)
  case Floating(value: Double, isFloat: Boolean)
  case Str(value: String)
  /** `classOf[X]` */
  case ClassRef(tpe: Type)
  case EnumCase(enumType: SymbolId, name: String)
  case Arr(elements: Seq[AnnotationValue])
  case Nested(annotation: AnnotationData)
  /** An argument expression outside the supported subset (8.6), kept as source text. */
  case Unevaluated(source: String)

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

  def annotationType: SymbolId

  /** Explicit arguments by parameter name. Default values are not part of AP0. */
  def values: Map[String, AnnotationValue]

  /** `true` if the argument was written at the use site. */
  def isExplicit(name: String): Boolean

  /** The typed annotation instance, created on demand by generated code; `None` if none could be generated. */
  def instance: Option[Any]

  /** The class or member that declares this occurrence (8.1, 8.7): the element itself for a declared annotation, a
    * base class or an overridden member for an inherited one; for a parameter, its executable.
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

/** Kind of a described class (7.2). AP0 produces only the Scala kinds. */
enum ClassKind:
  case Class, Trait, Object, Enum, EnumCase, JavaClass, JavaInterface, JavaEnum, JavaRecord, JavaAnnotation

/** Kind of a property (7.3, 7.4). */
enum PropertyKind:
  case Val, Var, LazyVal, Def, JavaBean, JavaRecordComponent, JavaField
