package p4.checks

import scala.collection.mutable
import scala.collection.mutable.ArrayBuffer

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.internal.{SpecCodec, TypeFactory}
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
    generics()
    topLevel()
    valueClasses()
    unreflectedMembers()
    compilerThrows()
    secondaryConstructorDefaults()
    selfBoundedHigherKinded()
    annotatedTypes()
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
    // TypeInfo.ClassInfo is a final class since the 1.0 freeze (review finding F5, docs/phase6/freeze.md), no Product.
    val kindOf: TypeInfo => String = {
      case _: TypeInfo.ClassInfo  => "ClassInfo"
      case _: TypeInfo.OpaqueInfo => "OpaqueInfo"
      case _: TypeInfo.AliasInfo  => "AliasInfo"
      case _: TypeInfo.ValueInfo  => "ValueInfo"
    }
    val kinds    = recorded.groupBy(kindOf).map((k, v) => k + " " + v.size).toVector.sorted.mkString(", ")
    val missing  = recorded.filterNot(i => registry.typeInfo(i.symbol).contains(i))
    check(s"typeInfo answers for every declaration of the module's type information (${recorded.size}: $kinds)",
      missing.isEmpty && recorded.nonEmpty, "missing or different: " + missing.map(_.symbol.value).mkString(", "))

    // Every described class answers with level Full, from its descriptor; every base class of every described class is
    // described or has a skeleton (built-in classes of the algebra aside).
    val described = registry.classes.filter(_.id.value.startsWith("p4/"))
    val notFull = described.filterNot { d =>
      registry.typeInfo(d.id) match
        case Some(c: TypeInfo.ClassInfo) if c.level == TypeInfoLevel.Full =>
          c.symbol == d.id && c.kind == d.kind && c.typeParameters.size == d.typeParameters.size && c.parents == d.superTypes &&
          c.baseTypes == d.baseTypes && c.modifiers == d.modifiers
        case _ => false
    }
    check(s"typeInfo of every described class is Full and agrees with its descriptor (${described.size})", notFull.isEmpty, notFull.map(_.id.value).mkString(", "))
    val uncovered = described.flatMap(d => d.baseTypes.flatMap(_.classSymbol)).distinct
      .filterNot(s => TypeAlgebra.builtIn(s).isDefined || registry.typeInfo(s).isDefined)
    check("every base class of a described class has type information (descriptor or skeleton)", uncovered.isEmpty, uncovered.map(_.value).mkString(", "))

    // Skeletons: an ancestor left out with @unreflected, and library ancestors.
    val repository = sym("p4/Repository#")
    registry.typeInfo(sym("p4/HiddenRepository#")) match
      case Some(c: TypeInfo.ClassInfo) if c.kind == ClassKind.Class && c.level == TypeInfoLevel.Skeleton && c.typeParameters.size == 1 =>
        val bases = c.baseTypes
        check("skeleton of an ancestor without descriptor (@unreflected): HiddenRepository[T] with Repository[T] among its base types",
          c.typeParameters.head.name == "T" && bases.contains(Type.Applied(Type.Class(repository), Seq(Type.Param(sym("p4/HiddenRepository#"), 0)))), bases.map(_.show).mkString(", "))
      case other => check("skeleton of an ancestor without descriptor (@unreflected)", false, String.valueOf(other))
    registry.typeInfo(sym("scala/math/PartialOrdering#")) match
      case Some(c: TypeInfo.ClassInfo) if c.kind == ClassKind.Trait && c.level == TypeInfoLevel.Skeleton && c.typeParameters.size == 1 =>
        val bases = c.baseTypes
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
    // Since phase 6 (P1) the module records the skeletons of the classes its signatures use: `Types.buffer` returns one.
    // `Seq` is `scala.collection.immutable.Seq`, which `ArrayBuffer` does not extend: the compiler's own answer is asked
    // (the phase-4 check said "the compiler says yes" for it, which was wrong).
    val q7  = Reflection.typeOf[ArrayBuffer[String]].conformsTo(Reflection.typeOf[collection.Seq[String]])
    val q7i = Reflection.typeOf[ArrayBuffer[String]].conformsTo(Reflection.typeOf[Seq[String]])
    val compilerQ7  = scala.compiletime.testing.typeChecks("summon[ArrayBuffer[String] <:< collection.Seq[String]]")
    val compilerQ7i = scala.compiletime.testing.typeChecks("summon[ArrayBuffer[String] <:< Seq[String]]")
    check(s"Q-7: a class only in a signature has a skeleton: ArrayBuffer[String] <: collection.Seq[String] is ${answer(q7)} (the compiler: $compilerQ7)", q7.isYes && compilerQ7)
    check(s"Q-7: ArrayBuffer[String] <: Seq[String] (immutable) is ${answer(q7i)} (the compiler: $compilerQ7i)", q7i.isNo && !compilerQ7i)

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
    // Q-7: String occurs in the module's signatures, so since phase 6 (P1) its skeleton tells that it does not extend
    // User (before: Undecided, String was in no module's type information).
    val m3s = registry.unify(bounded, Reflection.typeOf[Repository[String]])
    check(s"Q-7: unify(Repository[T <: User], Repository[String]) is ${shownMatch(m3s)} with the skeleton of String", m3s.isInstanceOf[TypeMatch.Mismatched])
    val m4 = registry.unify(bounded, Reflection.typeOf[Repository[Pet { def name: String }]])
    check(s"unify(Repository[T <: User], Repository[Pet { def name: String }]) cannot check the bound: ${shownMatch(m4)}", m4.isInstanceOf[TypeMatch.Undecided])
    val m5 = registry.unify(generic, Reflection.typeOf[Source[User]])
    check(s"unify(Repository[T], Source[User]): another class: ${shownMatch(m5)}", m5.isInstanceOf[TypeMatch.Mismatched])

  // -----------------------------------------------------------------------------------------------------------------
  // Phase 6 (docs/phase6/types.md; milestone 6 of phase 4): generic helpers and opaque parameter types (CDI RR-20)

  private def throwsArgumentType(body: => Any): Boolean =
    try { body; false }
    catch case _: ArgumentTypeException => true

  private def invocable(e: Executable): Boolean = e.invocability == Invocability.Invocable

  private def generics(): Unit =
    val g      = Reflection.of[Generics]
    val target = new Generics
    def method(name: String): Method[Generics] = g.methodsNamed(name).head
    def call(name: String, args: Any*): Any    = method(name).invoke(target, args*)
    val names = Seq("max", "least", "sizeOf", "show", "orString", "widen", "warmer", "codeLength")
    val notInvocable = names.filterNot(n => invocable(method(n)))
    check(s"every member of Generics is invocable: ${if notInvocable.isEmpty then "yes" else notInvocable.mkString(", ")}", notInvocable.isEmpty,
      notInvocable.map(n => n + ": " + method(n).invocability).mkString("; "))
    check("F-bound: max[T <: Ordered[T]](List(1, 3, 2)) is Version(3)", call("max", List(Version(1), Version(3), Version(2))).toString == "Version(3)")
    check("F-bound: least[T <: Comparable[T]](\"b\", \"a\") is a", call("least", "b", "a") == "a")
    check(s"F-bound: the run-time class of least's parameter is its bound's erasure: ${method("least").parameters.head.runtimeClass.getName}",
      method("least").parameters.head.runtimeClass == classOf[Comparable[?]])
    check("higher-kinded with a bound: sizeOf[F[_] <: Iterable[?]](List(1, 2, 3)) is 3", call("sizeOf", List(1, 2, 3)) == 3)
    check("higher-kinded: sizeOf rejects a value outside its bound's erasure", throwsArgumentType(call("sizeOf", "x")))
    check("higher-kinded without a bound: show[F[_]](Vector(a)) is Vector(a)", call("show", Vector("a")) == "Vector(a)")
    check("lower and upper bound: orString[B >: String <: AnyRef](s) is s", call("orString", "s") == "s")
    check("bound that is another type parameter: widen[A <: AnyRef, B <: A](x) is x", call("widen", "x") == "x")
    check("opaque parameter (RR-20): warmer(Celsius(20.0), 1.5) is 21.5", call("warmer", Units.celsius(20.0), 1.5) == 21.5)
    check(s"opaque parameter: its run-time class is the underlying type's erasure: ${method("warmer").parameters.head.runtimeClass.getName}",
      method("warmer").parameters.head.runtimeClass == classOf[Double])
    check("opaque parameter: null is rejected like for a Double", throwsArgumentType(call("warmer", null, 1.0)))
    check("opaque parameter: a String is rejected", throwsArgumentType(call("warmer", "20", 1.0)))
    check("applied opaque parameter: codeLength(Code(a, b)) is 2", call("codeLength", Units.code("a", "b")) == 2)
    check("applied opaque parameter: a Vector is not a List", throwsArgumentType(call("codeLength", Vector("a"))))
    val forms = Reflection.of[Forms]
    check("Forms.bounded[F[_] <: Iterable[?]] is invocable now", forms.methodsNamed("bounded").head.invoke(new Forms, List(1)) == 0)
    check(s"a refinement in a parameter stays outside the subset (decided): ${method("named").invocability}",
      method("named").invocability.isInstanceOf[Invocability.NotInvocable])

    // A class type parameter with an F-bound: constructor, setter and method through helpers.
    val ranked = Reflection.of[Ranked[Version]]
    val r      = ranked.primaryConstructor.get.newInstance(Version(1))
    check("F-bounded class: the constructor of Ranked[T <: Ordered[T]] is invocable", r.best.n == 1)
    check("F-bounded class: offer(Version(5)) is true", ranked.methodsNamed("offer").head.invoke(r, Version(5)) == true)
    val best = ranked.property("best").get
    check("F-bounded class: best is writable", best.isWritable)
    best.setAny(r, Version(7))
    check("F-bounded class: best set to Version(7)", best.get(r).toString == "Version(7)")
    check("F-bounded class: the setter rejects a String", throwsArgumentType(best.setAny(r, "x")))

    // A higher-kinded class type parameter: every member through helpers.
    val wrap = Reflection.of[Wrap[List, Int]]
    val w    = wrap.primaryConstructor.get.newInstance(List(1, 2))
    check("higher-kinded class: the constructor of Wrap[F[_], A] is invocable", w.value == List(1, 2))
    check("higher-kinded class: the property value is readable", wrap.property("value").get.get(w) == List(1, 2))
    check("higher-kinded class: describe is readable", wrap.property("describe").get.get(w) == "List(1, 2)")
    check("higher-kinded class: same(List(1, 2)) is true", wrap.methodsNamed("same").head.invoke(w, List(1, 2)) == true)

    // `copy` of a case class with an F-bounded type parameter.
    val pair = Reflection.of[Pair[String]]
    val left = pair.property("left").get
    check("F-bounded case class: left is updatable", left.isUpdatable)
    check("F-bounded case class: updated(left = z)", left.updatedAny(Pair("a", "b"), "z") == Pair("z", "b"))

  // Top-level definitions: the wrapper of each file is an object descriptor of its own, found by its name or among the
  // descriptors of its package; its members are invoked on its instance.
  private def topLevel(): Unit =
    val r = Reflection.registry
    val wrapper = r.findObject("p4.TopLevel$package")
    check(s"top level: p4.TopLevel$$package is described: ${wrapper.map(_.binaryName).getOrElse("no")}", wrapper.exists(_.binaryName == "p4.TopLevel$package$"))
    wrapper.map(_.asInstanceOf[ObjectDescriptor[Any]]).foreach { w =>
      val o = w.instance
      check("top level: its instance is the wrapper object", o.getClass.getName == "p4.TopLevel$package$")
      check("top level: val topAnswer is read", w.property("topAnswer").exists(_.get(o) == 42))
      val counter = w.property("topCounter")
      check("top level: var topCounter is writable", counter.exists(_.isWritable))
      counter.foreach(_.setAny(o, 5))
      check("top level: topCounter set to 5 through the descriptor", p4.topCounter == 5)
      def call(name: String, args: Any*): Any = w.methodsNamed(name).head.invoke(o, args*)
      check("top level: twice(4) is 8", call("twice", 4) == 8)
      check("top level, F-bounded: firstOf(\"b\", \"a\") is a", call("firstOf", "b", "a") == "a")
      check("top level, a default: greet(\"Ada\") is Hello, Ada", w.methodsNamed("greet").head.invokeWith(o, Arguments.named("name" -> "Ada")) == "Hello, Ada")
      check("top level, an extension method: shout(\"hi\") is HI!", call("shout", "hi") == "HI!")
      check("top level: a private definition is not described", w.methodsNamed("hidden").isEmpty)
    }
    val wrappers = r.packageOf("p4").map(_.fullName).filter(_.endsWith("$package")).sorted
    check(s"top level: one wrapper per file of the package: ${wrappers.mkString(", ")}", wrappers == Seq("p4.TopLevel$package", "p4.TopLevelMore$package"))
    val more = r.findObject("p4.TopLevelMore$package")
    check("top level: thrice(3) through the second wrapper is 9",
      more.map(_.asInstanceOf[ObjectDescriptor[Any]]).exists(m => m.methodsNamed("thrice").head.invoke(m.instance, 3) == 9))

  // `null` for value-class parameters and properties (10.3): rejected like for a primitive, on every platform.
  private def valueClasses(): Unit =
    val s      = Reflection.of[Scales]
    val target = new Scales
    def method(name: String): Method[Scales] = s.methodsNamed(name).head
    check("value class: heavier(Grams(1), Grams(2)) is Grams(2.0)", method("heavier").invoke(target, Grams(1.0), Grams(2.0)).asInstanceOf[Grams].value == 2.0)
    check("value class: null for a Grams parameter is rejected", throwsArgumentType(method("heavier").invoke(target, null, Grams(2.0))))
    check("value class over a String: null for a Label parameter is rejected", throwsArgumentType(method("tag").invoke(target, null)))
    check("value class: tag(Label(x)) is [x]", method("tag").invoke(target, Label("x")) == "[x]")
    check("value class bound: null for G <: Grams is rejected", throwsArgumentType(method("weigh").invoke(target, null)))
    check("value class bound: weigh(Grams(3)) is 3.0", method("weigh").invoke(target, Grams(3.0)) == 3.0)
    check("an Option of a value class accepts null", method("maybe").invoke(target, null) == true)
    val last = s.property("last").get
    check("value-class property: setAny(null) is rejected", throwsArgumentType(last.setAny(target, null)))
    last.setAny(target, Grams(4.0))
    check("value-class property: set to Grams(4.0)", target.last.value == 4.0)
    val message =
      try { method("heavier").invoke(target, null, Grams(2.0)); "" }
      catch case e: ArgumentTypeException => e.getMessage
    check(s"value class: the message names the value class: $message", message.contains("value class p4.Grams does not accept null"))

  // `@unreflected` on members (9.1): left out of the descriptor.
  private def unreflectedMembers(): Unit =
    val p = Reflection.of[Partly]
    check("@unreflected: the class is described with its other members", p.property("shown").isDefined && p.methodsNamed("visible").nonEmpty)
    check("@unreflected on a constructor val: no property secret", p.property("secret").isEmpty)
    check("@unreflected on a var: no property hidden, no setter method", p.property("hidden").isEmpty && p.methodsNamed("hidden_=").isEmpty)
    check("@unreflected on a method: no method internal", p.methodsNamed("internal").isEmpty)
    check("@unreflected on a getter: no property level, its setter not a method either", p.property("level").isEmpty && p.methodsNamed("level_=").isEmpty)
    check(s"@unreflected on a secondary constructor: one constructor left: ${p.constructors.size}", p.constructors.size == 1 && p.primaryConstructor.isDefined)
    check("@unreflected: the primary constructor keeps the parameter", p.primaryConstructor.get.newInstance(1, "s").shown == 1)
    val c = Reflection.of[Closed]
    check(s"@unreflected on the primary constructor: no constructor: ${c.constructors.size}", c.constructors.isEmpty && c.primaryConstructor.isEmpty)
    check("@unreflected on the primary constructor: property n is read, with no constructor parameter",
      c.property("n").get.get(new Closed(3)) == 3 && c.property("n").get.constructorParameter.isEmpty)

  // CDI RR-23: nothing is copied from a Java-defined ancestor element (8.7, ADR-022), so the `@throws[Exception]` the
  // class-file reader puts on `AutoCloseable.close` is no annotation of `Closer.close` and reports no R102. A `@throws`
  // written in source stays a declared annotation.
  private def compilerThrows(): Unit =
    val c      = Reflection.of[Closer]
    val close  = c.methodsNamed("close").head
    val target = new Closer
    close.invoke(target)
    check("RR-23: Closer.close (an override of AutoCloseable.close) is invocable", target.closed)
    val inherited = close.annotations.map(_.annotationType.value)
    check(s"RR-23: Closer.close has no annotation copied from AutoCloseable.close: $inherited", inherited.isEmpty)
    val read = Reflection.of[Thrower].methodsNamed("read").head.declaredAnnotations.map(_.annotationType.value)
    check(s"RR-23: a @throws written in source stays declared: $read", read == Vector("scala/throws#"))

  // P8 of phase 2 (built in phase 6): an occurrence written through a secondary constructor gets that constructor's
  // defaults, not the primary constructor's.
  private def secondaryConstructorDefaults(): Unit =
    import AnnotationValue.{Floating, Integral, Str}
    def values(m: String) = Reflection.of[Weighed].methodsNamed(m).head.annotations.head.values
    val int = IntegralWidth.Int
    val a   = values("primaryDefaults")
    check(s"P8: @Weight through the primary constructor gets its defaults: $a", a == Map("grams" -> Integral(5, int), "unit" -> Str("g")))
    val b = values("secondary")
    check(s"P8: @Weight(kilos = 2.5) gets no default of the primary constructor: $b", b == Map("kilos" -> Floating(2.5, false)))
    val c = values("primaryWithout")
    check(s"P8: @Span(1, 2) has the explicit arguments only: $c", c == Map("from" -> Integral(1, int), "to" -> Integral(2, int)))
    val d = values("secondaryDefaults")
    check(s"P8: @Span(length = 3) gets the secondary constructor's default: $d", d == Map("length" -> Integral(3, int), "label" -> Str("span")))
    val spec = Reflection.of[Weighed].methodsNamed("secondaryDefaults").head.annotations.head
    check("P8: the default is not explicit", spec.isExplicit("length") && !spec.isExplicit("label"))
    // 1.1.0 (the ORM's finding): an occurrence written through a secondary constructor that generated code selects has
    // its typed instance, built by that constructor.
    val w = Reflection.of[Weighed].methodsNamed("secondary").head.annotation[Weight].map(x => s"${x.grams} ${x.unit}")
    check(s"1.1.0: @Weight(kilos = 2.5) has its typed instance through the secondary constructor: $w", w == Some("2500 kg"))
    val sp = Reflection.of[Weighed].methodsNamed("secondaryDefaults").head.annotation[Span].map(x => s"${x.from} ${x.to}")
    check(s"1.1.0: @Span(length = 3) has its typed instance through the secondary constructor: $sp", sp == Some("0 3"))

  // R113 lifted (phase 6): a trait whose higher-kinded parameter is bounded by the trait itself has a metadata class;
  // its members are invoked on an instance of a class that is not described through it.
  private def selfBoundedHigherKinded(): Unit =
    val d   = Reflection.of[Seqish[Int, Box1]]
    val box = new Box1(5)
    check(s"R113 lifted: Seqish is described, runtime class ${d.runtimeClass.getName}", d.runtimeClass.getName == "p4.Seqish")
    def read(name: String): Any = d.properties.find(_.name == name).get.get(box)
    check("R113 lifted: Seqish.size is read", read("size") == 1)
    val again = read("again")
    val shown = again match
      case b: Box1[?] => "Box1(" + b.first + ")"
      case other      => String.valueOf(other)
    check(s"R113 lifted: Seqish.again (of the higher-kinded parameter's type) is read: $shown", shown == "Box1(5)")
    check("R113 lifted: Seqish.sameSize (parameter of the higher-kinded parameter) is invoked", d.methodsNamed("sameSize").head.invoke(box, new Box1(7)) == true)
    check("R113 lifted: Seqish.first is read", d.properties.find(_.name == "first").exists(_.get(box) == 5))

  // 1.1.0, Scala EE Validation's RR-V2 (docs/v1-1/report.md): annotated types render as their underlying type, so members
  // with `List[String @A]` are invocable (R101 before) and case-class properties with them updatable (R110 before); the
  // descriptors keep the annotations.
  private def annotatedTypes(): Unit =
    def invocable(e: Executable): Boolean = e.invocability == Invocability.Invocable
    val t     = Reflection.of[Tagged]
    val ctor  = t.primaryConstructor.get
    check("RR-V2: Tagged's constructor with annotated type arguments is invocable", invocable(ctor))
    val tagged = ctor.newInstance(List("a", "b"), Map("x" -> 1), "l")
    check(s"RR-V2: Tagged constructed through its descriptor: $tagged", tagged == Tagged(List("a", "b"), Map("x" -> 1), "l"))
    val names = t.property("names").get
    check("RR-V2: Tagged.names is updatable (R110 before)", names.isUpdatable && t.property("scores").get.isUpdatable && t.property("label").get.isUpdatable)
    check("RR-V2: Tagged.names updated", names.updatedAny(tagged, List("c")) == tagged.copy(names = List("c")))
    check("RR-V2: Tagged.label updated through an annotated String", t.property("label").get.updatedAny(tagged, "m").label == "m")
    val stored = names.tpe match
      case Type.Applied(_, Seq(Type.Annotated(Type.Class(s), Seq(d)))) => s.value + " @" + d.annotationType.value + " " + d.names.mkString(",")
      case other                                                        => other.toString
    check(s"RR-V2: the model keeps the annotation on the type argument: $stored", stored == "java/lang/String# @p4/elementCheck# text")
    check(s"RR-V2: the constructor parameter's type keeps it too", ctor.parameters.head.tpe == names.tpe)

    val a      = Reflection.of[Annotations]
    val target = new Annotations
    def method(name: String): Method[Annotations] = a.methodsNamed(name).head
    val all = Seq("join", "count", "lazily", "first", "firstOf", "nested")
    val notInvocable = all.filterNot(n => invocable(method(n)))
    check(s"RR-V2: every method with annotated parameter types is invocable: not $notInvocable", notInvocable.isEmpty)
    check("RR-V2: join(List(a, b), -) is a-b", method("join").invoke(target, List("a", "b"), "-") == "a-b")
    check("RR-V2: count(x, y, z) through a repeated annotated parameter is 3", method("count").invoke(target, Seq("x", "y", "z")) == 3)
    check("RR-V2: lazily(=> 41) through an annotated by-name parameter is 42", method("lazily").invoke(target, () => 41) == 42)
    check("RR-V2: first(Array(7, 8)) of an annotated generic array takes a primitive array", method("first").invoke(target, Array(7, 8)) == 7)
    check("RR-V2: first(Array(s)) of an annotated generic array takes a reference array", method("first").invoke(target, Array("s")) == "s")
    check("RR-V2: firstOf(Array(5)) with an annotated element type", method("firstOf").invoke(target, Array(5)) == 5)
    check("RR-V2: nested annotations deep in a parameter type", method("nested").invoke(target, Map("k" -> List(Some(2), None, Some(3)))) == 5)
    val items = a.property("items").get
    check("RR-V2: the var items of an annotated type is writable", items.isWritable)
    items.setAny(target, List("i"))
    check("RR-V2: items set through its descriptor", target.items == List("i"))
