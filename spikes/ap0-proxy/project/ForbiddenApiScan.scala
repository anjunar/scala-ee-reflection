import java.io.File
import java.nio.file.Files

import scala.collection.mutable
import scala.jdk.CollectionConverters.*

import sbt.IO
import sbt.util.Logger

/** Static fitness check of ADR-007 and section 13.5, adapted for AP0-P (check 10).
  *
  * Copied from the root build's `project/ForbiddenApiScan.scala`. Changes:
  *
  *  - Targets can be class directories or JARs (the published `reflection-api` and `reflection-runtime` are scanned too).
  *  - `java.lang.reflect` stays forbidden everywhere except at the proxy boundary of ADR-007: the runtime's proxy package
  *    (`anjunar/reflection/runtime/proxy/`) and generated module classes (`anjunar/reflection/generated/<id>/Module`).
  *    There only the allowances of ADR-007 are accepted: `Proxy.newProxyInstance`, `Proxy.isProxyClass`, implementing
  *    `InvocationHandler`, and `getName`, `getParameterTypes`, `getParameterCount`, `getDeclaringClass` on `Method`.
  *    `Method.invoke` and `InvocationHandler.invokeDefault` are forbidden everywhere, also at the boundary.
  *  - References the literal ADR-007 text does not allow but AP0-P needs are reported as PROPOSED, not as violations;
  *    the report lists them and the strict result separately.
  *  - Every `Proxy.newProxyInstance` call must pass a constant interface array; in the runtime's proxy package there
  *    must be none at all (13.1 rule 7: proxies are created only through the generated call sites).
  */
object ForbiddenApiScan {

  final case class Target(label: String, location: File, generated: Boolean)

  val CompileTimeOnly: Seq[String] = Seq("anjunar/reflection/internal/quoted/")

  private val forbiddenClasses: Seq[(String, String)] = Seq(
    "java/lang/reflect/"         -> "java.lang.reflect outside the proxy boundary (ADR-007)",
    "java/lang/invoke/VarHandle" -> "VarHandle: lazy val or reflective field access (13.1 rule 2)",
    "sun/misc/Unsafe"            -> "sun.misc.Unsafe (ADR-007)",
    "jdk/internal/misc/Unsafe"   -> "jdk.internal.misc.Unsafe (ADR-007)",
    "java/io/ObjectInputStream"  -> "Java serialization (ADR-007)",
    "java/io/ObjectOutputStream" -> "Java serialization (ADR-007)",
    "java/io/File"               -> "file system access (13.5: no scanning, no I/O)",
    "java/nio/file/"             -> "file system access (13.5: no scanning, no I/O)",
    "java/util/jar/"             -> "JAR scanning (ADR-007)",
    "java/util/zip/"             -> "JAR scanning (ADR-007)",
    "java/net/URLClassLoader"    -> "class-path scanning (ADR-007)",
    "java/lang/module/"          -> "module scanning (ADR-007)",
    "scala/reflect/ClassTag"     -> "array creation through a run-time ClassTag (13.1 rule 3)",
    "scala/runtime/LazyVals"     -> "lazy val (13.1 rule 2)",
    "scala/reflect/Selectable"   -> "structural selection uses java.lang.reflect",
    "scala/Enumeration"          -> "scala.Enumeration uses java.lang.reflect"
  )

  private val forbiddenMembers: Seq[(String, Set[String], String)] = Seq(
    (
      "java/lang/Class",
      Set(
        "forName", "getMethods", "getMethod", "getDeclaredMethods", "getDeclaredMethod", "getFields", "getField",
        "getDeclaredFields", "getDeclaredField", "getConstructors", "getConstructor", "getDeclaredConstructors",
        "getDeclaredConstructor", "getAnnotations", "getAnnotation", "getDeclaredAnnotations", "getDeclaredAnnotation",
        "getAnnotationsByType", "getDeclaredAnnotationsByType", "newInstance", "getRecordComponents", "getClasses",
        "getDeclaredClasses", "getEnclosingMethod", "getEnclosingConstructor", "getResource", "getResourceAsStream"
      ),
      "introspection, class loading by name or resources (ADR-007, 13.1 rules 4 and 5)"
    ),
    (
      "java/lang/ClassLoader",
      Set(
        "loadClass", "findClass", "defineClass", "getResource", "getResources", "getResourceAsStream",
        "getSystemResource", "getSystemResources", "getSystemResourceAsStream"
      ),
      "class loading by name or resources (ADR-007, 13.1 rules 4 and 5)"
    ),
    ("java/lang/invoke/MethodHandles", Set("lookup", "privateLookupIn", "publicLookup"), "MethodHandles lookup (ADR-007)"),
    ("java/lang/invoke/MethodHandles$Lookup", Set("*"), "lookup through MethodHandles.Lookup (ADR-007)")
  )

