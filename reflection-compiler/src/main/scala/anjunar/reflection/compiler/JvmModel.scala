package anjunar.reflection.compiler

import scala.reflect.NameTransformer

import anjunar.reflection.{ConstantKind, Type}

/** What the dynamic backend needs beyond the shared specification (AP0-R prototype, docs/ap0r/prototype.md): per
  * member the JVM reference the generator derived from TASTy, to be confirmed against the class file before anything
  * is written (rule 1 of the pre-study).
  */

/** A JVM member reference. `owner` is an internal name (`com/acme/User`); `desc` a full method descriptor or a field
  * descriptor; `kind` one of `ctor`, `virtual`, `interface`, `field`, `staticfield`; `strategy` the alternatives the
  * class-file check may accept (`exact`, `expanded`, `optional`, comma-separated).
  */
final case class JvmRef(kind: String, owner: String, name: String, desc: String, strategy: String = "exact"):
  def params: String = if desc.startsWith("(") then desc.substring(0, desc.indexOf(')') + 1) else ""
  def result: String = if desc.startsWith("(") then desc.substring(desc.indexOf(')') + 1) else desc

/** A value class at the JVM boundary: its binary name, its accessor (a reference to check) and the underlying value's
  * descriptor.
  */
final case class JvmValueClass(cls: String, accessor: JvmRef, underlying: String):
  def constructor: JvmRef = JvmRef("ctor", cls.replace('.', '/'), "<init>", "(" + underlying + ")V")

/** One member as the dynamic backend would execute it.
  *
  * @param refs       the references in order of preference (a private property: getter, then field)
  * @param problem    why no reference can be derived at all
  * @param unbox      value-class arguments: position in the flattened parameters
  * @param box        value-class result
  * @param nonPublic  `private`, `protected` or qualified private in Scala: executable only with the author's opt-in
  * @param paramDescs JVM descriptors of the flattened parameters
  */
final case class JvmMember(
    refs: Vector[JvmRef],
    problem: Option[String],
    unbox: Vector[(Int, JvmValueClass)],
    box: Option[JvmValueClass],
    nonPublic: Boolean,
    paramDescs: Vector[String]
)

object JvmMember:
  def unsupported(reason: String): JvmMember = JvmMember(Vector.empty, Some(reason), Vector.empty, None, false, Vector.empty)

/** The constructor of an annotation class and, per parameter, its name and the default getter on the companion. */
final case class JvmAnnotationClass(cls: String, constructor: JvmRef, params: Vector[(String, Option[JvmRef])])

/** The JVM side of one described class.
  *
  * @param owner       binary name of the described class (`X$` for an object)
  * @param instance    `MODULE$` of an object
  * @param members     by member key: `k:<id>` constructor, `g:<id>` getter, `s:<id>` setter, `m:<id>` method
  * @param annotations by annotation class `SymbolId`
  * @param tokens      JVM names of the class tokens, by position
  * @param extra       ids of the members described only because of the dynamic backend's opt-in (non-public members
  *                    of a class with `@privateAccess`)
  * @param topLevel    the class is a top-level definition wrapper (`<file>$package`), described only with opt-in
  */
final case class JvmClass(
    owner: String,
    instance: Option[JvmRef],
    members: Map[String, JvmMember],
    annotations: Map[String, JvmAnnotationClass],
    tokens: Vector[String],
    extra: Set[String],
    topLevel: Boolean
)

/** JVM names from the canonical model, mirroring `Renderer.erasure` (the class tokens of generated code) exactly:
  * `classOf[Int]` is `int`, `classOf[Unit]` is `void`, `classOf[O.type]` is `O$`, `classOf[Array[String]]` is
  * `[Ljava.lang.String;`.
  */
