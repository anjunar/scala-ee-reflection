package anjunar.reflection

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

/** Anything that can carry annotations: classes, members, parameters. */
trait AnnotatedElement:

  def annotations: Seq[Annotation]

  /** The typed instance of the annotation of type `A`. `None` means "not annotated with `A`".
    * @throws AnnotationInstanceUnavailable if the annotation is present but no instance could be generated
    */
  def annotation[A](using TypeToken[A]): Option[A]

  /** All typed instances of annotations of type `A`, in declaration order. */
  def annotationsOf[A](using TypeToken[A]): Seq[A]

  /** The structural view of the first annotation of type `A`. */
  def findAnnotation[A](using TypeToken[A]): Option[Annotation]

  def isAnnotated[A](using TypeToken[A]): Boolean

/** Kind of a described class (7.2). AP0 produces only the Scala kinds. */
enum ClassKind:
  case Class, Trait, Object, Enum, EnumCase, JavaClass, JavaInterface, JavaEnum, JavaRecord, JavaAnnotation

/** Kind of a property (7.3, 7.4). */
enum PropertyKind:
  case Val, Var, LazyVal, Def, JavaBean, JavaRecordComponent, JavaField
