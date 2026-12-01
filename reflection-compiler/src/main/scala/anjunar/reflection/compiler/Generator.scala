package anjunar.reflection.compiler

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.tasty.inspector.TastyInspector
import scala.util.Using

import anjunar.reflection.Type
import anjunar.reflection.compiler.Renderer.Env

final class GeneratorException(message: String) extends RuntimeException(message)

/** Command-line options (12.4).
  *
  * @param classes      class directory of the module
  * @param classpath    dependency classpath of the module (needed by the inspector to resolve referenced symbols)
  * @param sourcesOut   directory owned by the generator for Scala sources
  * @param resourcesOut directory owned by the generator for resources
  * @param moduleId     module id `[a-z][a-z0-9_]*` (P9)
  * @param diagnostics  optional file for the diagnostics, one per line
  */
final case class Options(
    classes: Path,
    classpath: List[String],
    sourcesOut: Path,
    resourcesOut: Path,
    moduleId: String,
    diagnostics: Option[Path]
)

final case class Result(classes: Int, written: Int, unchanged: Int, deleted: Int, diagnostics: List[Diagnostic], millis: Long):
  def summary: String =
    val warnings = diagnostics.count(_.severity == "warning")
    "classes=" + classes + " written=" + written + " unchanged=" + unchanged + " deleted=" + deleted +
      " warnings=" + warnings + " infos=" + (diagnostics.size - warnings) + " generator-ms=" + millis

