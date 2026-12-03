package m1

import scala.annotation.switch

/** Delegating proxy of a Java class through its protected no-argument constructor. */
final class JavaService$Delegating(h: Handler) extends JavaService(), ProxyInstance:
  override def hello(who: String): String = h.invoke(this, 0, Args.one(who)).asInstanceOf[String]
  override def callsProt(): String        = h.invoke(this, 1, Args.None).asInstanceOf[String]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any =
    val t = target.asInstanceOf[JavaService]
    (index: @switch) match
      case 0 => t.hello(args(0).asInstanceOf[String])
      case 1 => t.callsProt()

/** The proxy is the instance, through the injecting constructor. */
final class JavaService$Intercepted(h0: Handler, name: String) extends JavaService(name), ProxyInstance:
  private val h: Handler = h0
  override def hello(who: String): String = if h eq null then super.hello(who) else h.invoke(this, 0, Args.one(who)).asInstanceOf[String]
  override protected def prot(): String   = if h eq null then super.prot() else h.invoke(this, 1, Args.None).asInstanceOf[String]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any = (index: @switch) match
    case 0 => super.hello(args(0).asInstanceOf[String])
    case 1 => super.prot()

object JvmMain:
  def main(args: Array[String]): Unit =
    Scenarios.run()
    import Scenarios.out
    out("== Java class (JVM and native image only)")
    World.drain()
    val real = new JavaService("Jo")
    out("  effects of the real instance: " + (World.drain() :+ JavaWorld.drain()).filter(_.nonEmpty).mkString(" | "))
    val d = new JavaService$Delegating(new Handler(new Fixed(real), Array("hello", "callsProt"), Array.empty))
    out("  effects of the delegating proxy (protected no-arg constructor): " + (World.drain() :+ JavaWorld.drain()).filter(_.nonEmpty).mkString(" | "))
    out("  hello(Al) " + d.hello("Al") + "; callsProt() " + d.callsProt() + "; finalHello() (final, on the proxy) " + d.finalHello())
    val rec = new Recording("intercepted")
    val i   = new JavaService$Intercepted(new Handler(null, Array("hello", "prot"), Array[Interceptor](rec)), "Jo")
    out("  effects of the intercepted instance: " + (World.drain() :+ JavaWorld.drain()).filter(_.nonEmpty).mkString(" | "))
    out("  hello(Al) " + i.hello("Al") + "; callsProt() " + i.callsProt() + "; finalHello() " + i.finalHello())
    out("  intercepted: " + (World.drain() :+ JavaWorld.drain()).filter(_.nonEmpty).mkString(" | "))
    println("done")
