package gen

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.quoted.*
import scala.tasty.inspector.*

/** Usage:
  * {{{
  * generate <module-id> <classes-dir> <resources-out> <report-out> <Verify.java> [--index <resource>] [--no-registrations]
  *          [--no-resources] [--no-class-resources]
  * }}}
  * Writes into `resources-out` the module index, one metadata resource per described class and
  * `META-INF/native-image/fx/<module-id>/reachability-metadata.json`; into `report-out` the references, the
  * verifier's verdicts, the class-file members without a TASTy reference, the erasure cross-check and the matrix.
  */
@main def generate(args: String*): Unit =
  val List(moduleId, classesDir, resOut, reportOut, verifier) = args.take(5).toList: @unchecked
  val opts = args.drop(5).toList
  def opt(name: String): Option[String] = opts.sliding(2).collectFirst { case List(`name`, v) => v }
  val indexName = opt("--index").getOrElse(Emit.IndexResource)
  val t0 = System.nanoTime()
  val tasty = Files.walk(Path.of(classesDir)).iterator.asScala.map(_.toString).filter(_.endsWith(".tasty")).toList.sorted
  val cp = System.getProperty("java.class.path").split(java.io.File.pathSeparator).toList
  var module: ModuleM = null
  val inspector = new Inspector:
    def inspect(using q: Quotes)(tastys: List[Tasty[q.type]]): Unit =
      val ex = Extractor(moduleId)(using q)
      module = ex.run(tastys.map(_.ast).asInstanceOf[List[ex.q.reflect.Tree]])
  TastyInspector.inspectAllTastyFiles(tasty, Nil, cp)(inspector)
  val t1 = System.nanoTime()
  val report = Path.of(reportOut)
  Files.createDirectories(report)
  val refsFile = report.resolve("refs.tsv")
  val refs = for c <- module.classes; m <- c.members; r <- m.ref yield
    List(m.id, r.owner, r.kind, r.name, r.desc, r.strategy, r.extra).mkString("\t")
  Files.write(refsFile, refs.asJava, StandardCharsets.UTF_8)
  val javaExe = Path.of(System.getProperty("java.home"), "bin", "java").toString
  val pb = new ProcessBuilder(javaExe, verifier, classesDir, refsFile.toString, report.resolve("verdicts.tsv").toString,
    report.resolve("extras.tsv").toString).inheritIO()
  val exit = pb.start().waitFor()
  if exit != 0 then sys.error("verifier failed with exit code " + exit)
  val t2 = System.nanoTime()
  val verdicts = Files.readAllLines(report.resolve("verdicts.tsv"), StandardCharsets.UTF_8).asScala
    .map(_.split("\t", -1)).map(c => c(0) -> c).toMap
  val verified = Emit.applyVerdicts(module, verdicts)
  Files.write(report.resolve("erasure-check.tsv"), module.erasureChecks.asJava, StandardCharsets.UTF_8)
  Emit.writeResources(verified, Path.of(resOut), indexName, opts)
  Emit.writeReport(verified, report, Files.readAllLines(report.resolve("extras.tsv"), StandardCharsets.UTF_8).asScala.toList)
  val t3 = System.nanoTime()
  val ms = (x: Long) => x / 1000000
  println(s"generator: module $moduleId, ${tasty.size} TASTy files, ${verified.classes.size} classes, " +
    s"${verified.classes.map(_.members.size).sum} members; inspect ${ms(t1 - t0)} ms, verify ${ms(t2 - t1)} ms, emit ${ms(t3 - t2)} ms")

