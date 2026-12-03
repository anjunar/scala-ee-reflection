package link

/** Phase 5 (13.7): a proxy shape in a program linked for Scala.js and Scala Native. The shape is data in the module
  * index on every platform; the call sites that create proxies are generated for the JVM only, so neither platform links
  * `java.lang.reflect.Proxy` (docs/platforms/spike.md, section 7).
  */
@com.anjunar.scalaee.reflection.annotation.proxied
final class Service extends scala.annotation.StaticAnnotation

trait Greeting:
  def hello(name: String): String

@Service
final class GreetingImpl extends Greeting:
  def hello(name: String): String = "hello " + name
