package neglib

/** A value class of a library built without the plugin: it has no descriptor (11.2). */
final class Cm(val value: Double) extends AnyVal

/** A trait of a library built without the plugin: no key table exists for it (11.3). */
trait LibTrait:
  def lib(): Int
