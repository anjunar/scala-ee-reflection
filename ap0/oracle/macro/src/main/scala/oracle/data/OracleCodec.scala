package oracle.data

import scala.collection.mutable

import com.anjunar.scalaee.reflection.*

/** Phase 4, milestone 2: the text form in which the oracle macro hands the compiler's answers to the check program.
  * Written at compile time on the JVM, read at run time on the JVM and on Node.js. Test infrastructure only: tokens
  * separated by U+001F, types in prefix notation.
  *
  * Annotated types carry their annotations' classes only; the corpus contains none with arguments.
  */
object OracleCodec:

  val Sep = '\u001f'

  /** String literals of at most this many characters: below the class file's 65535-byte limit for any UTF-8. */
  val MaxChunk = 20000

  def chunk(text: String): Array[String] = text.grouped(MaxChunk).toArray

  final class Writer:
    private val sb = new StringBuilder
    def tok(s: String): Writer =
      require(s.indexOf(Sep) < 0, "separator in token: " + s)
      sb.append(s).append(Sep)
      this
    def int(n: Int): Writer = tok(n.toString)
    def result: String = sb.toString

    def tpe(t: Type): Writer = t match
      case Type.Class(s)            => tok("C").tok(s.value)
      case Type.Applied(c, as)      => tok("A").tpe(c).int(as.size); as.foreach(tpe); this
      case Type.Param(o, i)         => tok("P").tok(o.value).int(i)
      case Type.Wildcard(lo, hi)    => tok("W").tpe(lo).tpe(hi)
      case Type.Union(ms)           => tok("U").int(ms.size); ms.foreach(tpe); this
      case Type.Intersection(ms)    => tok("I").int(ms.size); ms.foreach(tpe); this
      case Type.Singleton(s)        => tok("S").tok(s.value)
      case Type.Constant(v, k)      => tok("K").tok(k.toString).tok(constantText(v, k))
      case Type.Opaque(s, as)       => tok("O").tok(s.value).int(as.size); as.foreach(tpe); this
      case Type.Member(p, n)        => tok("M").tpe(p).tok(n)
      case Type.Lambda(ps, body)    => tok("L").int(ps.size); ps.foreach(param); tpe(body)
      case Type.Bound(l, i)         => tok("D").int(l).int(i)
      case Type.ByName(u)           => tok("B").tpe(u)
      case Type.Repeated(e)         => tok("R").tpe(e)
      case Type.Annotated(u, as)    => tok("N").tpe(u).int(as.size); as.foreach(a => tok(a.annotationType.value)); this
      case Type.Unsupported(d)      => tok("X").tok(d.replace(Sep, ' '))

    def param(p: TypeParameterInfo): Writer = tok(p.name).tok(p.variance.toString).tpe(p.lowerBound).tpe(p.upperBound)

    def types(ts: Seq[Type]): Writer = { int(ts.size); ts.foreach(tpe); this }

    def info(i: TypeInfo): Writer = i match
      case c: TypeInfo.ClassInfo =>
        tok("ci").tok(c.symbol.value).tok(c.kind.toString).tok(c.level.toString).int(c.typeParameters.size); c.typeParameters.foreach(param)
        types(c.parents).types(c.baseTypes)
      case TypeInfo.OpaqueInfo(s, tps, upper, underlying) =>
        tok("oi").tok(s.value).int(tps.size); tps.foreach(param); tpe(upper).tpe(underlying)
      case TypeInfo.AliasInfo(s, tps, alias) =>
        tok("ai").tok(s.value).int(tps.size); tps.foreach(param); tpe(alias)
      case TypeInfo.ValueInfo(s, widened) =>
        tok("vi").tok(s.value).tpe(widened)

  private def constantText(v: Any, k: ConstantKind): String = k match
    case ConstantKind.Char => v.asInstanceOf[Char].toInt.toString
    case _                 => v.toString

  final class Reader(text: String):
    private var pos = 0
    def tok(): String =
      val end = text.indexOf(Sep, pos)
      require(end >= 0, "end of input at " + pos)
      val s = text.substring(pos, end)
      pos = end + 1
      s
    def int(): Int       = tok().toInt
    def atEnd: Boolean   = pos >= text.length
    def sym(): SymbolId  = SymbolId(tok())
    def seq[A](f: => A): Vector[A] =
      val n = int()
      Vector.fill(n)(f)

    def tpe(): Type = tok() match
      case "C" => Type.Class(sym())
      case "A" =>
        val c = tpe()
        Type.Applied(c, seq(tpe()))
      case "P" =>
        val o = sym()
        Type.Param(o, int())
      case "W" =>
        val lo = tpe()
        Type.Wildcard(lo, tpe())
      case "U" => Type.Union(seq(tpe()))
      case "I" => Type.Intersection(seq(tpe()))
      case "S" => Type.Singleton(sym())
      case "K" =>
        val k = ConstantKind.valueOf(tok())
        constant(k, tok())
      case "O" =>
        val s = sym()
        Type.Opaque(s, seq(tpe()))
      case "M" =>
        val p = tpe()
        Type.Member(p, tok())
      case "L" =>
        val ps = seq(param())
        Type.Lambda(ps, tpe())
      case "D" =>
        val l = int()
        Type.Bound(l, int())
      case "B" => Type.ByName(tpe())
      case "R" => Type.Repeated(tpe())
      case "N" =>
        val u  = tpe()
        val as = seq(AnnotationData(sym(), Nil, Nil))
        Type.Annotated(u, as)
      case "X" => Type.Unsupported(tok())
      case other => throw new IllegalArgumentException("type tag " + other)

    def param(): TypeParameterInfo =
      val name = tok()
      val v    = Variance.valueOf(tok())
      val lo   = tpe()
      TypeParameterInfo(name, v, lo, tpe())

    def info(): TypeInfo = tok() match
      case "ci" =>
        val s     = sym()
        val kind  = ClassKind.valueOf(tok())
        val level = TypeInfoLevel.valueOf(tok())
        val tps   = seq(param())
        val ps    = seq(tpe())
        com.anjunar.scalaee.reflection.internal.Results.classInfo(s, kind, level, tps, ps, seq(tpe()), Modifiers.Empty)
      case "oi" =>
        val s   = sym()
        val tps = seq(param())
        val up  = tpe()
        TypeInfo.OpaqueInfo(s, tps, up, tpe())
      case "ai" =>
        val s   = sym()
        val tps = seq(param())
        TypeInfo.AliasInfo(s, tps, tpe())
      case "vi" =>
        val s = sym()
        TypeInfo.ValueInfo(s, tpe())
      case other => throw new IllegalArgumentException("info tag " + other)

  private def constant(k: ConstantKind, text: String): Type = k match
    case ConstantKind.Boolean => Type.constant(text.toBoolean)
    case ConstantKind.Byte    => Type.constant(text.toByte)
    case ConstantKind.Short   => Type.constant(text.toShort)
    case ConstantKind.Char    => Type.constant(text.toInt.toChar)
    case ConstantKind.Int     => Type.constant(text.toInt)
    case ConstantKind.Long    => Type.constant(text.toLong)
    case ConstantKind.Float   => Type.constant(text.toFloat)
    case ConstantKind.Double  => Type.constant(text.toDouble)
    case ConstantKind.String  => Type.constant(text)

