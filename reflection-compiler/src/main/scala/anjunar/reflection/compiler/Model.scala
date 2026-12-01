package anjunar.reflection.compiler

import anjunar.reflection.{AnnotationValue, ClassKind, PropertyKind, Type, Variance}

/** What the extractor learned about one described class (architecture document 4.1, stage 3 "model").
  *
  * Types are the canonical [[anjunar.reflection.Type]] values produced by the shared conversion in `reflection-api`,
  * so the generator and the `TypeToken` macro agree by construction (4.2). The rest mirrors
  * [[anjunar.reflection.spi.ClassSpec]] field by field; it cannot be a `ClassSpec` itself, because a `ClassSpec` holds
  * `Class[?]` values and dispatch indexes, which exist only as source text at build time.
  *
  * @param id               `SymbolId` of the class or object
  * @param fullName         Scala full name, without `$` for objects
  * @param binaryName       JVM binary name (`com.acme.app.Conformance$`)
  * @param simpleBinaryName last segment of the binary name; the metadata class is `<simpleBinaryName>$$Reflection`
  * @param packageName      package of the class, empty for the empty package
  * @param tasty            path of the `.tasty` file relative to the class directory, with `/`
  * @param fileStem         name of the `.tasty` file without extension; the generated file is `<fileStem>$$Reflection.scala`
  * @param isAbstract       abstract class: constructors are described but not invocable
  */
final case class ClassModel(
    id: String,
    fullName: String,
    binaryName: String,
    simpleBinaryName: String,
    packageName: String,
    kind: ClassKind,
    tasty: String,
    fileStem: String,
    isAbstract: Boolean,
    typeParameters: List[TypeParamModel],
    parents: List[Type],
    baseTypes: List[Type],
    baseClassIds: List[String],
    annotations: List[AnnotationModel],
    constructors: List[ExecutableModel],
    properties: List[PropertyModel],
    methods: List[ExecutableModel]
):
  def isObject: Boolean = kind == ClassKind.Object

final case class TypeParamModel(name: String, variance: Variance, lowerBound: Type, upperBound: Type)

/** One annotation occurrence. `names` and `values` are the explicitly written arguments in source order; positional
  * arguments are named after their parameter. `instantiable` is false when no typed instance can be generated.
  */
final case class AnnotationModel(
    annotationType: String,
    names: List[String],
    values: List[AnnotationValue],
    instantiable: Boolean
)

final case class ParamModel(name: String, tpe: Type, annotations: List[AnnotationModel])

/** A parameter clause: `modifier` is `""`, `"using "` or `"implicit "` (implicit arguments are passed in plain
  * parentheses).
  */
final case class ClauseModel(modifier: String, params: List[ParamModel])

/** A constructor or method.
  *
  * @param typeParamUpperBounds upper bounds of the method's own type parameters, in order (empty for constructors)
  * @param notInvocable         reason recorded at build time when no dispatch case can be generated
  */
final case class ExecutableModel(
    id: String,
    name: String,
    primary: Boolean,
    clauses: List[ClauseModel],
    returnType: Type,
    typeParamUpperBounds: List[Type],
    annotations: List[AnnotationModel],
    notInvocable: Option[String],
    position: String
):
  def parameters: List[ParamModel] = clauses.flatMap(_.params)

/** A property: `val`, `var`, `lazy val` or parameterless `def`. `writable` for `var` and for a `def` with a matching
  * public setter `name_=`.
  */
final case class PropertyModel(
    id: String,
    name: String,
    kind: PropertyKind,
    tpe: Type,
    writable: Boolean,
    annotations: List[AnnotationModel],
    position: String
)

/** A build diagnostic (12.5). `position` is `path:line:column` with the path as recorded in TASTy (relative to the
  * source root), or the `.tasty` path when the symbol has no position.
  */
final case class Diagnostic(code: String, severity: String, position: String, message: String):
  def render: String = severity + " " + code + " " + position + ": " + message.split('\n').map(_.trim).mkString(" ")

object Diagnostic:
  /** A member is described but cannot be invoked: its signature is outside the renderable subset. */
  val NotInvocable = "R101"

  /** An annotation argument is outside the supported subset (8.6): structural value kept, no typed instance. */
  val AnnotationNotEvaluable = "R102"

  /** A Java annotation was skipped (ADR-022). */
  val JavaAnnotation = "R103"

  /** A nested class was found; AP0 describes top-level classes only. */
  val NestedClass = "R104"

  /** A property type cannot be rendered for its setter; the property is described as read-only. */
  val NotWritable = "R105"
