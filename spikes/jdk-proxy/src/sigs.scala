package poc

import scala.quoted.*

/** Compile-time view: what the generator would see through Quotes (TASTy signatures). */
object Sigs:
  inline def of[T]: List[String] = ${ impl[T] }

  def impl[T: Type](using Quotes): Expr[List[String]] =
    import quotes.reflect.*
    val cls = TypeRepr.of[T].typeSymbol
    val lines = cls.methodMembers
      .filter(m => m.owner.fullName.startsWith("poc.") && !m.isClassConstructor)
      .map { m =>
        val s = m.signature
        val ov = m.allOverriddenSymbols.map(o => s"${o.owner.name}(${o.signature.paramSigs.mkString(",")})${o.signature.resultSig}").mkString(" ")
        s"${m.owner.name}.${m.name}(${s.paramSigs.mkString(",")})${s.resultSig}  [${m.flags.show}]" + (if ov.isEmpty then "" else s"  overrides: $ov")
      }
      .sorted
    Expr(lines)
