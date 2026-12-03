package link

/** Phase 5 (13.7): a proxy shape in a program linked for Scala.js and Scala Native. The shape is data in the module
  * index on every platform, and its proxy class is Scala source the generator writes, the same on every platform
  * (docs/proxies/generated-proxies.md); neither platform links `java.lang.reflect.Proxy`.
  */
@com.anjunar.scalaee.reflection.annotation.proxied
final class Service extends scala.annotation.StaticAnnotation

trait Greeting:
  def hello(name: String): String

@Service
final class GreetingImpl extends Greeting:
  def hello(name: String): String = "hello " + name
