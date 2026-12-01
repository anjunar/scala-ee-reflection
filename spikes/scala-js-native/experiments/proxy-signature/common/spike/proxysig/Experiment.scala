package spike.proxysig

/** Question 2: the SPI shape of architecture document 10.1 puts the proxy entry point on MetadataModule. Scala.js and
  * Scala Native have neither java.lang.reflect.InvocationHandler nor Proxy. Does the signature alone (a default in
  * the SPI class, an override in a generated module) stop linking when nothing calls it?
  */
abstract class Module:
  def id: String
  def newProxyInstance(shape: Int, h: java.lang.reflect.InvocationHandler): AnyRef =
    throw new UnsupportedOperationException("no proxy shapes")

trait Greeter:
  def greet(name: String): String

/** As generated for a module with one proxy shape (10.1). */
final class GeneratedModule extends Module:
  def id = "m"
  override def newProxyInstance(shape: Int, h: java.lang.reflect.InvocationHandler): AnyRef =
    (shape: @scala.annotation.switch) match
      case 0 => java.lang.reflect.Proxy.newProxyInstance(classOf[Greeter].getClassLoader, Array[Class[?]](classOf[Greeter]), h)
      case _ => throw new IndexOutOfBoundsException(shape.toString)

object Main:
  def main(args: Array[String]): Unit =
    val m: Module = new GeneratedModule
    println("module " + m.id + " loaded; newProxyInstance not called")
    Extra.run(m)