  /** ADR-007: allowed only at the proxy boundary. */
  private val boundaryAllowed: Set[String] = Set(
    "java/lang/reflect/Proxy",
    "java/lang/reflect/Proxy.newProxyInstance",
    "java/lang/reflect/Proxy.isProxyClass",
    "java/lang/reflect/InvocationHandler",
    "java/lang/reflect/Method",
    "java/lang/reflect/Method.getName",
    "java/lang/reflect/Method.getParameterTypes",
    "java/lang/reflect/Method.getParameterCount",
    "java/lang/reflect/Method.getDeclaringClass"
  )

  /** Not in the literal ADR-007 text; needed by AP0-P and proposed in docs/ap0/proxy-poc.md. */
  private val proposedAtBoundary: Map[String, String] = Map(
    "java/lang/reflect/Proxy.getInvocationHandler" -> "ProxyFactory.isProxy must recognise the framework's own handler"
  )

  /** The SPI declares `newProxyInstance(shape, handler: InvocationHandler)` (10.1); the type appears in its signature. */
  private val spiSignature: Map[String, Set[String]] = Map(
    "anjunar/reflection/spi/ProxyMetadataModule" -> Set("java/lang/reflect/InvocationHandler")
  )

  /** Forbidden everywhere, also at the boundary (named explicitly for the report). */
  private val neverAllowed: Set[String] = Set("java/lang/reflect/Method.invoke", "java/lang/reflect/InvocationHandler.invokeDefault")

  private final case class Finding(target: String, cls: String, reference: String, reason: String, kind: String)

  private def isBoundary(cls: String): Boolean =
    cls.startsWith("anjunar/reflection/runtime/proxy/") || (cls.startsWith("anjunar/reflection/generated/") && cls.endsWith("/Module"))

  private def classFiles(t: Target): Seq[(String, Array[Byte])] =
    if (t.location.isDirectory) {
      val stream = Files.walk(t.location.toPath)
      try stream.iterator().asScala.filter(_.toString.endsWith(".class")).toList.sortBy(_.toString).map(p => p.toString -> Files.readAllBytes(p))
      finally stream.close()
    } else if (t.location.isFile && t.location.getName.endsWith(".jar")) {
      val zip = new java.util.zip.ZipFile(t.location)
      try zip.entries().asScala.filter(_.getName.endsWith(".class")).toList.sortBy(_.getName).map { e =>
        val in = zip.getInputStream(e)
        try e.getName -> in.readAllBytes()
        finally in.close()
      }
      finally zip.close()
    } else Nil

