package p1

import scala.annotation.meta.field
import scala.annotation.static

import com.anjunar.scalaee.reflection.PrivateAccess

/** Phase 1b (docs/phase1/phase1b.md): fields (7.3 `Field`), constructor parameters of properties, sealed children and
  * trait descriptors (7.2), typed properties (7.3, 7.6). The checks are 47 to 52 in `ap0/phase1-checks`; the generated
  * code and the decoded model are pinned by the golden oracle `ap0/phase1-metadata`.
  */
final class Column(val name: String = "") extends scala.annotation.StaticAnnotation

/** Storage of every kind: constructor `val` and `var` (an annotation on the parameter stays there; one with the `@field`
  * target is on the field), a plain constructor parameter (no field), body `val`, `var` and `lazy val`, an annotated
  * body `val`, an `inline val` and a `def` (no field).
  */
class Stored(@Column("id") val id: Long, @(Column @field)("code") var code: String, plain: Int):
  @Column("title") val title: String = "t"
  var count: Int                     = plain
  lazy val cached: String            = title * 2
  inline val limit                   = 3
  def computed: Int                  = count + limit

/** A trait: an abstract `val` (no storage) and a concrete one (a field of the trait). */
trait Shaped:
  val sides: Int
  val label: String = "shape"

/** Implements the abstract `val`; inherits the trait's field. */
class Square(val side: Int) extends Shaped:
  val sides: Int = 4

/** An overriding `val` does not hide the field of the `val` it overrides: both are storage. */
open class Plain:
  val level: Int = 1

class Raised extends Plain:
  override val level: Int = 2

/** A static field (`@scala.annotation.static`, in an object with a companion class) and an instance field of an object. */
class Counters

object Counters:
  @static val instances: Int = 7
  val created: Long          = 1L

/** Private storage reached through the class author's accessor (ADR-027): its field is private and is not inherited. */
class Account(private var balance: Int, val owner: String) derives PrivateAccess:
  def deposit(amount: Int): Int =
    balance += amount
    balance

class Savings(rate: Int) extends Account(rate, "bank")

/** Sealed children (7.2): case classes and a case object, in declaration order; a child that is not described (a local
  * class) is left out.
  */
sealed trait Expr

final case class Num(value: Int) extends Expr

final case class Add(left: Expr, right: Expr) extends Expr

case object Zero extends Expr

object Exprs:
  def local(): Expr =
    final class Hidden extends Expr
    new Hidden
