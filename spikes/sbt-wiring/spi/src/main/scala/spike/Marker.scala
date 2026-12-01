package spike

/**
 * The one service interface of the spike. Every module processed by the generator contributes one
 * implementation, registered in `META-INF/services/spike.Marker` and found through
 * `java.util.ServiceLoader`. It stands in for `MetadataModule` of the real architecture.
 */
trait Marker:
  /** Stable id of the contributing module. */
  def moduleId: String

  /** The top-level classes the module describes, in a deterministic order. */
  def describedClasses: Array[Class[?]]

  /** Names of the public fields the generator saw for `cls`, sorted. Empty if `cls` is not described. */
  def fieldNames(cls: Class[?]): Array[String]

  /** Reads `field` of `target` through generated code. `target` must be an instance of a described class. */
  def get(target: AnyRef, field: String): Any
