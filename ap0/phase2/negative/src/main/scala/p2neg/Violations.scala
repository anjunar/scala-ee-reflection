package p2neg

import com.anjunar.scalaee.reflection.annotation.reflect

// Phase 2, milestone 3 (8.2, 8.6): annotation classes marked @reflect that break the rules, and a use with an argument
// outside the subset. Compiled without the plugin; the generator run of the negative check must fail with R115 and R102
// as errors, each with its position.

/** Does not extend StaticAnnotation. */
@reflect final class NotStatic(val x: Int) extends scala.annotation.Annotation

/** A parameter that is not a val, and a var. */
@reflect final class PlainParam(x: Int, val y: Int, var z: Int) extends scala.annotation.StaticAnnotation

@reflect final class Strict(val name: String) extends scala.annotation.StaticAnnotation

/** Not marked @reflect: an argument outside the subset is a warning only. */
final class Lenient(val name: String) extends scala.annotation.StaticAnnotation

class Uses:
  @Strict(System.getProperty("x")) def bad: Int = 0
  @Strict("ok") def good: Int = 0
  @Lenient(System.getProperty("y")) def lenient: Int = 0
