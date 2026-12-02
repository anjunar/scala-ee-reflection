package com.anjunar.scalaee.reflection.internal.quoted

import scala.quoted.*

/** Implementation of [[com.anjunar.scalaee.reflection.spi.DefaultArguments.get]]: compile time only. */
object DefaultArgumentsMacro:

  def get(prefix: Expr[Any], getter: Expr[String], earlier: Expr[Seq[Any]])(using Quotes): Expr[Any] =
    import quotes.reflect.*
    val name = getter.valueOrAbort
    val target = prefix.asTerm.underlyingArgument
    val owner  = target.tpe.widen.dealias.typeSymbol
    val sym = owner.declaredMethod(name) match
      case List(s) if name.contains("$default$") => s
      case found =>
        report.errorAndAbort(
          s"DefaultArguments.get: ${owner.fullName} has ${if found.isEmpty then "no" else "more than one"} default getter named $name",
          prefix
        )
    val arguments = earlier match
      case Varargs(es) => es.map(_.asTerm.underlyingArgument).toList
      case _           => report.errorAndAbort("DefaultArguments.get: the earlier arguments must be written out", earlier)
    // Type parameters: instantiated at their upper bounds, as every generated call is (10.5).
    val selected = Select(target, sym)
    val typed = target.tpe.memberType(sym) match
      case pt: PolyType => selected.appliedToTypes(pt.paramBounds.map(_.hi))
      case _            => selected
    // Term clauses of the getter: the clauses before the parameter's, in order.
    val shape = sym.paramSymss.filterNot(ps => ps.nonEmpty && ps.head.isTypeParam).map(_.size)
    if shape.sum != arguments.size then
      report.errorAndAbort(s"DefaultArguments.get: $name takes ${shape.sum} argument(s) in ${shape.size} clause(s), got ${arguments.size}", prefix)
    var rest = arguments
    var call: Term = typed
    shape.foreach { n =>
      call = Apply(call, rest.take(n))
      rest = rest.drop(n)
    }
    call.asExpr
