package m1m
import scala.quoted.*
object StableProxy:
  inline def make(inline target: () => T): T = ${ impl('target) }
  def impl(target: Expr[() => T])(using Quotes): Expr[T] =
    import quotes.reflect.*
    val parents = List(TypeTree.of[Object], TypeTree.of[T])
    def decls(cls: Symbol): List[Symbol] = List(
      Symbol.newMethod(cls, "v", ByNameType(TypeRepr.of[Int]), Flags.Override | Flags.StableRealizable, Symbol.noSymbol),
      Symbol.newMethod(cls, "d", ByNameType(TypeRepr.of[Int]), Flags.Override, Symbol.noSymbol)
    )
    val cls  = Symbol.newClass(Symbol.spliceOwner, "TProxyM", parents.map(_.tpe), decls, selfType = None)
    val vSym = cls.declaredMethod("v").head
    val dSym = cls.declaredMethod("d").head
    val vDef = DefDef(vSym, _ => Some('{ $target().v }.asTerm))
    val dDef = DefDef(dSym, _ => Some('{ $target().d }.asTerm))
    val clsDef = ClassDef(cls, parents, body = List(vDef, dDef))
    val newCls = Typed(Apply(Select(New(TypeIdent(cls)), cls.primaryConstructor), Nil), TypeTree.of[T])
    Block(List(clsDef), newCls).asExprOf[T]
