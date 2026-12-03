package m1r
import scala.language.adhocExtensions
final class CSubProt(p0: Int) extends C(p0):
  override protected def prot(): Int = 100 + super.prot()
