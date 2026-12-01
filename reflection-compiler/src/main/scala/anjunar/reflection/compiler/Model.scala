package anjunar.reflection.compiler

import anjunar.reflection.ClassKind
import anjunar.reflection.spi.{ClassSpec, IndexEntry}

/** One described class as the generator holds it (architecture document 4.1, 4.2 item 3): the shared specification
  * model of `anjunar.reflection.spi` (the index entry and the class specification, exactly what is encoded) plus what
  * only the build needs and what is source text rather than data. There is no second model of the class.
  *
  * @param entry       the module index entry
  * @param spec        the class specification
  * @param classTokens source text of the class literal at each class-token position the specification refers to
  *                    (`spec.runtimeClass`, `ParameterSpec.runtimeClass`, `PropertySpec.runtimeClass`); position 0 is
  *                    the described class. Rendered as the generated `classes` array.
  * @param tasty       path of the `.tasty` file relative to the class directory, with `/`
  * @param fileStem    name of the `.tasty` file without extension; the generated file is `<fileStem>$$Reflection.scala`
  * @param positions   source position (`path:line:column`) of each constructor, property and method, by `SymbolId`,
  *                    for diagnostics
  * @param jvm         the JVM side of the class for the dynamic backend (AP0-R prototype); only when the generator
  *                    runs for it
  */
final case class Described(
    entry: IndexEntry,
    spec: ClassSpec,
    classTokens: Vector[String],
    tasty: String,
    fileStem: String,
    positions: Map[String, String],
    jvm: Option[JvmClass] = None
):
  def id: String         = spec.id
  def isObject: Boolean  = spec.kind == ClassKind.Object
  def packageName: String =
    val dot = spec.binaryName.lastIndexOf('.')
    if dot < 0 then "" else spec.binaryName.substring(0, dot)

  /** Last segment of the binary name; the metadata class is `<simpleBinaryName>$$Reflection`. */
  def simpleBinaryName: String = spec.binaryName.substring(spec.binaryName.lastIndexOf('.') + 1)

  def position(memberId: String): String = positions.getOrElse(memberId, tasty)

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

  /** A nested class was found; only top-level classes are described so far. */
  val NestedClass = "R104"

  /** A property type cannot be rendered for its setter; the property is described as read-only. */
  val NotWritable = "R105"

  /** Dynamic backend (AP0-R prototype): a member only the dynamic backend executes, enabled by the opt-in. */
  val DynamicOnly = "R106"

  /** Dynamic backend: a member the static backend executes but whose JVM reference the class file does not confirm;
    * the dynamic backend refuses it (a parity difference).
    */
  val StaticOnly = "R107"