  def run(targets: Seq[Target], reportFile: File, log: Logger): Unit = {
    val findings = mutable.ArrayBuffer.empty[Finding]
    val summary  = mutable.ArrayBuffer.empty[String]
    val notes    = mutable.ArrayBuffer.empty[String]
    val creations = mutable.ArrayBuffer.empty[String]
    for (t <- targets) {
      val files = classFiles(t)
      if (files.isEmpty) sys.error(s"proxyScan: no class files in ${t.location}")
      var refCount = 0
      var indy     = 0
      var lambdaClasses = 0
      var concatClasses = 0
      var boundaryClasses = 0
      for ((_, bytes) <- files) {
        val read     = ClassFileReferences.read(bytes)
        val name     = read.className()
        val exempt   = CompileTimeOnly.exists(name.startsWith)
        val refs     = read.references().asScala.toSeq.distinct
        val indyHere = read.invokeDynamicCount()
        val boundary = isBoundary(name)
        if (boundary) boundaryClasses += 1
        refCount += refs.size
        indy += indyHere
        if (refs.exists(_.startsWith("java/lang/invoke/LambdaMetafactory"))) lambdaClasses += 1
        if (refs.exists(_.startsWith("java/lang/invoke/StringConcatFactory"))) concatClasses += 1
        for (r <- refs; reason <- check(r)) {
          val kind =
            if (exempt) "exempt"
            else if (neverAllowed.contains(r)) "violation"
            else if (r.startsWith("java/lang/reflect/") && boundary && boundaryAllowed.contains(r)) "allowed"
            else if (r.startsWith("java/lang/reflect/") && boundary && proposedAtBoundary.contains(r)) "proposed"
            else if (r.startsWith("java/lang/reflect/") && spiSignature.get(name).exists(_.contains(r))) "proposed"
            else "violation"
          if (kind != "allowed") findings += Finding(t.label, name, r, if (kind == "proposed") proposedAtBoundary.getOrElse(r, "type in the SPI signature of newProxyInstance (10.1)") else reason, kind)
          else notes += s"${t.label}: $name -> $r (proxy boundary, ADR-007)"
        }
        for (c <- ClassFileReferences.proxyCreations(bytes).asScala) {
          creations += s"${t.label}: $name.$c"
          if (c.contains("NON-CONSTANT"))
            findings += Finding(t.label, name, c, "Proxy.newProxyInstance without a constant interface array (ADR-007)", "violation")
          if (name.startsWith("anjunar/reflection/runtime/"))
            findings += Finding(t.label, name, c, "the runtime must create proxies only through the generated call sites (13.1 rule 7)", "violation")
        }
        if (t.generated && indyHere > 0)
          findings += Finding(t.label, name, s"$indyHere invokedynamic constant(s)", "lambda or indy in generated code (ADR-006)", "violation")
        if (t.generated && refs.exists(_.startsWith("java/util/ServiceLoader")))
          findings += Finding(t.label, name, "java/util/ServiceLoader", "ServiceLoader is reserved to api and runtime", "violation")
        if (!t.generated && refs.exists(_.startsWith("java/util/ServiceLoader")))
          notes += s"${t.label}: $name uses java.util.ServiceLoader (allowed for the two provider interfaces, ADR-007)"
      }
      summary += f"${t.label}%-28s ${files.size}%4d class files, $refCount%6d references, $indy%3d invokedynamic (lambda classes: $lambdaClasses, indy concat classes: $concatClasses), boundary classes: $boundaryClasses${if (t.generated) "; generated code: indy must be 0" else ""}"
    }
    val violations = findings.filter(_.kind == "violation")
    val proposed   = findings.filter(_.kind == "proposed")
    val exempted   = findings.filter(_.kind == "exempt")
    val text = new StringBuilder
    text.append("Forbidden-API scan, AP0-P (ADR-007 with the proxy-boundary allowances, architecture 13.5)\n")
    summary.foreach(s => text.append(s).append('\n'))
    notes.distinct.foreach(n => text.append("allowed: ").append(n).append('\n'))
    creations.foreach(c => text.append("proxy creation: ").append(c).append('\n'))
    text.append(s"exempt (compile time only): ${exempted.size} findings in ${CompileTimeOnly.mkString(", ")}\n")
    proposed.foreach(f => text.append(s"PROPOSED: ${f.target}: ${f.cls} -> ${f.reference}: ${f.reason}\n"))
    violations.foreach(f => text.append(s"VIOLATION: ${f.target}: ${f.cls} -> ${f.reference}: ${f.reason}\n"))
    text.append(s"Method.invoke or InvocationHandler.invokeDefault referenced: ${findings.exists(f => neverAllowed.contains(f.reference))}\n")
    text.append(s"result with the literal ADR-007 allowances: ${if (violations.isEmpty && proposed.isEmpty) "PASS" else "FAIL"} (${violations.size + proposed.size} findings)\n")
    text.append(s"result with the proposed amendments: ${if (violations.isEmpty) "PASS" else "FAIL"} (${violations.size} violations, ${proposed.size} proposed allowances)\n")
    IO.write(reportFile, text.toString)
    text.toString.linesIterator.foreach(l => if (l.startsWith("VIOLATION")) log.error(l) else log.info(l))
    if (violations.nonEmpty) sys.error(s"proxyScan failed: ${violations.size} violations; see $reportFile")
  }

  private def check(reference: String): Seq[String] = {
    val owner  = reference.takeWhile(_ != '.')
    val member = if (reference.contains('.')) reference.drop(owner.length + 1) else ""
    val byClass = forbiddenClasses.collect {
      case (p, reason) if (p.endsWith("/") && owner.startsWith(p)) || owner == p || owner.startsWith(p + "$") || (p == "java/io/File" && owner.startsWith(p)) =>
        reason
    }
    val byMember = forbiddenMembers.collect {
      case (o, names, reason) if o == owner && member.nonEmpty && (names.contains(member) || names.contains("*")) => reason
    }
    byClass ++ byMember
  }
}
