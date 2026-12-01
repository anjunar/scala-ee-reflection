//> using scala 3.9.0

package agg

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.util.zip.ZipFile
import scala.collection.mutable
import scala.jdk.CollectionConverters.*

/** Addendum 3b: the module JARs carry metadata resources but no registrations; the application build writes one
  * `reachability-metadata.json` for all of them, from those resources alone (same entry rules as the generator).
  *
  * Usage: `aggregate <out.json> <jar-or-dir>...`
  */
@main def aggregate(out: String, inputs: String*): Unit =
  val IndexName = "META-INF/scala-ee-reflection/module.index"
  def unesc(s: String): String =
    val b = new StringBuilder
    var i = 0
    while i < s.length do
      val c = s.charAt(i)
      if c == '%' && s.charAt(i + 1) == 'u' then { b.append(Integer.parseInt(s.substring(i + 2, i + 6), 16).toChar); i += 6 }
      else if c == '%' then { b.append(Integer.parseInt(s.substring(i + 1, i + 3), 16).toChar); i += 3 }
      else { b.append(c); i += 1 }
    b.toString
  def records(text: String): Vector[(String, Map[String, String])] =
    text.split("\n").iterator.map(_.stripSuffix("\r")).filter(l => l.nonEmpty && !l.startsWith("scala-ee-reflection")).map { l =>
      val cols = l.split("\t", -1)
      cols(0) -> cols.iterator.drop(1).map { c => val e = c.indexOf('='); c.substring(0, e) -> unesc(c.substring(e + 1)) }.toMap
    }.toVector
  def descToJson(d: String): String = d match
    case "Z" => "boolean"; case "B" => "byte"; case "C" => "char"; case "S" => "short"
    case "I" => "int"; case "J" => "long"; case "F" => "float"; case "D" => "double"; case "V" => "void"
    case _ if d.startsWith("[") => descToJson(d.substring(1)) + "[]"
    case _ => d.substring(1, d.length - 1).replace('/', '.')
  def paramDescs(desc: String): List[String] =
    val ps = desc.substring(1, desc.indexOf(')'))
    val outList = mutable.ListBuffer[String]()
    var i = 0
    while i < ps.length do
      val start = i
      while ps.charAt(i) == '[' do i += 1
      if ps.charAt(i) == 'L' then i = ps.indexOf(';', i) + 1 else i += 1
      outList += ps.substring(start, i)
    outList.toList
  def quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

  val types = mutable.TreeSet[String]()
  val methods = mutable.TreeMap[String, mutable.LinkedHashSet[String]]()
  val fields = mutable.TreeMap[String, mutable.LinkedHashSet[String]]()
  val proxies = mutable.TreeSet[String]()
  val resources = mutable.TreeSet[String]()
  val primitives = Set("int", "long", "double", "float", "boolean", "char", "byte", "short", "void")
  val classLiteral = """C"([^"]+)"""".r
  val arrayElem = """A"([^"]+)"""".r
  var modules = 0
  for input <- inputs do
    val p = Path.of(input)
    val zip = if Files.isDirectory(p) then None else Some(new ZipFile(p.toFile))
    def read(name: String): Option[String] = zip match
      case Some(z) => Option(z.getEntry(name)).map(e => new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8))
      case None => Some(p.resolve(name)).filter(Files.exists(_)).map(f => Files.readString(f))
    for indexText <- read(IndexName) do
      modules += 1
      resources += IndexName
      val idx = records(indexText)
      for (k, r) <- idx if k == "proxy" do proxies += r("interfaces")
      for (k, r) <- idx if k == "class" do
        resources += r("resource")
        val recs = records(read(r("resource")).getOrElse(sys.error("missing " + r("resource") + " in " + input)))
        val cls = recs.find(_._1 == "class").get._2
        types += cls("binary")
        if cls("module") != "true" && cls("trait") != "true" && cls("kind") != "toplevel" then types += cls("binary") + "[]"
        for (k, m) <- recs if k == "member" && m("status") == "ok" do
          val owner = m("owner")
          types += owner
          m("kind") match
            case "field" | "staticfield" | "module" =>
              fields.getOrElseUpdate(owner, mutable.LinkedHashSet()) += m("jvmName")
              if m("desc").length > 1 then types += descToJson(m("desc"))
            case _ =>
              val ps = paramDescs(m("desc"))
              ps.filter(_.length > 1).foreach(d => types += descToJson(d))
              methods.getOrElseUpdate(owner, mutable.LinkedHashSet()) +=
                "{\"name\": " + quote(m("jvmName")) + ", \"parameterTypes\": [" + ps.map(d => quote(descToJson(d))).mkString(", ") + "]}"
        for (k, a) <- recs if k == "annot" do
          classLiteral.findAllMatchIn(a("value")).map(_.group(1)).filterNot(primitives).foreach(types += _)
          arrayElem.findAllMatchIn(a("value")).map(_.group(1)).foreach(e => types += e + "[]")
    zip.foreach(_.close())
  val entries = mutable.ListBuffer[String]()
  for p <- proxies do entries += "    {\"type\": {\"proxy\": [" + p.split(",").map(quote).mkString(", ") + "]}}"
  for t <- types do
    val parts = mutable.ListBuffer("\"type\": " + quote(t))
    methods.get(t).foreach(ms => parts += "\"methods\": [\n        " + ms.mkString(",\n        ") + "\n      ]")
    fields.get(t).foreach(fs => parts += "\"fields\": [" + fs.map(f => "{\"name\": " + quote(f) + "}").mkString(", ") + "]")
    entries += "    {" + parts.mkString(", ") + "}"
  val json = "{\n  \"reflection\": [\n" + entries.mkString(",\n") + "\n  ],\n  \"resources\": [\n" +
    resources.toList.map(r => "    {\"glob\": " + quote(r) + "}").mkString(",\n") + "\n  ]\n}"
  Files.createDirectories(Path.of(out).getParent)
  Files.writeString(Path.of(out), json)
  println("aggregate: " + modules + " modules, " + types.size + " types, " + methods.values.map(_.size).sum + " method entries, " +
    fields.values.map(_.size).sum + " field entries, " + resources.size + " resources -> " + out)
