package com.acme.proxy

/** Value class: erased to `Double` in method signatures. */
final class Meters(val value: Double) extends AnyVal

object Outer:
  /** Nested class: binary name `com.acme.proxy.Outer$Inner`, TASTy signature name `com.acme.proxy.Outer$.Inner`. */
  final case class Inner(v: Int)

object Units:
  opaque type Celsius = Double
  def celsius(d: Double): Celsius            = d
  extension (c: Celsius) def degrees: Double = c

/** The parameter and result forms of A-13. */
trait Exotic:
  def length(m: Meters): Meters
  val unit: Meters
  def lazily(x: => Int): Int
  def sum(xs: Int*): Int
  def either(x: Int | String): String
  def text(x: String | java.lang.StringBuilder): String
  def both(x: Auditable & Greeter): String
  def ints(xs: Array[Int]): Int
  def strings(xs: Array[String]): Int
  def matrix(xs: Array[Array[Long]]): Int
  def first[A](xs: Array[A]): A
  def firstRef[A <: AnyRef](xs: Array[A]): A
  def nested(i: Outer.Inner): Int
  def temp(c: Units.Celsius): Double
  def bounded[A <: CharSequence](a: A): Int
  def prims(c: Char, b: Byte, s: Short, f: Float): String
  def ++(x: Int): Int
  def `odd name`(): String
  def curried(a: Int)(b: String): String
  def nothing(): Unit
  def concrete(): String = "Exotic.concrete"