/** What the oracle macro computed (milestone 2).
  *
  * @param types      the corpus, deduplicated by the canonical type
  * @param labels     the source form of each corpus type, as the compiler shows it
  * @param answers    `answers(i * n + j)` is `'Y'` if the compiler finds `types(i) <: types(j)`, `'N'` otherwise
  * @param infos      type information of every class, object and opaque type the corpus reaches
  * @param parameters bounds of method type parameters, by owner and index
  * @param baseTypes  (corpus index, base class, compiler's base type)
  * @param members    (label, receiver, owner, declared member type in the owner's terms, compiler's member type)
  * @param matches    (label, pattern, target, variables, compiler's bindings or None if it finds no instance)
  * @param notes      what the macro observed and the check program prints (collisions of the conversion and the like)
  */
final case class OracleCorpus(
    types: Vector[Type],
    labels: Vector[String],
    answers: String,
    infos: Vector[TypeInfo],
    parameters: Vector[(SymbolId, Int, TypeParameterInfo)],
    baseTypes: Vector[(Int, SymbolId, Type)],
    members: Vector[(String, Type, SymbolId, Type, Type)],
    matches: Vector[(String, Type, Type, Vector[Type.Param], Option[Vector[Type]])],
    notes: Vector[String]
)

object OracleCorpus:

  def encode(c: OracleCorpus): String =
    val w = new OracleCodec.Writer
    w.tok("oracle-1")
    w.types(c.types)
    w.int(c.labels.size); c.labels.foreach(l => w.tok(l.replace(OracleCodec.Sep, ' ')))
    w.tok(c.answers)
    w.int(c.infos.size); c.infos.foreach(w.info)
    w.int(c.parameters.size); c.parameters.foreach((o, i, p) => w.tok(o.value).int(i).param(p))
    w.int(c.baseTypes.size); c.baseTypes.foreach((i, b, t) => w.int(i).tok(b.value).tpe(t))
    w.int(c.members.size); c.members.foreach((l, r, o, d, t) => w.tok(l).tpe(r).tok(o.value).tpe(d).tpe(t))
    w.int(c.matches.size)
    c.matches.foreach { (l, p, t, vs, r) =>
      w.tok(l).tpe(p).tpe(t).types(vs)
      r match
        case Some(bs) => w.tok("y").types(bs)
        case None     => w.tok("n")
    }
    w.int(c.notes.size); c.notes.foreach(n => w.tok(n.replace(OracleCodec.Sep, ' ')))
    w.result

  def decode(chunks: Array[String]): OracleCorpus =
    val r = new OracleCodec.Reader(chunks.mkString)
    require(r.tok() == "oracle-1", "oracle data version")
    val types      = r.seq(r.tpe())
    val labels     = r.seq(r.tok())
    val answers    = r.tok()
    val infos      = r.seq(r.info())
    val parameters = r.seq { val o = r.sym(); val i = r.int(); (o, i, r.param()) }
    val baseTypes  = r.seq { val i = r.int(); val b = r.sym(); (i, b, r.tpe()) }
    val members    = r.seq { val l = r.tok(); val rc = r.tpe(); val o = r.sym(); val d = r.tpe(); (l, rc, o, d, r.tpe()) }
    val matches = r.seq {
      val l  = r.tok()
      val p  = r.tpe()
      val t  = r.tpe()
      val vs = r.seq(r.tpe()).map(_.asInstanceOf[Type.Param])
      val res = r.tok() match
        case "y" => Some(r.seq(r.tpe()))
        case _   => None
      (l, p, t, vs, res)
    }
    val notes = r.seq(r.tok())
    OracleCorpus(types, labels, answers, infos, parameters, baseTypes, members, matches, notes)
