package negout

import spike.pa.PrivateAccess

/** Must not compile (question 1): the expansion-site check is switched off (`uncheckedDerived`), so these errors come
  * from the compiler's own access check of the macro output.
  */

/** A constructor parameter without `val` is object-private, also for the companion. */
class Param(used: Int, unused: Int):
  def twice: Int = used * 2

object Param:
  val access: PrivateAccess[Param] = PrivateAccess.uncheckedDerived[Param]

/** Private members of a superclass, from the subclass's companion. */
class Base:
  private val hidden: String = "base-secret"
  private var counter: Int   = 0
  def bump(): Int            = { counter += 1; counter + hidden.length }

class Sub extends Base

object Sub:
  val access: PrivateAccess[Sub] = PrivateAccess.uncheckedDerived[Sub]

/** Not a companion, other package, other compilation unit. */
object Elsewhere:
  val vaultAccess: PrivateAccess[ext.Vault] = PrivateAccess.uncheckedDerived[ext.Vault]

/** Not a companion, same compilation unit as the class. */
class Neighbour private (private var n: Int):
  private val fixed: Int = 5
  def value: Int         = n + fixed

object Stranger:
  val access: PrivateAccess[Neighbour] = PrivateAccess.uncheckedDerived[Neighbour]
