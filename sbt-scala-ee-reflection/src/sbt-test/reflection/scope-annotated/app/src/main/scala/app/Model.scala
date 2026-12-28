package app

import com.anjunar.scalaee.reflection.annotation.{reflect, unreflected}
import framework.Entity

// Roots: an annotation marked @reflect on the class, on an ancestor (inherited, 8.7), or @reflect itself.
@Entity(table = "customers")
class Customer(val name: String, val address: Address, val orders: List[Order])

@Entity
trait Persistent

class Invoice(val number: Long) extends Persistent

@reflect
class Settings(val mode: Mode, val hidden: Hidden)

// Reached from the roots' signatures, transitively; an enum brings its cases with parameters.
class Address(val street: String)
class Order(val id: Long, val lines: Vector[OrderLine])
class OrderLine(val quantity: Int)
enum Mode:
  case Fast
  case Slow(factor: Int)

// Not described: reached by nothing, or kept out.
class Unrelated(val x: Int)
@unreflected
class Hidden(val secret: String)

// The model is named only by the applied parent type of a definition object.
case class DefinitionModel(name: String)
object DefinitionObject extends framework.Definition[DefinitionModel]
