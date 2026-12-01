package anjunar.reflection.dynamic

import anjunar.reflection.MetadataAbiException

/** The JVM binding of one described class for the dynamic backend (AP0-R prototype, docs/ap0r/prototype.md): for
  * every dispatch index of the class's ABI 2 specification, the JVM member that executes it, as the generator derived
  * it from TASTy and confirmed it against the compiled class file.
  *
  * The specification itself is unchanged ABI 2 text (`SpecCodec`); the binding is a second text of its own format with
  * its own version, `anjunar-jvm 1`. Both live in one resource per class, the specification first. An ABI 2 reader
  * never sees the binding.
  *
  * @param owner         binary name of the described class (`Class.forName` form; `X$` for an object)
  * @param instanceField the static field holding an object's instance (`MODULE$`), if the class is an object
  * @param tokens        JVM names of the class tokens, by position (`ClassMetadata.classes`): `int`, `[I`,
  *                      `java.lang.String`, `com.acme.User$`
  * @param members       one entry per executable dispatch index (and per index the backend cannot execute, with the
  *                      reason); indexes the specification marks `-1` have none
  * @param annotations   one entry per typed annotation instance
  */
final case class ClassBinding(
    owner: String,
    instanceField: Option[String],
    tokens: Vector[String],
    members: Vector[MemberBinding],
    annotations: Vector[AnnotationBinding]
)

/** What executes dispatch index `index` of operation `op`.
  *
  * @param op         `k` constructor, `g` getter, `s` setter, `m` method
  * @param privileged needs `setAccessible(true)`: a private or protected member of a class whose author opted in
  * @param field      a getter or setter that reads or writes the field `name` (opt-in private state only)
  * @param name       JVM name of the method or field (`<init>` for constructors)
  * @param descriptor full method descriptor, or the field descriptor
  * @param unbox      arguments that are value classes: position and how to get the underlying value
  * @param box        the result is a value class: how to box the underlying value
  * @param reason     defined if this backend cannot execute the index; every other field is then empty
  * @param owner      binary name of the class that declares a getter's field when it is not the described class: an
  *                   object nested in an object is the static field `MODULE$` of its own class; empty otherwise
  */
final case class MemberBinding(
    op: Char,
    index: Int,
    privileged: Boolean,
    field: Boolean,
    name: String,
    descriptor: String,
    unbox: Vector[(Int, ValueClassBinding)],
    box: Option[ValueClassBinding],
    reason: Option[String],
    owner: String = ""
)

/** A value class at the JVM boundary: its binary name, the accessor of the underlying value, and the underlying
  * value's descriptor (the constructor takes it).
  */
final case class ValueClassBinding(cls: String, accessor: String, underlying: String)

/** A typed annotation instance: constructor of the annotation class and one argument per constructor parameter. */
final case class AnnotationBinding(instance: Int, cls: String, descriptor: String, args: Vector[AnnotationArg])

/** One constructor argument of an annotation instance: a literal written at the use site, or the compiler's default
  * getter on the companion object (`$lessinit$greater$default$N`).
  *
  * Literal tags: `s` String, `z` Boolean (`1`/`0`), `b` `h` `c` `i` `j` Byte, Short, Char (as code), Int, Long, `f`
  * `d` Float and Double (`toString` form), `y` a class by its JVM name.
  */
enum AnnotationArg:
  case Literal(tag: Char, text: String)
  case Default(getter: String)

