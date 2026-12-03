package p4.checks

import scala.collection.mutable

import com.anjunar.scalaee.reflection.*
import p4.*

/** Phase 4 checks (docs/phase4/report.md). Milestone 3: for every form of the type model of 6.3, the type the
  * generator stored for a member of `p4.Forms` equals the `TypeToken` of the same written type; both come from the
  * shared conversion, the generator's through a TASTy inspector, the token's through the macro. The last line is
  * `result: PASS` or `result: FAIL`.
  */
object Phase4Checks:

  private val out      = Vector.newBuilder[String]
  private var failures = 0

  private def check(label: String, ok: Boolean, detail: => String = ""): Unit =
    // One line per check: an Unsupported description can contain line ends.
    def line(s: String) = s.replace('\n', ' ')
    if ok then out += line(s"ok   $label")
    else
      failures += 1
      out += line(s"FAIL $label${if detail.isEmpty then "" else ": " + detail}")

  def main(args: Array[String]): Unit =
    tokens()
    out += (if failures == 0 then "result: PASS" else s"result: FAIL ($failures)")
    out.result().foreach(println)

  // -----------------------------------------------------------------------------------------------------------------
  // Milestone 3: TypeToken against the generator

  private val forms = Reflection.of[Forms]

  private def member(name: String): Option[Type] =
    forms.property(name).map(_.tpe).orElse(forms.methodsNamed(name).headOption.map(_.returnType))

  private def parameterType(name: String): Option[Type] =
    forms.methodsNamed(name).headOption.flatMap(_.parameters.headOption).map(_.tpe)

  private val seen = mutable.TreeSet.empty[String]

  private def caseName(t: Type): String = t.productPrefix

  private def walk(t: Type): Unit =
    seen += caseName(t)
    t match
      case Type.Applied(c, as)    => walk(c); as.foreach(walk)
      case Type.Wildcard(lo, hi)  => walk(lo); walk(hi)
      case Type.Union(ms)         => ms.foreach(walk)
      case Type.Intersection(ms)  => ms.foreach(walk)
      case Type.Opaque(_, as)     => as.foreach(walk)
      case Type.Member(p, _)      => walk(p)
      case Type.Lambda(ps, body)  => ps.foreach(p => { walk(p.lowerBound); walk(p.upperBound) }); walk(body)
      case Type.ByName(u)         => walk(u)
      case Type.Repeated(e)       => walk(e)
      case Type.Annotated(u, as)  =>
        walk(u)
        as.foreach(_.values.foreach { case AnnotationValue.ClassRef(c) => walk(c); case _ => () })
      case _                      => ()

  private def same(label: String, generated: Option[Type], token: Type): Unit =
    generated match
      case Some(g) =>
        walk(g)
        check(s"token $label: ${g.show}", g == token && g.hashCode == token.hashCode, s"generator ${g.show} ($g), token ${token.show} ($token)")
      case None => check(s"token $label", false, "member not found")

  private def tokens(): Unit =
    same("cls", member("cls"), Reflection.typeOf[String])
    same("applied", member("applied"), Reflection.typeOf[Map[String, List[Int]]])
    same("param", member("param"), Type.Param(SymbolId("p4/Forms#param()."), 0))
    same("wildcard", member("wildcard"), Reflection.typeOf[List[? <: Number]])
    same("wildcardLower", member("wildcardLower"), Reflection.typeOf[Comparable[? >: Integer]])
    same("union", member("union"), Reflection.typeOf[Int | String])
    same("intersection", member("intersection"), Reflection.typeOf[Pet & Named])
    same("singleton", member("singleton"), Reflection.typeOf[Forms.type])
    same("constant", member("constant"), Reflection.typeOf[1])
    same("stringConstant", member("stringConstant"), Reflection.typeOf["a"])
    same("opaque", member("opaque"), Reflection.typeOf[Ids.UserId])
    same("opaqueApplied", member("opaqueApplied"), Reflection.typeOf[Ids.Tagged[String]])
    same("projection", member("projection"), Reflection.typeOf[Outer#T])
    same("path", member("path"), Reflection.typeOf[Paths.outer.T])
    same("lambda", member("lambda"), Reflection.typeOf[Box[[X] =>> Either[String, X]]])
    same("lambdaNested", member("lambdaNested"), Reflection.typeOf[Box[[X] =>> Map[X, Box[[Y] =>> Either[X, Y]]]]])
    same("lambdaCovariant", member("lambdaCovariant"), Reflection.typeOf[CoBox[[X] =>> Either[Int, X]]])
    same("lambdaBounded", member("lambdaBounded"), Reflection.typeOf[PetBox[[X <: Pet] =>> Map[X, X]]])
    same("byName", parameterType("byName"), Type.ByName(Reflection.typeOf[Int]))
    same("repeated", parameterType("repeated"), Type.Repeated(Reflection.typeOf[Int]))
    // A top-level annotation reaches the macro only through an explicit call of the given: implicit search (`typeOf`,
    // `summon`) instantiates the given's type parameter without it (checked below). Nested ones survive either way.
    same("annotated", member("annotated"), TypeToken.derived[String @note("x", tags = Array("a", "b"))].tpe)
    same("annotatedTwice", member("annotatedTwice"), TypeToken.derived[Int @mark @note("y", Level.High)].tpe)
    same("annotatedArgument", member("annotatedArgument"), Reflection.typeOf[List[String @mark]])
    same("annotatedClass", member("annotatedClass"), TypeToken.derived[Int @note("z", kind = classOf[String])].tpe)
    same("annotatedNested", member("annotatedNested"), TypeToken.derived[Int @outerNote(new note("n"))].tpe)
    check("implicit search drops a top-level annotation before the macro runs (typeOf[String @note] is String)",
      Reflection.typeOf[String @note("x")] == Reflection.typeOf[String] && summon[TypeToken[String @mark]].tpe == Reflection.typeOf[String])
    // The bound of `F[_]` has an invariant parameter; a lambda written without variance gets the variance the compiler
    // infers from its body, covariant for a parameter the body does not mention. The model keeps what the compiler says.
    val written = Reflection.typeOf[Box[[X] =>> Iterable[?]]].typeArguments.head
    check("a written lambda carries the inferred variance: [X] =>> Iterable[?] has a covariant X",
      written match { case Type.Lambda(Seq(p), _) => p.variance == Variance.Covariant; case _ => false }, written.toString)
    val bound = written match
      case Type.Lambda(ps, body) => Type.Lambda(ps.map(_.copy(variance = Variance.Invariant)), body)
      case other                 => other
    same("bounded (upper bound)", forms.methodsNamed("bounded").headOption.flatMap(_.typeParameters.headOption).map(_.upperBound), bound)
    same("refined", member("refined"), Reflection.typeOf[Pet { def name: String }])

    // The nested lambda refers to the outer lambda's parameter from inside the inner one: Bound(1, 0).
    val nested = member("lambdaNested").get
    check("nested lambda: the inner body refers to the outer parameter as Bound(1, 0)", contains(nested, Type.Bound(1, 0)), nested.toString)

    // Parameter names are not part of equality (6.3).
    val renamed = nested match
      case Type.Applied(c, Seq(Type.Lambda(ps, body))) => Type.Applied(c, Seq(Type.Lambda(ps.map(_.copy(name = "Renamed")), body)))
      case other                                       => other
    check("alpha-equivalent lambdas are equal, with equal hash codes", renamed == nested && renamed.hashCode == nested.hashCode)

    // Annotation data inside a type: arguments by parameter name, defaults left out (8.1).
    member("annotated") match
      case Some(Type.Annotated(_, Seq(d))) =>
        check("annotation data on a type: explicit arguments only, by name",
          d.annotationType == SymbolId("p4/note#") && d.names == Seq("text", "tags") &&
            d.values == Seq(AnnotationValue.Str("x"), AnnotationValue.Arr(Seq(AnnotationValue.Str("a"), AnnotationValue.Str("b")))), d.toString)
      case other => check("annotation data on a type", false, String.valueOf(other))

    val required = Seq("Class", "Applied", "Param", "Wildcard", "Union", "Intersection", "Singleton", "Constant", "Opaque",
      "Member", "Lambda", "Bound", "ByName", "Repeated", "Annotated", "Unsupported")
    val missing = required.filterNot(seen.contains)
    check(s"every form of 6.3 occurs among the compared types (${required.size})", missing.isEmpty, "missing " + missing.mkString(", "))

  private def contains(t: Type, part: Type): Boolean =
    t == part || (t match
      case Type.Applied(c, as)   => contains(c, part) || as.exists(contains(_, part))
      case Type.Wildcard(lo, hi) => contains(lo, part) || contains(hi, part)
      case Type.Lambda(ps, body) => contains(body, part) || ps.exists(p => contains(p.lowerBound, part) || contains(p.upperBound, part))
      case _                     => false)
