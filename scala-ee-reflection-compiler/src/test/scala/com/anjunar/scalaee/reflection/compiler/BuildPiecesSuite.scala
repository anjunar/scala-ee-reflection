package com.anjunar.scalaee.reflection.compiler

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.util.zip.ZipFile

import scala.jdk.CollectionConverters.*

/** Phase 3: the build-integration pieces of the generator without the TASTy Inspector: the build manifest (9.2, Q-24),
  * its rejection of damaged text (R121), the globs of reflectionInclude, reflectionExclude and reflectionAdopt (12.2),
  * the archive of a run (Q-22) and the module list of a linked program (9.3).
  */
class BuildPiecesSuite extends munit.FunSuite:

  private val manifest = BuildManifest(
    "com_acme_domain",
    4,
    Vector("com.acme.domain.User", "com.acme.domain.Outer$Inner", "com.acme.a b"),
    Vector("lib.Audited" -> "3f1c0a9be2d47c10", "lib.Named" -> "0011223344556677")
  )

  test("a manifest round-trips, sorted, with escaped names"):
    val text = manifest.render
    assert(text.startsWith(BuildManifest.Header + "\n"), text)
    assert(text.contains("d com.acme.a%20b\n"), text)
    val back = BuildManifest.parse(text).toOption.get
    assertEquals(back.moduleId, "com_acme_domain")
    assertEquals(back.abiVersion, 4)
    assertEquals(back.described.toSet, manifest.described.toSet)
    assertEquals(back.annotationHashes.toMap, manifest.annotationHashes.toMap)
    assertEquals(BuildManifest.parse(back.render).toOption.get.render, text)

  test("a damaged manifest is rejected, not read in part"):
    val text = manifest.render
    assert(BuildManifest.parse(text.replace("User", "Usar")).left.exists(_.contains("end record")))
    assert(BuildManifest.parse(text.linesIterator.toVector.dropRight(1).mkString("", "\n", "\n")).left.exists(_.contains("no end record")))
    assert(BuildManifest.parse("scala-ee-reflection-manifest 2\n").left.exists(_.contains("not a manifest")))
    assert(BuildManifest.parse(text.replace("\nm com_acme_domain 4", "")).isLeft)

  test("a record of a later version is skipped"):
    val lines = manifest.render.linesIterator.toVector.dropRight(1) :+ "q something new"
    val body  = lines.map(_ + "\n").mkString
    val text  = body + "z " + BuildManifest.crc(body) + "\n"
    assertEquals(BuildManifest.parse(text).toOption.map(_.described.size), Some(3))

  test("manifests are read from directories and JARs of a class path; unreadable ones are reported"):
    val dir = Files.createTempDirectory("manifests")
    val good = dir.resolve("good").resolve(BuildManifest.path("com_acme_domain"))
    Files.createDirectories(good.getParent)
    Files.write(good, manifest.render.getBytes(UTF_8))
    val bad = dir.resolve("bad").resolve(BuildManifest.path("broken"))
    Files.createDirectories(bad.getParent)
    Files.write(bad, "scala-ee-reflection-manifest 1\nm broken 3\nz 00000000\n".getBytes(UTF_8))
    val read = BuildManifest.readAll(Seq(dir.resolve("good").toString, dir.resolve("bad").toString, dir.resolve("missing").toString))
    assertEquals(read.manifests.map(_.manifest.moduleId), Vector("com_acme_domain"))
    assertEquals(read.problems.size, 1)
    assertEquals(read.problems.head.diagnostic.code, Diagnostic.ManifestUnreadable)

  test("globs: * within a segment, ** across segments, everything else literal"):
    val s = Selection(include = List("com.acme.*", "lib.**.Money"), exclude = List("com.acme.Internal*"))
    assert(s.admits("com.acme.User"))
    assert(!s.admits("com.acme.sub.User"))
    assert(s.admits("lib.a.b.Money"))
    assert(!s.admits("com.acme.InternalCache"))
    assert(!s.admits("comXacme.User"))
    assert(Selection().admits("anything.at.All"))
    assertEquals(Selection.globs(" a.* , b.** ,"), List("a.*", "b.**"))

  test("CDI RR-5: the compiler's own annotations and this library's directives are no meta-annotations; a framework's are"):
    Seq(
      "scala.annotation.internal.SourceFile", "scala.annotation.internal.Child", "scala.annotation.meta.field",
      "scala.annotation.unchecked.uncheckedVariance", "scala.deprecated", "scala.annotation.nowarn",
      "scala.annotation.unused", "scala.annotation.experimental", "scala.SerialVersionUID",
      "com.anjunar.scalaee.reflection.annotation.notInherited", "com.anjunar.scalaee.reflection.annotation.arrays"
    ).foreach(n => assert(Selection.ignoredMetaAnnotation(n), n))
    Seq(
      "framework.Qualifier", "jakarta.inject.Qualifier", "com.anjunar.scalaee.reflection.annotation.proxied",
      "com.anjunar.scalaee.reflection.annotation.reflect", "scala.annotation.internalX", "scala.annotation.StaticAnnotation"
    ).foreach(n => assert(!Selection.ignoredMetaAnnotation(n), n))

  test("the archive of a run is the same bytes for the same entries, in any order, and holds them sorted"):
    val entries = Seq("sources/b/B.scala" -> "b".getBytes(UTF_8), "resources/META-INF/x" -> "x".getBytes(UTF_8), "sources/a/A.scala" -> "a".getBytes(UTF_8))
    val one     = Archive.render(entries)
    val two     = Archive.render(entries.reverse)
    assert(java.util.Arrays.equals(one, two))
    val file = Files.createTempFile("archive", ".zip")
    assert(Archive.write(file, entries))
    assert(!Archive.write(file, entries.reverse), "an unchanged archive is not written again")
    val names = { val z = new ZipFile(file.toFile); try z.entries.asScala.map(_.getName).toVector finally z.close() }
    assertEquals(names, Vector("resources/META-INF/x", "sources/a/A.scala", "sources/b/B.scala"))
    intercept[GeneratorException](Archive.render(entries :+ ("sources/a/A.scala" -> Array.emptyByteArray)))

  test("the module list instantiates every module of the class path once, in id order"):
    val dir = Files.createTempDirectory("modulelist")
    def module(id: String, where: String): String =
      val f = dir.resolve(where).resolve(BuildManifest.path(id))
      Files.createDirectories(f.getParent)
      Files.write(f, BuildManifest(id, 3, Vector("x.Y"), Vector.empty).render.getBytes(UTF_8))
      dir.resolve(where).toString
    val cp  = Seq(module("com_b", "b"), module("com_a", "a"), module("com_b", "b-copy"))
    val out = Files.createTempDirectory("modulelist-out")
    val r   = ModuleListGenerator.generate(cp, out, 3)
    assertEquals(r.modules, Vector("com_a", "com_b"))
    val text = new String(Files.readAllBytes(out.resolve("com/anjunar/scalaee/reflection/generated/Modules.scala")), UTF_8)
    assert(text.contains("m(0) = new _root_.com.anjunar.scalaee.reflection.generated.com_a.Module()"), text)
    assert(text.contains("m(1) = new _root_.com.anjunar.scalaee.reflection.generated.com_b.Module()"), text)
    assert(!ModuleListGenerator.generate(cp, out, 3).written, "an unchanged list is not written again")

  // Phase 6a (CDI requirement RR-12): the source positions next to the manifest.

  test("source positions: the extractor's strings parse, a Windows drive and a Java class file included"):
    import com.anjunar.scalaee.reflection.internal.PositionSpec
    assertEquals(Generator.positionSpec("p/A#", "ap0/x/src/main/scala/p/A.scala:3:7"), PositionSpec("p/A#", "ap0/x/src/main/scala/p/A.scala", 3, 7))
    assertEquals(Generator.positionSpec("p/A#", "C:/work/p/A.scala:10:1"), PositionSpec("p/A#", "C:/work/p/A.scala", 10, 1))
    assertEquals(Generator.positionSpec("jx/Bean#", "jx/Bean.class"), PositionSpec("jx/Bean#", "jx/Bean.class", 0, 0))
    assertEquals(Generator.positionSpec("p/B#", "odd:name.scala"), PositionSpec("p/B#", "odd:name.scala", 0, 0))

  test("source positions round-trip in SymbolId order, each file once; a damaged text is rejected"):
    import com.anjunar.scalaee.reflection.{MetadataAbiException, SourcePosition, SourcePositions, SymbolId}
    import com.anjunar.scalaee.reflection.internal.{PositionSpec, SpecCodec}
    val ps = Vector(
      PositionSpec("p/B#run().", "src/p/B.scala", 4, 3),
      PositionSpec("p/A#", "src/p/A b.scala", 1, 1),
      PositionSpec("p/B#", "src/p/B.scala", 2, 1),
      PositionSpec("jx/Bean#", "jx/Bean.class", 0, 0)
    )
    val text = SpecCodec.encodePositions(ps)
    assertEquals(text.linesIterator.filter(_.startsWith("f ")).toVector, Vector("f jx/Bean.class", "f src/p/A%20b.scala", "f src/p/B.scala"))
    assertEquals(SpecCodec.decodePositions(text, "t"), ps.sortBy(_.id))
    val read = SourcePositions.parse(text, "t")
    assertEquals(read(SymbolId("p/B#run().")), new SourcePosition("src/p/B.scala", 4, 3))
    assertEquals(read(SymbolId("p/B#run().")).toString, "src/p/B.scala:4:3")
    assertEquals(read(SymbolId("jx/Bean#")).toString, "jx/Bean.class")
    assertEquals(SourcePositions.resource("com_acme"), "META-INF/com/anjunar/scalaee/reflection/com_acme.positions")
    assertEquals(SpecCodec.encodePositions(ps.reverse), text)
    intercept[IllegalArgumentException](SpecCodec.encodePositions(ps :+ ps(0)))
    intercept[MetadataAbiException](SourcePositions.parse(text.replace("run()", "ran()"), "t"))
    intercept[MetadataAbiException](SourcePositions.parse(BuildManifest.Header + "\n", "t"))
