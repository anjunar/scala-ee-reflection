package m1r
import scala.language.adhocExtensions
final class AProxy(target: () => A) extends A(0):
  def abs(): Int = target().abs()
  override def conc(): Int = target().conc()
