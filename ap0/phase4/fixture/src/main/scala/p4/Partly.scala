package p4

import com.anjunar.scalaee.reflection.annotation.unreflected

// Phase 6 (docs/phase6/types.md; 9.1): `@unreflected` on members. Partly is described without the members that carry
// it; the generator reports each as R122 (info).

class Partly(val shown: Int, @unreflected val secret: String):
  @unreflected def this(x: Int) = this(x, "")
  @unreflected var hidden: Int  = 0
  @unreflected def internal(): Int = 1
  def visible(): Int = 2
  private var stored = 0
  /** A left-out getter takes its user-written setter with it. */
  @unreflected def level: Int = stored
  def level_=(v: Int): Unit   = stored = v
