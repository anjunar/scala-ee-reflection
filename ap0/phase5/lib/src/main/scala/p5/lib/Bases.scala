package p5.lib

/** Phase 6a (CDI RR-29): a described class that a class of another module extends (com.acme.proxy.GreetingService):
  * this module's manifest records its members, so that module generates the subclass's class proxies. Its
  * construction is inert.
  */
abstract class BaseService(prefix: String):
  def greet(who: String): String = prefix + who
  def kind(): String

/** Phase 6a (CDI RR-3 across modules): a class without trait that a producer of another module returns
  * (p5.app.TallyProducer): that module generates its delegating class proxy (S5) from this module's manifest.
  */
class Tally(start: Int):
  private var n = start
  def add(k: Int): Int =
    n += k
    n
  def current(): Int = n
