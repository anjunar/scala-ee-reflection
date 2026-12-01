package anjunar.reflection.runtime.spike

import anjunar.reflection.runtime.{ClassDescriptorImpl, RuntimeProvider}
import anjunar.reflection.spi.SpecCodec

/** Stage "orig": makes every part of the unchanged api and runtime reachable for the Scala.js and Scala Native
  * linkers, which report only what is reachable: the runtime provider (registry assembly through `ServiceLoader`), the
  * conformance main (descriptors, dispatch) and the codec's writer (on the JVM only the generator uses it). In a
  * subpackage of the runtime because the descriptor classes are `private[runtime]`.
  */
object ReachAll:
  def main(args: Array[String]): Unit =
    val registry = new RuntimeProvider().registry
    println(registry.modules)
    val one = registry.find("com.acme.domain.User").get.asInstanceOf[ClassDescriptorImpl[?]]
    println(SpecCodec.encodeClass(one.state.spec))
    println(SpecCodec.chunks(SpecCodec.encodeIndex(Vector.empty)))
    com.acme.app.Conformance.main(args)
