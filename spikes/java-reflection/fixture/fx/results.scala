package fx.results

class Results:
  def unit(): Unit = ()
  def unitVal: Unit = ()
  def nothing(): Nothing = throw new IllegalStateException("nothing")
  def nul: Null = null
  def int: Int = 1
  def long: Long = 1L
  def double: Double = 1.0
  def float: Float = 1f
  def char: Char = 'c'
  def byte: Byte = 1
  def short: Short = 1
  def bool: Boolean = true
  def any: Any = 1
  def anyVal: AnyVal = 1
  def anyRef: AnyRef = "x"
  def unitParam(u: Unit): Int = 0
  def nothingParam(n: Nothing): Int = 0
  def nullParam(n: Null): Int = 0
  def option: Option[Int] = Some(1)
  def boxedInt: java.lang.Integer = 1
  def unitFunc(f: () => Unit): Unit = f()
