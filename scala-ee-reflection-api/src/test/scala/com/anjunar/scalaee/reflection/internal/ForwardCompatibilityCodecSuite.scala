package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.*

/** A 1.0 reader meets the metadata of a later 1.x generator (review finding F2 of docs/phase6/freeze.md): it skips the
  * records and modifier words it does not know, and the index's `x r` record names the release a module needs, so that
  * a runtime too old for a module says so instead of misreading it. The type-information and class-specification sides
  * are in SpecCodecSuite and EntryPointCodecSuite.
  */
class ForwardCompatibilityCodecSuite extends munit.FunSuite:

  private val entry = IndexEntry("a/A#", "a.A", "a.A", ClassKind.Class, Nil, Seq("java/lang/Object#"))

  private def index(body: String): Array[String] = Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body))

  test("x r round-trips as the first record after the header; the 1.0 generator writes none") {
    val text = SpecCodec.encodeIndex(Vector(entry), requiresRelease = "1.0")
    assertEquals(text.linesIterator.drop(1).next(), "x r 1.0")
    assertEquals(SpecCodec.decodeModuleIndex(Array(text), "test", "1.0.0"), ModuleIndex(Vector(entry), Nil, requiresRelease = "1.0"))
    assertEquals(SpecCodec.decodeModuleIndex(Array(SpecCodec.encodeIndex(Vector(entry))), "test").requiresRelease, "")
    assert(!SpecCodec.encodeIndex(Vector(entry), membersIndexed = true).linesIterator.exists(_.startsWith("x r")))
  }

  test("a module that needs a later release fails with both releases named; an earlier or equal one is accepted") {
    val later = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(index("x r 1.1\ns a/A#\n"), "module 'm'", "1.0.0"))
    assert(later.getMessage.contains("module 'm' needs Scala EE Reflection 1.1 or later; this runtime is 1.0.0"), later.getMessage)
    assert(later.getMessage.contains("docs/guide/compatibility.md"), later.getMessage)
    intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(index("x r 2.0\n"), "m", "1.9.3"))
    assertEquals(SpecCodec.decodeModuleIndex(index("x r 0.9\n"), "m", "1.0.0").requiresRelease, "0.9")
    assertEquals(SpecCodec.decodeModuleIndex(index("x r 1.1\n"), "m", "1.1.0-SNAPSHOT").requiresRelease, "1.1")
    assertEquals(SpecCodec.decodeModuleIndex(index("x r 1.1\n"), "m", "1.12.0").requiresRelease, "1.1")
    assertEquals(SpecCodec.decodeModuleIndex(index("x r 1.1\n"), "m", "2.0.0").requiresRelease, "1.1")
  }

  test("a malformed or repeated x r is a format error; the writer takes major.minor only") {
    def fails(body: String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(index(body), "idx", "1.0.0"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    fails("x r abc\n", "a required release is major.minor: 'abc'")
    fails("x r 1\n", "a required release is major.minor: '1'")
    fails("x r 1.0\nx r 1.0\n", "a second required release")
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(entry), requiresRelease = "1.2.3"))
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(entry), requiresRelease = "1.0-x"))
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(entry), requiresRelease = "one"))
  }

  test("an index record of a later release is skipped wherever it stands") {
    val text = SpecCodec.encodeIndex(Vector(entry))
    val withLater = SpecCodec.seal(
      text.linesWithSeparators
        .filterNot(_.startsWith("z "))
        .flatMap(l => if l.startsWith("e ") then Seq("x later 1 2\n", l, "x after %\n") else Seq(l))
        .mkString
    )
    assertEquals(SpecCodec.decodeModuleIndex(Array(withLater), "test"), SpecCodec.decodeModuleIndex(Array(text), "test"))
  }

  test("the release parser reads major.minor of a version and nothing else") {
    assertEquals(SpecCodec.majorMinor("1.0.0"), Some((1, 0)))
    assertEquals(SpecCodec.majorMinor("1.0.0-SNAPSHOT"), Some((1, 0)))
    assertEquals(SpecCodec.majorMinor("1.12"), Some((1, 12)))
    assertEquals(SpecCodec.majorMinor("2.3-RC1"), Some((2, 3)))
    assertEquals(SpecCodec.majorMinor("1"), None)
    assertEquals(SpecCodec.majorMinor("1."), None)
    assertEquals(SpecCodec.majorMinor(".1"), None)
    assertEquals(SpecCodec.majorMinor("1.x"), None)
    assertEquals(SpecCodec.majorMinor("1.2x"), None)
    assertEquals(SpecCodec.majorMinor(""), None)
  }