object JvmNames:

  private val ErasedToObject = Set("scala/Any#", "scala/AnyVal#", "scala/Matchable#", "scala/Singleton#", "scala/Nothing#", "scala/Null#")

  private val Primitives = Map(
    "scala/Int#" -> "int", "scala/Long#" -> "long", "scala/Boolean#" -> "boolean", "scala/Double#" -> "double",
    "scala/Float#" -> "float", "scala/Short#" -> "short", "scala/Byte#" -> "byte", "scala/Char#" -> "char",
    "scala/Unit#" -> "void"
  )

  private val PrimitiveDescriptors = Map(
    "int" -> "I", "long" -> "J", "boolean" -> "Z", "double" -> "D", "float" -> "F", "short" -> "S", "byte" -> "B",
    "char" -> "C", "void" -> "V"
  )

  /** Binary name of a class or object `SymbolId` (`com/acme/O.Inner#` gives `com.acme.O$Inner`); `None` for anything
    * that is not a chain of classes and objects.
    */
  def binaryName(id: String): Option[String] =
    val slash        = id.lastIndexOf('/')
    val (pkg, chain) = if slash < 0 then ("", id) else (id.substring(0, slash), id.substring(slash + 1))
    val sb           = new StringBuilder
    if pkg.nonEmpty && pkg != "_empty_" then sb ++= pkg.replace('/', '.') += '.'
    var i            = 0
    var ok           = chain.nonEmpty
    var previousKind = ' '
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
        val kind = chain.charAt(next)
        if previousKind == '#' then sb += '$'
        sb ++= NameTransformer.encode(n)
        if kind == '.' then sb += '$'
        previousKind = kind
        i = next + 1
    if ok && sb.nonEmpty then Some(sb.toString) else None

  /** The JVM name of the run-time class of `t` as `Renderer.erasure` renders it; `None` where that renders nothing. */
  def erasure(t: Type, env: Renderer.Env): Option[String] = t match
    case Type.Class(s) =>
      if ErasedToObject(s.value) then Some("java.lang.Object") else Primitives.get(s.value).orElse(binaryName(s.value))
    case Type.Applied(Type.Class(s), Seq(element)) if s.value == "scala/Array#" =>
      Some(arrayElement(element, env).fold("java.lang.Object")(e => "[" + elementDescriptor(e)))
    case Type.Applied(Type.Class(s), _) =>
      if ErasedToObject(s.value) then Some("java.lang.Object") else binaryName(s.value)
    case Type.Param(o, i)     => env.bound(o.value, i).flatMap(b => erasure(b, Renderer.Env.empty))
    case Type.Singleton(p)    => if p.value.endsWith(".") then binaryName(p.value) else None
    case Type.Constant(_, k)  => constantClass(k)
    case Type.Union(_)        => Some("java.lang.Object")
    case Type.Intersection(_) => Some("java.lang.Object")
    case Type.Wildcard(_, hi) => erasure(hi, env)
    case Type.ByName(u)       => erasure(u, env)
    case Type.Repeated(_)     => Some("scala.collection.immutable.Seq")
    case _                    => None

  private def arrayElement(e: Type, env: Renderer.Env): Option[String] = e match
    case Type.Class(s) if ErasedToObject(s.value) => Some("java.lang.Object")
    case Type.Class(_) | Type.Applied(_, _)      => erasure(e, env)
    case _                                       => None

  /** `int` gives `I`, `[I` stays, `java.lang.String` gives `Ljava.lang.String;` (the element of a `Class.forName`
    * array name).
    */
  private def elementDescriptor(name: String): String =
    PrimitiveDescriptors.getOrElse(name, if name.startsWith("[") then name else "L" + name + ";")

  private def constantClass(kind: ConstantKind): Option[String] = kind match
    case ConstantKind.String  => Some("java.lang.String")
    case ConstantKind.Boolean => Some("boolean")
    case ConstantKind.Byte    => Some("byte")
    case ConstantKind.Short   => Some("short")
    case ConstantKind.Char    => Some("char")
    case ConstantKind.Int     => Some("int")
    case ConstantKind.Long    => Some("long")
    case ConstantKind.Float   => Some("float")
    case ConstantKind.Double  => Some("double")

  /** The `Class.forName` name of a field descriptor element: `I` gives `int`, `Ljava/lang/String;` gives
    * `java.lang.String`, `[I` stays `[I`.
    */
  def fromDescriptor(d: String): String = d match
    case "I" => "int"; case "J" => "long"; case "Z" => "boolean"; case "D" => "double"; case "F" => "float"
    case "S" => "short"; case "B" => "byte"; case "C" => "char"; case "V" => "void"
    case _ if d.startsWith("L") => d.substring(1, d.length - 1).replace('/', '.')
    case _                      => d.replace('/', '.')

  /** The internal name of every class a descriptor mentions (for the class-file check and the registrations). */
  def classesOf(desc: String): Vector[String] =
    val out = Vector.newBuilder[String]
    var i   = desc.indexOf('L')
    while i >= 0 do
      val end = desc.indexOf(';', i)
      out += desc.substring(i + 1, end)
      i = desc.indexOf('L', end)
    out.result()

  /** The parameter descriptors of a method descriptor. */
  def parameters(desc: String): Vector[String] =
    val close = desc.indexOf(')')
    val out   = Vector.newBuilder[String]
    var i     = 1
    while i < close do
      var j = i
      while desc.charAt(j) == '[' do j += 1
      if desc.charAt(j) == 'L' then j = desc.indexOf(';', j)
      out += desc.substring(i, j + 1)
      i = j + 1
    out.result()
