import java.io.File
import java.nio.file.Files

import scala.collection.mutable
import scala.jdk.CollectionConverters.*

import sbt.IO
import sbt.util.Logger

/** Static fitness check of ADR-007 and section 13.5 of the architecture document.
  *
  * Reads class files with the JDK Class-File API (build-time code, ADR-016) and reports every reference to a forbidden
  * API: class references, field and method references, name-and-type descriptors, method-type constants and the
  * descriptors of the class's own fields and methods. For generated code it additionally forbids `invokedynamic`
  * (ADR-006: no lambdas in generated code) and `ServiceLoader`.
  *
  * Phase 5 (11.1, ADR-007; from the AP0-P spike's scan): `java.lang.reflect` stays forbidden everywhere except at the
  * proxy boundary, the runtime's proxy package (`com/anjunar/scalaee/reflection/runtime/proxy/`) and the generated proxy
  * call sites (`com/anjunar/scalaee/reflection/generated/<id>/Proxies`), where exactly the allowances of ADR-007 are
  * accepted: `Proxy.newProxyInstance` with a constant interface array, `Proxy.isProxyClass`, `Proxy.getInvocationHandler`,
  * implementing `InvocationHandler`, and `getName`, `getParameterTypes`, `getParameterCount`, `getDeclaringClass` on
  * `Method`. The type `InvocationHandler` appears in the signature of the JVM-only SPI class `spi.ProxyModule` (10.1).
  * `Method.invoke` and `InvocationHandler.invokeDefault` are forbidden everywhere. Every `Proxy.newProxyInstance` call
  * must receive an array literal of class constants, and the runtime contains none (13.1 rule 7).
  */
object ForbiddenApiScan {

  /** @param include only class files whose name (without directory and `.class`) matches this pattern, for example the
    *                anonymous classes that `PrivateAccess.derived` expands into a companion (ADR-027), held to the rules of
    *                generated code (13.1); all class files if empty
    */
  final case class Target(label: String, classDirectory: File, generated: Boolean, include: String = "")

  /** Packages whose classes run only inside the compiler (the TypeToken macro). ADR-007 does not restrict build-time
    * code, so findings there are listed but do not fail the check.
    */
  val CompileTimeOnly: Seq[String] = Seq("com/anjunar/scalaee/reflection/internal/quoted/")

  /** Forbidden classes or packages (internal names; a trailing '/' denotes a package prefix). */
  private val forbiddenClasses: Seq[(String, String)] = Seq(
    "java/lang/reflect/"                    -> "java.lang.reflect, including Proxy and Array (ADR-007)",
    "java/lang/invoke/VarHandle"            -> "VarHandle: lazy val or reflective field access (13.1 rule 2)",
    "sun/misc/Unsafe"                       -> "sun.misc.Unsafe (ADR-007)",
    "jdk/internal/misc/Unsafe"              -> "jdk.internal.misc.Unsafe (ADR-007)",
    "java/io/ObjectInputStream"             -> "Java serialization (ADR-007)",
    "java/io/ObjectOutputStream"            -> "Java serialization (ADR-007)",
    "java/io/File"                          -> "file system access (13.5: no scanning, no I/O)",
    "java/nio/file/"                        -> "file system access (13.5: no scanning, no I/O)",
    "java/util/jar/"                        -> "JAR scanning (ADR-007)",
    "java/util/zip/"                        -> "JAR scanning (ADR-007)",
    "java/net/URLClassLoader"               -> "class-path scanning (ADR-007)",
    "java/lang/module/"                     -> "module scanning (ADR-007)",
    "scala/reflect/ClassTag"                -> "array creation through a run-time ClassTag (13.1 rule 3)",
    "scala/runtime/LazyVals"                -> "lazy val (13.1 rule 2)",
    "scala/reflect/Selectable"              -> "structural selection uses java.lang.reflect",
    "scala/Enumeration"                     -> "scala.Enumeration uses java.lang.reflect"
  )

