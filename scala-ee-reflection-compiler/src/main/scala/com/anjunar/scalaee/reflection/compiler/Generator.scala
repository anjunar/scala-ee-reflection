package com.anjunar.scalaee.reflection.compiler

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.Using

import com.anjunar.scalaee.reflection.Type
import com.anjunar.scalaee.reflection.compiler.Renderer.Env
import com.anjunar.scalaee.reflection.internal.{AnnotationSpec, ClassSpec, SpecCodec, TypeFactory}

final class GeneratorException(message: String) extends RuntimeException(message)

/** Command-line options (12.4).
  *
  * @param classes      class directory of the module
  * @param classpath    dependency classpath of the module (needed by the inspector to resolve referenced symbols)
  * @param sourcesOut   directory owned by the generator for Scala sources
  * @param resourcesOut directory owned by the generator for resources
  * @param moduleId     module id `[a-z][a-z0-9_]*` (9.2)
  * @param diagnostics  optional file for the diagnostics, one per line
  * @param report       optional file for the decoded model of the module in a readable, stable form (10.9)
  * @param layout       chunk size and split thresholds of the generated code; lowered only by tests
  * @param archive      optional file that receives every generated file in one archive (phase 3, [[Archive]])
  */
final case class Options(
    classes: Path,
    classpath: List[String],
    sourcesOut: Path,
    resourcesOut: Path,
    moduleId: String,
    diagnostics: Option[Path],
    report: Option[Path] = None,
    layout: Emitter.Layout = Emitter.Layout(),
    archive: Option[Path] = None,
    strict: Boolean = false,
    selection: Selection = Selection.All,
    adopt: List[String] = Nil,
    // Q-17: whether an unreadable TASTy file of the class directory is an error (the default) or, for a class directory
    // that holds library classes, as in the corpus run, a warning like an adopted file's.
    ownUnreadableIsError: Boolean = true,
    // Phase 5 (11.4, 12.2): reflectionProxyShapes, each a list of trait names (or one class name). The generated proxies
    // are the same on every platform (generated proxies, milestone 4).
    requestedShapes: List[List[String]] = Nil,
    // The platform the module is compiled for: jvm, js or native. It changes how the TASTy is read and one validation:
    // a Scala.js module is read under -scalajs, as its compiler wrote it (ADR-030, [[Inspection]]), and a `@static`
    // field is not readable on Scala.js (R112; docs/platforms/scalajs-core.md, milestone 3). The generated code does
    // not depend on it.
    platform: String = "jvm",
    // Q-7: the module's type information also holds the skeletons of the classes its signatures use, not only of the
    // ancestors without descriptor (6.5). On by default since phase 6 (decision P1 of phase 4, CDI RR-8); `false` gives
    // the smaller output of before.
    signatureSkeletons: Boolean = true
)

final case class Result(classes: Int, written: Int, unchanged: Int, deleted: Int, diagnostics: List[Diagnostic], millis: Long, encodedBytes: Long, typeBytes: Long = 0, typeInfos: Int = 0):
  def summary: String =
    val warnings = diagnostics.count(_.severity == "warning")
    "classes=" + classes + " written=" + written + " unchanged=" + unchanged + " deleted=" + deleted +
      " warnings=" + warnings + " infos=" + diagnostics.count(_.severity == "info") + " encoded-bytes=" + encodedBytes + " generator-ms=" + millis +
      // Phase 4: the module's type information, apart from encoded-bytes (the specifications and the index).
      " type-infos=" + typeInfos + " type-bytes=" + typeBytes

/** The pipeline of section 4.1: discover, extract, model, validate, emit; then write the output deterministically.
  *
  * Every encoded specification and the encoded index are decoded again with the shared codec before anything is
  * written; a model that does not survive the round trip unchanged stops the generator (ADR-024: the codec is the
  * only writer and reader, and the compiler no longer checks what the specifications say).
  */
