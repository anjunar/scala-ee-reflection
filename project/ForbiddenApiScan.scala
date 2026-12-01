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
  */
object ForbiddenApiScan {

  /** @param dynamicBackend the dynamic backend of the AP0-R prototype: the one module where reflective execution is
    *                       allowed (a deviation from ADR-007, docs/ap0r/prototype.md); every other target must not
    *                       refer to it
    */
  final case class Target(label: String, classDirectory: File, generated: Boolean, dynamicBackend: Boolean = false)

  /** AP0-R prototype: what the dynamic backend module may use and no other target may. Lookup by name and parameter
    * classes, execution, `setAccessible`, the three-argument `Class.forName` and named resources; enumeration of
    * members, the one-argument `Class.forName`, `MethodHandles` lookups, `java.lang.reflect.Array` and `Proxy`, file
    * system and JAR access stay forbidden there too.
    */
  private val dynamicAllowedClasses: Set[String] = Set(
    "java/lang/reflect/Method", "java/lang/reflect/Constructor", "java/lang/reflect/Field", "java/lang/reflect/AccessibleObject",
    "java/lang/reflect/Executable", "java/lang/reflect/Member", "java/lang/reflect/InvocationTargetException", "java/lang/reflect/Modifier"
  )
  private val dynamicAllowedMembers: Set[String] = Set(
    "java/lang/Class.forName", "java/lang/Class.getDeclaredMethod", "java/lang/Class.getDeclaredConstructor", "java/lang/Class.getDeclaredField",
    "java/lang/ClassLoader.getResources", "java/lang/ClassLoader.getResourceAsStream"
  )
  private val ForNameWithoutInitialisation = "java/lang/Class.forName:(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;"

  private def allowedInDynamicBackend(reference: String): Boolean = {
    val owner = reference.takeWhile(_ != '.')
    dynamicAllowedClasses(owner) || dynamicAllowedMembers(reference)
  }

  /** Packages whose classes run only inside the compiler (the TypeToken macro). ADR-007 does not restrict build-time
    * code, so findings there are listed but do not fail the check.
    */
  val CompileTimeOnly: Seq[String] = Seq("anjunar/reflection/internal/quoted/")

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

  def run(targets: Seq[Target], reportFile: File, log: Logger): Unit = {
    val findings = mutable.ArrayBuffer.empty[Finding]
    val summary  = mutable.ArrayBuffer.empty[String]
    val notes    = mutable.ArrayBuffer.empty[String]
    for (t <- targets) {
      val files =
        if (!t.classDirectory.isDirectory) Nil
        else {
          val stream = Files.walk(t.classDirectory.toPath)
          try stream.iterator().asScala.filter(_.toString.endsWith(".class")).map(_.toFile).toList.sortBy(_.getPath)
          finally stream.close()
        }
      if (files.isEmpty) sys.error(s"forbiddenApiCheck: no class files in ${t.classDirectory}")
      var refCount   = 0
      var indy       = 0
      var lambdaClasses = 0
      var concatClasses = 0
      for (f <- files) {
        val read     = ClassFileReferences.read(Files.readAllBytes(f.toPath))
        val name     = read.className()
        val exempt   = CompileTimeOnly.exists(name.startsWith)
        val refs     = read.references().asScala.toSeq
        val indyHere = read.invokeDynamicCount()
        refCount += refs.size
        indy += indyHere
        if (refs.exists(_.startsWith("java/lang/invoke/LambdaMetafactory"))) lambdaClasses += 1
        if (refs.exists(_.startsWith("java/lang/invoke/StringConcatFactory"))) concatClasses += 1
        for (r <- refs.distinct; reason <- check(r) if !(t.dynamicBackend && allowedInDynamicBackend(r)))
          findings += Finding(t.label, name, r, reason, exempt)
        // AP0-R prototype: static artifacts contain no code of the dynamic backend.
        if (!t.dynamicBackend)
          for (r <- refs.distinct if r.startsWith("anjunar/reflection/dynamic/"))
            findings += Finding(t.label, name, r, "dynamic backend code referenced from a static artifact (docs/ap0r/prototype.md)", exempt = false)
        if (t.dynamicBackend)
          for (r <- refs.distinct if check(r).nonEmpty && allowedInDynamicBackend(r) && r.contains('.'))
            notes += s"${t.label}: uses $r (allowed in the dynamic backend module only)"
        // In the dynamic backend, Class.forName only without initialisation (rule 9 of docs/ap0r/prestudy.md).
        if (t.dynamicBackend)
          for (m <- read.memberReferences().asScala.distinct if m.startsWith("java/lang/Class.forName:") && m != ForNameWithoutInitialisation)
            findings += Finding(t.label, name, m, "Class.forName that initialises the class (pre-study rule 9)", exempt = false)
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