/** The pipeline of section 4.1: discover, extract, model, validate, emit; then write the output deterministically. */
object Generator:

  private val ModuleIdPattern = "[a-z][a-z0-9_]*".r

  def generate(opts: Options): Result =
    val start = System.nanoTime()
    if !ModuleIdPattern.matches(opts.moduleId) then throw new GeneratorException("module id must match [a-z][a-z0-9_]*: " + opts.moduleId)
    val classDir = opts.classes.toAbsolutePath.normalize
    val tastyFiles =
      if Files.isDirectory(classDir) then
        Using.resource(Files.walk(classDir))(_.iterator.asScala.filter(_.toString.endsWith(".tasty")).toList)
          .map(_.toAbsolutePath.normalize)
          .sortBy(p => classDir.relativize(p).toString.replace('\\', '/'))
      else Nil

    val extractor = new Extractor(classDir)
    if tastyFiles.nonEmpty then
      val ok = TastyInspector.inspectAllTastyFiles(tastyFiles.map(_.toString), Nil, classDir.toString :: opts.classpath)(extractor)
      if !ok then
        throw new GeneratorException(
          "the TASTy inspector reported errors (printed above). The class directory holds TASTy that does not type-check " +
            "against the current classpath. Known cause: after a change to an annotation class, incremental compilation " +
            "does not recompile the classes that use the annotation (docs/ap0/report.md, finding F1); a clean build of " +
            "the module repairs it."
        )

    val diagnostics = mutable.ArrayBuffer.from(extractor.diagnostics)
    val classes     = extractor.classes.toList.map(validate(_, diagnostics)).sortBy(_.id)
    duplicates(classes)

    val files = mutable.LinkedHashMap.empty[Path, String]
    // A module without described classes contributes nothing, not even a service entry.
    if classes.nonEmpty then
      classes.groupBy(c => (c.packageName, c.fileStem, c.tasty)).toList.sortBy(_._1._3).foreach { case ((pkg, stem, tasty), cs) =>
        val dir = pkg.split('.').filter(_.nonEmpty).foldLeft(opts.sourcesOut)(_.resolve(_))
        files(dir.resolve(stem + "$$Reflection.scala")) = Emitter.classFile(tasty, pkg, cs.sortBy(_.id))
      }
      val moduleDir = Emitter.modulePackage(opts.moduleId).split('.').foldLeft(opts.sourcesOut)(_.resolve(_))
      files(moduleDir.resolve("Module.scala")) = Emitter.moduleFile(opts.moduleId, classes)
      files(opts.resourcesOut.resolve("META-INF").resolve("services").resolve("anjunar.reflection.spi.MetadataModule")) =
        Emitter.serviceFile(opts.moduleId)

    val (written, unchanged) = write(files)
    val keep    = files.keySet.map(_.toAbsolutePath.normalize).toSet
    val deleted = List(opts.sourcesOut, opts.resourcesOut).map(prune(_, keep)).sum
    val sortedDiagnostics = diagnostics.toList.sortBy(d => (d.position, d.code, d.message))
    opts.diagnostics.foreach { f =>
      val text = sortedDiagnostics.map(_.render + "\n").mkString
      replace(f, text.getBytes(UTF_8))
    }
    Result(classes.size, written, unchanged, deleted, sortedDiagnostics, (System.nanoTime() - start) / 1000000L)

  // ---------------------------------------------------------------------------------------------------------------
  // Stage 4: validation. Members outside the renderable subset are kept as metadata, marked not invocable and
  // reported with their position (4.2 item 6, 12.5); nothing is dropped silently.

  private def validate(c: ClassModel, diagnostics: mutable.ArrayBuffer[Diagnostic]): ClassModel =
    val env = Emitter.classEnv(c)
    val unboundedClassParams = c.typeParameters.filter(tp => Renderer.source(tp.upperBound, Env.empty).isEmpty)
    def report(code: String, severity: String, position: String, message: String): Unit =
      diagnostics += Diagnostic(code, severity, position, message)
    def signatureProblem(e: ExecutableModel, eenv: Env): Option[String] =
      val badBound = e.typeParamUpperBounds.find(b => Renderer.source(b, Env.empty).isEmpty)
      val badParam = e.parameters.find(p => Renderer.source(p.tpe, eenv).isEmpty || Renderer.erasure(p.tpe, eenv).isEmpty)
      // Every call that passes an argument to a by-name parameter compiles to a closure (invokedynamic), and generated
      // code contains no lambdas (ADR-006, 13.1). 10.3 wants such calls supported: a conflict for the architecture.
      val byName = e.parameters.find(_.tpe.isInstanceOf[Type.ByName])
      badBound
        .map(b => "type parameter bound " + b.show + " is outside the renderable subset")
        .orElse(badParam.map(p => "parameter " + p.name + ": " + p.tpe.show + " is outside the renderable subset"))
        .orElse(byName.map(p => "by-name parameter " + p.name + ": the call would need a closure, and generated code contains no lambdas (ADR-006)"))
    def kindOf(e: ExecutableModel) = if e.name == "<init>" then "constructor" else "method"

    val constructors = c.constructors.map { k =>
      val reason = k.notInvocable
        .orElse(if unboundedClassParams.nonEmpty then Some("type parameter " + unboundedClassParams.head.name + " has a bound outside the renderable subset") else None)
        .orElse(signatureProblem(k, env))
      reason.foreach { r =>
        if r != "abstract class" then report(Diagnostic.NotInvocable, "warning", k.position, "constructor " + k.id + " is not invocable: " + r)
      }
      k.copy(notInvocable = reason)
    }
    val methods = c.methods.map { m =>
      val reason = m.notInvocable.orElse(signatureProblem(m, Emitter.methodEnv(c, m)))
      reason.foreach { r =>
        val severity = if r == "inline method" then "info" else "warning"
        report(Diagnostic.NotInvocable, severity, m.position, kindOf(m) + " " + m.id + " is not invocable: " + r)
      }
      m.copy(notInvocable = reason)
    }
    val properties = c.properties.map { p =>
      if p.writable && Renderer.source(p.tpe, env).isEmpty then
        report(Diagnostic.NotWritable, "warning", p.position, "property " + p.id + " is described as read-only: its type " + p.tpe.show + " is outside the renderable subset")
        p.copy(writable = false)
      else p
    }
    c.copy(constructors = constructors, methods = methods, properties = properties)

  private def duplicates(classes: List[ClassModel]): Unit =
    val names = classes.groupBy(c => c.packageName + "." + c.simpleBinaryName).filter(_._2.size > 1)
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
