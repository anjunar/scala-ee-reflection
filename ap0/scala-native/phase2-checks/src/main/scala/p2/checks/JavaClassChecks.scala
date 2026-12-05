package p2.checks

/** Checks 16 to 24 and 26 on Scala Native (docs/phase6/platforms.md, work item 1): Java classes as described types (7.4)
  * need the Java sources of ap0-phase2-java, and Scala Native compiles no Java sources. Each check prints a `[SKIP]` line
  * with its number; the comparison of `scalaNativeConformance` pairs it with the JVM's `[PASS]` line of the same number. The JVM
  * runs the real checks (ap0/phase2/checks/src/main/scala/p2/checks/JavaClassChecks.scala).
  */
private[checks] object JavaClassChecks:

  private val reason = "not on Scala Native, which compiles no Java sources (ap0-phase2-java; 7.4)"

  def run(): Unit =
    Seq(
      16 -> "discovery: Java classes, interfaces, enums, records, statics companions and nested static classes; not package-private ones, annotation interfaces or inner classes",
      17 -> "a Java class: public constructors, bean properties (get/set, is, read-only, URL naming), public fields, overloads, varargs, a generic and an F-bounded method",
      18 -> "static members on the synthetic companion: constants read-only, mutable static fields, static methods; the target is ignored",
      19 -> "generic signatures: a generic Java class, its type parameter in properties and parameters, a generic method with wildcards",
      20 -> "a Java interface: abstract and default methods dispatched to an implementation; static methods and constants on its companion",
      21 -> "a Java enum: cases and valueOf, a getter, static methods on the companion, ofInstance",
      22 -> "a Java record: components as properties with their constructor parameters, the canonical constructor as primary, compact-constructor checks, statics",
      23 -> "inheritance: a Java class extending a described Java class, a Scala class extending one, Scala members with Java types",
      24 -> "Java annotations on Java classes are not modelled (ADR-022); the generator lists them in its report",
      26 -> "order of properties (1.0.1, RR-V4): record components in canonical order, bean properties in method order, then public fields; inherited after own"
    ).foreach((n, title) => println(s"[SKIP] $n $title: $reason"))
