package m1r

trait T:
  val v: Int
  val c: String = "T.c"
  var w: String
  def d: Int

class C(val p: Int):
  val q: Int = p + 1
  var r: Int = 0
  def m(): Int = p
  final def f(): Int = p
  protected def prot(): Int = p

sealed class S(val x: Int)
case class K(x: Int)
final class F(x: Int)
final class V(val x: Int) extends AnyVal
object O:
  def m(): Int = 1
class Priv private (x: Int):
  def m(): Int = x
abstract class A(x: Int):
  def abs(): Int
  def conc(): Int = x
open class Op(x: Int):
  def m(): Int = x
