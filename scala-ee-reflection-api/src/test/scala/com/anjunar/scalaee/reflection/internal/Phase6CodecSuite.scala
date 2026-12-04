package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.*

/** The extension records of phase 6 (docs/phase6/types.md): `x N`, the parameters and properties whose value class
  * rejects `null` (10.3), and `x K`, the constructor an annotation occurrence calls when it is not the primary one (8.1;
  * P8 of phase 2). Both are additive under format 2 and ABI 4.
  */
class Phase6CodecSuite extends munit.FunSuite:

  private val Id      = "com/acme/Scale#"
  private val Grams   = Type.Class(SymbolId("com/acme/Grams#"))
  private val IntT    = Type.Class(SymbolId("scala/Int#"))
  private val Nothing = Type.Class(SymbolId("scala/Nothing#"))
  private val AnyT    = Type.Class(SymbolId("scala/Any#"))
  private val Second  = "com/acme/Weight#`<init>`(+1)."

  private def weight(instance: Int, constructor: String = "") =
    AnnotationSpec("com/acme/Weight#", Seq("kilos"), Seq(AnnotationValue.Floating(2.0, false)), instance, constructor = constructor)

  /** `class Scale(@Weight g: Grams, n: Int)` with `var last: Grams`, `def weigh[@Weight T](@Weight g: Grams, n: Int)` and
    * a copy of `@Weight` on `weigh` from a base class; the instances numbered in the documented order.
    */
  private val spec: ClassSpec = SpecCodec.derivedStorage(ClassSpec(
    id = Id,
    fullName = "com.acme.Scale",
    binaryName = "com.acme.Scale",
    kind = ClassKind.Class,
    runtimeClass = 0,
    typeParameters = Nil,
    parents = Seq(Type.Class(SymbolId("java/lang/Object#"))),
    baseTypes = Seq(Type.Class(SymbolId(Id))),
    annotations = Seq(weight(0)),
    constructors = Seq(ConstructorSpec(Id + "`<init>`().", 0, true,
      Seq(ParameterClause(ClauseKind.Plain, Seq(
        ParameterSpec("g", Grams, 1, Seq(weight(1, Second)), rejectsNull = true),
        ParameterSpec("n", IntT, 2, Nil)
      ))), Nil)),
    properties = Seq(PropertySpec(Id + "last.", "last", PropertyKind.Var, Grams, 1, 0, 0, Nil, rejectsNull = true)),
    methods = Seq(MethodSpec(Id + "weigh().", "weigh", 0,
      Seq(TypeParameterSpec("T", Variance.Invariant, Nothing, AnyT, Seq(weight(4, Second).copy(site = AnnotationSite.TypeParameter)))),
      Seq(ParameterClause(ClauseKind.Plain, Seq(
        ParameterSpec("n", IntT, 2, Nil),
        ParameterSpec("g", Grams, 1, Seq(weight(2)), rejectsNull = true)
      ))),
      IntT, Nil, copiedAnnotations = Seq(weight(3, Second).copy(source = "com/acme/Base#weigh().")), overrides = Seq("com/acme/Base#weigh().")))
  ))

  private def decode(text: String): ClassSpec = SpecCodec.decodeClass(Array(text), new TypeFactory, 3, "test")

  private def lines(text: String, prefix: String): Vector[String] =
    text.linesIterator.filter(l => l == prefix || l.startsWith(prefix + " ")).toVector

  private def without(text: String, prefix: String): String =
    SpecCodec.seal(text.linesWithSeparators.filterNot(l => l.startsWith("z ") || l.startsWith(prefix + " ") || l == prefix + "\n").mkString)

  private def failsWith(text: String, fragment: String): Unit =
    val e = intercept[MetadataAbiException](decode(SpecCodec.seal(text)))
    assert(e.getMessage.contains(fragment), e.getMessage)

  test("x N: value-class parameters and properties round-trip; a reader without the records sees none") {
    val text = SpecCodec.encodeClass(spec)
    assertEquals(decode(text), spec)
    assertEquals(lines(text, "x N"), Vector("x N 0", "x N", "x N 1"))
    val stripped = decode(without(text, "x N"))
    assert(stripped.constructors.head.parameters.forall(!_.rejectsNull))
    assert(!stripped.properties.head.rejectsNull)
    assert(stripped.methods.head.parameters.forall(!_.rejectsNull))
  }

  test("x K: one record names the occurrences that call a secondary constructor, by their position in the instance order") {
    val text = SpecCodec.encodeClass(spec)
    // Positions: the class annotation 0, the constructor parameter's 1, the method parameter's 2, the copy 3, the method
    // type parameter's 4: the instance numbers, since every occurrence here has an instance.
    assertEquals(lines(text, "x K"), Vector("x K 1 ~`<init>`(+1). 3 ~`<init>`(+1). 4 ~`<init>`(+1).".replace("~", "com/acme/Weight#")))
    val back = decode(text)
    assertEquals(back, spec)
    assertEquals(back.constructors.head.parameters.head.annotations.head.constructor, Second)
    assertEquals(back.methods.head.copiedAnnotations.head.constructor, Second)
    assertEquals(back.methods.head.typeParameters.head.annotations.head.constructor, Second)
    assertEquals(back.annotations.head.constructor, "")
    val stripped = decode(without(text, "x K"))
    var all = Vector.empty[String]
    SpecCodec.mapAnnotationOccurrences(stripped) { (a, _) => all :+= a.constructor; a }
    assertEquals(all, Vector("", "", "", "", ""))
  }

  test("the occurrence order of x K is the order of the instance numbers") {
    var pairs = Vector.empty[(Int, Int)]
    SpecCodec.mapAnnotationOccurrences(spec) { (a, n) => pairs :+= (a.instance -> n); a }
    assertEquals(pairs, (0 until 5).map(i => i -> i).toVector)
  }

  test("a class whose occurrences call primary constructors only has no x K record") {
    val plain = SpecCodec.mapAnnotationOccurrences(spec)((a, _) => a.copy(constructor = ""))
    assertEquals(lines(SpecCodec.encodeClass(plain), "x K"), Vector.empty)
  }

  test("x K: misplaced positions fail with the problem") {
    val header = SpecCodec.ClassHeader + "\nc com/acme/C# com.acme.C com.acme.C Class 0\nC ~\np\nb 0\na a/T# -\n"
    failsWith(header + "x K 1 a/T#`<init>`(+1).\n", "called constructor for annotation 1 of 1")
    failsWith(header + "x K 0 a/T#`<init>`(+1). 0 a/T#`<init>`(+1).\n", "must ascend")
    failsWith(header + "x K\n", "an empty list of called constructors")
    failsWith(header + "x K 0 a/T#`<init>`(+1).\nx K 0 a/T#`<init>`(+1).\n", "a second list of called constructors")
  }
