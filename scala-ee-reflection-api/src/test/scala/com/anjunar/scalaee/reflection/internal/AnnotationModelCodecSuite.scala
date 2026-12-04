package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.*

/** The extension records of phase 2 (architecture document 8.1 to 8.6, 7.4; docs/phase2/report.md): sites, declared
  * targets, type-parameter annotations, defaults of annotation classes, carried meta-annotations, the Java statics
  * companion, and the index's meta-annotation entries.
  */
class AnnotationModelCodecSuite extends munit.FunSuite:

  private val Id    = "com/acme/Holder#"
  private val IntT  = Type.Class(SymbolId("scala/Int#"))
  private val Str   = Type.Class(SymbolId("java/lang/String#"))
  private val Field = "scala/annotation/meta/field#"
  private val Getter = "scala/annotation/meta/getter#"

  private def tag(v: String, instance: Int = 0, targets: Seq[String] = Nil) =
    AnnotationSpec("com/acme/Tag#", Seq("value"), Seq(AnnotationValue.Str(v)), instance, targets = targets)

  /** `class Holder[@Tag("A") A](@Tag("c") val c: Int, @(Tag @getter)("g") val g: Int, @(Tag @setter) var s: Int)` with a
    * method whose type parameter and parameter carry annotations.
    */
  private val spec: ClassSpec = SpecCodec.derivedStorage(ClassSpec(
    id = Id,
    fullName = "com.acme.Holder",
    binaryName = "com.acme.Holder",
    kind = ClassKind.Class,
    runtimeClass = 0,
    typeParameters = Seq(TypeParameterSpec("A", Variance.Invariant, Type.Class(SymbolId("scala/Nothing#")), Type.Class(SymbolId("scala/Any#")), Seq(tag("A", 7)))),
    parents = Seq(Type.Class(SymbolId("java/lang/Object#"))),
    baseTypes = Seq(Type.Class(SymbolId(Id))),
    annotations = Seq(tag("class", 0, Seq(Field))),
    constructors = Seq(ConstructorSpec(Id + "`<init>`().", 0, true,
      Seq(ParameterClause(ClauseKind.Plain, Seq(
        ParameterSpec("c", IntT, 1, Seq(tag("c", 1))),
        ParameterSpec("g", IntT, 1, Nil),
        ParameterSpec("s", IntT, 1, Seq(tag("p", 2, Seq("scala/annotation/meta/param#"))))
      ))), Nil)),
    properties = Seq(
      PropertySpec(Id + "c.", "c", PropertyKind.Val, IntT, 1, 0, -1, Seq(tag("c", 3))),
      PropertySpec(Id + "g.", "g", PropertyKind.Val, IntT, 1, 1, -1, Seq(tag("g", 4, Seq(Getter)))),
      PropertySpec(Id + "s.", "s", PropertyKind.Var, IntT, 1, 2, 2, Seq(tag("s", 5, Seq("scala/annotation/meta/setter#"))))
    ),
    methods = Seq(MethodSpec(Id + "m().", "m", 0,
      Seq(TypeParameterSpec("T", Variance.Invariant, Type.Class(SymbolId("scala/Nothing#")), Type.Class(SymbolId("scala/Any#")), Seq(tag("T", 8)))),
      Seq(ParameterClause(ClauseKind.Plain, Seq(ParameterSpec("x", Str, 2, Seq(tag("x", 6, Seq(Field))))))), Str, Nil))
  )) match
    // The getter- and setter-targeted occurrences are not on the field, and their sites say so.
    case s =>
      val ps = s.properties
      s.copy(properties = Seq(
        ps(0),
        ps(1).copy(field = Some(FieldSpec(false, Nil)), annotations = ps(1).annotations.map(_.copy(site = AnnotationSite.Getter))),
        ps(2).copy(field = Some(FieldSpec(false, Nil)), annotations = ps(2).annotations.map(_.copy(site = AnnotationSite.Setter)))
      ))

  private def decode(text: String): ClassSpec = SpecCodec.decodeClass(Array(text), new TypeFactory, 3, "test")

  private def extensions(text: String, prefix: String): Vector[String] = text.linesIterator.filter(_.startsWith(prefix)).toVector

  private def withoutPhase2(text: String): String =
    val phase2 = Set("x s", "x t", "x q", "x g", "x w", "x k", "x j")
    SpecCodec.seal(text.linesWithSeparators.filterNot(l => l.startsWith("z ") || phase2.exists(p => l.startsWith(p + " ") || l == p + "\n")).mkString)

  private def failsWith(text: String, fragment: String): Unit =
    val e = intercept[MetadataAbiException](decode(SpecCodec.seal(text)))
    assert(e.getMessage.contains(fragment), e.getMessage)

  test("round trip: sites, targets, type-parameter annotations") {
    val text = SpecCodec.encodeClass(spec)
    assertEquals(decode(text), spec)
    // Sites are derived where the rule gives them: the constructor val's occurrence needs no record; the getter- and
    // setter-targeted ones do (the getter one is also not the field's: `x l`).
    assertEquals(extensions(text, "x s"), Vector("x s Getter", "x s Setter"))
    assertEquals(extensions(text, "x t").size, 3)
    assertEquals(extensions(text, "x q"), Vector("x q 0 2 0 scala/annotation/meta/param#", "x q 0 0 0 scala/annotation/meta/field#"))
    assertEquals(extensions(text, "x g").size, 2)
    val back = decode(text)
    assertEquals(back.properties.map(_.annotations.head.site), Seq(AnnotationSite.ConstructorParameter, AnnotationSite.Getter, AnnotationSite.Setter))
    assertEquals(back.constructors.head.parameters.head.annotations.head.site, AnnotationSite.ConstructorParameter)
    assertEquals(back.methods.head.parameters.head.annotations.head.site, AnnotationSite.Parameter)
    assertEquals(back.typeParameters.head.annotations.head.site, AnnotationSite.TypeParameter)
    assertEquals(back.methods.head.typeParameters.head.annotations.head.site, AnnotationSite.TypeParameter)
    assertEquals(back.annotations.head.targets, Seq(Field))
  }

  test("defaults of an annotation class, carried meta-annotations and the Java statics flag round-trip") {
    val withDefaults = spec.copy(
      constructors = spec.constructors.map(k =>
        k.copy(clauses = k.clauses.map(c => c.copy(parameters = c.parameters.zipWithIndex.map { (p, i) =>
          if i == 1 then p.copy(hasDefault = true, defaultValue = Some(AnnotationValue.Arr(Seq(AnnotationValue.ClassRef(Str), AnnotationValue.EnumCase(SymbolId("com/acme/Level#"), "High")))))
          else if i == 2 then p.copy(hasDefault = true)
          else p
        })))
      ),
      carriedMetaAnnotations = Seq(tag("meta", 9).copy(source = "lib/Plain#"))
    )
    val text = SpecCodec.encodeClass(withDefaults)
    assertEquals(decode(text), withDefaults)
    assertEquals(extensions(text, "x w").size, 1)
    assertEquals(extensions(text, "x k"), Vector("x k lib/Plain# com/acme/Tag# 9 value s meta"))
    val statics = ClassSpec("com/acme/J.", "com.acme.J", "com.acme.J", ClassKind.Object, 0, Nil, Nil, Nil, Nil, Nil, Nil, Nil, javaStatics = true)
    val st      = SpecCodec.encodeClass(statics)
    assertEquals(extensions(st, "x j"), Vector("x j"))
    assertEquals(decode(st), statics)
  }

  test("a reader without the phase-2 records reads the model of before") {
    val text     = SpecCodec.encodeClass(spec)
    val stripped = decode(withoutPhase2(text))
    def plain(as: Seq[AnnotationSpec]) = as.map(_.copy(targets = Nil))
    assertEquals(stripped.annotations, plain(spec.annotations))
    assertEquals(stripped.typeParameters.head.annotations, Nil)
    assertEquals(stripped.methods.head.typeParameters.head.annotations, Nil)
    // Without `x s` the rule applies: the setter-targeted occurrence of the constructor var reads as the parameter's.
    assertEquals(stripped.properties(2).annotations.head.site, AnnotationSite.ConstructorParameter)
  }

  test("a class without phase-2 additions encodes as before") {
    val plain = SpecCodec.derivedStorage(spec.copy(
      typeParameters = spec.typeParameters.map(_.copy(annotations = Nil)),
      annotations = Nil,
      constructors = Nil,
      properties = spec.properties.take(1).map(_.copy(constructorParameter = -1, annotations = Nil)),
      methods = spec.methods.map(m => m.copy(typeParameters = m.typeParameters.map(_.copy(annotations = Nil)), clauses = m.clauses.map(c => c.copy(parameters = c.parameters.map(_.copy(annotations = Nil))))))
    ))
    val text = SpecCodec.encodeClass(plain)
    assertEquals(text.linesIterator.count(l => Seq("x s", "x t", "x q", "x g", "x w", "x k", "x j").exists(l.startsWith)), 0)
    assertEquals(decode(text), plain)
  }

  test("placement and references: misplaced phase-2 records fail with the line and the problem") {
    val header = SpecCodec.ClassHeader + "\nc com/acme/C# com.acme.C com.acme.C Class 0\nC ~\np\nb 0\n"
    failsWith(header + "x s Field\n", "annotation sites without a preceding property")
    failsWith(header + "v ~p. p Val 0 0 0 -\nx s Field\n", "more annotation sites than the property's 0 annotations")
    failsWith(header + "v ~p. p Val 0 0 0 -\na a/T# -\nx s Nowhere\n", "unknown annotation site")
    failsWith(header + "x t 0 a/F#\n", "annotation targets for annotation 0 of 0")
    failsWith(header + "a a/T# -\nx t 0\n", "annotation targets without a target")
    failsWith(header + "v ~p. p Val 0 0 0 -\nx q 0 0 0 a/F#\n", "parameter annotation targets without a preceding constructor or method")
    failsWith(header + "x g 0 a/T# -\n", "no type parameter 0 of the class")
    failsWith(header + "k ~`<init>`(). 0 1\nl p\nq a 0 0\nx w 0 i 1\n", "which has no default")
    failsWith(header + "v ~p. p Val 0 0 0 -\nx k a/A# a/T# -\n", "carried meta-annotation after a member")
    failsWith(header + "x j\n", "Java statics flag on a class of kind Class")
  }

  test("module index: meta-annotation entries round-trip; a reader without them sees the entries of before") {
    val entries = Vector(
      IndexEntry("com/acme/A#", "com.acme.A", "com.acme.A", ClassKind.Class, Seq("lib/Plain#"), Seq("java/lang/Object#")),
      IndexEntry("com/acme/B#", "com.acme.B", "com.acme.B", ClassKind.Class, Nil, Seq("java/lang/Object#"))
    )
    val metas = Seq(MetaAnnotationEntry("lib/Plain#", 0, Seq("lib/Stereo#", "scala/annotation/meta/getter#")), MetaAnnotationEntry("lib/Stereo#", 0, Nil))
    val text  = SpecCodec.encodeIndex(entries, Nil, metas)
    assertEquals(SpecCodec.decodeModuleIndex(Array(text), "test"), ModuleIndex(entries, Nil, metas))
    val stripped = SpecCodec.seal(text.linesWithSeparators.filterNot(l => l.startsWith("x m ") || l.startsWith("z ")).mkString)
    assertEquals(SpecCodec.decodeModuleIndex(Array(stripped), "test").entries, entries)
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(entries, Nil, Seq(MetaAnnotationEntry("lib/Plain#", 2, Nil))))
  }
