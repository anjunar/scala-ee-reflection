package m1r
import scala.language.adhocExtensions
final class CProxyProt(target: () => C) extends C(0):
  override protected def prot(): Int = target().prot()
