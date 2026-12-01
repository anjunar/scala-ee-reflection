package spike.lib

import java.util.ServiceLoader
import scala.jdk.CollectionConverters.*

import spike.Marker

/** A class that exists only in the test sources; scenario 10 expects metadata for it. */
class Probe(val id: Int)

class ReflectTestSuite extends munit.FunSuite:
  test("the main and the test metadata module are both found through ServiceLoader") {
    val markers = ServiceLoader.load(classOf[Marker]).iterator.asScala.toList.sortBy(_.moduleId)
    println(s"providers on the Test classpath: ${markers.map(_.moduleId).mkString(", ")}")
    for m <- markers do println(s"  ${m.moduleId}: ${m.describedClasses.map(_.getName).mkString(", ")}")
    assertEquals(markers.map(_.moduleId), List("lib", "lib-test"))
    val testModule = markers.find(_.moduleId == "lib-test").get
    assert(testModule.describedClasses.contains(classOf[Probe]))
    assertEquals(testModule.get(Probe(7), "id"), 7)
  }
