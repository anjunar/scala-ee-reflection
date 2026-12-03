package m1r
import scala.language.adhocExtensions
final class CProxyAdhocImport(target: () => C) extends C(0):
  override def m(): Int = target().m()