/** Writer and reader of `anjunar-jvm 1`. Shared by the generator (writing) and the dynamic backend (reading).
  *
  * {{{
  * anjunar-jvm 1
  * c str:owner idx-str:instanceField                    the class (`-` for no instance field)
  * t str:jvmName                                       class token, one per position, in order
  * k nat:index flag str:descriptor                     constructor `<init>` (flag: `p` plain, `a` setAccessible)
  * g nat:index flag kind str:owner str:name str:desc  getter (kind `m` method, `f` field; owner `-`: the class)
  * s nat:index flag kind str:owner str:name str:desc  setter (kind `m` method, `f` field; owner `-`: the class)
  * m nat:index flag str:name str:descriptor            method
  * u nat:position str:class str:accessor str:underlying  unbox argument `position` of the preceding member
  * w str:class str:accessor str:underlying             box the result of the preceding member
  * x op nat:index str:reason                           index `index` of `op` cannot be executed by this backend
  * n nat:instance str:class str:descriptor (tag value)*  typed annotation instance; tag `D` with a default getter
  * z XXXXXXXX                                          end record: String.hashCode polynomial over the text before it
  * }}}
  *
  * Fields are separated by one space. ''str'' fields escape everything outside `!` to `~` and `%` as `%XX` or
  * `%uXXXX`; the empty string is `%`. The reader checks header and end record before anything else.
  */
