package spike.app

import java.util.ServiceLoader
import scala.jdk.CollectionConverters.*

import spike.Marker
import spike.lib.{Meters, Track}

/** Lists every `spike.Marker` provider and reads fields through the generated code. */
object Main:
  def main(args: Array[String]): Unit =
    val markers = ServiceLoader.load(classOf[Marker]).iterator.asScala.toList.sortBy(_.moduleId)
    println(s"providers: ${markers.map(_.moduleId).mkString(", ")}")
    for m <- markers do
      println(s"  ${m.moduleId}: ${m.describedClasses.map(_.getName).mkString(", ")}")
    val samples: List[AnyRef] = List(Track("ring", Meters(12.5)), Car("red"))
    for s <- samples do
      markers.find(_.describedClasses.contains(s.getClass)) match
        case None => println(s"  ${s.getClass.getName}: not described")
        case Some(m) =>
          val values = m.fieldNames(s.getClass).map(f => s"$f=${m.get(s, f)}")
          println(s"  ${s.getClass.getName} via ${m.moduleId}: ${values.mkString(", ")}")
