package com.acme.proxy.keys

import scala.quoted.*

/** The key derivation of architecture 11.3 as the generator would run it, through the same `Quotes` API a TASTy
  * Inspector exposes: `Symbol.signature` for the erased parameter classes, `Symbol.allOverriddenSymbols` for the keys
  * of overridden members, `NameTransformer` for JVM names. Test code only.
  */
object TastyKeys:

  /** One entry per public term member that `T` declares: (Scala name, own key, keys of overridden members). */
  inline def declared[T]: List[(String, String, List[String])] = ${ declaredImpl[T] }

  /** The key the naive string-splitting conversion gives for `nested` (kept to show why symbols must be resolved). */
  inline def naiveNestedKey: String = ${ naiveNestedKeyImpl }

  private val primitives = Map(
    "scala.Boolean" -> "Z", "scala.Byte" -> "B", "scala.Char" -> "C", "scala.Short" -> "S", "scala.Int" -> "I",
    "scala.Long" -> "J", "scala.Float" -> "F", "scala.Double" -> "D", "scala.Unit" -> "V"
  )

  def declaredImpl[T: Type](using q: Quotes): Expr[List[(String, String, List[String])]] =
    import q.reflect.*

    def binaryOf(sym: Symbol): String =
      val owner = sym.owner
      if owner.isPackageDef then
        val pkg = owner.fullName
        (if pkg == "<empty>" || pkg == "<root>" then "" else pkg.replace('.', '/') + "/") + sym.name
      else
        val outer = binaryOf(owner)
        outer + (if outer.endsWith("$") then "" else "$") + sym.name

    /** Resolves a signature class name such as `com.acme.proxy.Outer$.Inner`: the longest package prefix whose
      * remainder resolves through type members (`Outer$` is the module class). `Symbol.classSymbol` cannot be used:
      * for that name it returns a class owned by a phantom package `com.acme.proxy.Outer$`.
      */
    def resolve(name: String): Symbol =
      val segs = name.split('.').toList
      def classes(owner: Symbol, rest: List[String]): Option[Symbol] = rest match
        case Nil => Some(owner)
        case s :: tail =>
          // `Outer$` is the class of the module `Outer`; typeMember("Outer$") does not find it
          val m =
            if s.endsWith("$") then
              val module = owner.fieldMember(s.dropRight(1))
              if module.exists then module.moduleClass else Symbol.noSymbol
            else owner.typeMember(s)
          if m.exists && m.isClassDef then classes(m, tail) else None
      def pkg(k: Int): Symbol =
        if k == 0 then defn.RootPackage
        else
          try Symbol.requiredPackage(segs.take(k).mkString("."))
          catch case _: Throwable => Symbol.noSymbol
      (segs.length - 1 to 0 by -1).iterator
        .flatMap(k => if pkg(k).exists then classes(pkg(k), segs.drop(k)) else None)
        .nextOption()
        .getOrElse(report.errorAndAbort("cannot resolve signature class " + name))

    def descriptor(sig: String): String =
      if sig.endsWith("[]") then "[" + descriptor(sig.dropRight(2))
      else primitives.getOrElse(sig, "L" + binaryOf(resolve(sig)) + ";")

    def key(m: Symbol): String =
      scala.reflect.NameTransformer.encode(m.name) +
        m.signature.paramSigs.collect { case s: String => descriptor(s) }.mkString("(", "", ")")

    val cls = TypeRepr.of[T].typeSymbol
    val members = cls.declarations
      .filter(d =>
        d.isTerm && !d.isClassConstructor && !d.flags.is(Flags.Private) && !d.flags.is(Flags.Protected) &&
          !d.flags.is(Flags.Synthetic) && !d.flags.is(Flags.Module)
      )
      .map(d => (d.name, key(d), d.allOverriddenSymbols.map(key).toList.distinct))
    Expr(members)

  /** The key `Symbol.classSymbol` plus the owner chain gives for `nested`. */
  inline def classSymbolNestedKey: String = ${ classSymbolNestedKeyImpl }

  def classSymbolNestedKeyImpl(using q: Quotes): Expr[String] =
    import q.reflect.*
    def binaryOf(sym: Symbol): String =
      val owner = sym.owner
      if owner.isPackageDef then owner.fullName.replace('.', '/') + "/" + sym.name
      else
        val outer = binaryOf(owner)
        outer + (if outer.endsWith("$") then "" else "$") + sym.name
    val sig = Symbol.requiredClass("com.acme.proxy.Exotic").declaredMethod("nested").head.signature.paramSigs.head.asInstanceOf[String]
    Expr("nested(L" + binaryOf(Symbol.classSymbol(sig)) + ";)")

  def naiveNestedKeyImpl(using q: Quotes): Expr[String] =
    import q.reflect.*
    def isPackage(path: String): Boolean =
      try Symbol.requiredPackage(path).isPackageDef
      catch case _: Throwable => false
    val sig  = Symbol.requiredClass("com.acme.proxy.Exotic").declaredMethod("nested").head.signature.paramSigs.head.asInstanceOf[String]
    val segs = sig.split('.').toList
    var k    = segs.length - 1
    while k > 0 && !isPackage(segs.take(k).mkString(".")) do k -= 1
    val rest = segs.drop(k)
    val b    = new StringBuilder(segs.take(k).mkString("/") + "/")
    rest.zipWithIndex.foreach((s, i) => { if i > 0 && !rest(i - 1).endsWith("$") then b.append('$'); b.append(s) })
    Expr("nested(L" + b.toString + ";)")
