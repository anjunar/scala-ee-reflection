package com.acme.proxy

/** The shape [Exotic], requested directly through `@Scoped`. */
@p5.lib.Scoped
final class ExoticImpl extends Exotic:
  @volatile var nothingCalls: Int                         = 0
  def length(m: Meters): Meters                           = new Meters(m.value * 2)
  val unit: Meters                                        = new Meters(1.5)
  /** Evaluates its by-name argument twice. */
  def lazily(x: => Int): Int                              = x + x
  def sum(xs: Int*): Int                                  = xs.sum
  def either(x: Int | String): String                     = x match
    case i: Int    => "Int " + i
    case s: String => "String " + s
  def text(x: String | java.lang.StringBuilder): String   = "text " + x.toString
  def both(x: Auditable & Greeter): String                = x.audit() + "/" + x.greet("both")
  def ints(xs: Array[Int]): Int                           = xs.sum
  def strings(xs: Array[String]): Int                     = xs.length
  def matrix(xs: Array[Array[Long]]): Int                 = xs.length * 10 + xs(0).length
  def first[A](xs: Array[A]): A                           = xs(0)
  def firstRef[A <: AnyRef](xs: Array[A]): A              = xs(0)
  def nested(i: Outer.Inner): Int                         = i.v
  def bounded[A <: CharSequence](a: A): Int               = a.length
  def prims(c: Char, b: Byte, s: Short, f: Float): String = "" + c + b + s + f
  def ++(x: Int): Int                                     = x + 1
  def `odd name`(): String                                = "odd"
  def curried(a: Int)(b: String): String                  = b * a
  def nothing(): Unit                                     = nothingCalls += 1
  override def concrete(): String                         = "ExoticImpl.concrete"
  def lengths(xs: Array[Meters]): Double                  = xs.map(_.value).sum
