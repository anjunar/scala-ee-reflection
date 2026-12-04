package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.*

/** The `x a` record of the module index (9.6; phase 3 follow-up): an adopted class with its structural fingerprint. */
class AdoptionCodecSuite extends munit.FunSuite:

  private val own     = IndexEntry("a/Own#", "a.Own", "a.Own", ClassKind.Class, Seq.empty, Seq("scala/Any#"))
  private val adopted = IndexEntry("lib/L#", "lib.L", "lib.L", ClassKind.Class, Seq("lib/Marker#"), Seq("scala/Any#"), Seq("lib/Marker#"), adopted = true, fingerprint = "0123456789abcdef")

  test("an adopted entry and its fingerprint round-trip; an index without adopted entries is the one of before") {
    val text = SpecCodec.encodeIndex(Vector(own, adopted))
    assertEquals(SpecCodec.decodeModuleIndex(Array(text), "test").entries, Vector(own, adopted))
    // The record follows the entry and its `x c` record.
    assertEquals(text.linesIterator.filter(_.startsWith("x ")).map(_.take(3)).toVector, Vector("x c", "x a"))
    assert(!SpecCodec.encodeIndex(Vector(own)).contains("\nx a "))
  }

  test("a reader without the record sees the entry as the module's own (it skips unknown extension records)") {
    val text     = SpecCodec.encodeIndex(Vector(own, adopted))
    val stripped = text.linesWithSeparators.filterNot(l => l.startsWith("x a ") || l.startsWith("z ")).mkString
    assertEquals(SpecCodec.decodeIndex(Array(SpecCodec.seal(stripped)), "test"), Vector(own, adopted.copy(adopted = false, fingerprint = "")))
    // And this reader skips an extension it does not know in the same place.
    val unknown = text.replace("\nx a ", "\nx ~ ")
    assertEquals(SpecCodec.decodeIndex(Array(SpecCodec.seal(unknown.linesWithSeparators.filterNot(_.startsWith("z ")).mkString)), "test"),
      Vector(own, adopted.copy(adopted = false, fingerprint = "")))
  }

  test("the writer refuses an adopted entry without a fingerprint and a fingerprint without adoption") {
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(adopted.copy(fingerprint = ""))))
    intercept[IllegalArgumentException](SpecCodec.encodeIndex(Vector(own.copy(fingerprint = "00"))))
  }

  test("misplaced adoption records fail") {
    def fails(body: String, fragment: String): Unit =
      val e = intercept[MetadataAbiException](SpecCodec.decodeModuleIndex(Array(SpecCodec.seal(SpecCodec.IndexHeader + "\n" + body)), "idx"))
      assert(e.getMessage.contains(fragment), e.getMessage)
    fails("s a/A#\nx a ff\n", "an adopted class without a preceding entry")
    fails("s a/A#\ne Class 0 a.A a.A 0\nx a ff\nx a ff\n", "a second adoption record for one entry")
  }
