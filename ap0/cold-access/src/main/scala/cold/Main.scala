package cold

import com.anjunar.scalaee.reflection.*

/** 1.1.0, Scala EE Validation's RR-V8 (docs/v1-1/report.md): the cold first access to a class on the JVM.
  *
  * In a fresh JVM: the registry, then the metadata of the first class (`BBooking`), then, after an optional pause, of the
  * next one (`Booking`), each read the way Validation's metadata build reads it (its ARCHITECTURE.md 9.2): the class's
  * descriptor through `ofInstance`, its `runtimeClass`, its effective class annotations, every property with
  * `isReadable`, `tpe` and its effective annotations; for each annotation its typed instance, its values and its
  * meta-annotations, recursively (composition); for each annotation class once its descriptor, its effective annotations,
  * the annotations of its constructors' parameters (`@OverridesAttribute`) and its properties read from the instance; and
  * the classes a `@Valid` property cascades to. Validation's own work (validators, messages) is not here: what is timed is
  * Reflection's part.
  *
  * The probe itself creates no closures (loops over iterators), so that it links no call sites of its own.
  *
  * Output (standard output): `# registry <us> us`, `# cold first BBooking <us> us`, `# cold next Booking <us> us`, the
  * classes loaded by each walk, and a line of counts that makes runs comparable. Options: `--pause` sleeps 300 ms between
  * the walks (profiles separate them by it); `--phases` splits each walk's time by the kind of Reflection call
  * (`# phases ...`, see [[Walk]]); `-Dcold.jfr=true` marks each walk with a JFR event `cold.Walk`.
  */
object Main:

  def main(args: Array[String]): Unit =
    val pause   = args.contains("--pause")
    val jfr     = java.lang.Boolean.getBoolean("cold.jfr")
    val loading = java.lang.management.ManagementFactory.getClassLoadingMXBean
    val t0      = System.nanoTime()
    val registry = Reflection.registry
    val t1      = System.nanoTime()
    println("# registry " + (t1 - t0) / 1000 + " us")

    // The values exist before the walks, as an application's objects exist before they are validated: constructing them
    // (the model's classes and companions, Scala's maps) is not Reflection's part and not timed.
    val first = BBooking.valid
    val next  = Booking.valid
    val walk  = new Walk(registry, args.contains("--phases"))
    val c0    = loading.getTotalLoadedClassCount
    val e0    = if jfr then Marks.begin("first BBooking") else null
    val s0    = System.nanoTime()
    walk.run(first)
    val s1 = System.nanoTime()
    if jfr then Marks.end(e0)
    val c1 = loading.getTotalLoadedClassCount
    println("# cold first BBooking " + (s1 - s0) / 1000 + " us, " + (c1 - c0) + " classes loaded")
    walk.printPhases("first BBooking")

    if pause then Thread.sleep(300)

    val e1 = if jfr then Marks.begin("next Booking") else null
    val s2 = System.nanoTime()
    walk.run(next)
    val s3 = System.nanoTime()
    if jfr then Marks.end(e1)
    val c2 = loading.getTotalLoadedClassCount
    println("# cold next Booking " + (s3 - s2) / 1000 + " us, " + (c2 - c1) + " classes loaded")
    walk.printPhases("next Booking")
    println("counts: " + walk.counts)

/** The JFR marks, in a class of their own so that a run without `-Dcold.jfr=true` never loads `jdk.jfr`. */
object Marks:
  def begin(label: String): AnyRef =
    val e = new WalkEvent
    e.label = label
    e.begin()
    e
  def end(e: AnyRef): Unit = e.asInstanceOf[WalkEvent].commit()

@jdk.jfr.Name("cold.Walk")
@jdk.jfr.Label("Walk")
final class WalkEvent extends jdk.jfr.Event:
  @jdk.jfr.Label("Label")
  var label: String = ""

/** One metadata build, as Validation's reads it (see [[Main]]). Each class and annotation class is read once.
  *
  * With `timed` (`--phases`) each Reflection call is timed and its time added to a category that [[printPhases]] prints:
  * `lookup` the descriptor lookups (`ofInstance`, `bySymbol`), `class` the class reads (`runtimeClass`, `annotations`,
  * `properties`, an annotation class's constructors), `property` the property reads (`isReadable`, `tpe`, `annotations`),
  * `values`, `instance` and `meta` the annotation reads, `get` the attribute reads from an annotation instance. The timing
  * itself costs some microseconds per walk; the walk's total is measured either way.
  */
