package fx.init

/** Addendum 2: when does the reflective path initialise an application class? Every initialiser below writes to this log. */
object InitLog:
  val events = new java.util.concurrent.ConcurrentLinkedQueue[String]()
  def add(event: String): Unit = events.add(event)
  def show: String = events.toArray.mkString(",")

object Lazy:
  InitLog.add("Lazy$")
  val answer: Int = 42
  def ping(): String = "pong"

class Holder(val v: Int):
  def get: Int = v

object Holder:
  InitLog.add("Holder$")
  def make(v: Int): Holder = new Holder(v)

class WithDefault(val v: Int = WithDefault.base)

object WithDefault:
  InitLog.add("WithDefault$")
  def base: Int = 7

object Eager:
  InitLog.add("Eager$")
  def x: Int = 1
