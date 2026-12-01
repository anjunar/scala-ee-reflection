package uc

import spike.pa.{PrivateAccess, Probe}

/** Question 1, the compiler's side: `PrivateAccess.uncheckedDerived` builds the same trees as `derived`, but without
  * the expansion-site check and with members the strict rule leaves out: those flagged `Local`, which Scala 3.9.0
  * sets on a private `val` or `def` used only through `this` (and on a `private[this]` member, whose qualifier it
  * ignores). What does not compile is in neg/outside; this compiles, and `Main` shows what the JVM makes of it.
  */

class Infer private ():
  private val onlyThis: Int            = 1
  private val viaOther: Int            = 2
  private[this] val declaredLocal: Int = 3
  private def helper(x: Int): Int      = x + onlyThis + declaredLocal
  private def neverUsed(x: Int): Int   = x * 100
  def sum: Int                         = onlyThis + viaOther + helper(0)

object Infer:
  def make(): Infer                      = new Infer()
  def peek(i: Infer): Int                = i.viaOther
  val flags: String                      = Probe.flags[Infer]
  val access: PrivateAccess[Infer]       = PrivateAccess.uncheckedDerived[Infer]
  val strictAccess: PrivateAccess[Infer] = PrivateAccess.derived[Infer]
  // expanded after the two accessors, in the same phase: has their access through `target` cleared `Local`?
  val flagsAfter: String                 = Probe.flags[Infer]

/** Constructor parameters in every form, for their flags. */
class Params(
    plainUsed: Int,
    plainUnused: Int,
    private val privOnlyThis: Int,
    private val privViaOther: Int,
    private var privVar: Int,
    val pub: Int
):
  def use: Int = plainUsed + privOnlyThis + privViaOther + privVar

object Params:
  def peek(p: Params): Int = p.privViaOther
  val flags: String        = Probe.flags[Params]
