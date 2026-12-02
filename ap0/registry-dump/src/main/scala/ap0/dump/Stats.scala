package ap0.dump

import java.util.Locale

import com.anjunar.scalaee.reflection.*

/** The sizes of the described classes of a registry (phase 1b, Q-34; docs/phase1/phase1b.md): declared members
  * (constructors, properties and methods, the flattened ones included) per class, their distribution, and the totals,
  * for the realistic and the synthetic module alike. Through the public API only.
  */
object Stats:

  def main(args: Array[String]): Unit = lines(Reflection.registry).foreach(println)

  def lines(registry: ClassRegistry): Vector[String] =
    def fmt(pattern: String, values: Any*): String = String.format(Locale.ROOT, pattern, values.map(_.asInstanceOf[AnyRef])*)
    val classes = registry.classes.toVector
    val sizes   = classes.map(d => d.declared.constructors.size + d.declared.properties.size + d.declared.methods.size)
    val total   = sizes.sum
    val sorted  = sizes.sorted
    val out     = Vector.newBuilder[String]
    out += "stats: " + classes.size + " described classes, " + total + " declared members (constructors, properties, methods)"
    out += fmt("stats: mean %.1f, median %d, largest %d members per class", total.toDouble / sizes.size, sorted(sorted.size / 2), sorted.last)
    Seq((0, 4), (5, 9), (10, 14), (15, 24), (25, 40), (41, 100000)).foreach { (lo, hi) =>
      val in = sizes.filter(s => s >= lo && s <= hi)
      out += fmt("stats: %2d to %3d members: %5d classes (%5.1f %%), %6d members (%5.1f %%)", lo, hi, in.size, 100.0 * in.size / sizes.size, in.sum, 100.0 * in.sum / total)
    }
    out += "stats: kinds " + classes.groupBy(_.kind).toSeq.sortBy(_._1.toString).map((k, v) => k.toString + " " + v.size).mkString(", ")
    out += "stats: constructors " + classes.map(_.declared.constructors.size).sum + ", properties " + classes.map(_.declared.properties.size).sum +
      ", methods " + classes.map(_.declared.methods.size).sum + ", fields " + classes.map(_.declared.fields.size).sum
    val members = classes.flatMap(d => d.declared.properties ++ d.declared.methods ++ d.declared.constructors)
    out += "stats: private or protected members " + members.count(_.visibility != Visibility.Public) +
      ", members flattened from ancestors without descriptor " + members.count(_.isInherited) +
      ", classes with private members " + classes.count(d => (d.declared.properties ++ d.declared.methods).exists(_.visibility != Visibility.Public)) +
      ", annotations declared on classes and members " + classes.map(d => d.declaredAnnotations.size + (d.declared.properties ++ d.declared.methods).map(_.declaredAnnotations.size).sum).sum +
      ", methods that override a described method " + classes.map(d => d.declared.methods.count(_.overridden.nonEmpty)).sum
    out.result()
