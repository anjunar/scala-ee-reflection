package fx.access

class Access private (val a: Int):
  private def secret(x: Int): Int = x * 2
  private val secretVal: String = "s"
  private var secretVar: Int = 0
  protected def prot(x: Int): Int = x
  protected[access] def protPkg(x: Int): Int = x
  private[access] def pkgPriv(x: Int): Int = x
  private[this] def thisPriv: Int = 1
  def pub(x: Int): Int = secret(x) + thisPriv + secretVar
  inline def inl(x: Int): Int = x + 1
  transparent inline def tinl: Int = 3
  inline def inlParam(inline x: Int): Int = x
  private def this(s: String) = this(s.length)

object Access:
  def make(a: Int): Access = new Access(a)
  def peek(x: Access): Int = x.secret(1)
  def peekVal(x: Access): String = x.secretVal
  private def objSecret: Int = 7
  def useObjSecret: Int = objSecret
  private[access] val objPkg: Int = 8

class Base2:
  protected def prot2(x: Int): Int = x

class Child extends Base2:
  def callProt: Int = prot2(1)
