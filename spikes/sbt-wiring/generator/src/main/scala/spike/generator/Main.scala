package spike.generator

import java.io.File
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}
import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.quoted.*
import scala.tasty.inspector.*
import scala.util.Using

/**
 * Dummy generator of the sbt-wiring spike. The content it writes is a stand-in; the mechanics are
 * the real ones: it enumerates the `.tasty` files of a class directory, reads them with the TASTy
 * Inspector of whatever Scala version is on its class path, and writes deterministic Scala sources
 * and resources into directories it owns.
 *
 * Command-line contract (all options required):
 * {{{
 *   --classes <dir>          class directory of the module (Compile products)
 *   --classpath <entries>    dependency class path, separated by File.pathSeparator
 *   --sources-out <dir>      directory for generated Scala sources (owned by the generator)
 *   --resources-out <dir>    directory for generated resources (owned by the generator)
 *   --module-id <id>         module id, used for the module class and the service entry
 * }}}
 */
object Main:

  def main(args: Array[String]): Unit =
    val (code, report) = runWithReport(args)
    println(report)
    if code != 0 then sys.exit(code)

  /** Entry point for in-process use: never calls `System.exit`, returns a one-line report. */
  def runWithReport(args: Array[String]): (Int, String) =
    try
      val opts = parse(args.toList)
      val result = generate(opts)
      (0, result.summary)
    catch case e: GeneratorException => (1, s"error: ${e.getMessage}")

  /** Same as [[runWithReport]], as a Java-friendly static method: returns "<code>|<report>". */
  def run(args: Array[String]): String =
    val (code, report) = runWithReport(args)
    s"$code|$report"

  final class GeneratorException(msg: String) extends RuntimeException(msg)

  final case class Options(
      classes: Path,
      classpath: List[String],
      sourcesOut: Path,
      resourcesOut: Path,
      moduleId: String
  )

  private def parse(args: List[String]): Options =
    val map = args.grouped(2).map {
      case List(k, v) if k.startsWith("--") => k.drop(2) -> v
      case other => throw GeneratorException(s"bad arguments: ${other.mkString(" ")}")
    }.toMap
    def req(k: String) = map.getOrElse(k, throw GeneratorException(s"missing --$k"))
    Options(
      classes = Paths.get(req("classes")),
      classpath = req("classpath").split(File.pathSeparator).toList.filter(_.nonEmpty),
      sourcesOut = Paths.get(req("sources-out")),
      resourcesOut = Paths.get(req("resources-out")),
      moduleId = req("module-id")
    )

  /** What the generator learned about one top-level class. */
  final case class ClassInfo(
      pkg: String,
      name: String,
      typeParams: Int,
      fields: List[String],
      tasty: String
  ):
    def fullName: String = if pkg.isEmpty then name else s"$pkg.$name"
    def ref: String = if pkg.isEmpty then name else s"_root_.$pkg.$name"
    def applied: String = if typeParams == 0 then ref else ref + List.fill(typeParams)("?").mkString("[", ", ", "]")
    def reflectionRef: String = if pkg.isEmpty then s"`$name$$$$Reflection`" else s"_root_.$pkg.`$name$$$$Reflection`"

  final case class Result(classes: Int, written: Int, unchanged: Int, deleted: Int):
    def summary: String = s"classes=$classes written=$written unchanged=$unchanged deleted=$deleted"

  def generate(opts: Options): Result =
    val classDir = opts.classes.toAbsolutePath.normalize
    val tastyFiles =
      if Files.isDirectory(classDir) then
        Using.resource(Files.walk(classDir))(_.iterator.asScala.filter(p => p.toString.endsWith(".tasty")).toList)
          .map(_.toAbsolutePath.normalize)
          .sortBy(p => relative(classDir, p))
      else Nil

    val collector = new Collector(classDir)
    if tastyFiles.nonEmpty then
      val ok = TastyInspector.inspectAllTastyFiles(
        tastyFiles.map(_.toString),
        Nil,
        classDir.toString :: opts.classpath
      )(collector)
      if !ok then throw GeneratorException("TASTy inspection reported errors")

    val classes = collector.classes.toList.sortBy(_.fullName)
    val files = mutable.LinkedHashMap.empty[Path, String]
    Files.createDirectories(opts.sourcesOut)
    Files.createDirectories(opts.resourcesOut)
    // A module without described classes contributes nothing, not even a service entry.
    if classes.nonEmpty then
      for c <- classes do
        val dir = c.pkg.split('.').filter(_.nonEmpty).foldLeft(opts.sourcesOut)(_.resolve(_))
        files(dir.resolve(s"${c.name}$$$$Reflection.scala")) = renderClass(c)
      val modulePkg = s"spike.generated.${sanitize(opts.moduleId)}"
      val moduleDir = modulePkg.split('.').foldLeft(opts.sourcesOut)(_.resolve(_))
      files(moduleDir.resolve("Module.scala")) = renderModule(modulePkg, opts.moduleId, classes)
      files(opts.resourcesOut.resolve("META-INF").resolve("services").resolve("spike.Marker")) =
        s"$modulePkg.Module\n"

    var written = 0
    var unchanged = 0
    for (path, text) <- files do
      val bytes = text.getBytes(UTF_8)
      if Files.isRegularFile(path) && java.util.Arrays.equals(Files.readAllBytes(path), bytes) then unchanged += 1
      else
        // Delete first: a file restored from sbt's action cache can be a link into the cache,
        // and writing through it would corrupt the cache entry.
        Files.deleteIfExists(path)
        Files.createDirectories(path.getParent)
        Files.write(path, bytes)
        written += 1

    val keep = files.keySet.map(_.toAbsolutePath.normalize).toSet
    val deleted = List(opts.sourcesOut, opts.resourcesOut).map(prune(_, keep)).sum
    Result(classes.size, written, unchanged, deleted)

  /** Deletes every file under `root` that is not in `keep`, then empty directories. Returns the count. */
  private def prune(root: Path, keep: Set[Path]): Int =
    if !Files.isDirectory(root) then 0
    else
      val all = Using.resource(Files.walk(root))(_.iterator.asScala.toList)
      val stale = all.filter(p => !Files.isDirectory(p) && !keep(p.toAbsolutePath.normalize))
      stale.foreach(Files.delete)
      all.filter(p => Files.isDirectory(p) && p != root).sortBy(-_.getNameCount).foreach { d =>
        Using.resource(Files.list(d))(s => if !s.iterator.hasNext then Files.delete(d))
      }
      stale.size

  private def relative(base: Path, p: Path): String =
    base.relativize(p).toString.replace('\\', '/')

  private def sanitize(id: String): String =
    val s = id.map(ch => if ch.isLetterOrDigit || ch == '_' then ch else '_')
    if s.isEmpty || s.head.isDigit then "m" + s else s

  private def quote(s: String): String =
    "\"" + s.flatMap {
      case '"' => "\\\""
      case '\\' => "\\\\"
      case ch => ch.toString
    } + "\""

  private val header = "// GENERATED by the anjunar-reflection sbt-wiring spike. Do not edit."

  def renderClass(c: ClassInfo): String =
    val sb = new StringBuilder
    sb ++= header ++= "\n"
    sb ++= s"// Source: ${c.tasty}\n"
    if c.pkg.nonEmpty then sb ++= s"package ${c.pkg}\n"
    sb ++= "\n"
    sb ++= s"final class `${c.name}$$$$Reflection`:\n"
    sb ++= s"  val runtimeClass: Class[?] = classOf[${c.applied}]\n"
    sb ++= s"  val fieldNames: Array[String] = Array[String](${c.fields.map(quote).mkString(", ")})\n"
    sb ++= s"  def get(target: ${c.applied}, field: String): Any = field match\n"
    for f <- c.fields do sb ++= s"    case ${quote(f)} => target.$f\n"
    sb ++= "    case _ => throw new _root_.java.util.NoSuchElementException(field)\n"
    sb.toString

  def renderModule(pkg: String, moduleId: String, classes: List[ClassInfo]): String =
    val sb = new StringBuilder
    sb ++= header ++= "\n"
    sb ++= s"package $pkg\n\n"
    sb ++= "final class Module extends _root_.spike.Marker:\n"
    sb ++= s"  def moduleId: String = ${quote(moduleId)}\n\n"
    sb ++= "  def describedClasses: Array[Class[?]] = Array[Class[?]](\n"
    for c <- classes do sb ++= s"    new ${c.reflectionRef}().runtimeClass,\n"
    sb ++= "  )\n\n"
    sb ++= "  def fieldNames(cls: Class[?]): Array[String] =\n"
    for c <- classes do sb ++= s"    if cls eq classOf[${c.applied}] then return new ${c.reflectionRef}().fieldNames\n"
    sb ++= "    Array.empty[String]\n\n"
    sb ++= "  def get(target: AnyRef, field: String): Any =\n"
    sb ++= "    val cls = target.getClass\n"
    for c <- classes do
      sb ++= s"    if cls eq classOf[${c.applied}] then return new ${c.reflectionRef}().get(target.asInstanceOf[${c.applied}], field)\n"
    sb ++= "    throw new IllegalArgumentException(\"not described: \" + cls.getName)\n"
    sb.toString

  /** Collects public top-level classes and traits with their public fields, declared or inherited. */
  private final class Collector(classDir: Path) extends Inspector:
    val classes = mutable.ArrayBuffer.empty[ClassInfo]

    def inspect(using Quotes)(tastys: List[Tasty[quotes.type]]): Unit =
      import quotes.reflect.*

      object collect extends TreeAccumulator[List[Symbol]]:
        def foldTree(acc: List[Symbol], tree: Tree)(owner: Symbol): List[Symbol] = tree match
          case _: DefDef | _: ValDef => acc // skips method bodies, so local classes are never seen
          case cd: ClassDef => foldOverTree(cd.symbol :: acc, cd)(owner)
          case _ => foldOverTree(acc, tree)(owner)

      def isPublic(s: Symbol): Boolean =
        !s.flags.is(Flags.Private) && !s.flags.is(Flags.Protected) && !s.flags.is(Flags.Local) &&
          s.privateWithin.isEmpty && !s.flags.is(Flags.Synthetic)

      for tasty <- tastys do
        val tastyRel = relative(classDir, Paths.get(tasty.path).toAbsolutePath.normalize)
        val found = collect.foldTree(Nil, tasty.ast)(Symbol.noSymbol)
        for sym <- found
          if sym.owner.isPackageDef && !sym.flags.is(Flags.Module) && isPublic(sym)
        do
          val pkg = sym.owner.fullName match
            case "<empty>" | "_root_" => ""
            case other => other
          val typeParams = sym.primaryConstructor.paramSymss.flatten.count(_.isTypeParam)
          val fields = sym.fieldMembers
            .filter(f => isPublic(f) && !f.name.contains('$'))
            .map(_.name)
            .distinct
            .sorted
          classes += ClassInfo(pkg, sym.name, typeParams, fields, tastyRel)
end Main