object Generator:

  private val ModuleIdPattern = "[a-z][a-z0-9_]*".r

  /** The annotation classes of the effective annotations (8.7: written and copied) of a class's described constructors,
    * properties and methods and of their parameters, each once, sorted (phase 6a, CDI requirement RR-24): the `x M`
    * record of the class's index entry.
    */
  def memberAnnotationTypes(spec: com.anjunar.scalaee.reflection.internal.ClassSpec): Vector[String] =
    val found = mutable.TreeSet.empty[String]
    def add(as: Seq[com.anjunar.scalaee.reflection.internal.AnnotationSpec]): Unit = as.foreach(a => found += a.annotationType)
    def parameters(cs: Seq[com.anjunar.scalaee.reflection.internal.ParameterClause]): Unit =
      cs.foreach(_.parameters.foreach(p => { add(p.annotations); add(p.copiedAnnotations) }))
    spec.constructors.foreach { k => add(k.annotations); parameters(k.clauses) }
    spec.properties.foreach { p => add(p.annotations); add(p.copiedAnnotations) }
    spec.methods.foreach { m => add(m.annotations); add(m.copiedAnnotations); parameters(m.clauses) }
    found.toVector

  /** Phase 6a (RR-15): whether a class file of the top-level class `name` is in the JDK or on `classpath`. */
  def classFileExists(name: String, classpath: List[String]): Boolean =
    val rel = name.replace('.', '/') + ".class"
    ClassLoader.getPlatformClassLoader.getResource(rel) != null || classpath.exists { e =>
      val p = java.nio.file.Paths.get(e)
      if Files.isDirectory(p) then Files.isRegularFile(rel.split('/').foldLeft(p)(_.resolve(_)))
      else Files.isRegularFile(p) && e.endsWith(".jar") && Using.resource(new java.util.zip.ZipFile(p.toFile))(_.getEntry(rel) != null)
    }

  /** Phase 6a (RR-12): a position of the extractor (`path:line:column`, or a path alone) as a record. */
  def positionSpec(id: String, position: String): com.anjunar.scalaee.reflection.internal.PositionSpec =
    val c2 = position.lastIndexOf(':')
    val c1 = if c2 > 0 then position.lastIndexOf(':', c2 - 1) else -1
    def number(s: String) = s.nonEmpty && s.forall(_.isDigit)
    if c1 > 0 && number(position.substring(c1 + 1, c2)) && number(position.substring(c2 + 1)) then
      com.anjunar.scalaee.reflection.internal.PositionSpec(id, position.substring(0, c1), position.substring(c1 + 1, c2).toInt, position.substring(c2 + 1).toInt)
    else com.anjunar.scalaee.reflection.internal.PositionSpec(id, position, 0, 0)

  def generate(opts: Options): Result =
    if opts.adopt.isEmpty then generateWith(opts, None)
    else
      // Phase 3 (9.1, reflectionAdopt): the TASTy files of adopted classes are copied into a directory of their own.
      val root = Files.createTempDirectory("scala-ee-reflection-adopt")
      try generateWith(opts, Some(root))
      finally
        Using.resource(Files.walk(root))(_.iterator.asScala.toList).sortBy(-_.getNameCount).foreach(Files.deleteIfExists)

  private def generateWith(opts: Options, adoptRoot: Option[Path]): Result =
    val start = System.nanoTime()
    if !ModuleIdPattern.matches(opts.moduleId) then
      throw new GeneratorException("module id must be a package segment matching [a-z][a-z0-9_]*: " + opts.moduleId)
    val classDir = opts.classes.toAbsolutePath.normalize
    val ownFiles =
      if Files.isDirectory(classDir) then
        Using.resource(Files.walk(classDir))(_.iterator.asScala.filter(_.toString.endsWith(".tasty")).toList)
          .map(_.toAbsolutePath.normalize)
          .sortBy(p => classDir.relativize(p).toString.replace('\\', '/'))
      else Nil
    val adopted = adoptRoot.fold(Adoption.Adopted(Nil, Nil)) { root =>
      Adoption.collect(opts.adopt, opts.classpath, new MetadataLookup(opts.classpath).described, root)
    }
    val moduleTasty = ownFiles ++ adopted.files.map(_.toAbsolutePath.normalize)
    def relativeName(f: Path): String =
      adoptRoot.map(_.toAbsolutePath.normalize).filter(f.startsWith).getOrElse(classDir).relativize(f).toString.replace('\\', '/')
    // Phase 6a (CDI RR-15, Q-43): a literal reflectionAdopt name that matched no TASTy file and no described class names a
    // Java class, such as a JDK interface, which the extractor describes from its class file.
    val adoptedJava: List[String] =
      val taken = adopted.files.map(f => relativeName(f.toAbsolutePath.normalize).stripSuffix(".tasty").replace('/', '.')).toSet ++ adopted.skipped.map(_._1)
      opts.adopt.filter(n => !n.contains('*') && !taken(n)).distinct.filter(n => Generator.classFileExists(n, opts.classpath))
    // A name without class file is reported here: the inspector's class-file reader would fail the whole run on it.
    val adoptMissing = opts.adopt.filter(n => !n.contains('*') && !adoptedJava.contains(n)).distinct.filterNot { n =>
      adopted.files.exists(f => relativeName(f.toAbsolutePath.normalize).stripSuffix(".tasty").replace('/', '.') == n) || adopted.skipped.exists(_._1 == n)
    }

    // Phase 2 (7.4, 9.1): the module's Java classes, which have no TASTy. Build time reads the names of the class
    // directory: a top-level class file `p/Name.class` (no `$` in `Name`, not module-info or package-info) without a
    // `p/Name.tasty` is javac's output; the inspector's class-file reader gives its symbol, nested static classes are
    // found from there. No class file is read by the generator itself.
    val javaClasses: List[(String, String)] =
      if !Files.isDirectory(classDir) then Nil
      else
        val tastyStems = ownFiles.map(p => classDir.relativize(p).toString.replace('\\', '/').stripSuffix(".tasty")).toSet
        Using.resource(Files.walk(classDir))(_.iterator.asScala.filter(_.toString.endsWith(".class")).toList)
          .map(p => classDir.relativize(p.toAbsolutePath.normalize).toString.replace('\\', '/'))
          .filter { rel =>
            val stem   = rel.stripSuffix(".class")
            val simple = stem.substring(stem.lastIndexOf('/') + 1)
            !simple.contains('$') && simple != "module-info" && simple != "package-info" && !tastyStems(stem)
          }
          .sorted
          .map(rel => (rel.stripSuffix(".class").replace('/', '.'), rel))

    // Owner's decision P6 (docs/phase2/report.md, D11; phase 3 owns the entry point): the TASTy inspector needs at least
    // one TASTy file, so a module with Java classes and no TASTy of its own gets one small TASTy file of
    // scala-ee-reflection-api as a carrier. The extractor describes only files under the class directory or the
    // adoption directory, so the carrier itself is never described.
    val carrier: Option[Path] = if moduleTasty.isEmpty && javaClasses.nonEmpty then carrierTasty(opts.classpath) else None
    val tastyFiles = moduleTasty ++ carrier.toList

    // One inspector run over every file. Error isolation (R4, docs/phase1/completion.md, milestone 7): if the inspector
    // reports errors or throws, the files it cannot read are found by bisection, each probe a run of its own, reported
    // as R111 and left out, and the other files are inspected together once more. Classes whose extraction fails are
    // isolated inside the run (Extractor.describeAll).
    def inspect(files: List[Path]): (Boolean, Extractor, Option[String]) =
      val ex = new Extractor(classDir, opts.classpath, javaClasses, opts.selection, adoptRoot, opts.ownUnreadableIsError, opts.requestedShapes, opts.signatureSkeletons, adoptedJava)
      // Read as the module's compiler wrote it: a Scala.js module under -scalajs (ADR-030, Inspection).
      try (Inspection.inspect(files.map(_.toString), classDir.toString :: opts.classpath, Inspection.options(opts.platform))(ex), ex, None)
      catch
        case e: VirtualMachineError => throw e
        case e: Throwable           => (false, ex, Some(e.getClass.getName + ": " + String.valueOf(e.getMessage).linesIterator.take(2).mkString(" ")))
    val (firstOk, firstExtractor, firstError) = if tastyFiles.isEmpty then (true, new Extractor(classDir, opts.classpath, javaClasses, opts.selection, adoptRoot, opts.ownUnreadableIsError, opts.requestedShapes, opts.signatureSkeletons, adoptedJava), None) else inspect(tastyFiles)
    val unreadable = mutable.ArrayBuffer.empty[Diagnostic]
    val extractor =
      if firstOk then firstExtractor
      else
        def failing(files: List[Path]): List[Path] =
          if files.isEmpty || inspect(files)._1 then Nil
          else if files.size == 1 then files
          else
            val (l, r) = files.splitAt(files.size / 2)
            failing(l) ++ failing(r)
        val (l, r) = tastyFiles.splitAt(tastyFiles.size / 2)
        val bad    = if tastyFiles.size == 1 then tastyFiles else failing(l) ++ failing(r)
        val good   = tastyFiles.filterNot(bad.contains)
        val (ok, ex, error) = if good.isEmpty then (bad.nonEmpty, new Extractor(classDir, opts.classpath, javaClasses, opts.selection, adoptRoot, opts.ownUnreadableIsError, opts.requestedShapes, opts.signatureSkeletons, adoptedJava), None) else inspect(good)
        if bad.isEmpty || !ok then
          throw new GeneratorException(
            "the TASTy inspector reported errors (printed above)" + (firstError.orElse(error).fold("")(" and threw " + _)) +
              ", and no single file could be isolated. The class directory holds TASTy that does not type-check against " +
              "the current classpath. Known cause: after a change to an annotation class, incremental compilation does not " +
              "recompile the classes that use the annotation (docs/ap0/report.md, finding F1); a clean build of the module repairs it."
          )
        bad.foreach { f =>
          unreadable += Generator.unreadable(f.startsWith(classDir) && opts.ownUnreadableIsError, relativeName(f), "the TASTy inspector cannot read it (its errors are printed above)")
        }
        ex
    carrier.foreach { f =>
      Files.deleteIfExists(f)
      Files.deleteIfExists(f.getParent)
    }

    val diagnostics = mutable.ArrayBuffer.from(extractor.diagnostics ++ unreadable)
    adoptMissing.foreach { n =>
      diagnostics += Diagnostic(Diagnostic.AdoptNotFound, "warning", n, "reflectionAdopt names " + n + ", which matches no class with TASTy on the classpath and no Java class (phase 6a)")
    }
    adopted.skipped.foreach { (name, source) =>
      diagnostics += Diagnostic(Diagnostic.NotAdopted, "info", source, "class " + name + " is not adopted: a build manifest on the classpath lists it, so its own module describes it (9.6)")
    }
    // Phase 2 (7.4): the inspector needs at least one TASTy file; Java classes of a module without any are reported, not
    // dropped silently (docs/phase2/report.md, D11). Since P6 only when no carrier was found (the api not on the class path).
    if tastyFiles.isEmpty && javaClasses.nonEmpty then
      diagnostics += Diagnostic(
        Diagnostic.JavaMemberSkipped, "warning", javaClasses.head._2,
        "the Java classes of the module (" + javaClasses.size.toString + " top-level class files without TASTy) are not described: the module has no Scala source, and the TASTy inspector needs one"
      )
    val validated   = extractor.classes.toList.map(validate(_, diagnostics, opts.platform)).sortBy(_.id)
    // 7.2, 10.1: array creation for the classes that are array element types in the module's described signatures,
    // besides those that opt in with @arrays (the extractor's part). Objects never.
    val elements = arrayElements(validated)
    val classes = validated.map { c0 =>
      // Phase 6a (RR-15): the metadata class of a Java class adopted from its class file lives in the module's package.
      val c = if extractor.adoptedJavaFiles(c0.tasty) then c0.copy(metadataIn = Some(Emitter.modulePackage(opts.moduleId)), fileStem = c0.spec.binaryName.replace('.', '_').takeWhile(_ != '$')) else c0
      if !c.spec.newArray && !c.isObject && elements(c.id) then c.copy(spec = c.spec.copy(newArray = true)) else c
    }
    duplicates(classes)
    failOnErrors(diagnostics.toList, opts)

    // Encode, and prove the round trip before anything is written.
    val encoded = mutable.HashMap.empty[String, Vector[String]]
    var bytes   = 0L
    // 9.6 (phase 3 follow-up): an adopted class's index entry says so and carries the fingerprint of its encoded
    // specification, by which the registry resolves two modules that adopted the same class.
    val adoptedTasty = adopted.files.map(f => relativeName(f.toAbsolutePath.normalize)).toSet ++ extractor.adoptedJavaFiles
    val fingerprints = mutable.HashMap.empty[String, String]
    classes.foreach { c =>
      val text = SpecCodec.encodeClass(c.spec)
      val back = SpecCodec.decodeClass(Array(text), new TypeFactory, c.classTokens.size, c.id)
      if back != c.spec then throw new GeneratorException("round trip of the encoded specification of " + c.id + " changed the model: " + difference(c.spec, back))
      encoded(c.id) = SpecCodec.chunks(text, opts.layout.chunkSize)
      bytes += text.length
      if adoptedTasty(c.tasty) then fingerprints(c.id) = fingerprint(text)
    }
    // Phase 5 (11.4): a trait or Java interface is proxyable (its members carry their keys), or not, with the reason.
    val entries = classes.map { c =>
      // Phase 6a (CDI RR-24): the annotation classes on the class's members, for memberAnnotatedWith.
      val withMembers = c.entry.copy(memberAnnotations = Generator.memberAnnotationTypes(c.spec))
      val e = fingerprints.get(c.id).fold(withMembers)(f => withMembers.copy(adopted = true, fingerprint = f))
      val p = extractor.proxyability.get(c.id) match
        case Some(None)    => e.copy(proxyable = true)
        case Some(Some(r)) => e.copy(notProxyable = Some(r))
        case None          => e
      // Generated proxies, milestone 3: why a requesting class has no delegating class proxy (S5) or no intercepted
      // subclass (S4).
      extractor.classReasons.get(c.id).fold(p)((s5, s4) => p.copy(notDelegable = s5, notInterceptable = s4))
    }
    // Phase 5 (11.4): the module's proxy shapes, sorted by their interfaces' binary names, with the members of their
    // generated proxy classes. Milestone 3: a class's own shape (S5) among them, and the intercepted subclasses (S4).
    val shapes     = extractor.proxyShapes.values.toVector
    val shapeSpecs = shapes.map(s => com.anjunar.scalaee.reflection.internal.ProxyShapeSpec(
      s.interfaces.map(_.id), s.members.map(m => com.anjunar.scalaee.reflection.internal.ProxyMemberSpec(m.owner, m.kind, m.member))))
    val intercepted      = extractor.intercepted.values.toVector
    val interceptedSpecs = intercepted.map(i => com.anjunar.scalaee.reflection.internal.InterceptedSpec(
      i.cls.id, i.members.map(m => com.anjunar.scalaee.reflection.internal.ProxyMemberSpec(m.owner, m.kind, m.member)), i.constructor))
    val notInherited = extractor.notInherited.toList
    // 8.5, phase 2: annotation classes without descriptor, with the slot of the class that carries their meta-annotations.
    val metaEntries = extractor.metaAnnotations.toList.flatMap { (tpe, carrier, metas) =>
      val slot = classes.indexWhere(_.id == carrier)
      if slot < 0 then None else Some(com.anjunar.scalaee.reflection.internal.MetaAnnotationEntry(tpe, slot, metas))
    }.sortBy(_.annotationType)
    val indexText = SpecCodec.encodeIndex(entries, notInherited, metaEntries, shapeSpecs, interceptedSpecs, membersIndexed = true)
    if SpecCodec.decodeModuleIndex(Array(indexText), opts.moduleId) !=
        com.anjunar.scalaee.reflection.internal.ModuleIndex(entries.toVector, notInherited, metaEntries, shapeSpecs, interceptedSpecs, membersIndexed = true) then
      throw new GeneratorException("round trip of the encoded module index changed it")
    val indexChunks = SpecCodec.chunks(indexText, opts.layout.chunkSize)
    bytes += indexText.length
    // Phase 4 (6.5, 9.4): the module's type information, with its round trip proven like the specifications'.
    val typeInfos = extractor.typeInfos.values.toVector
    val typesText = if typeInfos.isEmpty then "" else SpecCodec.encodeTypes(typeInfos)
    if typeInfos.nonEmpty && SpecCodec.decodeTypes(Array(typesText), new TypeFactory, opts.moduleId) != typeInfos then
      throw new GeneratorException("round trip of the encoded type information changed it")
    val typeChunks = if typeInfos.isEmpty then Vector.empty else SpecCodec.chunks(typesText, opts.layout.chunkSize)

    val files = mutable.LinkedHashMap.empty[Path, String]
    // A module without described classes and without proxy shapes contributes nothing, not even a service entry.
    val hasProxies = shapes.nonEmpty || intercepted.nonEmpty
    if classes.nonEmpty || hasProxies then
      classes.groupBy(c => (c.metadataPackage, c.fileStem, c.tasty)).toList.sortBy(_._1._3).foreach { case ((pkg, stem, tasty), cs) =>
        val dir = pkg.split('.').filter(_.nonEmpty).foldLeft(opts.sourcesOut)(_.resolve(_))
        files(dir.resolve(stem + "$$Reflection.scala")) = Emitter.classFile(tasty, pkg, cs.sortBy(_.id), encoded, opts.layout, Emitter.abiVersion(classes))
      }
      val moduleDir = Emitter.modulePackage(opts.moduleId).split('.').foldLeft(opts.sourcesOut)(_.resolve(_))
      files(moduleDir.resolve("Module.scala")) = Emitter.moduleFile(opts.moduleId, classes, indexChunks, opts.layout, Emitter.abiVersion(classes), hasProxies, typeChunks)
      files(opts.resourcesOut.resolve("META-INF").resolve("services").resolve("com.anjunar.scalaee.reflection.spi.MetadataModule")) =
        Emitter.serviceFile(opts.moduleId)
      // Phase 3 (9.2, Q-24): the build manifest for downstream generators and for the build's module list.
      // Phase 5 (RR-4): the proxyability of the module's traits, for downstream generators.
      val binaryNames = classes.map(c => c.id -> c.spec.binaryName).toMap
      val manifest = BuildManifest(
        opts.moduleId, Emitter.abiVersion(classes), classes.map(_.spec.binaryName).toVector, extractor.ancestorHashes.toVector,
        extractor.proxyability.toVector.collect { case (id, None) if binaryNames.contains(id) => binaryNames(id) },
        extractor.proxyability.toVector.collect { case (id, Some(r)) if binaryNames.contains(id) => (binaryNames(id), r) },
        extractor.proxyMembers.toVector.collect { case (id, ms) if binaryNames.contains(id) => ms.map(m => (binaryNames(id), m)) }.flatten,
        // Phase 6a (RR-29): the members of the classes a generated class of another module can extend.
        extractor.classMembers.toVector.collect { case (id, ms) if binaryNames.contains(id) => ms.map(m => (binaryNames(id), m)) }.flatten
      )
      files(BuildManifest.path(opts.moduleId).split('/').foldLeft(opts.resourcesOut)(_.resolve(_))) = manifest.render
      // Phase 6a (RR-12): the source positions of the classes and their members, for build-time tools; the runtime never
      // reads them. An inherited member has the position of its declaration, the same in every class that lists it.
      val positions = classes.flatMap(c => c.positions.iterator.map((id, p) => Generator.positionSpec(id, p))).distinctBy(_.id)
      files(com.anjunar.scalaee.reflection.SourcePositions.resource(opts.moduleId).split('/').foldLeft(opts.resourcesOut)(_.resolve(_))) =
        SpecCodec.encodePositions(positions)
      // Generated proxies (10.1): the proxy classes, the same on every platform. No service file and no native-image
      // registration: the module class returns them, and they are ordinary classes.
      if hasProxies then
        files(moduleDir.resolve("Proxies.scala")) = Emitter.proxiesFile(opts.moduleId, shapes, intercepted, opts.layout, Emitter.abiVersion(classes))

    val (written, unchanged) = write(files)
    val keep    = files.keySet.map(_.toAbsolutePath.normalize).toSet
    val deleted = List(opts.sourcesOut, opts.resourcesOut).map(prune(_, keep)).sum
    // distinct: a copied annotation (8.7) without a typed instance is reported once per class it is copied into.
    val sortedDiagnostics = diagnostics.toList.distinct.sortBy(d => (d.position, d.code, d.message))
    opts.diagnostics.foreach { f =>
      val text = sortedDiagnostics.map(_.render + "\n").mkString
      replace(f, text.getBytes(UTF_8))
    }
    opts.archive.foreach(a => Archive.write(a, archiveEntries(opts, files, sortedDiagnostics)))
    opts.report.foreach { f =>
      // The report shows what the runtime will read: the model decoded from the generated chunks.
      val decodedIndex = SpecCodec.decodeModuleIndex(indexChunks.toArray, opts.moduleId)
      val decoded = classes.map { c =>
        (SpecCodec.decodeClass(encoded(c.id).toArray, new TypeFactory, c.classTokens.size, c.id), c.classTokens, encoded(c.id).map(_.length).sum)
      }
      val decodedTypes = if typeChunks.isEmpty then Vector.empty else SpecCodec.decodeTypes(typeChunks.toArray, new TypeFactory, opts.moduleId)
      replace(f, Report.render(opts.moduleId, Emitter.abiVersion(classes), decodedIndex, decoded, indexText.length, extractor.javaAnnotations.toList,
        decodedTypes, typesText.length, extractor.typeInfoProblems.toVector).getBytes(UTF_8))
    }
    Result(classes.size, written, unchanged, deleted, sortedDiagnostics, (System.nanoTime() - start) / 1000000L, bytes, typesText.length.toLong, typeInfos.size)

  /** A small TASTy file of scala-ee-reflection-api, copied out of the class path into a temporary directory (P6). */
  private val CarrierEntry = "com/anjunar/scalaee/reflection/annotation/notInherited.tasty"

  private def carrierTasty(classpath: List[String]): Option[Path] =
    classpath.iterator.flatMap { entry =>
      val p = java.nio.file.Paths.get(entry)
      val bytes: Option[Array[Byte]] =
        if Files.isDirectory(p) then
          val f = p.resolve(CarrierEntry)
          if Files.isRegularFile(f) then Some(Files.readAllBytes(f)) else None
        else if Files.isRegularFile(p) && entry.endsWith(".jar") then
          Using.resource(new java.util.zip.ZipFile(p.toFile))(z => Option(z.getEntry(CarrierEntry)).map(e => z.getInputStream(e).readAllBytes()))
        else None
      bytes.map { b =>
        val dir  = Files.createTempDirectory("scala-ee-reflection-carrier")
        val file = dir.resolve("notInherited.tasty")
        Files.write(file, b)
        file.toAbsolutePath.normalize
      }
    }.nextOption()

  /** The entries of the archive (phase 3, [[Archive]]): every generated source and resource under its path relative to
    * its output directory, and the diagnostics file under its file name.
    */
  private def archiveEntries(opts: Options, files: collection.Map[Path, String], diagnostics: List[Diagnostic]): Seq[(String, Array[Byte])] =
    val sources   = opts.sourcesOut.toAbsolutePath.normalize
    val resources = opts.resourcesOut.toAbsolutePath.normalize
    def rel(root: Path, p: Path): String = root.relativize(p).toString.replace('\\', '/')
    val generated = files.toSeq.map { (path, text) =>
      val p = path.toAbsolutePath.normalize
      val name =
        if p.startsWith(sources) then Archive.Sources + rel(sources, p)
        else if p.startsWith(resources) then Archive.Resources + rel(resources, p)
        else throw new GeneratorException("generated file outside the output directories: " + p)
      name -> text.getBytes(UTF_8)
    }
    val diagnosticsFile = opts.diagnostics.toSeq.map { f =>
      (Archive.Diagnostics + f.getFileName.toString) -> diagnostics.map(_.render + "\n").mkString.getBytes(UTF_8)
    }
    generated ++ diagnosticsFile

  /** The `SymbolId`s that occur as the element type of an array (`scala/Array#`) in a property, parameter or result type
    * of a described member of the module, at any depth (`Array[Array[C]]`, `List[Array[C]]`).
    */
  private def arrayElements(classes: Seq[Described]): Set[String] =
    val found = mutable.HashSet.empty[String]
    def visit(t: Type): Unit = t match
      case Type.Applied(Type.Class(s), Seq(e)) if s.value == "scala/Array#" =>
        e match
          case Type.Class(c)                  => found += c.value
          case Type.Applied(Type.Class(c), _) => found += c.value
          case _                              => ()
        visit(e)
      case Type.Applied(c, args)  => visit(c); args.foreach(visit)
      case Type.Wildcard(lo, hi)  => visit(lo); visit(hi)
      case Type.Union(ms)         => ms.foreach(visit)
      case Type.Intersection(ms)  => ms.foreach(visit)
      case Type.ByName(u)         => visit(u)
      case Type.Repeated(e)       => visit(e)
      case Type.Annotated(u, _)   => visit(u)
      case Type.Opaque(_, args)   => args.foreach(visit)
      case Type.Lambda(_, body)   => visit(body)
      case _                      => ()
    classes.foreach { c =>
      c.spec.properties.foreach(p => visit(p.tpe))
      c.spec.constructors.foreach(k => k.parameters.foreach(p => visit(p.tpe)))
      c.spec.methods.foreach { m => visit(m.returnType); m.parameters.foreach(p => visit(p.tpe)) }
    }
    found.toSet

  /** The first field in which two models differ, for the round-trip error. */
  private def difference(expected: ClassSpec, actual: ClassSpec): String =
    val names = expected.productElementNames.toVector
    val i     = names.indices.find(i => expected.productElement(i) != actual.productElement(i))
    i.fold("no field differs")(i => names(i) + ": expected " + expected.productElement(i) + ", decoded " + actual.productElement(i))

  // ---------------------------------------------------------------------------------------------------------------
  // Stage 4: validation. Members outside the renderable subset are kept as metadata, marked not invocable and
  // reported with their position (4.2 item 6, 12.5); nothing is dropped silently. Annotation instances are numbered.

  /** Scala.js (docs/platforms/scalajs-core.md, milestone 3): why a `@static` field is not readable there. Scala 3's
    * Scala.js back end (3.9.0 with Scala.js 1.23.0) stops with an AssertionError ("Trying to access the this of another
    * class") on any read or write of a `@static` field from outside its class, in application code as in a generated
    * getter or setter.
    */
  private[compiler] val JsStaticField =
    "a @static field is read and written only inside its class on Scala.js (Scala 3's Scala.js back end fails on any other access)"

  private[compiler] def validate(c: Described, diagnostics: mutable.ArrayBuffer[Diagnostic], platform: String = "jvm"): Described =
    val spec = c.spec
    val env  = Emitter.classEnv(spec).withOpaques(c.opaques)
    val unboundedClassParams = spec.typeParameters.filter(tp => Renderer.source(tp.upperBound, Env.empty).isEmpty)
    // A higher-kinded class type parameter (`CC[x] <: IterableOps[x, CC, CC[x]]`) has no argument the dispatch casts
    // could use: `C[?]` for it does not type-check (recursion limit). Such a class has no direct case that takes a
    // target (milestone 8, found by the corpus run); since phase 6 its members go through generic helpers ([[Generic]]).
    val targetless: Option[String] =
      spec.typeParameters.find(tp => Generic.higherKinded(tp.upperBound) || Generic.higherKinded(tp.lowerBound))
        .map(tp => "class type parameter " + tp.name + " is higher-kinded with a bound outside the renderable subset")
    // Phase 6: the members dispatched through a generic helper, by id.
    val generic = mutable.LinkedHashSet.empty[String]
    // Where the direct case has a problem, a generic helper may have none; the helper's problem is the reason then.
    def orGeneric(id: String, direct: Option[String], helper: => Option[String]): Option[String] =
      direct match
        case None => None
        case Some(_) =>
          val h = helper
          if h.isEmpty then generic += id
          h
    def report(code: String, severity: String, position: String, message: String): Unit =
      diagnostics += Diagnostic(code, severity, position, message)
    def signatureProblem(parameters: Seq[com.anjunar.scalaee.reflection.internal.ParameterSpec], typeParameterBounds: Seq[Type], eenv: Env): Option[String] =
      val badBound = typeParameterBounds.find(b => Renderer.source(b, Env.empty).isEmpty)
      val badParam = parameters.find(p => Renderer.source(p.tpe, eenv).isEmpty || Renderer.erasure(p.tpe, eenv).isEmpty)
      // By-name parameters (10.3): the argument is a Function0, handed on through the SPI's ByNameCall, so generated
      // code needs no closure of its own (docs/phase1/completion.md, milestone 2).
      badBound
        .map(b => "type parameter bound " + b.show + " is outside the renderable subset")
        .orElse(badParam.map(p => "parameter " + p.name + ": " + p.tpe.show + " is outside the renderable subset"))

    // A private or protected member is dispatched by the class author's accessor (ADR-027), which casts the arguments
    // itself: the generated case passes the argument array on, so only the run-time classes of the parameters, which
    // the runtime validates against, must exist. The accessor's own reasons (inline, by-name, repeated, F-bounded) are
    // in `notInvocable` already.
    def privateProblem(parameters: Seq[com.anjunar.scalaee.reflection.internal.ParameterSpec], eenv: Env): Option[String] =
      parameters.find(p => Renderer.erasure(p.tpe, eenv).isEmpty).map(p => "parameter " + p.name + ": " + p.tpe.show + " has no run-time class")
    def isPrivate(v: com.anjunar.scalaee.reflection.Visibility): Boolean = v != com.anjunar.scalaee.reflection.Visibility.Public

    // 10.3: an invocable public executable with defaults gets a `…WithDefaults` case at its own index where the
    // extractor found every default getter callable; otherwise it stays invocable with every argument given (R109).
    def defaultsIndex(id: String, index: Int, visibility: com.anjunar.scalaee.reflection.Visibility, parameters: Seq[com.anjunar.scalaee.reflection.internal.ParameterSpec], what: String): Int =
      if index < 0 || isPrivate(visibility) || !parameters.exists(_.hasDefault) then -1
      else if generic(id) then
        // Phase 6: `DefaultArguments.get` applies a default getter to the upper bounds of its type parameters, which a
        // member that needs a generic helper does not have.
        report(Diagnostic.DefaultsNotFillable, "warning", c.position(id), what + " " + id + ": omitted arguments cannot take their defaults: its default getters take type parameters that have no renderable instantiation (it is dispatched through a generic helper)")
        -1
      else
        c.defaultGetters.get(id) match
          case Some(Right(_)) => index
          case Some(Left(why)) =>
            report(Diagnostic.DefaultsNotFillable, "warning", c.position(id), what + " " + id + ": omitted arguments cannot take their defaults: " + why)
            -1
          case None =>
            report(Diagnostic.DefaultsNotFillable, "warning", c.position(id), what + " " + id + ": omitted arguments cannot take their defaults: no default getters found")
            -1

    val constructors = spec.constructors.map { k =>
      val reason =
        if isPrivate(k.visibility) then k.notInvocable.orElse(privateProblem(k.parameters, env))
        else
          k.notInvocable.orElse(
            orGeneric(
              k.id,
              (if unboundedClassParams.nonEmpty then Some("type parameter " + unboundedClassParams.head.name + " has a bound outside the renderable subset") else None)
                .orElse(signatureProblem(k.parameters, Nil, env)),
              Generic.problem(spec, k.id, Nil, k.parameters, env)
            )
          )
      reason.foreach { r =>
        if r != "abstract class" then report(Diagnostic.NotInvocable, "warning", c.position(k.id), "constructor " + k.id + " is not invocable: " + r)
      }
      if reason.isDefined then k.copy(index = -1, notInvocable = reason)
      else k.copy(defaultsIndex = defaultsIndex(k.id, k.index, k.visibility, k.parameters, "constructor"))
    }
    val methods = spec.methods.map { m =>
      val menv = Emitter.methodEnv(spec, m).withOpaques(c.opaques)
      val reason =
        if isPrivate(m.visibility) then m.notInvocable.orElse(privateProblem(m.parameters, menv))
        else
          m.notInvocable
            .orElse(
              orGeneric(
                m.id,
                targetless
                  .orElse(signatureProblem(m.parameters, m.typeParameters.map(_.upperBound), menv))
                  .orElse(
                    // Instantiated at its upper bound, a type parameter with a lower bound (`B >: A <: AnyRef`) may
                    // violate it (milestone 8, `List.mapConserve`).
                    m.typeParameters
                      .find(tp => tp.lowerBound != Type.Class(Type.NothingSymbol) && tp.upperBound != Type.Class(Type.AnySymbol))
                      .map(tp => "type parameter " + tp.name + " has a lower bound and an upper bound")
                  ),
                Generic.problem(spec, m.id, m.typeParameters, m.parameters, menv)
              )
            )
            .orElse(
              // A context function result would be applied to a given at the call in generated code (milestone 8).
              if Renderer.isContextFunction(m.returnType) then Some("result type " + m.returnType.show + " is a context function type") else None
            )
      if reason.isDefined then generic -= m.id
      reason.foreach { r =>
        val severity = if r == "inline method" then "info" else "warning"
        report(Diagnostic.NotInvocable, severity, c.position(m.id), "method " + m.id + " is not invocable: " + r)
      }
      if reason.isDefined then m.copy(index = -1, notInvocable = reason)
      else m.copy(defaultsIndex = defaultsIndex(m.id, m.index, m.visibility, m.parameters, "method"))
    }
    val properties = spec.properties.map { p0 =>
      // A property the generated class cannot read: its type is a context function (milestone 8), or, in a class with a
      // higher-kinded type parameter, the generic helper's type parameter clause cannot be written. Neither writable nor
      // updatable then. On Scala.js also a `@static` field (JsStaticField), reported as info: nothing in the class can
      // change it.
      val unreadable =
        if isPrivate(p0.visibility) then None
        else
          (if Renderer.isContextFunction(p0.tpe) then Some("its type " + p0.tpe.show + " is a context function type") else None)
            .orElse(if platform == "js" && p0.field.exists(_.isStatic) then Some(JsStaticField) else None)
            .orElse(orGeneric(p0.id, targetless, Generic.clause(spec, p0.id, Nil).left.toOption))
      val p = unreadable match
        case Some(r) =>
          generic -= p0.id
          report(Diagnostic.NotReadable, if r == JsStaticField then "info" else "warning", c.position(p0.id), "property " + p0.id + " is not readable: " + r)
          p0.copy(setter = -1, updater = -1, notReadable = Some(r))
        case None =>
          p0.notReadable.foreach(r => report(Diagnostic.NotReadable, if r == "inline method" then "info" else "warning", c.position(p0.id), "property " + p0.id + " is not readable: " + r))
          p0
      // Phase 6: a property whose type the direct setter cannot cast to (a type parameter with an F-bound) is written
      // and updated through a generic helper where one can be written.
      val direct = Renderer.source(p.tpe, env).isDefined
      if !direct && !isPrivate(p.visibility) && p.notReadable.isEmpty && (p.setter >= 0 || p.updater >= 0) && Generic.propertyProblem(spec, p.id, p.tpe).isEmpty then
        generic += p.id
      val typed = if generic(p.id) then Generic.render(p.tpe, spec, p.id).isDefined else direct
      val writable =
        if p.setter >= 0 && !isPrivate(p.visibility) && !typed then
          report(Diagnostic.NotWritable, "warning", c.position(p.id), "property " + p.id + " is described as read-only: its type " + p.tpe.show + " is outside the renderable subset")
          p.copy(setter = -1)
        else p
      if writable.updater >= 0 && (!typed || (unboundedClassParams.nonEmpty && !generic(p.id))) then
        report(Diagnostic.NotUpdatable, "warning", c.position(p.id), "property " + p.id + " is not updatable: its type " + p.tpe.show + " or a bound of the class is outside the renderable subset")
        writable.copy(updater = -1)
      else writable
    }
    c.copy(spec = numberInstances(spec.copy(constructors = constructors, methods = methods, properties = properties)), generic = generic.toSet)

  /** Numbers the annotation instances of a class in the order documented on `AnnotationSpec.instance`: an annotation
    * whose provisional index is 0 (an instance can be generated) gets the next number, the others keep `-1`.
    */
  private def numberInstances(spec: ClassSpec): ClassSpec =
    // The order is the codec's (SpecCodec.mapAnnotationOccurrences), which `x K` uses as well (phase 6).
    var next = 0
    com.anjunar.scalaee.reflection.internal.SpecCodec.mapAnnotationOccurrences(spec) { (a, _) =>
      if a.instance < 0 then a
      else
        val n = next
        next += 1
        a.copy(instance = n)
    }

  /** Phase 2 (8.2, 8.6): an error diagnostic (an argument outside the subset for an annotation class marked `@reflect`,
    * R102; a malformed `@reflect` annotation class, R115) fails the generator, and with it the build, after the
    * diagnostics are written; nothing else is written.
    */
  /** Structural fingerprint of an adopted class (9.6): 16 lower-case hex digits of the 64-bit FNV-1a hash of its
    * encoded specification, which holds its members, signatures, annotations and kind; two modules that adopted the
    * same version of a class with the same generator have the same text.
    */
  private[compiler] def fingerprint(encodedSpec: String): String =
    var h = 0xcbf29ce484222325L
    var i = 0
    while i < encodedSpec.length do
      h ^= encodedSpec.charAt(i).toLong
      h *= 0x100000001b3L
      i += 1
    String.format(java.util.Locale.ROOT, "%016x", java.lang.Long.valueOf(h))

  /** R111 for a TASTy file the generator cannot read (R4: its classes are left out, the rest is described). Owner's
    * decision on Q-17 (2026-12-02): for a file of the module's own class directory it is an error, which fails the run
    * after the output is written ([[Main]]), so that the build stops instead of running with a registry that lacks the
    * file's classes; the usual cause is R20, a file that incremental compilation left stale, and the repair is a clean
    * build of the module. For an adopted class's file, a library's, it stays a warning.
    */
  private[compiler] def unreadable(own: Boolean, position: String, why: String): Diagnostic =
    if own then
      Diagnostic(
        Diagnostic.Unreadable, "error", position,
        "the classes of this TASTy file of the module are not described: " + why + ". If an annotation class it uses " +
          "changed, incremental compilation left it stale (R20): a clean build of the module repairs it (sbt: clean, then compile)."
      )
    else
      Diagnostic(
        Diagnostic.Unreadable, "warning", position,
        "the classes of this TASTy file are not described: " + why + ". If an annotation class it uses changed, a clean " +
          "build of the module repairs it (docs/ap0/report.md, finding F1)."
      )

  /** Errors that stop the run before anything is written: those of annotation classes marked `@reflect` and their use
    * (8.2, 8.6). R111 errors do not: the run describes the rest and writes its output (R4), and fails afterwards.
    */
  private def failOnErrors(diagnostics: List[Diagnostic], opts: Options): Unit =
    val errors = diagnostics.distinct.filter(d => d.severity == "error" && d.code != Diagnostic.Unreadable).sortBy(d => (d.position, d.code, d.message))
    if errors.nonEmpty then
      opts.diagnostics.foreach { f =>
        val all = diagnostics.distinct.sortBy(d => (d.position, d.code, d.message))
        replace(f, all.map(_.render + "\n").mkString.getBytes(UTF_8))
      }
      throw new GeneratorException(errors.size.toString + " error(s) in annotation classes marked @reflect or their use:\n" + errors.map(_.render).mkString("\n"))

  private def duplicates(classes: List[Described]): Unit =
    val names = classes.groupBy(c => c.metadataPackage + "." + c.metadataName).filter(_._2.size > 1)
    if names.nonEmpty then throw new GeneratorException("duplicate classes: " + names.keys.toList.sorted.mkString(", "))

  // ---------------------------------------------------------------------------------------------------------------
  // Output: rewrite only files whose bytes differ; delete before writing; prune what was not generated.

  private def write(files: collection.Map[Path, String]): (Int, Int) =
    var written   = 0
    var unchanged = 0
    for (path, text) <- files do
      if replace(path, text.getBytes(UTF_8)) then written += 1 else unchanged += 1
    (written, unchanged)

  /** Writes `bytes` to `path` unless it already holds them. Deletes first: a file restored from sbt's action cache can
    * be a link into the cache, and writing through it would corrupt the cache entry.
    */
  private def replace(path: Path, bytes: Array[Byte]): Boolean =
    if Files.isRegularFile(path) && java.util.Arrays.equals(Files.readAllBytes(path), bytes) then false
    else
      Files.deleteIfExists(path)
      Files.createDirectories(path.getParent)
      Files.write(path, bytes)
      true

  /** Deletes every file under `root` that is not in `keep`, then empty directories. Returns the number of files. */
  private def prune(root: Path, keep: Set[Path]): Int =
    if !Files.isDirectory(root) then 0
    else
      val all   = Using.resource(Files.walk(root))(_.iterator.asScala.toList)
      val stale = all.filter(p => !Files.isDirectory(p) && !keep(p.toAbsolutePath.normalize))
      stale.foreach(Files.delete)
      all.filter(p => Files.isDirectory(p) && p != root).sortBy(-_.getNameCount).foreach { d =>
        val empty = Using.resource(Files.list(d))(s => !s.iterator.hasNext)
        if empty then Files.delete(d)
      }
      stale.size
