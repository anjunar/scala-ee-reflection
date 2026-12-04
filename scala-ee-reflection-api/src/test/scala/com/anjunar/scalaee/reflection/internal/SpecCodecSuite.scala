package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.*

/** Unit tests of the ABI 2 codec (docs/phase1/abi2.md). The round trip of every class the generator emits is checked
  * by the generator itself, for the fixture, the edge cases and the synthetic module; these tests cover every form of
  * the model by hand, the lexical rules, chunking, and malformed input.
  */
class SpecCodecSuite extends munit.FunSuite:

  private def c(s: String): Type                   = Type.Class(SymbolId(s))
  private def ap(t: Type, args: Type*): Type        = Type.Applied(t, args)
  private val Str                                   = c("java/lang/String#")
  private val IntT                                  = c("scala/Int#")
  private val AnyT                                  = c("scala/Any#")
  private val NothingT                              = c("scala/Nothing#")
  private val Id                                    = "com/acme/Spécial`x y`#"

  /** Every case of `Type`, nested where the case allows it. */
  private val everyType: Vector[Type] = Vector(
    Str,
    ap(c("scala/collection/immutable/Map#"), Str, ap(c("scala/Option#"), ap(c("scala/collection/immutable/List#"), Str))),
    Type.Param(SymbolId(Id), 0),
    Type.Param(SymbolId("other/Owner#m()."), 3),
    Type.Wildcard(NothingT, ap(c("java/lang/Comparable#"), Type.Param(SymbolId(Id), 0))),
    Type.union(Seq(Str, IntT, c("scala/Null#"))),
    Type.intersection(Seq(c("a/B#"), c("a/A#"))),
    Type.Singleton(SymbolId("com/acme/Obj.")),
    Type.constant(true),
    Type.constant(false),
    Type.constant(5.toByte),
    Type.constant((-7).toShort),
    Type.constant('€'),
    Type.constant(Int.MinValue),
    Type.constant(Long.MaxValue),
    Type.constant(1.5f),
    Type.constant(-0.0f),
    Type.constant(Float.NaN),
    Type.constant(Double.PositiveInfinity),
    Type.constant(1e-300),
    Type.constant(""),
    Type.constant("a b %20 \"q\" \\ ~t 日本 😀\n\t"),
    Type.Opaque(SymbolId("com/acme/ids$package.UserId#"), Seq.empty),
    Type.Opaque(SymbolId("com/acme/ids$package.Tagged#"), Seq(Str)),
    Type.Member(Type.Singleton(SymbolId("com/acme/Obj.")), "Inner"),
    Type.Lambda(Seq(TypeParameterInfo("A", Variance.Covariant, NothingT, AnyT)), ap(c("scala/collection/immutable/List#"), Type.Param(SymbolId("lambda"), 0))),
    Type.ByName(IntT),
    Type.Repeated(Str),
    Type.Annotated(
      Str,
      Seq(
        AnnotationData(
          SymbolId("a/Ann#"),
          Seq("x", "y", "z"),
          Seq(AnnotationValue.ClassRef(IntT), AnnotationValue.Arr(Seq(AnnotationValue.Str("e"))), AnnotationValue.Nested(AnnotationData(SymbolId("a/In#"), Seq.empty, Seq.empty)))
        )
      )
    ),
    Type.Unsupported("refinement synth.edge.Shape { def extra: scala.Int }")
  )

  /** Every case of `AnnotationValue`. */
  private val everyValue: Vector[AnnotationValue] = Vector(
    AnnotationValue.Bool(true),
    AnnotationValue.Integral(-128, IntegralWidth.Byte),
    AnnotationValue.Integral(32767, IntegralWidth.Short),
    AnnotationValue.Integral(65535, IntegralWidth.Char),
    AnnotationValue.Integral(Int.MinValue, IntegralWidth.Int),
    AnnotationValue.Integral(Long.MinValue, IntegralWidth.Long),
    AnnotationValue.Floating(0.10000000149011612, true),
    AnnotationValue.Floating(Double.NegativeInfinity, false),
    AnnotationValue.Str(""),
    AnnotationValue.Str("%"),
    AnnotationValue.Str("~leading and \"quoted\""),
    AnnotationValue.ClassRef(ap(c("scala/Array#"), Str)),
    AnnotationValue.EnumCase(SymbolId("com/acme/Color#"), "Red"),
    AnnotationValue.Arr(Seq(AnnotationValue.Arr(Seq.empty), AnnotationValue.Str("x"))),
    AnnotationValue.Nested(AnnotationData(SymbolId("com/acme/Inner#"), Seq("v"), Seq(AnnotationValue.Integral(1, IntegralWidth.Int)))),
    AnnotationValue.Unevaluated("synth.edge.Limits.computed")
  )

  private def ann(tpe: String, instance: Int, values: Seq[AnnotationValue]): AnnotationSpec =
    AnnotationSpec(tpe, values.indices.map(i => "arg" + i), values, instance)

  private def param(name: String, tpe: Type, cls: Int, as: AnnotationSpec*): ParameterSpec = ParameterSpec(name, tpe, cls, as)

  /** A specification that uses every record, every type and every value, relative and absolute symbols. */
  private val rich: ClassSpec = SpecCodec.derivedStorage(ClassSpec(
    id = Id,
    fullName = "com.acme.Spécial`x y`",
    binaryName = "com.acme.Spécial$x$y",
    kind = ClassKind.Class,
    runtimeClass = 0,
    typeParameters = Seq(
      TypeParameterSpec("A", Variance.Invariant, NothingT, AnyT),
      TypeParameterSpec("B", Variance.Covariant, NothingT, ap(c("java/lang/Comparable#"), Type.Param(SymbolId(Id), 1))),
      TypeParameterSpec("C", Variance.Contravariant, Str, AnyT)
    ),
    parents = Seq(c("java/lang/Object#"), ap(c("a/Repo#"), Type.Param(SymbolId(Id), 0))),
    baseTypes = everyType,
    annotations = Seq(ann("a/Tag#", 0, everyValue), ann("a/Other#", -1, Seq.empty)),
    constructors = Seq(
      ConstructorSpec(Id + "`<init>`().", 0, true, Seq(ParameterClause(ClauseKind.Plain, Seq(param("a", Str, 1), param("b", IntT, 2)))), Seq(ann("a/Ann#", 1, Seq.empty))),
      ConstructorSpec(
        Id + "`<init>`(+1).",
        -1,
        false,
        Seq(
          ParameterClause(ClauseKind.Plain, Seq.empty),
          ParameterClause(ClauseKind.Using, Seq(param("ctx", Str, 1, ann("a/P#", 2, Seq(AnnotationValue.Str("p")))))),
          ParameterClause(ClauseKind.Implicit, Seq(param("ev", IntT, 2)))
        ),
        Seq.empty,
        Some("abstract class")
      )
    ),
    properties = Seq(
      PropertySpec(Id + "a.", "a", PropertyKind.Val, Str, 1, 0, -1, Seq.empty),
      PropertySpec(Id + "b.", "b", PropertyKind.Var, IntT, 2, 1, 1, Seq(ann("a/Prop#", 3, Seq(AnnotationValue.Bool(false))))),
      PropertySpec(Id + "c.", "c", PropertyKind.Def, everyType(1), 3, 2, -1, Seq.empty),
      PropertySpec(Id + "d.", "d", PropertyKind.LazyVal, IntT, 2, 3, -1, Seq.empty),
      PropertySpec("other/Trait#e.", "e", PropertyKind.Def, IntT, 2, 4, 4, Seq.empty)
    ),
    methods = Seq(
      MethodSpec(Id + "greet().", "greet", 0, Seq.empty, Seq(ParameterClause(ClauseKind.Plain, Seq(param("p", Str, 1)))), Str, Seq.empty),
      MethodSpec(
        Id + "pick().",
        "pick",
        1,
        Seq(TypeParameterSpec("X", Variance.Invariant, NothingT, AnyT)),
        Seq(ParameterClause(ClauseKind.Plain, Seq(param("xs", ap(c("scala/collection/immutable/List#"), Type.Param(SymbolId(Id + "pick()."), 0)), 4), param("i", IntT, 2)))),
        ap(c("scala/Option#"), Type.Param(SymbolId(Id + "pick()."), 0)),
        Seq(ann("a/M#", -1, Seq(AnnotationValue.Unevaluated("x + 1"))))
      ),
      MethodSpec(Id + "lazily().", "lazily", -1, Seq.empty, Seq(ParameterClause(ClauseKind.Plain, Seq(param("x", Type.ByName(IntT), 2)))), IntT, Seq.empty, Some("by-name parameter x: 100% ~closure, \"quoted\"")),
      MethodSpec(Id + "varargs().", "varargs", 3, Seq.empty, Seq(ParameterClause(ClauseKind.Plain, Seq(param("xs", Type.Repeated(Str), 5)))), IntT, Seq.empty),
      MethodSpec(Id + "noArgs().", "noArgs", 4, Seq.empty, Seq(ParameterClause(ClauseKind.Plain, Seq.empty)), Type.Class(SymbolId("scala/Unit#")), Seq.empty),
      MethodSpec(Id + "tparamOnly().", "tparamOnly", 5, Seq(TypeParameterSpec("T", Variance.Invariant, NothingT, Str)), Seq.empty, Str, Seq.empty),
      MethodSpec(Id + "`odd name ~%`().", "odd name ~%", 6, Seq.empty, Seq.empty, Str, Seq.empty)
    )
  ))

  private val objectSpec: ClassSpec = ClassSpec(
    "com/acme/Obj.", "com.acme.Obj", "com.acme.Obj$", ClassKind.Object, 0, Seq.empty, Seq(c("java/lang/Object#")),
    Seq(Type.Singleton(SymbolId("com/acme/Obj.")), c("java/lang/Object#")), Seq.empty, Seq.empty, Seq.empty, Seq.empty
  )

  private val ClassCount = 6

  private def decode(text: String, classCount: Int = ClassCount): ClassSpec =
    SpecCodec.decodeClass(Array(text), new TypeFactory, classCount, "test")

  private def malformed(text: String, fragment: String = ""): MetadataAbiException =
    val e = intercept[MetadataAbiException](decode(text))
    assert(e.getMessage.contains(fragment), "message '" + e.getMessage + "' should contain '" + fragment + "'")
    e

  test("round trip: decoding an encoded specification gives an equal model, for every form of the model") {
    for spec <- Seq(rich, objectSpec) do
      val text = SpecCodec.encodeClass(spec)
      assertEquals(decode(text), spec)
  }

  test("every type and every annotation value round-trips on its own") {
    everyType.zipWithIndex.foreach { (t, i) =>
      val spec = objectSpec.copy(parents = Seq(t))
      assertEquals(decode(SpecCodec.encodeClass(spec)), spec, "type " + i + ": " + t)
    }
    everyValue.zipWithIndex.foreach { (v, i) =>
      val spec = objectSpec.copy(annotations = Seq(ann("a/A#", 0, Seq(v))))
      assertEquals(decode(SpecCodec.encodeClass(spec)), spec, "value " + i + ": " + v)
    }
  }

  test("the text is deterministic, ASCII only, begins with the header and ends with the end record") {
    val text = SpecCodec.encodeClass(rich)
    assertEquals(SpecCodec.encodeClass(rich), text)
    assertEquals(SpecCodec.encodeClass(decode(text)), text)
    assert(text.startsWith(SpecCodec.ClassHeader + "\n"))
    assert(text.forall(ch => ch == '\n' || (ch >= ' ' && ch <= '~')), "non-ASCII character in " + text)
    assert(!text.contains("  ") && !text.contains(" \n"), "empty field")
    assert(text.linesIterator.toVector.last.matches("z [0-9A-F]{8}"))
    // Relative symbols: the members of the class are written relative to its id.
    assert(text.contains("\nk ~`<init>`(). 0 1\n"), text)
    assert(text.contains("\nv other/Trait#e. e Def "), "a symbol of another class stays absolute")
  }

  test("interning: types of two decodes are the same instances when the factory interns") {
    val table = new java.util.HashMap[Type, Type]()
    val interning = new TypeFactory:
      override def intern(t: Type): Type = { val p = table.putIfAbsent(t, t); if p == null then t else p }
    val text = SpecCodec.encodeClass(rich)
    val a    = SpecCodec.decodeClass(Array(text), interning, ClassCount, "a")
    val b    = SpecCodec.decodeClass(Array(text), interning, ClassCount, "b")
    assertEquals(a, rich)
    assert(a.baseTypes.zip(b.baseTypes).forall((x, y) => x eq y))
  }

  test("chunks split after line ends, stay within the limit, and decode to the same model") {
    val text = SpecCodec.encodeClass(rich)
    val longest = text.linesWithSeparators.map(_.length).max
    for limit <- Seq(longest, longest + 1, 100.max(longest), 1000, SpecCodec.MaxChunk) do
      val chunks = SpecCodec.chunks(text, limit)
      assertEquals(chunks.mkString, text)
      assert(chunks.forall(ch => ch.length <= limit && ch.endsWith("\n")), "limit " + limit)
      assertEquals(SpecCodec.decodeClass(chunks.toArray, new TypeFactory, ClassCount, "chunks"), rich)
    intercept[IllegalArgumentException](SpecCodec.chunks(text, longest - 1))
    intercept[IllegalArgumentException](SpecCodec.chunks(text, SpecCodec.MaxChunk + 1))
  }

  test("module index: round trip, symbol table, chunks") {
    val entries = Vector(
      IndexEntry("a/A#", "a.A", "a.A", ClassKind.Class, Seq("a/Tag#", "a/Tag#"), Seq("java/lang/Object#", "scala/Any#")),
      IndexEntry("a/B.", "a.B", "a.B$", ClassKind.Object, Seq.empty, Seq.empty),
      IndexEntry("a/C#", "a.C", "a.C", ClassKind.Trait, Seq.empty, Seq("a/A#", "java/lang/Object#")),
      IndexEntry("a/%D é#", "a.%D é", "a.%D é", ClassKind.Enum, Seq("a/Tag#"), Seq("a/A#"))
    )
    val text = SpecCodec.encodeIndex(entries)
    assertEquals(SpecCodec.decodeIndex(Array(text), "test"), entries)
    assert(text.startsWith(SpecCodec.IndexHeader + "\n"))
    assertEquals(text.linesIterator.count(_.startsWith("s ")), 7, text)
    val longest = text.linesWithSeparators.map(_.length).max
    val chunks  = SpecCodec.chunks(text, longest)
    assert(chunks.size > 3)
    assertEquals(SpecCodec.decodeIndex(chunks.toArray, "test"), entries)
    assertEquals(SpecCodec.decodeIndex(Array(SpecCodec.encodeIndex(Vector.empty)), "test"), Vector.empty)
  }

  test("malformed: every truncation fails") {
    val text = SpecCodec.encodeClass(rich)
    (0 until text.length).foreach(n => malformed(text.substring(0, n)))
  }

  test("malformed: every single changed character fails") {
    val text = SpecCodec.encodeClass(rich)
    var checked = 0
    (0 until text.length).foreach { i =>
      for replacement <- Seq('0', 'a', ' ', '\n', '~', 'z') if replacement != text.charAt(i) do
        malformed(text.substring(0, i) + replacement + text.substring(i + 1))
        checked += 1
    }
    assert(checked > 5 * text.length)
  }

  test("malformed: lost, duplicated and reordered chunks fail") {
    val text   = SpecCodec.encodeClass(rich)
    val chunks = SpecCodec.chunks(text, text.linesWithSeparators.map(_.length).max)
    assert(chunks.size > 3)
    intercept[MetadataAbiException](SpecCodec.decodeClass(chunks.patch(1, Nil, 1).toArray, new TypeFactory, ClassCount, "lost"))
    intercept[MetadataAbiException](SpecCodec.decodeClass((chunks.take(2) ++ chunks.drop(1)).toArray, new TypeFactory, ClassCount, "duplicated"))
    intercept[MetadataAbiException](SpecCodec.decodeClass((chunks(1) +: chunks(0) +: chunks.drop(2)).toArray, new TypeFactory, ClassCount, "reordered"))
    intercept[MetadataAbiException](SpecCodec.decodeClass(Array.empty[String], new TypeFactory, ClassCount, "none"))
  }

  test("malformed: another format version is named in the error") {
    val text = SpecCodec.encodeClass(objectSpec).replace(SpecCodec.ClassHeader, "anjunar-spec 4")
    val e    = malformed(text, "anjunar-spec 4")
    assert(e.getMessage.contains("this runtime reads 'anjunar-spec 2' and 'anjunar-spec 3'"), e.getMessage)
    malformed(SpecCodec.encodeIndex(Vector.empty), "header 'anjunar-index 2', this runtime reads 'anjunar-spec 2'")
    malformed("garbage\n", "missing header 'anjunar-spec 2'")
  }

  test("malformed: well-sealed texts with structural errors fail with the line and the problem") {
    val good = SpecCodec.encodeClass(objectSpec)
    val body = good.substring(0, good.lastIndexOf("z "))
    def broken(edit: String => String, fragment: String): Unit = malformed(SpecCodec.seal(edit(body)), fragment)
    broken(_.replace("\np 0\n", "\np 9\n"), "type 9 is not defined")
    broken(_.replace("c com/acme/Obj.", "c com/acme/Obj. extra"), "unknown class kind")
    broken(_.replace("Object 0\n", "Object 7\n"), "class token 7 is outside")
    broken(_.replace("\nb ", "\nq "), "expected record 'b'")
    broken(_ + "k ~`<init>`(). 0 1\nv ~a. a Val 0 0 0 -\nk ~`<init>`(+1). 0 1\n", "constructor after properties or methods")
    broken(_ + "m ~f(). f 0 0\nv ~a. a Val 0 0 0 -\n", "property after methods")
    broken(_ + "w something\n", "unexpected record 'w'")
    broken(_ + "m ~f(). f 0 0\nq x 0 0\n", "parameter or annotation outside a clause")
    broken(_ + "m ~f(). f 0  0\n", "empty field")
    broken(_ + "m ~f(). f -1 0\n", "is not a number")
    broken(_ + "m ~f(). f 0 0 extra\n", "unexpected field")
    broken(_ + "m ~f(). f 0 0\nl q\n", "clause kind must be p, u or i")
    broken(_ + "a a/A# 0 name\n", "annotation argument without value")
    broken(_ + "a a/A# 0 name w 1\n", "unknown annotation value tag")
    broken(_ + "a a/A# 0 name s \"q\"\n", "must be escaped")
    broken(_ + "a a/A# 0 name s %4\n", "incomplete escape")
    broken(_ + "a a/A# 0 name s %GG\n", "invalid escape")
    broken(_ + "a a/A# 0 name s ~x\n", "unescaped '~'")
    broken(_ + "C java/lang/Object#\n", "unexpected record 'C'")
    broken(_.replace("Object 0\n", "Object 0\nC x/X#\nA 0\n"), "applied type without arguments")
    broken(_.replace("Object 0\n", "Object 0\nA 0\n"), "type 0 is not defined before its use")
    broken(_.replace("Object 0\n", "Object 0\nK i 1x\n"), "not an integral number")
    broken(_.replace("Object 0\n", "Object 0\nK b 300\n"), "out of range")
    broken(_.replace("Object 0\n", "Object 0\nK d 1d\n"), "not a floating-point number")
    broken(_.replace("Object 0\n", "Object 0\nPP x 0\n"), "a tag is one character")
    // An extension record is skipped.
    assertEquals(decode(SpecCodec.seal(body + "x anything at all\n")), objectSpec)
  }

  test("format 3 (phase 4): a lambda's parameters as D records, the header 3 exactly where a D record is written") {
    // [+X, Y <: X] =>> Either[X, [Z] =>> Map[Y, Z]]: Bound(0, i) in the outer lambda, Bound(1, 1) from inside the inner one.
    val inner  = Type.Lambda(Seq(TypeParameterInfo("Z", Variance.Invariant, NothingT, AnyT)), ap(c("scala/collection/immutable/Map#"), Type.Bound(1, 1), Type.Bound(0, 0)))
    val lambda = Type.Lambda(
      Seq(TypeParameterInfo("X", Variance.Covariant, NothingT, AnyT), TypeParameterInfo("Y", Variance.Invariant, NothingT, Type.Bound(0, 0))),
      ap(c("scala/util/Either#"), Type.Bound(0, 0), inner)
    )
    val spec = objectSpec.copy(parents = Seq(ap(c("a/HK#"), lambda)))
    val text = SpecCodec.encodeClass(spec)
    assert(text.startsWith(SpecCodec.LambdaClassHeader + "\n"), text)
    assert(text.contains("\nD 0 0\n") && text.contains("\nD 1 1\n"), text)
    assertEquals(decode(text), spec)
    // Parameter names survive the round trip although they are not part of equality.
    decode(text).parents.head match
      case Type.Applied(_, Seq(Type.Lambda(ps, _))) => assertEquals(ps.map(_.name), Seq("X", "Y"))
      case other                                    => fail("not a lambda: " + other)
    // A lambda without references to its parameters, and every specification without a lambda, stay format 2.
    val constant = Type.Lambda(Seq(TypeParameterInfo("_$1", Variance.Invariant, NothingT, AnyT)), ap(c("scala/collection/Iterable#"), Type.unbounded))
    assert(SpecCodec.encodeClass(objectSpec.copy(parents = Seq(constant))).startsWith(SpecCodec.ClassHeader + "\n"))
    assert(SpecCodec.encodeClass(rich).startsWith(SpecCodec.ClassHeader + "\n"))
    // A D record under the header of format 2 is refused.
    val body = text.substring(0, text.lastIndexOf("z ")).replace(SpecCodec.LambdaClassHeader, SpecCodec.ClassHeader)
    malformed(SpecCodec.seal(body), "type record 'D' (a type lambda's parameter) needs format 3")
  }

  test("type lambdas (phase 4): names are not part of equality; show names the bound parameters; substitution reduces") {
    val a = Type.Lambda(Seq(TypeParameterInfo("A", Variance.Covariant, NothingT, AnyT)), ap(c("scala/util/Either#"), Str, Type.Bound(0, 0)))
    val b = Type.Lambda(Seq(TypeParameterInfo("B", Variance.Covariant, NothingT, AnyT)), ap(c("scala/util/Either#"), Str, Type.Bound(0, 0)))
    val v = Type.Lambda(Seq(TypeParameterInfo("A", Variance.Invariant, NothingT, AnyT)), ap(c("scala/util/Either#"), Str, Type.Bound(0, 0)))
    assertEquals(a, b)
    assertEquals(a.hashCode, b.hashCode)
    assertNotEquals(a, v, "the variance is part of equality")
    assertEquals(Type.canonicalKey(a), Type.canonicalKey(b))
    assertEquals(a.show, "[+A] =>> Either[String, A]")
    // F[Int] with F := [A] =>> Either[String, A] is Either[String, Int] (6.6 rule 4).
    val f: Type.Param = Type.Param(SymbolId("a/HK#"), 0)
    assertEquals(ap(f, IntT).substitute(SymbolId("a/HK#"), Seq(a)), ap(c("scala/util/Either#"), Str, IntT))
    assertEquals(ap(f, IntT).substitute(Map(f -> a)), ap(c("scala/util/Either#"), Str, IntT))
    // Reducing the outer lambda of a nested one: the inner body's reference to it becomes the argument, and a type
    // argument that is itself a lambda keeps its own Bounds.
    val nested = Type.Lambda(Seq(TypeParameterInfo("X", Variance.Invariant, NothingT, AnyT)),
      Type.Lambda(Seq(TypeParameterInfo("Y", Variance.Invariant, NothingT, AnyT)), ap(c("scala/collection/immutable/Map#"), Type.Bound(1, 0), Type.Bound(0, 0))))
    val g: Type.Param = Type.Param(SymbolId("a/G#"), 0)
    assertEquals(ap(g, a).substitute(Map(g -> nested)),
      Type.Lambda(Seq(TypeParameterInfo("Y", Variance.Invariant, NothingT, AnyT)), ap(c("scala/collection/immutable/Map#"), a, Type.Bound(0, 0))))
    assertEquals(nested.show, "[X] =>> [Y] =>> Map[X, Y]")
  }

  test("malformed index: undefined symbols, symbols after entries, wrong annotation count") {
    val text = SpecCodec.encodeIndex(Vector(IndexEntry("a/A#", "a.A", "a.A", ClassKind.Class, Seq("a/T#"), Seq("a/B#"))))
    val body = text.substring(0, text.lastIndexOf("z "))
    def broken(edit: String => String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeIndex(Array(SpecCodec.seal(edit(body))), "idx"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    broken(_.replace(" 1 1 2\n", " 1 7 2\n"), "symbol 7 is not defined")
    broken(_ + "s late/Symbol#\n", "symbol after the first entry")
    broken(_.replace(" 1 1 2\n", " 3 1 2\n"), "expected 3 annotation symbols")
    broken(_.replace("e Class", "e Klass"), "unknown class kind")
    intercept[MetadataAbiException](SpecCodec.decodeIndex(Array(text.dropRight(3)), "truncated"))
  }

  test("a member that is not invocable carries its reason; the writer and the reader enforce index -1 exactly with a reason") {
    val text = SpecCodec.encodeClass(rich)
    assert(text.contains(" - 0 abstract%20class\n"), text)
    assertEquals(decode(text).methods.find(_.name == "lazily").flatMap(_.notInvocable), Some("by-name parameter x: 100% ~closure, \"quoted\""))
    val m = rich.methods.head
    intercept[IllegalArgumentException](SpecCodec.encodeClass(objectSpec.copy(methods = Seq(m.copy(index = -1)))))
    intercept[IllegalArgumentException](SpecCodec.encodeClass(objectSpec.copy(methods = Seq(m.copy(notInvocable = Some("why"))))))
    intercept[IllegalArgumentException](SpecCodec.encodeClass(objectSpec.copy(methods = Seq(m.copy(index = -1, notInvocable = Some(""))))))
    val good = SpecCodec.encodeClass(objectSpec)
    val body = good.substring(0, good.lastIndexOf("z "))
    malformed(SpecCodec.seal(body + "m ~f(). f - 0\n"), "needs the reason")
    malformed(SpecCodec.seal(body + "m ~f(). f 0 0 why\n"), "unexpected field")
    malformed(SpecCodec.seal(body + "k ~`<init>`(). - 1 %\n"), "empty reason")
  }

  test("toString writes a constant's value by its kind and every other case as a case class (registry dumps on Scala.js)") {
    // docs/platforms/scalajs-core.md, milestone 4: the registry dump prints types with toString; Scala.js prints the boxed
    // 1.0 as 1, so the text of a Float or Double keeps its .0 by the kind. On the JVM the texts are the case-class ones.
    val constants = Vector(Type.constant(1), Type.constant(1.toByte), Type.constant(1L), Type.constant(1.0), Type.constant(1.0f),
      Type.constant('a'), Type.constant(2.5), Type.constant(Double.NaN), Type.constant(1e21), Type.constant("1"), Type.constant(true))
    assertEquals(constants.map(_.toString), Vector("Constant(1,Int)", "Constant(1,Byte)", "Constant(1,Long)", "Constant(1.0,Double)",
      "Constant(1.0,Float)", "Constant(a,Char)", "Constant(2.5,Double)", "Constant(NaN,Double)", "Constant(1.0E21,Double)",
      "Constant(1,String)", "Constant(true,Boolean)"))
    // A malformed constant (a value not boxed as its kind's class) does not fail.
    assertEquals(Type.Constant(1, ConstantKind.Double).toString, "Constant(1.0,Double)")
    val nested = Type.Applied(Type.Class(SymbolId("scala/Option#")), Type.seq(Type.constant(1.0), Type.Param(SymbolId("p/C#"), 0)))
    assertEquals(nested.toString, "Applied(Class(scala/Option#),ArraySeq(Constant(1.0,Double), Param(p/C#,0)))")
  }

  test("constant types carry their kind: equality, interning, show and the codec tag follow the kind, not the boxed value") {
    // The seven constants of probe P14 of docs/platforms/spike.md. On the JVM their boxes already differ; the kind makes
    // the difference independent of boxing, which Scala.js does not keep for numbers.
    val seven = Vector(Type.constant(1), Type.constant(1.toByte), Type.constant(1L), Type.constant(1.0), Type.constant(1.0f), Type.constant('a'), Type.constant(2.5))
    assertEquals(seven.map(_.show), Vector("1", "1", "1L", "1.0", "1.0f", "'a'", "2.5"))
    assertEquals(seven.map { case Type.Constant(_, k) => k; case other => fail("not a constant: " + other) },
      Vector(ConstantKind.Int, ConstantKind.Byte, ConstantKind.Long, ConstantKind.Double, ConstantKind.Float, ConstantKind.Char, ConstantKind.Double))
    assertEquals(seven.distinct.size, 7)
    // The canonical order (6.6 rule 3) is total over kinds; the keys of draft 0.7 stay for every kind with literal syntax.
    assertEquals(seven.map(Type.canonicalKey), Vector("const:1", "const:1:byte", "const:1L", "const:1.0", "const:1.0f", "const:'a'", "const:2.5"))
    // The same value with another kind is another type, even where the values compare equal.
    assertNotEquals(Type.Constant(1, ConstantKind.Int), Type.Constant(1, ConstantKind.Short))
    assertEquals(Type.Constant(1, ConstantKind.Int), Type.constant(1))
    // P18: the encoder's type table keeps all seven, each with its kind's tag.
    val text = SpecCodec.encodeClass(objectSpec.copy(parents = seven))
    val records = text.linesIterator.filter(_.startsWith("K ")).toVector
    assertEquals(records, Vector("K i 1", "K b 1", "K j 1", "K d 1.0", "K f 1.0", "K c 97", "K d 2.5"))
    // P19, P20b: decoded with their kinds, and interned as seven instances.
    val table = new java.util.HashMap[Type, Type]()
    val interning = new TypeFactory:
      override def intern(t: Type): Type = { val p = table.putIfAbsent(t, t); if p == null then t else p }
    val decoded = SpecCodec.decodeClass(Array(text), interning, ClassCount, "kinds").parents
    assertEquals(decoded, seven)
    assertEquals(decoded.map(_.show), seven.map(_.show))
    assertEquals(table.keySet.toArray.count(_.isInstanceOf[Type.Constant]), 7)
    // On the JVM a value boxed as another kind's class is refused where it is used, not silently reinterpreted.
    intercept[ClassCastException](Type.Constant(1, ConstantKind.Long).show)
    intercept[ClassCastException](SpecCodec.encodeClass(objectSpec.copy(parents = Seq(Type.Constant(1, ConstantKind.Double)))))
  }

  test("type information (phase 4): every kind of declaration round-trips in one document; order, header and modifiers are checked") {
    val po   = SymbolId("scala/math/PartialOrdering#")
    val t    = Type.Param(po, 0)
    val tp   = TypeParameterInfo("T", Variance.Invariant, NothingT, AnyT)
    val pair = SymbolId("p/Aliases.Pair#")
    val tag  = SymbolId("p/Ids.Tagged#")
    val lam  = Type.Lambda(Seq(TypeParameterInfo("X", Variance.Covariant, NothingT, AnyT)), ap(c("scala/util/Either#"), Str, Type.Bound(0, 0)))
    val infos = Vector(
      TypeInfo.AliasInfo(pair, Seq(TypeParameterInfo("A", Variance.Invariant, NothingT, AnyT)), ap(c("scala/Tuple2#"), Type.Param(pair, 0), Type.Param(pair, 0))),
      TypeInfo.OpaqueInfo(tag, Seq(TypeParameterInfo("A", Variance.Covariant, NothingT, AnyT)), Type.Param(tag, 0), Type.Param(tag, 0)),
      TypeInfo.ValueInfo(SymbolId("p/Level.Low."), c("p/Level#")),
      new TypeInfo.ClassInfo(SymbolId("p/W#"), ClassKind.Class, TypeInfoLevel.Skeleton, Nil, Seq(ap(c("p/Box#"), lam)), Seq(c("p/W#"), ap(c("p/Box#"), lam), AnyT),
        Modifiers.of(isAbstract = true, isFinal = false, isSealed = true, isCase = false, isOpen = false, isValueClass = false)),
      new TypeInfo.ClassInfo(po, ClassKind.Trait, TypeInfoLevel.Skeleton, Seq(tp), Nil, Seq(ap(c(po.value), t), ap(c("scala/math/Equiv#"), t), AnyT), Modifiers.Empty)
    )
    val text = SpecCodec.encodeTypes(infos)
    assert(text.startsWith("anjunar-types 1\n"), text)
    assertEquals(SpecCodec.decodeTypes(SpecCodec.chunks(text, 64).toArray, new TypeFactory, "test"), infos)
    // A type table shared by all declarations: Any once.
    assertEquals(text.linesIterator.count(_ == "C scala/Any#"), 1)
    // Only skeletons, each symbol once, in SymbolId order.
    val trait4 = infos(4).asInstanceOf[TypeInfo.ClassInfo]
    intercept[IllegalArgumentException](SpecCodec.encodeTypes(Seq(
      new TypeInfo.ClassInfo(trait4.symbol, trait4.kind, TypeInfoLevel.Full, trait4.typeParameters, trait4.parents, trait4.baseTypes, trait4.modifiers))))
    intercept[IllegalArgumentException](SpecCodec.encodeTypes(infos.reverse))
    intercept[IllegalArgumentException](SpecCodec.encodeTypes(Seq(infos(1), infos(1))))
    // The reader checks the order too, and rejects unknown records (other than x) and another header.
    val two = SpecCodec.seal("anjunar-types 1\nC p/Level#\nv p/b. 0\nv p/a. 0\n")
    assert(intercept[MetadataAbiException](SpecCodec.decodeTypes(Array(two), new TypeFactory, "t")).getMessage.contains("out of SymbolId order"))
    val unknown = SpecCodec.seal("anjunar-types 1\nC p/Level#\nq p/a. 0\n")
    assert(intercept[MetadataAbiException](SpecCodec.decodeTypes(Array(unknown), new TypeFactory, "t")).getMessage.contains("unknown record 'q'"))
    // 1.0 (review finding F2): a modifier word and an x record of a later release are ignored.
    val modifier = SpecCodec.seal("anjunar-types 1\nC p/A#\nc p/A# Class\nb 0\nm lazy final\nx later 0\nv p/b. 0\n")
    val read     = SpecCodec.decodeTypes(Array(modifier), new TypeFactory, "t")
    assertEquals(read.map(_.symbol), Vector(SymbolId("p/A#"), SymbolId("p/b.")))
    assertEquals(read.head.asInstanceOf[TypeInfo.ClassInfo].modifiers, Modifiers.of(false, true, false, false, false, false))
    assert(intercept[MetadataAbiException](SpecCodec.decodeTypes(Array(SpecCodec.seal("anjunar-types 2\n")), new TypeFactory, "t")).getMessage.contains("anjunar-types 1"))
  }
