package negmisuse

import spike.pa.PrivateAccess

/** Must not compile (question 7): `PrivateAccess.derived` outside the companion object. The messages come from the
  * macro's own expansion-site check, before the compiler's access check would report the first private member.
  */

/** In another object, for a class of another package and compilation unit. */
object Elsewhere:
  val vault: PrivateAccess[ext.Vault] = PrivateAccess.derived

/** In a class's own companion, but for another class. */
final class Account private (private var balance: Long)
object Account:
  val wrong: PrivateAccess[ext.OrderRecord] = PrivateAccess.derived

/** For a class without a companion, from elsewhere. */
final class NoCompanion private (private var n: Int)
object Helper:
  val access: PrivateAccess[NoCompanion] = PrivateAccess.derived

/** Inside the class itself (it could access its privates, but the generator can only reach the companion). */
final class Inside private (private var n: Int):
  def access: PrivateAccess[Inside] = PrivateAccess.derived
object Inside

/** A generic class with wildcard type arguments instead of the upper bounds. */
final class Pair[A, B] private (private var a: A, private var b: B)
object Pair:
  val access: PrivateAccess[Pair[?, ?]] = PrivateAccess.derived
