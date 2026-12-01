package spike.pa

import scala.quoted.*

/** Probe only: what the compiler knows about a class's declarations at the point where a macro expands. */
object Probe:

  /** The flags of every term declaration of `T`, one per line, as seen where the call expands. `transparent` expands
    * during typing, the plain `inline` variant in the later inlining phase, as `PrivateAccess.derived` does.
    */
  inline def flags[T]: String = ${ flagsImpl[T]("inlining phase") }

  transparent inline def flagsTransparent[T]: String = ${ flagsImpl[T]("typer (transparent inline)") }

  def flagsImpl[T: Type](when: String)(using q: Quotes): Expr[String] =
    import q.reflect.*
    val cls = TypeRepr.of[T].classSymbol.get
    val lines = cls.declarations.filter(_.isTerm).map(s => s"  ${s.name}: ${s.flags.show}")
    Expr(s"${cls.fullName} at $when:\n" + lines.mkString("\n"))
