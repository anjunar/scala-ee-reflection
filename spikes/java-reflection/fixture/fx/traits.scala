package fx.traits

trait Greeter:
  def greet(name: String): String
  def shout(name: String): String = greet(name).toUpperCase
  val greeting: String = "hello"
  val abstractVal: Int
  var mutable: Int
  var concreteVar: String = "cv"
  lazy val lazyOne: String = greeting + "!"
  def param: String = "p"
  protected def prot: Int = 1
  private def priv: Int = 2
  def usePriv: Int = priv
  final def fin: Int = 3

class Friendly extends Greeter:
  def greet(name: String): String = greeting + " " + name
  val abstractVal: Int = 1
  var mutable: Int = 0

trait Stacked extends Greeter:
  override def shout(name: String): String = "!" + super.shout(name)

class Both extends Friendly with Stacked
