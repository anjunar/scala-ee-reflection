package com.anjunar.scalaee.reflection.compiler

import com.anjunar.scalaee.reflection.{AnnotationValue, ConstantKind, IntegralWidth, Type}

/** Renders canonical types and values as Scala source text (ADR-003). Every reference is rooted with `_root_.`.
  *
  * The renderable subset is explicit: a type renders when it consists of classes, objects, applied types, type
  * parameters with renderable upper bounds, wildcards, unions, intersections, constant types and opaque references.
  * Path-dependent types, type lambdas, annotated types and `Unsupported` do not render; a member whose dispatch needs
  * such a type is not invocable (4.4, 4.5).
  */
object Renderer:

  /** Upper bounds of type parameters by owner `SymbolId`: the described class and the method being rendered. */
  final case class Env(bounds: Map[String, Vector[Type]]):
    def bound(owner: String, index: Int): Option[Type] = bounds.get(owner).flatMap(_.lift(index))
    def withOwner(owner: String, upperBounds: List[Type]): Env =
      if upperBounds.isEmpty then this else Env(bounds.updated(owner, upperBounds.toVector))

  object Env:
    val empty: Env = Env(Map.empty)

  val ObjectClass = "_root_.java.lang.Object"

  private val ErasedToObject =
    Set("scala/Any#", "scala/AnyVal#", "scala/Matchable#", "scala/Singleton#", "scala/Nothing#", "scala/Null#")

  private val Keywords = Set(
    "abstract", "case", "catch", "class", "def", "do", "else", "enum", "export", "extends", "false", "final",
    "finally", "for", "given", "if", "implicit", "import", "lazy", "match", "new", "null", "object", "override",
    "package", "private", "protected", "return", "sealed", "super", "then", "throw", "trait", "true", "try", "type",
    "val", "var", "while", "with", "yield"
  )

  private val OperatorChars = "!#%&*+-/:<=>?@\\^|~".toSet
  private val ReservedOperators = Set("=", "=>", "<-", "#", "@", ":", "<:", ">:", "<%", "=>>", "?=>")

  /** A name as it must appear in source: as it is if it is a plain alphanumeric identifier or an operator (a backslash,
    * as in `:\`, cannot stand inside backquotes; milestone 8), backquoted otherwise.
    */
  def name(n: String): String =
    val plain    = n.nonEmpty && (n.head.isLetter || n.head == '_') && n.forall(c => c.isLetterOrDigit || c == '_')
    val operator = n.nonEmpty && n.forall(OperatorChars) && !ReservedOperators(n)
    if (plain && !Keywords(n)) || operator then n else "`" + n + "`"

  /** Source path of a class, trait, object or opaque type: `com/acme/User#` gives `_root_.com.acme.User`. Top-level
    * definition wrappers (`X$package`) are skipped; the empty package is not rooted. `None` for anything that is not
    * a stable path of classes and objects.
    */
  def path(id: String): Option[String] =
    val slash        = id.lastIndexOf('/')
    val (pkg, chain) = if slash < 0 then ("", id) else (id.substring(0, slash), id.substring(slash + 1))
    val names        = Vector.newBuilder[String]
    var i            = 0
    var ok           = chain.nonEmpty
    while ok && i < chain.length do
      val (n, next) =
        if chain.charAt(i) == '`' then
          val end = chain.indexOf('`', i + 1)
          if end < 0 then ("", chain.length) else (chain.substring(i + 1, end), end + 1)
        else
          var j = i
          while j < chain.length && chain.charAt(j) != '#' && chain.charAt(j) != '.' do j += 1
          (chain.substring(i, j), j)
      if n.isEmpty || next >= chain.length then ok = false
      else
        val descriptor = chain.charAt(next)
        if descriptor != '#' && descriptor != '.' then ok = false
        // A class (`#`) is a path prefix only as the last segment: `Enumeration#Value#` is a member of an instance of
        // Enumeration, not of a stable path, so `_root_.scala.Enumeration.Value` would not compile (milestone 8).
        else if descriptor == '#' && next + 1 < chain.length then ok = false
        else if !(descriptor == '.' && n.endsWith("$package")) then names += name(n)
        i = next + 1
    if !ok then None
    else
      val segments = names.result()
      if segments.isEmpty then None
      else if pkg == "_empty_" || pkg.isEmpty then Some(segments.mkString("."))
      else Some("_root_." + pkg.split('/').map(name).mkString(".") + "." + segments.mkString("."))

  /** The class-literal argument for the described class itself: `C`, `C[?, ?]` for a generic class, `O.type` for an
    * object.
    */
  def describedClass(id: String, isObject: Boolean, typeParameterCount: Int): String =
    val p = path(id).getOrElse(throw new IllegalArgumentException("not a class path: " + id))
    if isObject then p + ".type"
    else if typeParameterCount == 0 then p
    else p + Vector.fill(typeParameterCount)("?").mkString("[", ", ", "]")

  /** Context function types (`(C) ?=> T`, `scala/ContextFunctionN#`): a value of such a type in generated code is applied
    * to a given at once, which generated code cannot supply, so they are outside the renderable subset (milestone 8).
    */
  def isContextFunction(t: Type): Boolean = t match
    case Type.Applied(Type.Class(s), _) => s.value.startsWith("scala/ContextFunction") && s.value.endsWith("#")
    case Type.ByName(u)                 => isContextFunction(u)
    case _                              => false

  /** The source type used in casts and type arguments. Type parameters are replaced by their upper bounds (10.5). */
  def source(t: Type, env: Env): Option[String] = sourceWith(t, (o, i) => env.bound(o, i).flatMap(b => source(b, Env.empty)))

  /** The source type with type parameters written as `param` names them (by owner `SymbolId` and index): the signatures
    * of generated proxy classes (generated proxies), whose class and method type parameters are their own.
    */
  def sourceWith(t: Type, param: (String, Int) => Option[String]): Option[String] =
    def source(t: Type): Option[String] = sourceWith(t, param)
    t match
      case _ if isContextFunction(t) => None
      case Type.Class(s)         => path(s.value)
      case Type.Applied(c, args) => all(args.map(source)).flatMap(as => source(c).map(_ + as.mkString("[", ", ", "]")))
      case Type.Param(o, i)      => param(o.value, i)
      case Type.Wildcard(lo, hi) =>
        for
          l <- source(lo)
          h <- source(hi)
        yield
          val lower = if lo == Type.Class(Type.NothingSymbol) then "" else " >: " + l
          val upper = if hi == Type.Class(Type.AnySymbol) then "" else " <: " + h
          "?" + lower + upper
      case Type.Union(ms)        => all(ms.map(source)).map(_.mkString("(", " | ", ")"))
      case Type.Intersection(ms) => all(ms.map(source)).map(_.mkString("(", " & ", ")"))
      case Type.Singleton(p)     => if p.value.endsWith(".") then path(p.value).map(_ + ".type") else None
      case Type.Constant(v, k)   => constantType(v, k)
      case Type.Opaque(s, args)  =>
        path(s.value).flatMap(p => if args.isEmpty then Some(p) else all(args.map(source)).map(as => p + as.mkString("[", ", ", "]")))
      case Type.ByName(u)        => source(u)
      case Type.Repeated(e)      => source(e).map("_root_.scala.collection.immutable.Seq[" + _ + "]")
      case _                     => None

  /** The class literal argument for a run-time class (6.9): erased, with `?` for type arguments. */
  def erasure(t: Type, env: Env): Option[String] = t match
    case _ if isContextFunction(t) => None
    case Type.Class(s) => if ErasedToObject(s.value) then Some(ObjectClass) else path(s.value)
    case Type.Applied(Type.Class(s), Seq(element)) if s.value == "scala/Array#" =>
      Some(arrayElement(element, env).fold(ObjectClass)(e => "_root_.scala.Array[" + e + "]"))
    case Type.Applied(Type.Class(s), args) =>
      if ErasedToObject(s.value) then Some(ObjectClass) else path(s.value).map(_ + args.map(_ => "?").mkString("[", ", ", "]"))
    case Type.Param(o, i)            => env.bound(o.value, i).flatMap(b => erasure(b, Env.empty))
    case Type.Singleton(p)           => if p.value.endsWith(".") then path(p.value).map(_ + ".type") else None
    case Type.Constant(_, k)         => constantClass(k)
    case Type.Union(_)               => Some(ObjectClass)
    case Type.Intersection(_)        => Some(ObjectClass)
    case Type.Wildcard(_, hi)        => erasure(hi, env)
    // 6.9, 10.3: the argument of a by-name parameter is the function the callee evaluates.
    case Type.ByName(_)              => Some("_root_.scala.Function0[?]")
    case Type.Repeated(_)            => Some("_root_.scala.collection.immutable.Seq[?]")
    case _                           => None

  /** Element of an erased array class; `None` when the array itself erases to `Object` (generic arrays). */
  private def arrayElement(e: Type, env: Env): Option[String] = e match
    case Type.Class(s) if ErasedToObject(s.value) => Some(ObjectClass)
    case Type.Class(_) | Type.Applied(_, _)      => erasure(e, env)
    case _                                       => None

  private def all(xs: Seq[Option[String]]): Option[Seq[String]] =
    if xs.forall(_.isDefined) then Some(xs.map(_.get)) else None

  /** A literal type by its kind. `Byte` and `Short` constants have no literal syntax and do not render. */
  private def constantType(v: Any, kind: ConstantKind): Option[String] = kind match
    case ConstantKind.String  => Some(quote(v.asInstanceOf[String]))
    case ConstantKind.Boolean => Some(v.asInstanceOf[Boolean].toString)
    case ConstantKind.Int     => Some(v.asInstanceOf[Int].toString)
    case ConstantKind.Long    => Some(v.asInstanceOf[Long].toString + "L")
    case ConstantKind.Char    => Some(charLiteral(v.asInstanceOf[Char]))
    case ConstantKind.Float   => floatLiteral(v.asInstanceOf[Float])
    case ConstantKind.Double  => doubleLiteral(v.asInstanceOf[Double])
    case ConstantKind.Byte    => None
    case ConstantKind.Short   => None

  private def constantClass(kind: ConstantKind): Option[String] = kind match
    case ConstantKind.String  => Some("_root_.java.lang.String")
    case ConstantKind.Boolean => Some("_root_.scala.Boolean")
    case ConstantKind.Byte    => Some("_root_.scala.Byte")
    case ConstantKind.Short   => Some("_root_.scala.Short")
    case ConstantKind.Char    => Some("_root_.scala.Char")
    case ConstantKind.Int     => Some("_root_.scala.Int")
    case ConstantKind.Long    => Some("_root_.scala.Long")
    case ConstantKind.Float   => Some("_root_.scala.Float")
    case ConstantKind.Double  => Some("_root_.scala.Double")

  /** An annotation argument as a source expression for the typed instance; `None` outside the supported subset.
    * `varargs` names the repeated parameters of nested annotation classes by `SymbolId` (phase 2): their arguments are
    * passed as `name = Seq(...)*`. Arrays are written `Array(...)`, typed by the parameter they are passed to, which the
    * compiler turns into a direct array allocation (13.1 rule 3; checked in this work).
    */
  def literal(v: AnnotationValue, varargs: collection.Map[String, Set[String]] = Map.empty): Option[String] = v match
    case AnnotationValue.Str(s)  => Some(quote(s))
    case AnnotationValue.Bool(b) => Some(b.toString)
    case AnnotationValue.Integral(n, w) =>
      w match
        case IntegralWidth.Long => Some(n.toString + "L")
        case IntegralWidth.Char => Some(charLiteral(n.toChar))
        case _                  => Some(n.toString)
    case AnnotationValue.Floating(d, isFloat) => if isFloat then floatLiteral(d.toFloat) else doubleLiteral(d)
    case AnnotationValue.ClassRef(t)          => source(t, Env.empty).map("_root_.scala.Predef.classOf[" + _ + "]")
    // An enum case `p/Level#` `High` is `p.Level.High`; an object `p/Mode.Strict.` is `p.Mode.Strict`.
    case AnnotationValue.EnumCase(t, n) =>
      if t.value.endsWith(".") then path(t.value)
      else if t.value.endsWith("#") then path(t.value.dropRight(1) + ".").map(_ + "." + name(n))
      else None
    case AnnotationValue.Arr(es) =>
      val parts = es.map(literal(_, varargs))
      if parts.forall(_.isDefined) then Some("_root_.scala.Array(" + parts.map(_.get).mkString(", ") + ")") else None
    case AnnotationValue.Nested(d) => instance(d.annotationType.value, d.names, d.values, varargs)
    case _                         => None

  /** `new A(name = value, ...)`: a typed annotation instance with its explicit arguments as named arguments, a repeated
    * parameter's as `name = Seq(...)*`; `None` if an argument is outside the renderable subset.
    */
  def instance(annotationType: String, names: Seq[String], values: Seq[AnnotationValue], varargs: collection.Map[String, Set[String]]): Option[String] =
    val repeated = varargs.getOrElse(annotationType, Set.empty)
    val args = names.zip(values).map { (n, v) =>
      if repeated(n) then
        v match
          case AnnotationValue.Arr(es) =>
            val parts = es.map(literal(_, varargs))
            if parts.forall(_.isDefined) then Some(name(n) + " = _root_.scala.Seq(" + parts.map(_.get).mkString(", ") + ")*") else None
          case _ => None
      else literal(v, varargs).map(name(n) + " = " + _)
    }
    if args.forall(_.isDefined) then path(annotationType).map(p => "new " + p + "(" + args.map(_.get).mkString(", ") + ")") else None

  /** An annotation argument as structural data (an `AnnotationValue` expression); `local` names a type's `t<n>`. */
  def structural(v: AnnotationValue, local: Type => String): String =
    val av = "_root_.com.anjunar.scalaee.reflection.AnnotationValue."
    v match
      case AnnotationValue.Str(s)               => av + "Str(" + quote(s) + ")"
      case AnnotationValue.Bool(b)              => av + "Bool(" + b + ")"
      case AnnotationValue.Integral(n, w)       => av + "Integral(" + n + "L, _root_.com.anjunar.scalaee.reflection.IntegralWidth." + w + ")"
      case AnnotationValue.Floating(d, isFloat) => av + "Floating(" + doubleLiteral(d).getOrElse("0.0d") + ", " + isFloat + ")"
      case AnnotationValue.ClassRef(t)          => av + "ClassRef(" + local(t) + ")"
      case AnnotationValue.Unevaluated(s)       => av + "Unevaluated(" + quote(s) + ")"
      case other                                => av + "Unevaluated(" + quote(other.toString) + ")"

  private def floatLiteral(f: Float): Option[String] =
    if f.isNaN then Some("_root_.java.lang.Float.NaN")
    else if f.isPosInfinity then Some("_root_.java.lang.Float.POSITIVE_INFINITY")
    else if f.isNegInfinity then Some("_root_.java.lang.Float.NEGATIVE_INFINITY")
    else Some(java.lang.Float.toString(f) + "f")

  private def doubleLiteral(d: Double): Option[String] =
    if d.isNaN then Some("_root_.java.lang.Double.NaN")
    else if d.isPosInfinity then Some("_root_.java.lang.Double.POSITIVE_INFINITY")
    else if d.isNegInfinity then Some("_root_.java.lang.Double.NEGATIVE_INFINITY")
    else Some(java.lang.Double.toString(d) + "d")

  /** A Scala string literal. Output stays ASCII: everything outside printable ASCII is a `\\u` escape. */
  def quote(s: String): String =
    val sb = new StringBuilder("\"")
    s.foreach(c => sb ++= escape(c, '"'))
    sb += '"'
    sb.toString

  private def charLiteral(c: Char): String = "'" + escape(c, '\'') + "'"

  private def escape(c: Char, delimiter: Char): String = c match
    case '\\'                      => "\\\\"
    case '\n'                      => "\\n"
    case '\r'                      => "\\r"
    case '\t'                      => "\\t"
    case '\b'                      => "\\b"
    case '\f'                      => "\\f"
    case d if d == delimiter       => "\\" + d
    case p if p >= ' ' && p <= '~' => p.toString
    case other                     => "\\u" + "%04x".format(other.toInt)