  /** Forbidden members of otherwise allowed classes. */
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
    // Every invokedynamic bootstrap method receives a Lookup from the JVM, so the class name alone appears in every
    // class with a lambda or a string concatenation. Forbidden is performing a lookup: calling a method on it.
    ("java/lang/invoke/MethodHandles$Lookup", Set("*"), "lookup through MethodHandles.Lookup (ADR-007)")
  )

  private final case class Finding(target: String, cls: String, reference: String, reason: String, exempt: Boolean)

  /** ADR-007: allowed only at the proxy boundary (phase 5). */
  private val boundaryAllowed: Set[String] = Set(
    "java/lang/reflect/Proxy",
    "java/lang/reflect/Proxy.newProxyInstance",
    "java/lang/reflect/Proxy.isProxyClass",
    "java/lang/reflect/Proxy.getInvocationHandler",
    "java/lang/reflect/InvocationHandler",
    "java/lang/reflect/Method",
    "java/lang/reflect/Method.getName",
    "java/lang/reflect/Method.getParameterTypes",
    "java/lang/reflect/Method.getParameterCount",
    "java/lang/reflect/Method.getDeclaringClass"
  )

  /** ADR-007: the type `InvocationHandler` in the signature of the JVM-only SPI class of the proxy call sites (10.1). */
  private val spiSignature: Map[String, Set[String]] = Map(
    "com/anjunar/scalaee/reflection/spi/ProxyModule" -> Set("java/lang/reflect/InvocationHandler")
  )

  /** Forbidden everywhere, also at the boundary. */
  private val neverAllowed: Set[String] = Set("java/lang/reflect/Method.invoke", "java/lang/reflect/InvocationHandler.invokeDefault")

  private val RuntimeProxyPackage = "com/anjunar/scalaee/reflection/runtime/proxy/"

  private def isBoundary(cls: String): Boolean =
    cls.startsWith(RuntimeProxyPackage) || (cls.startsWith("com/anjunar/scalaee/reflection/generated/") && cls.endsWith("/Proxies"))

  /** Whether a finding for `reference` in class `cls` is an allowance of ADR-007 at the proxy boundary. */
  private def allowedAtBoundary(cls: String, reference: String): Boolean =
    !neverAllowed.contains(reference) && reference.startsWith("java/lang/reflect/") &&
      ((isBoundary(cls) && boundaryAllowed.contains(reference)) || spiSignature.get(cls).exists(_.contains(reference)))

  def run(targets: Seq[Target], reportFile: File, log: Logger): Unit = {
    val findings = mutable.ArrayBuffer.empty[Finding]
    val summary  = mutable.ArrayBuffer.empty[String]
    val notes    = mutable.ArrayBuffer.empty[String]
    val boundary  = mutable.ArrayBuffer.empty[String]
    val creations = mutable.ArrayBuffer.empty[String]
    for (t <- targets) {
      val files =
        if (!t.classDirectory.isDirectory) Nil
        else {
          val stream = Files.walk(t.classDirectory.toPath)
          try
            stream.iterator().asScala.filter(_.toString.endsWith(".class"))
              .filter(p => t.include.isEmpty || p.getFileName.toString.stripSuffix(".class").matches(t.include))
              .map(_.toFile).toList.sortBy(_.getPath)
          finally stream.close()
        }
      if (files.isEmpty) sys.error(s"forbiddenApiCheck: no class files in ${t.classDirectory}")
      var refCount   = 0
      var indy       = 0
      var lambdaClasses = 0
      var concatClasses = 0
      for (f <- files) {
        val bytes    = Files.readAllBytes(f.toPath)
        val read     = ClassFileReferences.read(bytes)
        val name     = read.className()
        val exempt   = CompileTimeOnly.exists(name.startsWith)
        val refs     = read.references().asScala.toSeq
        val indyHere = read.invokeDynamicCount()
        refCount += refs.size
        indy += indyHere
        if (refs.exists(_.startsWith("java/lang/invoke/LambdaMetafactory"))) lambdaClasses += 1
        if (refs.exists(_.startsWith("java/lang/invoke/StringConcatFactory"))) concatClasses += 1
        for (r <- refs.distinct; reason <- check(r))
          if (allowedAtBoundary(name, r)) boundary += s"${t.label}: $name -> $r"
          else findings += Finding(t.label, name, r, if (neverAllowed.contains(r)) "forbidden everywhere, also at the proxy boundary (ADR-007)" else reason, exempt)
        // Phase 5 (13.1 rule 7, 13.5): every proxy creation receives a constant interface array; the runtime creates none.
        for (c <- ClassFileReferences.proxyCreations(bytes).asScala) {
          creations += s"${t.label}: $name.$c"
          if (c.contains("NON-CONSTANT"))
            findings += Finding(t.label, name, c, "Proxy.newProxyInstance without a constant interface array (ADR-007)", exempt = false)
          if (name.startsWith("com/anjunar/scalaee/reflection/runtime/"))
            findings += Finding(t.label, name, c, "the runtime creates proxies only through the generated call sites (13.1 rule 7)", exempt = false)
        }
        if (t.generated && indyHere > 0)
          findings += Finding(t.label, name, s"$indyHere invokedynamic constant(s)", "lambda or indy in generated code (ADR-006)", exempt = false)
        if (t.generated && refs.exists(_.startsWith("java/util/ServiceLoader")))
          findings += Finding(t.label, name, "java/util/ServiceLoader", "ServiceLoader is reserved to api and runtime", exempt = false)
        if (!t.generated && refs.exists(_.startsWith("java/util/ServiceLoader")))
          notes += s"${t.label}: $name uses java.util.ServiceLoader (allowed for the two provider interfaces, ADR-007)"
      }
      summary += f"${t.label}%-22s ${files.size}%4d class files, $refCount%6d references checked, $indy%3d invokedynamic constants (classes with lambdas: $lambdaClasses, with indy string concatenation: $concatClasses)${if (t.generated) "; generated code: must be 0" else ""}"
    }
    val violations = findings.filterNot(_.exempt)
    val exempted   = findings.filter(_.exempt)
    val text = new StringBuilder
    text.append("Forbidden-API scan (ADR-007, architecture section 13.5)\n")
    summary.foreach(s => text.append(s).append('\n'))
    notes.distinct.foreach(n => text.append("note: ").append(n).append('\n'))
    boundary.distinct.foreach(b => text.append("proxy boundary (ADR-007): ").append(b).append('\n'))
    creations.foreach(c => text.append("proxy creation: ").append(c).append('\n'))
    text.append(s"Method.invoke or InvocationHandler.invokeDefault referenced: ${findings.exists(f => neverAllowed.contains(f.reference))}\n")
    exempted.foreach(f => text.append(s"exempt (compile time only): ${f.target}: ${f.cls} -> ${f.reference}: ${f.reason}\n"))
    violations.foreach(f => text.append(s"VIOLATION: ${f.target}: ${f.cls} -> ${f.reference}: ${f.reason}\n"))
    text.append(s"result: ${if (violations.isEmpty) "PASS" else "FAIL"} (${violations.size} violations, ${exempted.size} exempt findings)\n")
    IO.write(reportFile, text.toString)
    text.toString.linesIterator.foreach(l => if (l.startsWith("VIOLATION")) log.error(l) else log.info(l))
    if (violations.nonEmpty) sys.error(s"forbiddenApiCheck failed: ${violations.size} violations; see $reportFile")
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