object Emit:
  val IndexResource = "META-INF/scala-ee-reflection/module.index"

  def applyVerdicts(m: ModuleM, verdicts: Map[String, Array[String]]): ModuleM =
    m.copy(classes = m.classes.map { c =>
      c.copy(members = c.members.map { mm =>
        mm.ref match
          case None => mm.copy(verdict = "NONE", derivation = if mm.derivation == "unsupported" then "unsupported" else mm.derivation)
          case Some(r) =>
            val v = verdicts(mm.id)
            val status = v(1)
            val derivation = status match
              case "VERIFIED"        => mm.derivation
              case "VERIFIED_ALT"    => "classfile"
              case "ABSENT_EXPECTED" => if mm.notExecutable.nonEmpty && mm.derivation != "classfile" then "unsupported" else "classfile"
              case _                 => "mismatch"
            val notExec = status match
              case "VERIFIED" | "VERIFIED_ALT" => mm.notExecutable
              case "ABSENT_EXPECTED"           => if mm.notExecutable.nonEmpty then mm.notExecutable else "not in the class file: " + v(6)
              case _                           => "MISMATCH: " + v(6)
            mm.copy(verdict = status, derivation = derivation, notExecutable = notExec, jvmName = v(2), jvmDesc = v(3),
              jvmAccess = v(4), jvmFlags = v(5), verifyNote = v(6))
      })
    })

  // ------------------------------------------------------------------------------------------- policy

  /** Executable and allowed by the access policy (ADR-008 plus the class author's opt-in). */
  def accessible(c: ClassM, m: MemberM): Boolean =
    m.access == "public" || c.privateAccess

  def executable(m: MemberM): Boolean = (m.verdict == "VERIFIED" || m.verdict == "VERIFIED_ALT") && m.notExecutable.isEmpty

  def status(c: ClassM, m: MemberM, adapters: Set[String]): String =
    if !executable(m) then "no"
    else if m.role == "field" && !c.privateAccess then "metadata"
    else if accessible(c, m) || adapters(m.id) then "ok"
    else "inaccessible"

  def descToJson(d: String): String = d match
    case "Z" => "boolean"; case "B" => "byte"; case "C" => "char"; case "S" => "short"
    case "I" => "int"; case "J" => "long"; case "F" => "float"; case "D" => "double"; case "V" => "void"
    case _ if d.startsWith("[") => descToJson(d.substring(1)) + "[]"
    case _ => d.substring(1, d.length - 1).replace('/', '.')

  def paramDescs(desc: String): List[String] =
    val out = mutable.ListBuffer[String]()
    var i = 1
    while desc.charAt(i) != ')' do
      val start = i
      while desc.charAt(i) == '[' do i += 1
      if desc.charAt(i) == 'L' then i = desc.indexOf(';', i) + 1 else i += 1
      out += desc.substring(start, i)
    out.toList

  def resultDesc(desc: String): String = if desc.startsWith("(") then desc.substring(desc.indexOf(')') + 1) else desc

  def classResource(moduleId: String, binary: String) = "META-INF/scala-ee-reflection/" + moduleId + "/" + binary + ".meta"

  // ------------------------------------------------------------------------------------------- resources

  def writeResources(m: ModuleM, root: Path, indexName: String, opts: List[String]): Unit =
    val noRegs = opts.contains("--no-registrations")
    val noRes = opts.contains("--no-resources")
    val noClassRes = opts.contains("--no-class-resources")
    val adapters = m.classes.filter(_.isValueClass).flatMap(c => List(c.vcAccessor, c.vcCtor)).toSet
    val classesByBinary = m.classes.map(c => c.binary -> c).toMap
    // metadata resources
    if !noClassRes then
      for c <- m.classes do
        val lines = mutable.ListBuffer[String]("scala-ee-reflection-class 1")
        def rec(kind: String, kv: (String, Any)*) = lines += (kind +: kv.map((k, v) => k + "=" + Codec.esc(v.toString))).mkString("\t")
        rec("class", "binary" -> c.binary, "scala" -> c.scalaName, "kind" -> c.kind, "module" -> c.isModule, "trait" -> c.isTrait,
          "vc" -> c.isValueClass, "vcAccessor" -> c.vcAccessor, "vcCtor" -> c.vcCtor, "companion" -> c.companion,
          "privateAccess" -> c.privateAccess, "proxied" -> c.proxied, "tparams" -> c.typeParams, "parents" -> c.parents.mkString(","))
        for mm <- c.members do
          val r = mm.ref
          rec("member", "id" -> mm.id, "role" -> mm.role, "name" -> mm.scalaName, "display" -> mm.display, "access" -> mm.access,
            "status" -> status(c, mm, adapters), "reason" -> mm.notExecutable, "kind" -> r.map(_.kind).getOrElse(""),
            "owner" -> r.map(_.owner.replace('/', '.')).getOrElse(""), "jvmName" -> mm.jvmName, "desc" -> mm.jvmDesc,
            "jvmAccess" -> mm.jvmAccess, "jvmFlags" -> mm.jvmFlags, "derivation" -> mm.derivation, "resultVC" -> mm.resultVC,
            "resultUnit" -> mm.resultUnit, "property" -> mm.property, "primary" -> mm.categories.contains("ctor.primary"), "tparams" -> mm.typeParams, "flags" -> mm.flags.mkString(","))
          for p <- mm.params do
            rec("param", "member" -> mm.id, "name" -> p.name, "type" -> p.scalaType, "list" -> p.list, "listKind" -> p.listKind,
              "default" -> p.default, "byName" -> p.byName, "repeated" -> p.repeated, "vc" -> p.vc)
        for p <- c.props do
          rec("prop", "name" -> p.name, "kind" -> p.kind, "getter" -> p.getter, "setter" -> p.setter, "field" -> p.field,
            "copy" -> p.copyIndex, "type" -> p.scalaType)
        for a <- c.annotations do rec("annot", "site" -> a.site, "value" -> Codec.annot(a.ann))
        write(root.resolve(classResource(m.id, c.binary)), lines.toList)
    // module index
    val index = mutable.ListBuffer[String]("scala-ee-reflection-index 1")
    index += "module\tid=" + Codec.esc(m.id) + "\tclasses=" + m.classes.size
    for c <- m.classes do
      index += List("class", "binary=" + Codec.esc(c.binary), "scala=" + Codec.esc(c.scalaName), "kind=" + c.kind,
        "resource=" + Codec.esc(classResource(m.id, c.binary))).mkString("\t")
    for c <- m.classes if c.proxied do index += "proxy\tinterfaces=" + c.binary
    write(root.resolve(indexName), index.toList)
    // reachability metadata
    val methods = mutable.TreeMap[String, mutable.LinkedHashSet[String]]()
    val fields = mutable.TreeMap[String, mutable.LinkedHashSet[String]]()
    val types = mutable.TreeSet[String]()
    def addType(desc: String): Unit =
      if desc.length > 1 then types += descToJson(desc)
    if !noRegs then
      for c <- m.classes do
        types += c.binary
        if !c.isModule && !c.isTrait && c.kind != "toplevel" then types += c.binary + "[]"
        for mm <- c.members if status(c, mm, adapters) == "ok" do
          val owner = mm.ref.get.owner.replace('/', '.')
          types += owner
          mm.ref.get.kind match
            case "field" | "staticfield" | "module" =>
              fields.getOrElseUpdate(owner, mutable.LinkedHashSet()) += mm.jvmName
              addType(mm.jvmDesc)
            case _ =>
              val ps = paramDescs(mm.jvmDesc)
              ps.foreach(addType)
              val entry = "{\"name\": " + Codec.quote(mm.jvmName) + ", \"parameterTypes\": [" + ps.map(p => Codec.quote(descToJson(p))).mkString(", ") + "]}"
              methods.getOrElseUpdate(owner, mutable.LinkedHashSet()) += entry
        // types an annotation instance needs: class literals and arrays
        def walk(v: AValue): Unit = v match
          case AValue.Cls(n) => if !Set("int", "long", "double", "float", "boolean", "char", "byte", "short", "void")(n) then types += n
          case AValue.Arr(e, vs) => types += e + "[]"; vs.foreach(walk)
          case AValue.Nested(a) => a.args.foreach((_, x) => walk(x))
          case _ => ()
        c.annotations.foreach(a => a.ann.args.foreach((_, x) => walk(x)))
    // ablation switches for the experiments of Part 2, point 9 (never used for the conformance images)
    val noShapes = opts.contains("--no-proxy-shapes")
    val omitPrefix = opts.sliding(2).collectFirst { case List("--omit-members-of", v) => v }
    // addendum 3a: every entry active only once the marker type is reached
    val cond = opts.sliding(2).collectFirst { case List("--condition", v) => "\"condition\": {\"typeReached\": " + Codec.quote(v) + "}, " }.getOrElse("")
    val sb = new StringBuilder("{\n  \"reflection\": [\n")
    val entries = mutable.ListBuffer[String]()
    for c <- m.classes if c.proxied && !noRegs && !noShapes do entries += "    {" + cond + "\"type\": {\"proxy\": [" + Codec.quote(c.binary) + "]}}"
    for t <- types do
      val omit = omitPrefix.exists(t.startsWith)
      val ms = if omit then Nil else methods.get(t).map(_.toList).getOrElse(Nil)
      val fs = if omit then Nil else fields.get(t).map(_.toList).getOrElse(Nil)
      val parts = mutable.ListBuffer("\"type\": " + Codec.quote(t))
      if ms.nonEmpty then parts += "\"methods\": [\n        " + ms.mkString(",\n        ") + "\n      ]"
      if fs.nonEmpty then parts += "\"fields\": [" + fs.map(f => "{\"name\": " + Codec.quote(f) + "}").mkString(", ") + "]"
      entries += "    {" + cond + parts.mkString(", ") + "}"
    sb.append(entries.mkString(",\n")).append("\n  ]")
    if !noRes then
      val res = (indexName :: (if noClassRes then Nil else m.classes.map(c => classResource(m.id, c.binary))))
      sb.append(",\n  \"resources\": [\n").append(res.map(r => "    {" + cond + "\"glob\": " + Codec.quote(r) + "}").mkString(",\n")).append("\n  ]")
    sb.append("\n}\n")
    val jsonDir = opts.sliding(2).collectFirst { case List("--json-dir", v) => v }.getOrElse(m.id)
    // addendum 3b: --no-json leaves the JAR without any registration; the application build aggregates (aggregator/)
    if !opts.contains("--no-json") then
      write(root.resolve("META-INF/native-image/fx/" + jsonDir + "/reachability-metadata.json"), List(sb.toString.stripSuffix("\n")))

  private def write(p: Path, lines: List[String]): Unit =
    Files.createDirectories(p.getParent)
    Files.write(p, lines.asJava, StandardCharsets.UTF_8)

  // --------------------------------------------------------------------------------------------- report

  def writeReport(m: ModuleM, dir: Path, extras: List[String]): Unit =
    val all = m.classes.flatMap(_.members)
    val rows = all.map { mm =>
      List(mm.id, mm.role, mm.display, mm.access, mm.categories.mkString(","), mm.derivation, mm.verdict,
        mm.ref.map(r => r.kind + " " + r.owner + "." + r.name + r.desc + " [" + r.strategy + "]").getOrElse("-"),
        if mm.jvmName.nonEmpty then mm.jvmName + mm.jvmDesc + " " + mm.jvmAccess + " " + mm.jvmFlags else "-",
        mm.notExecutable, mm.notes.mkString("; "), mm.verifyNote).map(_.replaceAll("\\s*\\R\\s*", " ").replace('\t', ' ')).mkString("\t")
    }
    write(dir.resolve("members.tsv"), ("id\trole\tscala\taccess\tcategories\tderivation\tverdict\tderived\tclass file\tnot executable\tnotes\tverifier") :: rows)
    // matrix
    val cats = all.flatMap(_.categories).distinct.sorted
    val labels = List("tasty", "erasure", "convention", "classfile", "unsupported", "mismatch")
    val lines = mutable.ListBuffer[String]()
    lines += f"${"category"}%-34s ${"members"}%7s ${"TASTy"}%6s ${"+eras"}%6s ${"conv."}%6s ${"cfile"}%6s ${"n/s"}%6s ${"MISM."}%6s  explanation (notes and reasons, deduplicated)"
    for cat <- cats do
      val ms = all.filter(_.categories.contains(cat))
      val counts = labels.map(l => ms.count(_.derivation == l))
      val why = (ms.flatMap(_.notes) ++ ms.map(_.notExecutable).filter(_.nonEmpty) ++ ms.filter(_.derivation == "classfile").map(_.verifyNote).filter(_.nonEmpty))
        .map(_.replaceAll("class file has .*", "class file differs")).distinct.take(4).mkString("; ")
      lines += f"$cat%-34s ${ms.size}%7d ${counts(0)}%6d ${counts(1)}%6d ${counts(2)}%6d ${counts(3)}%6d ${counts(4)}%6d ${counts(5)}%6d  $why"
    val tot = labels.map(l => all.count(_.derivation == l))
    lines += f"${"ALL MEMBERS"}%-34s ${all.size}%7d ${tot(0)}%6d ${tot(1)}%6d ${tot(2)}%6d ${tot(3)}%6d ${tot(4)}%6d ${tot(5)}%6d"
    lines += ""
    val verdicts = all.groupBy(_.verdict).view.mapValues(_.size).toList.sorted
    lines += "verdicts: " + verdicts.map((k, v) => s"$k=$v").mkString(", ")
    val exec = all.count(executable)
    lines += s"executable (verified, executable by construction): $exec; not executable with a reason: ${all.size - exec}"
    lines += "erasure cross-check (own erasure vs Symbol.signature): " +
      m.erasureChecks.groupBy(_.takeWhile(_ != '\t')).view.mapValues(_.size).toList.sorted.map((k, v) => s"$k=$v").mkString(", ")
    lines += ""
    lines += "MISMATCHES:"
    all.filter(_.derivation == "mismatch").foreach(mm => lines += "  " + mm.id + "  " + mm.display + "  derived " +
      mm.ref.map(r => r.owner + "." + r.name + r.desc).getOrElse("-") + "  -> " + mm.verifyNote)
    lines += ""
    lines += "class-file members without a TASTy reference, by explanation:"
    extras.groupBy(_.split("\t").last).toList.sortBy(-_._2.size).foreach((k, v) => lines += f"  ${v.size}%5d  $k")
    write(dir.resolve("matrix.txt"), lines.toList)
