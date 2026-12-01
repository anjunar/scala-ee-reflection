package spike.app

import spike.spi.ClassMetadata

/** A toy stand-in for `reflection-runtime`: reads the specification lines of a generated class, validates what the
  * real runtime validates for properties (writability), and calls the dispatch methods. When a class's specification
  * names a private accessor, the runtime verifies it once, when the descriptor is materialised.
  */
final class ReadOnlyPropertyException(message: String) extends RuntimeException(message)

final case class PropertyInfo(name: String, visibility: String, getter: Int, setter: Int, valueClass: String)

final class Descriptor[T](val name: String, val metadata: ClassMetadata[T]):
  private val lines = metadata.spec.split("\n").toVector

  val properties: Map[String, PropertyInfo] =
    lines.filter(_.startsWith("property ")).map { l =>
      val f = l.split(" ")
      f(1) -> PropertyInfo(f(1), f(2), f(3).toInt, f(4).toInt, f(5))
    }.toMap

  val hasPrivateAccess: Boolean = lines.exists(_.startsWith("access "))

  if hasPrivateAccess && Registry.verify then metadata.verifyPrivateAccess()

  def construct(index: Int, args: Any*): T = metadata.construct(index, args.toArray[Any])

  def get(property: String, target: T): Any = metadata.get(properties(property).getter, target)

  def isWritable(property: String): Boolean = properties(property).setter >= 0

  def set(property: String, target: T, value: Any): Unit =
    val p = properties(property)
    if p.setter < 0 then throw new ReadOnlyPropertyException("property " + name + "." + property + " is read-only")
    metadata.set(p.setter, target, value)

  def invoke(index: Int, target: T, args: Any*): Any = metadata.invoke(index, target, args.toArray[Any])

object Registry:
  /** `--no-verify` (question 6 only): skip the layout check, to show what a stale accessor does without it. */
  var verify: Boolean = true

  private val modules = new spike.generated.Modules

  def metadata[T](name: String): ClassMetadata[T] = modules.load(name).asInstanceOf[ClassMetadata[T]]

  def find[T](name: String): Descriptor[T] = new Descriptor[T](name, metadata[T](name))
