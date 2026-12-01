package ann.app

import ann.base.*
import ann.lib.Audited

/** The class under test: every case of 8.7 against the ancestors of `ann.base` (described, another module) and
  * `ann.lib` (no descriptor). Nothing on the overriding members repeats the ancestors' annotations.
  */
@Marker("C")
class C extends Base, Left, Right, Repo[String], Audited:
  @Marker("C.m") override def m(z: Int): String                      = "C.m"
  override def over(i: Int): String                                   = "C.over(Int)"
  override def over(s: String): String                                = "C.over(String)"
  override val prop: String                                           = "C.prop"
  override def local(): String                                        = "C.local"
  override def curried(a: Int)(b: Int): Int                           = a * b
  override def save(s: String)(using d: DummyImplicit): String        = s
  override def id[Y](y: Y): Y                                         = y
  def audit(who: String): String                                      = who
  @Marker("C.rep1") @Marker("C.rep2") @Named("C.rep3") def repeated(): String = "repeated"

/** A described ancestor in the same module (`C`), with its own declared-only annotation. */
@Marker("D") @Local("D")
class D extends C:
  @Marker("D.m") override def m(@Named("D.m.q") q: Int): String = "D.m"

/** A case-class constructor parameter: its annotation sits on the parameter and is a site of the property (8.4); the
  * accessor overrides `HasName.name`.
  */
@Marker("Person")
case class Person(@Marker("Person.name") name: String) extends HasName

/** Inherits without declaring: `annotatedWith[Marker]` finds it, `declaredAnnotatedWith[Marker]` does not. */
class Plain extends Right

/** Inherits only from an ancestor without a descriptor: `annotatedWith` finds it through the copied entry of the index. */
class PlainAudited extends Audited:
  def audit(who: String): String = who
