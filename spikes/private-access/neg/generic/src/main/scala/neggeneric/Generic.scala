package neggeneric

import spike.pa.PrivateAccess

/** Must not compile (question 2): using `derives` on a generic class. For a type class of kind `*` and a class with
  * type parameters, the compiler derives `given [A](using PrivateAccess[A]): PrivateAccess[Cell[A]]` (Scala 3
  * reference, "Type Class Derivation"); the declaration compiles, but every use needs an accessor of the type argument.
  */
final class Cell[A] private (private var value: A) derives PrivateAccess

object Use:
  def access: PrivateAccess[Cell[String]] = summon[PrivateAccess[Cell[String]]]
