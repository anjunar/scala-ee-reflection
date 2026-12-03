package p4

import scala.collection.mutable.ArrayBuffer

import com.anjunar.scalaee.reflection.annotation.unreflected

// Phase 4, milestone 4 (docs/phase4/report.md): type information (6.5, 9.4), subtypes by conformance and matching with
// bindings (CDI RR-6, RR-7, RR-8). The checks (ap0/phase4/checks) query them through the registry.

class User
class Admin extends User

trait Repository[T]
class UserRepository                 extends Repository[User]
class AdminRepository                extends Repository[Admin]
class GenericRepository[T]           extends Repository[T]
class BoundedRepository[T <: User]   extends Repository[T]
class StringRepository               extends Repository[String]
class OpaqueRepository               extends Repository[Ids.UserId]
class RefinedRepository              extends Repository[Pet { def name: String }]

/** Not described, so a described subclass needs its skeleton (an ancestor without descriptor, 6.5). */
@unreflected class HiddenRepository[T] extends Repository[T]
class ViaHidden                      extends HiddenRepository[User]

trait Source[+T]
class AdminSource extends Source[Admin]

/** A library ancestor without descriptor: the module records the skeleton of scala.math.PartialOrdering and Equiv. */
object UserOrdering extends PartialOrdering[User]:
  def tryCompare(x: User, y: User): Option[Int] = None
  def lteq(x: User, y: User): Boolean           = true

/** Declarations without descriptor that a described object declares: a transparent alias, a generic one, an opaque type. */
object Aliases:
  type Name    = String
  type Pair[A] = (A, A)
  opaque type Code = Int
  def code(i: Int): Code = i

class Types:
  /** The singleton type of an enum case: a stable value. */
  def low: Level.Low.type = Level.Low
  /** A class that occurs only in a signature (Q-7): no skeleton unless signature skeletons are recorded. */
  def buffer: ArrayBuffer[String] = ArrayBuffer.empty
  def pair: Aliases.Pair[Int]     = (1, 2)
  def code: Aliases.Code          = Aliases.code(1)