final class Walk(registry: ClassRegistry, timed: Boolean):
  private val seen        = new java.util.HashSet[String]()
  private var classes     = 0
  private var properties  = 0
  private var annotations = 0
  private var instances   = 0

  private var lookup   = 0L
  private var klass    = 0L
  private var property = 0L
  private var values   = 0L
  private var instance = 0L
  private var meta     = 0L
  private var get      = 0L

  private def now: Long = if timed then System.nanoTime() else 0L

  def counts: String =
    "classes " + classes + ", properties " + properties + ", annotations " + annotations + ", typed instances " + instances

  /** Prints the categories' times since the last call (with `timed` only) and resets them. */
  def printPhases(label: String): Unit =
    if timed then
      println(
        "# phases " + label + ": lookup " + lookup / 1000 + " us, class " + klass / 1000 + " us, property " +
          property / 1000 + " us, values " + values / 1000 + " us, instance " + instance / 1000 + " us, meta " +
          meta / 1000 + " us, get " + get / 1000 + " us"
      )
      lookup = 0L
      klass = 0L
      property = 0L
      values = 0L
      instance = 0L
      meta = 0L
      get = 0L

  def run(value: AnyRef): Unit =
    val t = now
    val d = Reflection.ofInstance(value)
    lookup += now - t
    d match
      case Some(d) => describe(d)
      case None    => throw new IllegalStateException("not described: " + value.getClass.getName)

  private def describe(d: ClassDescriptor[?]): Unit =
    if seen.add(d.fullName) then
      classes += 1
      var t = now
      d.runtimeClass
      val cas = d.annotations
      val pss = d.properties
      klass += now - t
      all(cas)
      val ps = pss.iterator
      while ps.hasNext do
        val p = ps.next()
        properties += 1
        t = now
        p.isReadable
        val tpe = p.tpe
        val as  = p.annotations
        property += now - t
        all(as)
        val it    = as.iterator
        var valid = false
        while it.hasNext do if it.next().annotationType.value == "cold/Valid#" then valid = true
        if valid then cascade(tpe)

  private def all(as: Seq[Annotation]): Unit =
    val it = as.iterator
    while it.hasNext do annotation(it.next(), 0)

  private def annotation(a: Annotation, depth: Int): Unit =
    annotations += 1
    var t = now
    a.values
    values += now - t
    t = now
    val typed = a.instance
    instance += now - t
    if typed.isDefined then instances += 1
    t = now
    val ad = registry.bySymbol(a.annotationType)
    lookup += now - t
    ad match
      case Some(ad) => annotationClass(ad, typed)
      case None     => ()
    if depth < 4 then
      t = now
      val ms = a.metaAnnotations.iterator
      meta += now - t
      while ms.hasNext do annotation(ms.next(), depth + 1)

  private def annotationClass(ad: ClassDescriptor[?], typed: Option[Any]): Unit =
    if seen.add(ad.fullName) then
      classes += 1
      val t = now
      ad.runtimeClass
      ad.annotations
      val cs = ad.constructors.iterator
      while cs.hasNext do
        val ps = cs.next().parameters.iterator
        while ps.hasNext do
          val as = ps.next().annotations.iterator
          while as.hasNext do as.next().instance
      klass += now - t
    // The attributes of every occurrence, read from its typed instance (`message`, `groups`, ...).
    if typed.isDefined then
      val t  = now
      val ps = ad.properties.iterator
      while ps.hasNext do
        val p = ps.next().asInstanceOf[Property[Any, ?]]
        if p.isReadable then p.get(typed.get)
      get += now - t

  private def cascade(t: Type): Unit = t match
    case Type.Class(s) =>
      val t0 = now
      val d  = registry.bySymbol(s)
      lookup += now - t0
      d match
        case Some(d) => describe(d)
        case None    => ()
    case Type.Applied(c, args) =>
      cascade(c)
      val it = args.iterator
      while it.hasNext do cascade(it.next())
    case Type.Annotated(u, _) => cascade(u)
    case _                    => ()
