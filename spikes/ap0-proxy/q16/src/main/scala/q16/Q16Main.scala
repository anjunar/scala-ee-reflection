package q16

import java.lang.reflect.{InvocationHandler, Method, Proxy}

/** Q-16: can a concrete trait method of a target-less proxy run in a native image?
  *
  * Modes (first argument):
  *  - `invokeDefault`: the handler calls `InvocationHandler.invokeDefault` (forbidden by ADR-007; experiment only);
  *  - `forwarder`: the handler calls the static forwarder `Defaults.greet$` that Scala emits for every concrete trait
  *    method, through a Java class (Scala source cannot see the forwarder). No reflection.
  *
  * Expected result in both modes: `hello world` (the trait body runs with `this` = the proxy, and its call of the
  * abstract `name()` goes back through the proxy to the handler).
  */
trait Defaults:
  def name(): String
  def greet(): String = "hello " + name()

object Q16Main:
  def main(args: Array[String]): Unit =
    val modes = if args.isEmpty then Seq("invokeDefault", "forwarder") else args.toSeq
    for mode <- modes do
      val h = new InvocationHandler:
        def invoke(proxy: AnyRef, m: Method, a: Array[AnyRef]): AnyRef =
          m.getName match
            case "name" => "world"
            case "greet" =>
              if mode == "invokeDefault" then InvocationHandler.invokeDefault(proxy, m)
              else DefaultsForwarder.greet(proxy.asInstanceOf[Defaults])
            case "toString" => "q16-proxy"
            case "hashCode" => Integer.valueOf(System.identityHashCode(proxy))
            case "equals"   => java.lang.Boolean.valueOf(proxy eq a(0))
            case other      => throw new IllegalStateException(other)
      val p = Proxy.newProxyInstance(classOf[Defaults].getClassLoader, Array[Class[?]](classOf[Defaults]), h).asInstanceOf[Defaults]
      try println(mode + ": " + p.greet())
      catch
        case t: Throwable =>
          println(mode + ": FAILED " + t.getClass.getName + ": " + t.getMessage)
          var c = t.getCause
          while c != null do
            println("  caused by " + c.getClass.getName + ": " + c.getMessage)
            c = c.getCause
