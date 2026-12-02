package com.anjunar.scalaee.reflection.spi

/** Hands a `scala.Function0` to a by-name parameter (architecture document 10.3, 13.1 rule 8).
  *
  * The argument of a by-name parameter travels through the dispatcher as a `Function0[A]`, the JVM representation of a
  * by-name argument. Passing it on to the parameter needs a closure in the calling code, and generated code contains no
  * lambdas. A dispatch case therefore subclasses this class anonymously, an ordinary class whose [[call]] forwards its
  * own by-name parameter (which passes the underlying function without a new closure), and the one closure, `thunk()`
  * as a by-name argument, lives here in framework code:
  *
  * {{{
  * case 3 => (new _root_.com.anjunar.scalaee.reflection.spi.ByNameCall[_root_.scala.Int, _root_.scala.Any] {
  *   def call(byName0: => _root_.scala.Int): _root_.scala.Any = t.twice(byName0) }
  * ).apply(args(0).asInstanceOf[_root_.scala.Function0[_root_.scala.Int]])
  * }}}
  *
  * A member with several by-name parameters nests one such class per parameter. The callee evaluates the function
  * whenever it reads the parameter, as often as it reads it (E-22).
  */
abstract class ByNameCall[A, R]:

  /** The call of the member, with `argument` passed on to its by-name parameter. */
  def call(argument: => A): R

  /** Calls [[call]] with `thunk` as the by-name argument; `thunk` is evaluated only when the member reads it. */
  final def apply(thunk: Function0[A]): R = call(thunk())
