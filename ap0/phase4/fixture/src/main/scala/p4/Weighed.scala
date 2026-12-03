package p4

import scala.annotation.StaticAnnotation

/** P8 of phase 2 (built in phase 6): an annotation class whose primary constructor has the defaults, used through a
  * secondary constructor too.
  */
final class Weight(val grams: Int = 5, val unit: String = "g") extends StaticAnnotation:
  def this(kilos: Double) = this((kilos * 1000).toInt, "kg")

/** The defaults on a secondary constructor (Scala lets one alternative only define defaults). */
final class Span(val from: Int, val to: Int) extends StaticAnnotation:
  def this(length: Int, label: String = "span") = this(0, length)

final class Weighed:
  @Weight def primaryDefaults(): Int = 1
  @Weight(kilos = 2.5) def secondary(): Int = 2
  @Span(1, 2) def primaryWithout(): Int = 3
  @Span(length = 3) def secondaryDefaults(): Int = 4
