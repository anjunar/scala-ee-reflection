package p2j

/** The Scala side of the Java fixture (phase 2, 7.4): a Scala class extending a described Java class, and members whose
  * signatures use Java types. Also the TASTy file the generator's inspector needs to run at all (a module without any
  * Scala source is a limit of phase 2; docs/phase2/report.md).
  */
class ScalaBean(name: String) extends Bean(name):
  def shout: String = getName.toUpperCase

object Shapes:
  def total(shapes: Seq[Shape]): Double = shapes.map(_.area).sum
  def favourite: Color = Color.GREEN
  def at(p: Point): Int = p.sum()
