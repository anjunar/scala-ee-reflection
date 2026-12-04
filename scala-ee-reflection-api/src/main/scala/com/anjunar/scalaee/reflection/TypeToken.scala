package com.anjunar.scalaee.reflection

/** The full static type `T` as a canonical [[Type]], captured at the call site by a macro (7.1).
  *
  * Derivation: a concrete type is converted completely. For an abstract type (a type parameter) the macro uses a
  * `TypeToken` from the lexical scope, for example from a context bound `def load[T: TypeToken]`, and composes it.
  * If there is none, compilation fails; the macro never erases silently.
  */
final class TypeToken[T](val tpe: Type):

  /** Tokens are equal when their types are ([[Type]]'s structural equality). */
  override def equals(that: Any): Boolean = that match
    case other: TypeToken[?] => tpe == other.tpe
    case _                   => false

  /** The type's hash code. */
  override def hashCode(): Int = tpe.hashCode()

  /** `TypeToken[<the type, shown>]`. */
  override def toString: String = s"TypeToken[${tpe.show}]"

/** Summoning and derivation of [[TypeToken]]s. */
object TypeToken:

  /** `TypeToken[Map[String, Int]]` */
  def apply[T](using token: TypeToken[T]): TypeToken[T] = token

  /** The given every `using TypeToken[T]` finds: the macro of this type's documentation, expanded at the call site. */
  inline given derived[T]: TypeToken[T] = ${ internal.quoted.TypeTokenMacro.derive[T] }
