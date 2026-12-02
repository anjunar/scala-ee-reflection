package com.anjunar.scalaee.reflection

/** The full static type `T` as a canonical [[Type]], captured at the call site by a macro (7.1).
  *
  * Derivation: a concrete type is converted completely. For an abstract type (a type parameter) the macro uses a
  * `TypeToken` from the lexical scope, for example from a context bound `def load[T: TypeToken]`, and composes it.
  * If there is none, compilation fails; the macro never erases silently.
  */
final class TypeToken[T](val tpe: Type):

  override def equals(that: Any): Boolean = that match
    case other: TypeToken[?] => tpe == other.tpe
    case _                   => false

  override def hashCode(): Int = tpe.hashCode()

  override def toString: String = s"TypeToken[${tpe.show}]"

object TypeToken:

  /** `TypeToken[Map[String, Int]]` */
  def apply[T](using token: TypeToken[T]): TypeToken[T] = token

  inline given derived[T]: TypeToken[T] = ${ internal.quoted.TypeTokenMacro.derive[T] }
