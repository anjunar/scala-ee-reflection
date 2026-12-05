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
  * the walks (profiles separate them by it); `-Dcold.jfr=true` marks each walk with a JFR event `cold.Walk`.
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

    val walk = new Walk(registry)
    val c0   = loading.getTotalLoadedClassCount
    val e0   = if jfr then Marks.begin("first BBooking") else null
    val s0   = System.nanoTime()
    walk.run(BBooking.valid)
    val s1 = System.nanoTime()
    if jfr then Marks.end(e0)
    val c1 = loading.getTotalLoadedClassCount
    println("# cold first BBooking " + (s1 - s0) / 1000 + " us, " + (c1 - c0) + " classes loaded")

    if pause then Thread.sleep(300)

    val e1 = if jfr then Marks.begin("next Booking") else null
    val s2 = System.nanoTime()
    walk.run(Booking.valid)
    val s3 = System.nanoTime()
    if jfr then Marks.end(e1)
    val c2 = loading.getTotalLoadedClassCount
    println("# cold next Booking " + (s3 - s2) / 1000 + " us, " + (c2 - c1) + " classes loaded")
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

/** One metadata build, as Validation's reads it (see [[Main]]). Each class and annotation class is read once. */
final class Walk(registry: ClassRegistry):
  private val seen        = new java.util.HashSet[String]()
  private var classes     = 0
  private var properties  = 0
  private var annotations = 0
  private var instances   = 0

  def counts: String =
    "classes " + classes + ", properties " + properties + ", annotations " + annotations + ", typed instances " + instances

  def run(value: AnyRef): Unit =
    Reflection.ofInstance(value) match
      case Some(d) => describe(d)
      case None    => throw new IllegalStateException("not described: " + value.getClass.getName)

  private def describe(d: ClassDescriptor[?]): Unit =
    if seen.add(d.fullName) then
      classes += 1
      d.runtimeClass
      all(d.annotations)
      val ps = d.properties.iterator
      while ps.hasNext do
        val p = ps.next()
        properties += 1
        p.isReadable
        p.tpe
        val as = p.annotations
        all(as)
        val it = as.iterator
        var valid = false
        while it.hasNext do if it.next().annotationType.value == "cold/Valid#" then valid = true
        if valid then cascade(p.tpe)

  private def all(as: Seq[Annotation]): Unit =
    val it = as.iterator
    while it.hasNext do annotation(it.next(), 0)

  private def annotation(a: Annotation, depth: Int): Unit =
    annotations += 1
    a.values
    val instance = a.instance
    if instance.isDefined then instances += 1
    registry.bySymbol(a.annotationType) match
      case Some(ad) => annotationClass(ad, instance)
      case None     => ()
    if depth < 4 then
      val ms = a.metaAnnotations.iterator
      while ms.hasNext do annotation(ms.next(), depth + 1)

  private def annotationClass(ad: ClassDescriptor[?], instance: Option[Any]): Unit =
    if seen.add(ad.fullName) then
      classes += 1
      ad.runtimeClass
      ad.annotations
      val cs = ad.constructors.iterator
      while cs.hasNext do
        val ps = cs.next().parameters.iterator
        while ps.hasNext do
          val as = ps.next().annotations.iterator
          while as.hasNext do as.next().instance
    // The attributes of every occurrence, read from its typed instance (`message`, `groups`, ...).
    if instance.isDefined then
      val ps = ad.properties.iterator
      while ps.hasNext do
        val p = ps.next().asInstanceOf[Property[Any, ?]]
        if p.isReadable then p.get(instance.get)

  private def cascade(t: Type): Unit = t match
    case Type.Class(s) =>
      registry.bySymbol(s) match
        case Some(d) => describe(d)
        case None    => ()
    case Type.Applied(c, args) =>
      cascade(c)
      val it = args.iterator
      while it.hasNext do cascade(it.next())
    case Type.Annotated(u, _) => cascade(u)
    case _                    => ()