object BindingCodec:

  final val Header = "anjunar-jvm 1"

  def encode(b: ClassBinding): String =
    val sb = new java.lang.StringBuilder(512)
    sb.append(Header).append('\n')
    sb.append('c'); str(sb, b.owner); str(sb, b.instanceField.getOrElse("-")); sb.append('\n')
    b.tokens.foreach { t => sb.append('t'); str(sb, t); sb.append('\n') }
    b.members.foreach { m =>
      m.reason match
        case Some(r) =>
          sb.append('x').append(' ').append(m.op).append(' ').append(m.index); str(sb, r); sb.append('\n')
        case None =>
          sb.append(m.op).append(' ').append(m.index).append(' ').append(if m.privileged then 'a' else 'p')
          if m.op == 'g' || m.op == 's' then
            sb.append(' ').append(if m.field then 'f' else 'm')
            str(sb, if m.owner.isEmpty then "-" else m.owner)
          if m.op != 'k' then str(sb, m.name)
          str(sb, m.descriptor)
          sb.append('\n')
          m.unbox.foreach { (i, vc) =>
            sb.append('u').append(' ').append(i); str(sb, vc.cls); str(sb, vc.accessor); str(sb, vc.underlying); sb.append('\n')
          }
          m.box.foreach { vc =>
            sb.append('w'); str(sb, vc.cls); str(sb, vc.accessor); str(sb, vc.underlying); sb.append('\n')
          }
    }
    b.annotations.foreach { a =>
      sb.append('n').append(' ').append(a.instance); str(sb, a.cls); str(sb, a.descriptor)
      a.args.foreach {
        case AnnotationArg.Literal(tag, text) => sb.append(' ').append(tag); str(sb, text)
        case AnnotationArg.Default(getter)    => sb.append(" D"); str(sb, getter)
      }
      sb.append('\n')
    }
    val h = hash(sb, sb.length)
    sb.append("z ").append(hex(h)).append('\n')
    sb.toString

  def decode(text: String, source: String): ClassBinding =
    def fail(line: Int, msg: String): Nothing =
      throw new MetadataAbiException("JVM binding of " + source + ", line " + line + ": " + msg)
    if !text.startsWith(Header + "\n") then fail(1, "expected the header '" + Header + "'")
    if !text.endsWith("\n") then fail(0, "text does not end with a line break")
    val lastStart = text.lastIndexOf('\n', text.length - 2) + 1
    val last      = text.substring(lastStart, text.length - 1)
    if !last.startsWith("z ") || last.length != 10 then fail(0, "missing end record")
    if hex(hash(text, lastStart)) != last.substring(2) then fail(0, "checksum mismatch: the text was changed or truncated")
    val lines = text.substring(0, lastStart).split('\n')
    var owner: String               = null
    var instance: Option[String]    = None
    val tokens                      = Vector.newBuilder[String]
    val members                     = scala.collection.mutable.ArrayBuffer.empty[MemberBinding]
    val annotations                 = Vector.newBuilder[AnnotationBinding]
    var i = 1
    while i < lines.length do
      val f = lines(i).split(' ')
      def need(n: Int): Unit = if f.length < n then fail(i + 1, "record '" + f(0) + "' needs " + (n - 1) + " fields")
      f(0) match
        case "c" =>
          need(3); owner = unescape(f(1)); val inst = unescape(f(2)); instance = if inst == "-" then None else Some(inst)
        case "t" => need(2); tokens += unescape(f(1))
        case "k" =>
          need(4); members += MemberBinding('k', f(1).toInt, f(2) == "a", false, "<init>", unescape(f(3)), Vector.empty, None, None)
        case "g" | "s" =>
          need(7)
          val o = unescape(f(4))
          members += MemberBinding(f(0).charAt(0), f(1).toInt, f(2) == "a", f(3) == "f", unescape(f(5)), unescape(f(6)), Vector.empty, None, None, if o == "-" then "" else o)
        case "m" =>
          need(5); members += MemberBinding('m', f(1).toInt, f(2) == "a", false, unescape(f(3)), unescape(f(4)), Vector.empty, None, None)
        case "u" =>
          need(5)
          if members.isEmpty then fail(i + 1, "'u' without a member")
          val m = members.last
          members(members.size - 1) = m.copy(unbox = m.unbox :+ (f(1).toInt -> ValueClassBinding(unescape(f(2)), unescape(f(3)), unescape(f(4)))))
        case "w" =>
          need(4)
          if members.isEmpty then fail(i + 1, "'w' without a member")
          val m = members.last
          members(members.size - 1) = m.copy(box = Some(ValueClassBinding(unescape(f(1)), unescape(f(2)), unescape(f(3)))))
        case "x" =>
          need(4); members += MemberBinding(f(1).charAt(0), f(2).toInt, false, false, "", "", Vector.empty, None, Some(unescape(f(3))))
        case "n" =>
          need(4)
          val args = Vector.newBuilder[AnnotationArg]
          var j    = 4
          while j + 1 < f.length do
            val tag = f(j)
            args += (if tag == "D" then AnnotationArg.Default(unescape(f(j + 1))) else AnnotationArg.Literal(tag.charAt(0), unescape(f(j + 1))))
            j += 2
          if j != f.length then fail(i + 1, "annotation argument without value")
          annotations += AnnotationBinding(f(1).toInt, unescape(f(2)), unescape(f(3)), args.result())
        case other => fail(i + 1, "unknown record '" + other + "'")
      i += 1
    if owner == null then fail(2, "missing class record 'c'")
    ClassBinding(owner, instance, tokens.result(), members.toVector, annotations.result())

  private val Hex = "0123456789ABCDEF"

  private def hex(h: Int): String =
    val sb    = new java.lang.StringBuilder(8)
    var shift = 28
    while shift >= 0 do
      sb.append(Hex.charAt((h >>> shift) & 15))
      shift -= 4
    sb.toString

  private def hash(text: CharSequence, until: Int): Int =
    var h = 0
    var i = 0
    while i < until do
      h = 31 * h + text.charAt(i)
      i += 1
    h

  private def str(sb: java.lang.StringBuilder, s: String): Unit =
    sb.append(' ')
    if s.isEmpty then sb.append('%')
    else
      var i = 0
      while i < s.length do
        val c = s.charAt(i)
        if c >= '!' && c <= '~' && c != '%' then sb.append(c)
        else if c < 0x100 then sb.append('%').append(Hex.charAt(c >> 4)).append(Hex.charAt(c & 15))
        else sb.append("%u").append(Hex.charAt(c >> 12)).append(Hex.charAt((c >> 8) & 15)).append(Hex.charAt((c >> 4) & 15)).append(Hex.charAt(c & 15))
        i += 1

  private def unescape(s: String): String =
    if s == "%" then ""
    else if s.indexOf('%') < 0 then s
    else
      val sb = new java.lang.StringBuilder(s.length)
      var i  = 0
      while i < s.length do
        val c = s.charAt(i)
        if c != '%' then
          sb.append(c)
          i += 1
        else if i + 1 < s.length && s.charAt(i + 1) == 'u' then
          sb.append(Integer.parseInt(s.substring(i + 2, i + 6), 16).toChar)
          i += 6
        else
          sb.append(Integer.parseInt(s.substring(i + 1, i + 3), 16).toChar)
          i += 3
      sb.toString
