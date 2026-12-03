package p4.checks

import scala.collection.mutable
import scala.collection.mutable.ArrayBuffer

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.spi.{SpecCodec, TypeFactory}
import p4.*

/** Phase 4 checks (docs/phase4/report.md). Milestone 3: for every form of the type model of 6.3, the type the
  * generator stored for a member of `p4.Forms` equals the `TypeToken` of the same written type; both come from the
  * shared conversion, the generator's through a TASTy inspector, the token's through the macro. Milestone 4: the
  * registry's `typeInfo` for every declaration of the module's type information and every described class, conformance
  * through skeletons, `subtypesOf` and `subtypeCandidates` by conformance, `unify` (CDI RR-6, RR-7, RR-8). The last line
  * is `result: PASS` or `result: FAIL`.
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
    types()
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

  // -----------------------------------------------------------------------------------------------------------------
  // Milestone 4: type information, subtypes by conformance, matching

  private given registry: ClassRegistry = Reflection.registry

  private def sym(s: String): SymbolId = SymbolId(s)
  private def cls(s: String): Type     = Type.Class(sym(s))
  private def answer(c: Conformance): String = c match
    case Conformance.Unknown(r) => "Unknown(" + r.takeWhile(_ != ':') + ")"
    case other                  => other.toString

  private def types(): Unit =
    // Every declaration the module recorded answers through the registry, as recorded (6.5 "Skeleton"; 9.4).
    val module   = new com.anjunar.scalaee.reflection.generated.com_anjunar_ap0_phase4.Module()
    val recorded = SpecCodec.decodeTypes(module.types, new TypeFactory, module.id)
    val kinds    = recorded.groupBy(_.productPrefix).map((k, v) => k + " " + v.size).toVector.sorted.mkString(", ")
    val missing  = recorded.filterNot(i => registry.typeInfo(i.symbol).contains(i))
    check(s"typeInfo answers for every declaration of the module's type information (${recorded.size}: $kinds)",
      missing.isEmpty && recorded.nonEmpty, "missing or different: " + missing.map(_.symbol.value).mkString(", "))

    // Every described class answers with level Full, from its descriptor; every base class of every described class is
    // described or has a skeleton (built-in classes of the algebra aside).
    val described = registry.classes.filter(_.id.value.startsWith("p4/"))
    val notFull = described.filterNot { d =>
      registry.typeInfo(d.id) match
        case Some(TypeInfo.ClassInfo(s, k, TypeInfoLevel.Full, tps, ps, bs, m)) =>
          s == d.id && k == d.kind && tps.size == d.typeParameters.size && ps == d.superTypes && bs == d.baseTypes && m == d.modifiers
        case _ => false
    }
    check(s"typeInfo of every described class is Full and agrees with its descriptor (${described.size})", notFull.isEmpty, notFull.map(_.id.value).mkString(", "))
    val uncovered = described.flatMap(d => d.baseTypes.flatMap(_.classSymbol)).distinct
      .filterNot(s => TypeAlgebra.builtIn.contains(s.value) || registry.typeInfo(s).isDefined)
    check("every base class of a described class has type information (descriptor or skeleton)", uncovered.isEmpty, uncovered.map(_.value).mkString(", "))

    // Skeletons: an ancestor left out with @unreflected, and library ancestors.
    val repository = sym("p4/Repository#")
    registry.typeInfo(sym("p4/HiddenRepository#")) match
      case Some(TypeInfo.ClassInfo(_, ClassKind.Class, TypeInfoLevel.Skeleton, Seq(t), _, bases, _)) =>
        check("skeleton of an ancestor without descriptor (@unreflected): HiddenRepository[T] with Repository[T] among its base types",
          t.name == "T" && bases.contains(Type.Applied(Type.Class(repository), Seq(Type.Param(sym("p4/HiddenRepository#"), 0)))), bases.map(_.show).mkString(", "))
      case other => check("skeleton of an ancestor without descriptor (@unreflected)", false, String.valueOf(other))
    registry.typeInfo(sym("scala/math/PartialOrdering#")) match
      case Some(TypeInfo.ClassInfo(_, ClassKind.Trait, TypeInfoLevel.Skeleton, Seq(t), _, bases, _)) =>
        check("skeleton of a library ancestor: scala.math.PartialOrdering[T] with Equiv[T] among its base types",
          bases.contains(Type.Applied(cls("scala/math/Equiv#"), Seq(Type.Param(sym("scala/math/PartialOrdering#"), 0)))), bases.map(_.show).mkString(", "))
      case other => check("skeleton of a library ancestor: scala.math.PartialOrdering", false, String.valueOf(other))

    // Opaque types, aliases and stable values (6.5, 6.6).
    val nothing = cls("scala/Nothing#")
    val any     = cls("scala/Any#")
    check("opaque type declared in a described object: Aliases.Code <: Any = Int",
      registry.typeInfo(sym("p4/Aliases.Code#")).contains(TypeInfo.OpaqueInfo(sym("p4/Aliases.Code#"), Nil, any, cls("scala/Int#"))),
      String.valueOf(registry.typeInfo(sym("p4/Aliases.Code#"))))
    val tagged = sym("p4/Ids.Tagged#")
    check("generic opaque type with an upper bound: Ids.Tagged[+A] <: A = A",
      registry.typeInfo(tagged).contains(TypeInfo.OpaqueInfo(tagged, Seq(TypeParameterInfo("A", Variance.Covariant, nothing, any)), Type.Param(tagged, 0), Type.Param(tagged, 0))),
      String.valueOf(registry.typeInfo(tagged)))
    check("transparent alias declared in a described object: Aliases.Name = String",
      registry.typeInfo(sym("p4/Aliases.Name#")).contains(TypeInfo.AliasInfo(sym("p4/Aliases.Name#"), Nil, cls("java/lang/String#"))),
      String.valueOf(registry.typeInfo(sym("p4/Aliases.Name#"))))
    val pair = sym("p4/Aliases.Pair#")
    // The compiler infers the variance of an alias's parameter from its right-hand side: covariant here.
    check("generic alias: Aliases.Pair[A] = (A, A), with the inferred covariant A",
      registry.typeInfo(pair).contains(TypeInfo.AliasInfo(pair, Seq(TypeParameterInfo("A", Variance.Covariant, nothing, any)),
        Type.Applied(cls("scala/Tuple2#"), Seq(Type.Param(pair, 0), Type.Param(pair, 0))))),
      String.valueOf(registry.typeInfo(pair)))
    check("stable value of a singleton type in a signature: Level.Low is a Level",
      registry.typeInfo(sym("p4/Level.Low.")).contains(TypeInfo.ValueInfo(sym("p4/Level.Low."), cls("p4/Level#"))),
      String.valueOf(registry.typeInfo(sym("p4/Level.Low."))))
    check("stable value on a path: Paths.outer is an Outer",
      registry.typeInfo(sym("p4/Paths.outer.")).contains(TypeInfo.ValueInfo(sym("p4/Paths.outer."), cls("p4/Outer#"))),
      String.valueOf(registry.typeInfo(sym("p4/Paths.outer."))))
    check("type parameter of a described method through the registry: Forms.param's A",
      registry.typeParameter(sym("p4/Forms#param()."), 0).contains(TypeParameterInfo("A", Variance.Invariant, nothing, any)),
      String.valueOf(registry.typeParameter(sym("p4/Forms#param()."), 0)))

    // Conformance through skeletons (6.8): the registry knows PartialOrdering's base types, an empty lookup does not.
    val po = Reflection.typeOf[PartialOrdering[User]]
    check("conformance through a skeleton: PartialOrdering[User] <: Equiv[User] is Yes with the registry, Unknown without",
      po.conformsTo(Reflection.typeOf[Equiv[User]]).isYes && TypeAlgebra.conforms(po, Reflection.typeOf[Equiv[User]], TypeLookup.empty).isUnknown)
    check("conformance through a skeleton: PartialOrdering[User] <: Equiv[Admin] is No (invariant)", po.conformsTo(Reflection.typeOf[Equiv[Admin]]).isNo)
    check("a singleton type through its value: Level.Low.type <: Level is Yes",
      Type.Singleton(sym("p4/Level.Low.")).conformsTo(cls("p4/Level#")).isYes)
    val q7 = Reflection.typeOf[ArrayBuffer[String]].conformsTo(Reflection.typeOf[Seq[String]])
    check(s"Q-7: a class only in a signature has no skeleton: ArrayBuffer[String] <: Seq[String] is ${answer(q7)} (the compiler says yes)", !q7.isNo)

    // subtypesOf by conformance (9.4): Unknown is left out of subtypesOf and reported by subtypeCandidates.
    def names(ds: Seq[ClassDescriptor[?]]) = ds.map(_.name).mkString(", ")
    val users = registry.subtypesOf[Repository[User]]
    check(s"subtypesOf[Repository[User]] filters by conformance: ${names(users)}", names(users) == "UserRepository, ViaHidden")
    val candidates = registry.subtypeCandidates(Reflection.typeOf[Repository[User]])
    val shown      = candidates.map(c => c.descriptor.name + " " + answer(c.conformance)).mkString(", ")
    check(s"subtypeCandidates(Repository[User]) reports Unknown, not a guess: $shown",
      shown == "RefinedRepository Unknown(unsupported type), UserRepository Yes, ViaHidden Yes")
    val all = registry.subtypesOf[Repository[?]]
    check(s"subtypesOf[Repository[?]] gives every class with the base class: ${names(all)}",
      names(all) == "AdminRepository, BoundedRepository, GenericRepository, OpaqueRepository, RefinedRepository, StringRepository, UserRepository, ViaHidden")
    val sources = registry.subtypesOf[Source[User]]
    check(s"subtypesOf[Source[User]] by declared variance: ${names(sources)}", names(sources) == "AdminSource")

    // Matching with bindings (CDI RR-7): the bean's base type for the required class against the required type.
    def beanType(d: ClassDescriptor[?]): Type = d.baseTypes.find(_.classSymbol.contains(repository)).get
    val generic = beanType(Reflection.of[GenericRepository[?]])
    val bounded = beanType(Reflection.of[BoundedRepository[?]])
    def shownMatch(m: TypeMatch): String = m match
      case TypeMatch.Matched(b)    => "Matched(" + b.toSeq.map((p, t) => p.show + " -> " + t.show).sorted.mkString(", ") + ")"
      case TypeMatch.Mismatched(r) => "Mismatched"
      case TypeMatch.Undecided(r)  => "Undecided(" + r.takeWhile(_ != ':') + ")"
    val m1 = registry.unify(generic, Reflection.typeOf[Repository[User]])
    check(s"unify(Repository[T] of GenericRepository, Repository[User]): ${shownMatch(m1)}",
      m1 == TypeMatch.Matched(Map(Type.Param(sym("p4/GenericRepository#"), 0) -> cls("p4/User#"))))
    val m2 = registry.unify(bounded, Reflection.typeOf[Repository[Admin]])
    check(s"unify(Repository[T <: User] of BoundedRepository, Repository[Admin]): ${shownMatch(m2)}",
      m2 == TypeMatch.Matched(Map(Type.Param(sym("p4/BoundedRepository#"), 0) -> cls("p4/Admin#"))))
    val m3 = registry.unify(bounded, Reflection.typeOf[Repository[Pet]])
    check(s"unify(Repository[T <: User], Repository[Pet]) violates the bound: ${shownMatch(m3)}", m3.isInstanceOf[TypeMatch.Mismatched])
    // Q-7: String is in no module's type information (it is not an ancestor of a described class), so the registry
    // cannot tell that it does not extend User.
    val m3s = registry.unify(bounded, Reflection.typeOf[Repository[String]])
    check(s"Q-7: unify(Repository[T <: User], Repository[String]) is ${shownMatch(m3s)} without a skeleton of String", m3s.isInstanceOf[TypeMatch.Undecided])
    val m4 = registry.unify(bounded, Reflection.typeOf[Repository[Pet { def name: String }]])
    check(s"unify(Repository[T <: User], Repository[Pet { def name: String }]) cannot check the bound: ${shownMatch(m4)}", m4.isInstanceOf[TypeMatch.Undecided])
    val m5 = registry.unify(generic, Reflection.typeOf[Source[User]])
    check(s"unify(Repository[T], Source[User]): another class: ${shownMatch(m5)}", m5.isInstanceOf[TypeMatch.Mismatched])
