package gen

/** A JVM member reference as the generator derives it. `owner` is an internal name (`fx/domain/User`), `desc` a full
  * method descriptor or a field descriptor. `strategy` is a comma-separated set the verifier understands:
  * `exact`, `expanded` (may be name-expanded), `altdesc` (try `extra` as alternative descriptor), `optional` (a field
  * the back end may not emit), `absent` (expected not to exist).
  */
final case class JvmRef(kind: String, owner: String, name: String, desc: String, strategy: String, extra: String = ""):
  def params: String = if desc.startsWith("(") then desc.substring(0, desc.indexOf(')') + 1) else ""
  def result: String = if desc.startsWith("(") then desc.substring(desc.indexOf(')') + 1) else desc

final case class ParamM(
    name: String,
    scalaType: String,
    list: Int,
    listKind: String,
    default: String,
    byName: Boolean,
    repeated: Boolean,
    vc: String
)

final case class MemberM(
    id: String,
    cls: String,
    role: String, // ctor method getter setter default module field enumcase objectval ctorparam
    scalaName: String,
    display: String,
    access: String,
    flags: List[String],
    categories: List[String],
    derivation: String, // tasty | convention | classfile | unsupported
    notes: List[String],
    ref: Option[JvmRef],
    notExecutable: String,
    params: List[ParamM],
    typeParams: Int,
    resultScala: String,
    resultVC: String,
    resultUnit: Boolean,
    property: String,
    verdict: String = "",
    jvmName: String = "",
    jvmDesc: String = "",
    jvmAccess: String = "",
    jvmFlags: String = "",
    verifyNote: String = ""
)

final case class PropM(name: String, kind: String, getter: String, setter: String, field: String, copyIndex: Int, scalaType: String)

enum AValue:
  case Lit(tag: Char, text: String)
  case Cls(name: String)
  case EnumV(enumClass: String, caseName: String)
  case Arr(elem: String, values: List[AValue])
  case Nested(ann: AnnotM)
  case Uneval(source: String)

final case class AnnotM(annotType: String, args: List[(String, AValue)])

final case class SiteAnnot(site: String, ann: AnnotM)

final case class ClassM(
    binary: String,
    scalaName: String,
    kind: String,
    flags: List[String],
    typeParams: Int,
    companion: String,
    isModule: Boolean,
    isTrait: Boolean,
    isValueClass: Boolean,
    vcAccessor: String,
    vcCtor: String,
    privateAccess: Boolean,
    proxied: Boolean,
    parents: List[String],
    members: List[MemberM],
    props: List[PropM],
    annotations: List[SiteAnnot]
)

final case class ModuleM(id: String, classes: List[ClassM], erasureChecks: List[String])

object Codec:
  /** Escapes a value for a tab-separated `key=value` record. */
  def esc(s: String): String =
    val b = new StringBuilder
    s.foreach {
      case '%'           => b.append("%25")
      case '\t'          => b.append("%09")
      case '\n'          => b.append("%0A")
      case '\r'          => b.append("%0D")
      case c if c > 126  => b.append("%u").append(f"${c.toInt}%04x")
      case c             => b.append(c)
    }
    b.toString

  def quote(s: String): String =
    val b = new StringBuilder("\"")
    s.foreach {
      case '"'          => b.append("\\\"")
      case '\\'         => b.append("\\\\")
      case '\n'         => b.append("\\n")
      case '\t'         => b.append("\\t")
      case c if c < 32 || c > 126 => b.append("\\u").append(f"${c.toInt}%04x")
      case c            => b.append(c)
    }
    b.append('"').toString

  def value(v: AValue): String = v match
    case AValue.Lit('s', t)   => "s" + quote(t)
    case AValue.Lit(tag, t)   => tag.toString + t
    case AValue.Cls(n)        => "C" + quote(n)
    case AValue.EnumV(e, c)   => "E" + quote(e) + quote(c)
    case AValue.Arr(e, vs)    => "A" + quote(e) + vs.map(value).mkString("[", ",", "]")
    case AValue.Nested(a)     => "N" + annot(a)
    case AValue.Uneval(src)   => "U" + quote(src)

  def annot(a: AnnotM): String =
    quote(a.annotType) + a.args.map((n, v) => n + "=" + value(v)).mkString("(", ",", ")")
