package spike.annot

import scala.annotation.{experimental, MacroAnnotation}
import scala.quoted.*
import spike.pa.{PrivateAccess, PrivateAccessMacro}

/** Question 2, third form: a macro annotation on the class that adds `val privateAccessor: PrivateAccess[C]` to the
  * companion object. `MacroAnnotation` is experimental in Scala 3.9.0, so this needs `-experimental` (or
  * `@experimental`) wherever it is defined and wherever it is used.
  */
@experimental
class privateAccessible extends MacroAnnotation:
  def transform(using Quotes)(
      definition: quotes.reflect.Definition,
      companion: Option[quotes.reflect.Definition]
  ): List[quotes.reflect.Definition] =
    import quotes.reflect.*
    (definition, companion) match
      case (cls: ClassDef, Some(comp: ClassDef)) =>
        cls.symbol.typeRef.asType match
          case '[t] =>
            val sym = Symbol.newVal(comp.symbol, "privateAccessor", TypeRepr.of[PrivateAccess[t]], Flags.EmptyFlags, Symbol.noSymbol)
            val rhs = PrivateAccessMacro.deriveInCompanion[t].asTerm.changeOwner(sym)
            List(definition, ClassDef.copy(comp)(comp.name, comp.constructor, comp.parents, comp.self, comp.body :+ ValDef(sym, Some(rhs))))
      case (cls: ClassDef, None) =>
        report.error(s"@privateAccessible: ${cls.name} has no companion object, and a macro annotation cannot create one; add `object ${cls.name}`")
        List(definition)
      case _ =>
        report.error("@privateAccessible applies to classes only")
        List(definition)
