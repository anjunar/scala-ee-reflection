package anjunar.reflection.dynamic

import anjunar.reflection.MetadataAbiException

/** The JVM binding format of the dynamic backend (`anjunar-jvm 1`, AP0-R prototype): round trip, escapes, integrity. */
class BindingCodecSuite extends munit.FunSuite:

  private val vc = ValueClassBinding("fx.values.Meters", "value", "D")

  private val sample = ClassBinding(
    owner = "com.acme.été.User$",
    instanceField = Some("MODULE$"),
    tokens = Vector("com.acme.été.User$", "int", "[Ljava.lang.String;", "odd name"),
    members = Vector(
      MemberBinding('k', 0, false, false, "<init>", "(ILjava/lang/String;)V", Vector.empty, None, None),
      MemberBinding('k', 1, true, false, "<init>", "()V", Vector.empty, None, None),
      MemberBinding('g', 0, false, false, "name", "()Ljava/lang/String;", Vector.empty, None, None),
      MemberBinding('g', 1, true, true, "secret", "Ljava/lang/String;", Vector.empty, None, None),
      MemberBinding('g', 2, false, true, "MODULE$", "Lcom/acme/User$Inner$;", Vector.empty, None, None, "com.acme.User$Inner$"),
      MemberBinding('s', 1, true, true, "secret", "Ljava/lang/String;", Vector.empty, None, None),
      MemberBinding('m', 0, false, false, "$plus$plus", "(D)D", Vector(0 -> vc), Some(vc), None),
      MemberBinding('m', 1, false, false, "", "", Vector.empty, None, Some("the class file does not confirm x.y()V: no member named y")),
      MemberBinding('s', 3, false, false, "", "", Vector.empty, None, Some("final field  is never written"))
    ),
    annotations = Vector(
      AnnotationBinding(0, "com.acme.Entity", "(Ljava/lang/String;I)V", Vector(AnnotationArg.Literal('s', "users table"), AnnotationArg.Default("$lessinit$greater$default$2"))),
      AnnotationBinding(1, "com.acme.Tag", "(Ljava/lang/String;)V", Vector(AnnotationArg.Literal('s', "")))
    )
  )

  test("round trip of a binding that uses every record, escapes and empty strings"):
    val text = BindingCodec.encode(sample)
    assertEquals(BindingCodec.decode(text, "test"), sample)

  test("the text is ASCII, one record per line, with header and end record"):
    val text = BindingCodec.encode(sample)
    assert(text.forall(c => c == '\n' || (c >= ' ' && c <= '~')), text)
    assert(text.startsWith(BindingCodec.Header + "\n"))
    assert(text.linesIterator.toList.last.startsWith("z "))

  test("every truncation and every single changed character is detected"):
    val text = BindingCodec.encode(sample)
    (1 until text.length).foreach { n =>
      intercept[MetadataAbiException](BindingCodec.decode(text.substring(0, n), "test"))
    }
    val body = text.indexOf('\n') + 1
    (body until text.lastIndexOf("z ")).foreach { i =>
      val changed = text.substring(0, i) + (if text.charAt(i) == 'a' then 'b' else 'a') + text.substring(i + 1)
      intercept[MetadataAbiException](BindingCodec.decode(changed, "test"))
    }

  test("another header is refused with its name"):
    val e = intercept[MetadataAbiException](BindingCodec.decode("anjunar-jvm 2\nz 00000000\n", "test"))
    assert(e.getMessage.contains("anjunar-jvm 1"), e.getMessage)
