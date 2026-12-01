package fx.props

class Props(id: Long, val name: String, var age: Int, unused: String, private val hidden: Int):
  val computedOnce: String = name.toUpperCase
  var counter: Int = 0
  lazy val expensive: String = { counter += 1; "computed" }
  def derived: String = name + id
  def withParens(): Int = age
  val unit: Unit = ()
  var unitVar: Unit = ()
  final val constant = 42
  final val constStr: String = "c"
  private var secretVar: Int = 5
  private[props] val pkgVal: Int = 6
  def hiddenPlus: Int = hidden + 1 + secretVar
  @transient var tr: Int = 0
  @volatile var vol: Int = 0
  val (pa, pb) = (1, "b")

object Props:
  def readSecret(p: Props): Int = p.secretVar
