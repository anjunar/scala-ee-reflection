package com.anjunar.scalaee.reflection.internal.quoted

import scala.quoted.*

import com.anjunar.scalaee.reflection.PrivateAccess

/** Implementation of [[com.anjunar.scalaee.reflection.PrivateAccess.derived]] and [[com.anjunar.scalaee.reflection.PrivateAccess.checked]]
  * (ADR-027), taken over from the Q-10 spike (`spikes/private-access/core/src/main/scala/spike/pa/PrivateAccessMacro.scala`)
  * and adapted: the dispatch methods take the target as `AnyRef` and cast it once, as generated metadata classes do.
  *
  * `derived` builds an anonymous subclass of `PrivateAccess` whose dispatch methods select the private members of `T`
  * directly. The trees are built with the reflection API of `Quotes` (`Select` by symbol); the compiler checks the
  * access in macro output after expansion (E173), and the macro enforces the language's rule itself first, for a better
  * message: it expands only inside the companion object of `T` and selects only what [[PrivateLayout]] selects.
  *
  * Output (13.1): no lambdas, no string concatenation or interpolation, no `lazy val`, no `ClassTag`, no reflection;
  * one `match` on literal indices per operation (a `tableswitch`). The default case calls a framework helper.
  */
object PrivateAccessMacro:

  def derive[T: Type](using q: Quotes): Expr[PrivateAccess[T]] =
    import q.reflect.*
    val tpe = TypeRepr.of[T].dealias
    val cls = classOf[T]
    if cls.flags.is(Flags.Trait) then report.errorAndAbort(s"PrivateAccess: ${cls.fullName} is a trait; private access is for classes")
    checkSite(cls)
    val targs = tpe match
      case AppliedType(_, args) => args
      case _                    => Nil
    if targs.exists { case _: TypeBounds => true; case _ => false } then
      report.errorAndAbort(
        s"PrivateAccess: ${tpe.show} has wildcard type arguments; derive the accessor for the class applied to the " +
          s"upper bounds of its type parameters, e.g. PrivateAccess[${cls.name}[${targs.map(_ => "Any").mkString(", ")}]]"
      )
    if targs.isEmpty && cls.typeMembers.exists(_.isTypeParam) then
      report.errorAndAbort(
        s"PrivateAccess: ${cls.fullName} is generic; declare the accessor of the class applied to the upper bounds of " +
          s"its type parameters in its companion, e.g. `val access: PrivateAccess[${cls.name}[Any]] = PrivateAccess.derived`"
      )
    val layoutText = PrivateLayout.render(cls)

    // Each dispatch body is built by a fresh `Bodies` inside its own splice, with that splice's `Quotes`: an Expr of the
    // splice (`index`, `target`, `args`) may only be used in quotes built with it (-Xcheck-macros checks this).
    '{
      new PrivateAccess[T] {
        def layout: String = ${ Expr(layoutText) }
        override def construct(index: Int, args: Array[Any]): Any = ${ Bodies[T]().construct('index, 'args) }
        override def get(index: Int, target: AnyRef): Any = ${ Bodies[T]().get('index, 'target) }
        override def set(index: Int, target: AnyRef, value: Any): Unit = ${ Bodies[T]().set('index, 'target, 'value) }
        override def invoke(index: Int, target: AnyRef, args: Array[Any]): Any = ${ Bodies[T]().invoke('index, 'target, 'args) }
      }
    }

  /** The compile-time half of the layout check: `expected` is what the generator recorded from TASTy; the class as the
    * second pass sees it must have the same layout. Expands to `accessor`.
    */
  def checked[T: Type](accessor: Expr[PrivateAccess[T]], expected: Expr[String])(using q: Quotes): Expr[PrivateAccess[T]] =
    import q.reflect.*
    val cls    = classOf[T]
    val actual = PrivateLayout.render(cls)
    expected.value match
      case Some(e) if e == actual => accessor
      case Some(e) =>
        report.errorAndAbort(
          s"stale generated metadata for ${cls.fullName}: the generator recorded the private layout\n  [$e]\n" +
            s"but the class as compiled now has\n  [$actual]\nRun the generator again (compile the module)."
        )
      case None => report.errorAndAbort("PrivateAccess.checked needs the layout as a string literal")

  private def classOf[T: Type](using q: Quotes): q.reflect.Symbol =
    import q.reflect.*
    TypeRepr.of[T].dealias.classSymbol.getOrElse(report.errorAndAbort(s"PrivateAccess needs a class type, found ${TypeRepr.of[T].show}"))

  /** The rule of the language, enforced by the macro: only code in the companion object may use private members. */
  private def checkSite(using q: Quotes)(cls: q.reflect.Symbol): Unit =
    import q.reflect.*
    val module = cls.companionModule
    if module.isNoSymbol then
      report.errorAndAbort(
        s"PrivateAccess.derived[${cls.name}]: ${cls.fullName} has no companion object. Write `derives PrivateAccess` " +
          s"on the class, or declare `val access: PrivateAccess[${cls.name}] = PrivateAccess.derived` in `object ${cls.name}`."
      )
    val companionClass = module.moduleClass
    def within(s: Symbol): Boolean = !s.isNoSymbol && (s == companionClass || within(s.maybeOwner))
    if !within(Symbol.spliceOwner) then
      report.errorAndAbort(
        s"PrivateAccess.derived[${cls.name}] must be expanded in the companion object of ${cls.fullName}, the only " +
          s"place outside the class that may access its private members; it is expanded in ${Symbol.spliceOwner.fullName}. " +
          s"Write `derives PrivateAccess` on the class, or `val access: PrivateAccess[${cls.name}] = PrivateAccess.derived` " +
          s"in `object ${cls.name}`."
      )

  /** The four dispatch bodies, built with the `Quotes` of the splice they are spliced into. */
  private final class Bodies[T: Type]()(using val q: Quotes):
    import q.reflect.*

    private val tpe        = TypeRepr.of[T].dealias
    private val cls        = tpe.classSymbol.get
    private val targs      = tpe match
      case AppliedType(_, args) => args
      case _                    => Nil
    private val layoutText = PrivateLayout.render(cls)

    private def cast(term: Term, to: TypeRepr): Term = to.asType match
      case '[t] =>
        val e = term.asExpr
        '{ $e.asInstanceOf[t] }.asTerm

    private def asAny(term: Term): Term = Typed(term, Inferred(TypeRepr.of[Any]))

    /** Applies `fun` to the arguments `args(from)`, `args(from + 1)`, ... clause by clause, following `mt`. */
    private def applyAll(fun: Term, mt: TypeRepr, args: Expr[Array[Any]], from: Int): Term = mt match
      case MethodType(_, paramTypes, res) =>
        val terms = paramTypes.zipWithIndex.map { (p, i) =>
          val position = Literal(IntConstant(from + i)).asExprOf[Int]
          cast('{ $args($position) }.asTerm, p)
        }
        applyAll(Apply(fun, terms), res, args, from + paramTypes.size)
      case _ => fun

    /** Method type of `sym` as seen from `T`, with method type parameters instantiated to their upper bounds. */
    private def instantiate(fun: Term, sym: Symbol): (Term, TypeRepr) = tpe.memberType(sym) match
      case pt: PolyType =>
        val his = pt.paramBounds.map(_.hi)
        (TypeApply(fun, his.map(Inferred(_))), pt.appliedTo(his))
      case other => (fun, other)

    private def dispatch(index: Expr[Int], cases: List[(Int, Term)]): Term =
      val text     = Literal(StringConstant(layoutText)).asExprOf[String]
      val fallback = '{ PrivateAccess.noSuchMember($text, $index) }.asTerm
      Match(index.asTerm, cases.map((i, body) => CaseDef(Literal(IntConstant(i)), None, body)) :+ CaseDef(Wildcard(), None, fallback))

    /** `val t = target.asInstanceOf[T]` once, then the cases on `t`. */
    private def onTarget(target: Expr[AnyRef], body: Term => Term): Term =
      ValDef.let(Symbol.spliceOwner, "t", cast(target.asTerm, tpe))(t => body(t))

    def construct(index: Expr[Int], args: Expr[Array[Any]]): Expr[Any] =
      val cases = PrivateLayout.constructors(cls).zipWithIndex.collect {
        case (c, i) if PrivateLayout.notInvocable(c).isEmpty =>
          val sel = Select(New(Inferred(tpe)), c)
          val (fun, mt) =
            if targs.isEmpty then (sel, PrivateLayout.info(c))
            else
              PrivateLayout.info(c) match
                case pt: PolyType => (TypeApply(sel, targs.map(Inferred(_))), pt.appliedTo(targs))
                case other        => (sel, other)
          i -> asAny(applyAll(fun, mt, args, 0))
      }
      dispatch(index, cases).asExprOf[Any]

    def get(index: Expr[Int], target: Expr[AnyRef]): Expr[Any] =
      val properties = PrivateLayout.properties(cls)
      if properties.isEmpty then dispatch(index, Nil).asExprOf[Any]
      else onTarget(target, t => dispatch(index, properties.zipWithIndex.map((p, i) => i -> asAny(Select(t, p))))).asExprOf[Any]

    def set(index: Expr[Int], target: Expr[AnyRef], value: Expr[Any]): Expr[Unit] =
      val writable = PrivateLayout.properties(cls).zipWithIndex.filter((p, _) => PrivateLayout.isWritable(p))
      if writable.isEmpty then dispatch(index, Nil).asExprOf[Unit]
      else
        onTarget(target, t => dispatch(index, writable.map((p, i) => i -> Assign(Select(t, p), cast(value.asTerm, tpe.memberType(p)))))).asExprOf[Unit]

    def invoke(index: Expr[Int], target: Expr[AnyRef], args: Expr[Array[Any]]): Expr[Any] =
      val methods = PrivateLayout.methods(cls).zipWithIndex.filter((m, _) => PrivateLayout.notInvocable(m).isEmpty)
      if methods.isEmpty then dispatch(index, Nil).asExprOf[Any]
      else
        onTarget(target, t => dispatch(index, methods.map { (m, i) =>
          val (fun, mt) = instantiate(Select(t, m), m)
          i -> asAny(applyAll(fun, mt, args, 0))
        })).asExprOf[Any]
