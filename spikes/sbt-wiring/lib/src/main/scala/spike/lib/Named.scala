package spike.lib

/** A trait without fields, an object, and a private class: only the trait is described. */
trait Named:
  def name: String

object Registry:
  val size: Int = 0

private[lib] class Hidden(val secret: String)
