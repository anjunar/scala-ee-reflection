package spike.pa

import scala.quoted.*

/** Implementation of [[PrivateAccess.derived]]: builds an anonymous subclass of [[PrivateAccess]] whose dispatch
  * methods select the private members of `T` directly. The trees are built with the reflection API of `Quotes`
  * (`Select` by symbol), so their legality is not re-checked by the typer; this macro therefore enforces the
  * language's rule itself: it expands only inside the companion object of `T` and selects only members the companion
  * may access ([[Layout.Rule.Strict]]).
  *
  * Output: no lambdas, no string concatenation or interpolation, no `lazy val`, no arrays, no `ClassTag`; one `match`
  * on literal indices per operation (compiled to a `tableswitch`).
  */
object PrivateAccessMacro:

  def derive[T: Type](using Quotes): Expr[PrivateAccess[T]] = build[T](Layout.Rule.Strict, checkSite = true)

  def deriveUnchecked[T: Type](using Quotes): Expr[PrivateAccess[T]] = build[T](Layout.Rule.Unchecked, checkSite = false)

  /** For the macro-annotation variant (project `annot`), which places the result in the companion itself. */
  def deriveInCompanion[T: Type](using Quotes): Expr[PrivateAccess[T]] = build[T](Layout.Rule.Strict, checkSite = false)

  def checkLayout[T: Type](expected: Expr[String])(using q: Quotes): Expr[String] =
    import q.reflect.*
    val cls    = classOf[T]
    val actual = Layout.render(cls, Layout.Rule.Strict)
    expected.value match
      case Some(e) if e == actual => Expr(actual)
      case Some(e) =>
        report.errorAndAbort(
          s"stale generated metadata for ${cls.fullName}: the generator recorded the private layout\n  $e\n" +
            s"but the class as compiled now has\n  $actual\nRun the generator again."
        )
      case None => report.errorAndAbort("checkedLayout needs a string literal")

  private def classOf[T: Type](using q: Quotes): q.reflect.Symbol =
    import q.reflect.*
    TypeRepr.of[T].dealias.classSymbol.getOrElse(
      report.errorAndAbort(s"PrivateAccess needs a class type, found ${TypeRepr.of[T].show}")
    )

  /** The rule of the language, enforced by the macro: only code in the companion object may use private members. */
  private def checkSite(using q: Quotes)(cls: q.reflect.Symbol): Unit =
    import q.reflect.*
    val module = cls.companionModule
    if module.isNoSymbol then
      report.errorAndAbort(
        s"PrivateAccess.derived[${cls.name}]: ${cls.fullName} has no companion object. Write `derives PrivateAccess` " +
          s"on the class, or declare `given PrivateAccess[${cls.name}] = PrivateAccess.derived` in `object ${cls.name}`."
      )
    val companionClass = module.moduleClass
    def within(s: Symbol): Boolean = !s.isNoSymbol && (s == companionClass || within(s.maybeOwner))
    if !within(Symbol.spliceOwner) then
      report.errorAndAbort(
        s"PrivateAccess.derived[${cls.name}] must be expanded in the companion object of ${cls.fullName}, the only " +
          s"place outside the class that may access its private members; it is expanded in ${Symbol.spliceOwner.fullName}. " +
          s"Write `derives PrivateAccess` on the class, or `given PrivateAccess[${cls.name}] = PrivateAccess.derived` " +
          s"in `object ${cls.name}`."
      )

  private def build[T: Type](rule: Layout.Rule, checkSite: Boolean)(using q: Quotes): Expr[PrivateAccess[T]] =
    import q.reflect.*
    val tpe = TypeRepr.of[T].dealias
    val cls = classOf[T]
    if cls.flags.is(Flags.Trait) then report.errorAndAbort(s"PrivateAccess: ${cls.fullName} is a trait; private access is for classes")
    if checkSite then this.checkSite(cls)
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
        s"PrivateAccess: ${cls.fullName} is generic; derive PrivateAccess[${cls.name}[...]] for the class applied to " +
          s"the upper bounds of its type parameters, e.g. `given PrivateAccess[${cls.name}[Any]] = PrivateAccess.derived`"
      )
    val layoutText = Layout.render(cls, rule)

    // Each dispatch body is built by a fresh `Bodies` inside its own splice, with that splice's `Quotes`: an Expr of
    // the splice (`index`, `target`, `args`) may only be used in quotes built with it (-Xcheck-macros checks this).
    '{
      new PrivateAccess[T] {
        def layout: String = ${ Expr(layoutText) }
        override def construct(index: Int, args: Array[Any]): T = ${ Bodies[T](rule).construct('index, 'args) }
        override def get(index: Int, target: T): Any = ${ Bodies[T](rule).get('index, 'target) }
        override def set(index: Int, target: T, value: Any): Unit = ${ Bodies[T](rule).set('index, 'target, 'value) }
        override def invoke(index: Int, target: T, args: Array[Any]): Any = ${ Bodies[T](rule).invoke('index, 'target, 'args) }
      }
    }

  /** The four dispatch bodies, built with the `Quotes` of the splice they are spliced into. */
  private final class Bodies[T: Type](rule: Layout.Rule)(using val q: Quotes):
    import q.reflect.*

    private val tpe = TypeRepr.of[T].dealias
    private val cls = tpe.classSymbol.get
    private val targs = tpe match
      case AppliedType(_, args) => args
      case _                    => Nil
    private val layoutText = Layout.render(cls, rule)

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

    def construct(index: Expr[Int], args: Expr[Array[Any]]): Expr[T] =
      val cases = Layout.constructors(cls, rule).zipWithIndex.collect {
        case (c, i) if Layout.notInvocable(c).isEmpty =>
          val sel = Select(New(Inferred(tpe)), c)
          val (fun, mt) =
            if targs.isEmpty then (sel, Layout.info(c))
            else
              Layout.info(c) match
                case pt: PolyType => (TypeApply(sel, targs.map(Inferred(_))), pt.appliedTo(targs))
                case other        => (sel, other)
          i -> applyAll(fun, mt, args, 0)
      }
      dispatch(index, cases).asExprOf[T]

    def get(index: Expr[Int], target: Expr[T]): Expr[Any] =
      val cases = Layout.properties(cls, rule).zipWithIndex.map((p, i) => i -> asAny(Select(target.asTerm, p)))
      dispatch(index, cases).asExprOf[Any]

    def set(index: Expr[Int], target: Expr[T], value: Expr[Any]): Expr[Unit] =
      val cases = Layout.properties(cls, rule).zipWithIndex.collect {
        case (p, i) if Layout.isWritable(p) => i -> Assign(Select(target.asTerm, p), cast(value.asTerm, tpe.memberType(p)))
      }
      dispatch(index, cases).asExprOf[Unit]

    def invoke(index: Expr[Int], target: Expr[T], args: Expr[Array[Any]]): Expr[Any] =
      val cases = Layout.methods(cls, rule).zipWithIndex.collect {
        case (m, i) if Layout.notInvocable(m).isEmpty =>
          val (fun, mt) = instantiate(Select(target.asTerm, m), m)
          i -> asAny(applyAll(fun, mt, args, 0))
      }
      dispatch(index, cases).asExprOf[Any]
