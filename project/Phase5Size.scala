import java.io.File

import sbt.*
import sbt.Keys.*
import sbt.util.Logger

import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin

/** Phase 5 (14.4 "Proxy shapes", 11.8): synthetic modules with `n` proxy shapes, as AP0-P's check 11, now with the
  * real generator. Per shape `i` a trait `sz<n>.T<i>` with four methods and a parameterless `def`, and its
  * implementation `C<i>`, which requests the shape [T<i>] through an annotation meta-annotated `@proxied`.
  *
  * Mains: `ProxyMain` (every member once through a proxy of each shape), `MetadataMain` (every member once through the
  * descriptors, no proxy: the baseline of the size comparison; its image does not reach the generated proxy classes),
  * `FirstCallMain` (per shape: the first proxy, its first and second call, a second proxy).
  *
  * Generated proxies, milestone 6 (docs/proxies/generated-proxies.md, 11.6): with `classes = true` (package
  * `szc<n>`) every `C<i>` is open instead of final, so the module also generates its intercepted subclass (S4) and its
  * delegating class proxy (S5). `ProxyMain` then creates and calls all three proxies per class, and `MetadataMain`
  * calls the target three times, so that the checksums still agree. With `classes = false` the source is phase 5's.
  */
object Phase5Size {

  @transient val sizeMeasure = taskKey[Unit]("Phase 5: native executable size per proxy shape (1, 10, 100 shapes) and first use of a shape")
  @transient val sizeMeasureClasses = taskKey[Unit]("Generated proxies, milestone 6: native executable size per open class with its trait shape, S4 and S5 (1, 10, 100 classes)")
  @transient val sizeMeasureForms = taskKey[Unit]("Phase 6a: native executable size per open class that requests only the delegating or only the intercepted forms (1, 100 classes)")

  /** Phase 6a (docs/phase6/proxies-index.md): which forms the open classes request. `both` is milestone 6's `@proxied`;
    * `delegating` requests `@proxied(intercepted = false)` (trait shape and S5, as CDI's normal scopes), `intercepted`
    * `@proxied(delegating = false)` (S4 only, as an interceptor binding on a dependent bean).
    */
  def prefix(classes: Boolean, forms: String): String =
    if (!classes) "sz" else forms match { case "both" => "szc"; case "delegating" => "szd"; case "intercepted" => "szi" }

  def generate(n: Int, dir: File, classes: Boolean = false, forms: String = "both"): Seq[File] = {
    val pkg = prefix(classes, forms) + n
    val sb  = new StringBuilder
    sb.append("// GENERATED for phase 5 (native size per proxy shape, first use of a shape). Do not edit.\n")
    sb.append(s"package $pkg\n\n")
    sb.append("import com.anjunar.scalaee.reflection.*\n")
    sb.append("import com.anjunar.scalaee.reflection.intercept.*\n\n")
    val requestArguments = forms match { case "delegating" => "(intercepted = false)"; case "intercepted" => "(delegating = false)"; case _ => "" }
    sb.append("@com.anjunar.scalaee.reflection.annotation.proxied" + requestArguments + "\nfinal class Req extends scala.annotation.StaticAnnotation\n")
    for (i <- 0 until n) {
      sb.append(s"\ntrait T$i:\n  def m0(a: Int): Int\n  def m1(s: String): String\n  def m2(a: Long, b: Boolean): Long\n  def m3(): String\n  def v: Int\n")
      sb.append(
        s"\n@Req\n${if (classes) "" else "final "}class C$i extends T$i:\n  def m0(a: Int): Int = a + $i\n  def m1(s: String): String = s\n" +
          s"  def m2(a: Long, b: Boolean): Long = if b then a else -a\n  def m3(): String = \"c$i\"\n  def v: Int = $i\n"
      )
    }
    // Milestone 6, open classes: the class's delegating proxy (S5) over the same target and its intercepted subclass
    // (S4), each called like the trait proxy; the descriptor-only main calls the target as often.
    val traitProxy =
      if (forms == "intercepted") ""
      else
        "      val proxy  = factory.newProxy(factory.shapeOf(c).get, TargetSource.fixed(target.asInstanceOf[AnyRef]), (_: Member) => Nil)\n" +
          "      sum += Common.exercise(proxy, t)\n"
    val s5 =
      if (!classes || forms == "intercepted") ""
      else
        "      val shape5 = factory.classShape(c).fold(r => throw new AssertionError(r), identity)\n" +
          "      sum += Common.exercise(factory.newProxy(shape5, TargetSource.fixed(target.asInstanceOf[AnyRef]), (_: Member) => Nil), t)\n"
    val s4 =
      if (!classes || forms == "delegating") ""
      else
        "      sum += Common.exercise(factory.newIntercepted(c.asInstanceOf[ClassDescriptor[AnyRef]], Nil, (_: Member) => Nil), t)\n"
    val classProxies = s5 + s4
    // Calls per class through the proxies, matched by the descriptor-only main's calls of the target.
    val calls = if (!classes) 1 else forms match { case "both" => 3; case "delegating" => 2; case _ => 1 }
    val metadataCalls =
      if (!classes) "sum += Common.exercise(c.primaryConstructor.get.newInstance().asInstanceOf[AnyRef], t)"
      else "var k = 0; while k < " + calls + " do { sum += Common.exercise(c.primaryConstructor.get.newInstance().asInstanceOf[AnyRef], t); k += 1 }"
    sb.append(
      s"""
         |object Common:
         |  final val Count = $n
         |  def pairs(): Vector[(ClassDescriptor[?], ClassDescriptor[?])] =
         |    Vector.tabulate(Count)(i => (Reflection.registry.find("$pkg.C" + i).get, Reflection.registry.find("$pkg.T" + i).get))
         |  /** Every member of trait `t` once on `receiver`, through the descriptors (the proxy's dispatch, or the target's). */
         |  def exercise(receiver: AnyRef, t: ClassDescriptor[?]): Long =
         |    var s = 0L
         |    t.methods.foreach { m =>
         |      val r = m.asInstanceOf[Method[Any]]
         |      m.name match
         |        case "m0" => s += r.invoke(receiver, 1).asInstanceOf[Int]
         |        case "m1" => s += r.invoke(receiver, "x").asInstanceOf[String].length
         |        case "m2" => s += r.invoke(receiver, 2L, true).asInstanceOf[Long]
         |        case _    => s += r.invoke(receiver).asInstanceOf[String].length
         |    }
         |    s + t.property("v").get.asInstanceOf[Property[Any, Any]].get(receiver).asInstanceOf[Int]
         |
         |object ProxyMain:
         |  def main(args: Array[String]): Unit =
         |    val factory = Reflection.registry.proxies
         |    var sum = 0L
         |    Common.pairs().foreach { (c, t) =>
         |      val target = c.primaryConstructor.get.newInstance()
         |$traitProxy$classProxies    }
         |    println("shapes " + factory.shapes.size + ", checksum " + sum)
         |
         |object MetadataMain:
         |  def main(args: Array[String]): Unit =
         |    var sum = 0L
         |    Common.pairs().foreach { (c, t) => $metadataCalls }
         |    println("shapes " + Common.Count + ", checksum " + sum)
         |
         |object FirstCallMain:
         |  def main(args: Array[String]): Unit =
         |    val native  = System.getProperty("org.graalvm.nativeimage.imagecode") != null
         |    val t0      = System.nanoTime()
         |    val factory = Reflection.registry.proxies
         |    val pairs   = Common.pairs()
         |    val t1      = System.nanoTime()
         |    val proxy   = new Array[Long](pairs.size)
         |    val first   = new Array[Long](pairs.size)
         |    val second  = new Array[Long](pairs.size)
         |    val again   = new Array[Long](pairs.size)
         |    val load    = new Array[Long](pairs.size)
         |    val decode  = new Array[Long](pairs.size)
         |    val through = new Array[Long](pairs.size)
         |    var i = 0
         |    while i < pairs.size do
         |      val (c, t) = pairs(i)
         |      val target = c.primaryConstructor.get.newInstance().asInstanceOf[AnyRef]
         |      val shape  = factory.shapeOf(c).get
         |      val a = System.nanoTime()
         |      val p = factory.newProxy(shape, TargetSource.fixed(target), (_: Member) => Nil)
         |      val b = System.nanoTime()
         |      // Phase 6b: on the JVM the trait's metadata class is loaded by name first, so that its loading is timed apart
         |      // from the decoding of its specification (a native image has every class in it, and no registration for this).
         |      if !native then Class.forName(t.fullName + "$$$$Reflection")
         |      val b1 = System.nanoTime()
         |      val m0 = t.methods.find(_.name == "m0").get.asInstanceOf[Method[Any]]
         |      val b2 = System.nanoTime()
         |      m0.invoke(p, 1)
         |      val d = System.nanoTime()
         |      load(i) = b1 - b; decode(i) = b2 - b1; through(i) = d - b2
         |      m0.invoke(p, 2)
         |      val e = System.nanoTime()
         |      factory.newProxy(shape, TargetSource.fixed(target), (_: Member) => Nil)
         |      val f = System.nanoTime()
         |      proxy(i) = b - a; first(i) = d - b; second(i) = e - d; again(i) = f - e
         |      i += 1
         |    def median(xs: Array[Long]): Long = if xs.length <= 1 then xs.headOption.getOrElse(0L) else xs.drop(1).sorted.apply((xs.length - 1) / 2)
         |    def us(n: Long): String = String.format(java.util.Locale.ROOT, "%.1f", java.lang.Double.valueOf(n / 1000.0))
         |    println("platform: " + (if native then "native image" else "JVM"))
         |    println("registry, factory and descriptors: " + us(t1 - t0) + " us")
         |    println("shape 1: first proxy " + us(proxy(0)) + " us, first call " + us(first(0)) + " us, second call " + us(second(0)) + " us, second proxy " + us(again(0)) + " us")
         |    println("shapes 2.." + pairs.size + " (median): first proxy " + us(median(proxy)) + " us, first call " + us(median(first)) + " us, second call " + us(median(second)) + " us, second proxy " + us(median(again)) + " us")
         |    println("total for " + pairs.size + " shapes (proxy and first call): " + us(proxy.sum + first.sum) + " us")
         |    // Phase 6b: the first call split into the loading of the trait's metadata class, the trait descriptor's methods
         |    // (the first access to its specification, which any first use of the descriptor pays) and the first call through
         |    // the proxy.
         |    println("first call split, shapes 2.." + pairs.size + " (median): trait's metadata class loaded " + us(median(load)) + " us (JVM only), trait methods decoded " + us(median(decode)) + " us, first call through the proxy " + us(median(through)) + " us; shape 1: " + us(load(0)) + ", " + us(decode(0)) + " and " + us(through(0)) + " us")
         |""".stripMargin
    )
    val f = dir / pkg / "Shapes.scala"
    if (!f.exists || IO.read(f) != sb.toString) IO.write(f, sb.toString)
    Seq(f)
  }

  /** Builds and runs, per size, the proxy image and the descriptor-only image, and the first-use main on the JVM (five
    * fresh JVMs) and in a native image of the largest module. With generated proxy classes (milestone 2 of
    * docs/proxies/generated-proxies.md) no module contributes reachability metadata, so both images use the same class
    * path; until then the descriptor-only image was built without the generated JSON. With `classes = true` the
    * modules of open classes (milestone 6), written to `size-classes.txt`, without the first use, which is the trait
    * proxies' again.
    */
  def measure(sizes: Seq[(Int, Seq[File])], out: File, log: Logger, classes: Boolean = false, forms: String = "both"): Unit = {
    IO.createDirectory(out)
    val pkg   = prefix(classes, forms)
    val image = "size" + pkg.drop(2)
    val lines = Seq.newBuilder[String]
    lines += "Native executable size per proxy shape (14.4, 11.8): per size, the proxy image (ProxyMain, generated proxy classes)"
    lines += "and the descriptor-only image (MetadataMain, the same calls through descriptors), both --exact-reachability-metadata, no metadata on the class path."
    if (classes) forms match {
      case "both"       => lines += "Open classes (generated proxies, milestone 6): per class its trait proxy, its delegating class proxy (S5) and its intercepted subclass (S4), each created and called; MetadataMain calls the target three times."
      case "delegating" => lines += "Open classes requesting @proxied(intercepted = false) (phase 6a): per class its trait proxy and its delegating class proxy (S5), each created and called; MetadataMain calls the target twice."
      case _            => lines += "Open classes requesting @proxied(delegating = false) (phase 6a): per class its intercepted subclass (S4), created and called; MetadataMain calls the target once."
    }
    val rows = sizes.map { case (n, cp) =>
      val found         = Phase5.nativeImageMetadata(cp)
      if (found.nonEmpty) sys.error(s"size $n: reachability metadata on the class path: " + found.mkString(", "))
      val proxies       = Ap0.buildNative(cp, out, log, s"$pkg$n.ProxyMain", s"$image$n-proxies")
      val metadata      = Ap0.buildNative(cp, out, log, s"$pkg$n.MetadataMain", s"$image$n-descriptors")
      val rp            = Ap0.runNative(proxies, out, log, s"$image$n-proxies")
      val rm            = Ap0.runNative(metadata, out, log, s"$image$n-descriptors")
      val same          = rp.stdout.lastOption.map(_.dropWhile(_ != ',')) == rm.stdout.lastOption.map(_.dropWhile(_ != ','))
      if (rp.exitCode != 0 || rm.exitCode != 0 || !same) sys.error(s"size $n: runs failed or checksums differ: ${rp.stdout} / ${rm.stdout}")
      lines += f"shapes $n%3d: proxies ${proxies.sizeBytes}%,12d bytes, descriptors only ${metadata.sizeBytes}%,12d bytes, difference ${proxies.sizeBytes - metadata.sizeBytes}%,10d bytes; ${rp.stdout.lastOption.getOrElse("")}"
      (n, proxies.sizeBytes, metadata.sizeBytes)
    }
    if (rows.size >= 2) {
      val (n0, p0, m0) = rows.head
      val (n1, p1, m1) = rows.last
      val perProxy = (p1 - p0).toDouble / (n1 - n0)
      val perDesc  = (m1 - m0).toDouble / (n1 - n0)
      lines += f"marginal per shape between $n0 and $n1 shapes: proxies ${perProxy}%,.0f bytes, descriptors only ${perDesc}%,.0f bytes, attributable to the proxy ${perProxy - perDesc}%,.0f bytes"
      lines += f"fixed cost of the proxy runtime and the first shape (difference at $n0 shape): ${p0 - m0}%,d bytes"
    }
    // First use of a shape (11.8): five fresh JVMs and one native run over the largest module.
    if (!classes) {
      val (nMax, cpMax) = sizes.last
      lines += s"First use of a shape (FirstCallMain over $nMax shapes): five fresh JVMs (default JIT), then the native image"
      (1 to 5).foreach { k =>
        val r = Ap0.runJvm(cpMax, out, log, s"sz$nMax.FirstCallMain", s"first-call-jvm-$k")
        r.stdout.foreach(l => lines += s"  jvm $k: $l")
      }
      // Phase 6b (13.6): the same with JDK 25's AOT cache (JEP 483, 514, 515), on C2 (JVMCI off, as in
      // project/Startup.scala): three cold runs, a training run that writes the cache, three runs that read it.
      val c2  = Seq("-XX:-EnableJVMCI")
      val aot = out / s"first-call-$nMax.aot"
      IO.delete(aot)
      (1 to 3).foreach { k =>
        Ap0.runJvm(cpMax, out, log, s"sz$nMax.FirstCallMain", s"first-call-c2-$k", jvmOptions = c2).stdout.foreach(l => lines += s"  jvm C2 $k: $l")
      }
      val train = Ap0.runJvm(cpMax, out, log, s"sz$nMax.FirstCallMain", "first-call-aot-train", jvmOptions = c2 :+ ("-XX:AOTCacheOutput=" + aot.getAbsolutePath))
      lines += s"  AOT cache training run: exit code ${train.exitCode}, cache ${aot.length()} bytes"
      if (aot.isFile) (1 to 3).foreach { k =>
        Ap0.runJvm(cpMax, out, log, s"sz$nMax.FirstCallMain", s"first-call-aot-$k", jvmOptions = c2 :+ ("-XX:AOTCache=" + aot.getAbsolutePath))
          .stdout.foreach(l => lines += s"  jvm C2 AOT cache $k: $l")
      }
      val firstNative = Ap0.buildNative(cpMax, out, log, s"sz$nMax.FirstCallMain", s"first-call-$nMax")
      Ap0.runNative(firstNative, out, log, "first-call-native").stdout.foreach(l => lines += s"  native: $l")
    }
    val text = lines.result()
    IO.write(out / (if (!classes) "size-and-first-use.txt" else if (forms == "both") "size-classes.txt" else s"size-classes-$forms.txt"), text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[phase5-size] " + l))
  }

  /** A synthetic module of build.sbt with `n` shapes (`classes`: open classes, each with its trait shape, S4 and S5;
    * `forms`: only the delegating or only the intercepted forms), its sources written by `generate`.
    */
  def module(n: Int, classes: Boolean = false, forms: String = "both"): Project = {
    val kind = if (!classes) "" else if (forms == "both") "classes" else forms
    Project("ap0Phase5Size" + kind.capitalize + n, file("ap0/phase5/size" + (if (kind.isEmpty) "" else "-" + kind) + n))
      .enablePlugins(ScalaEeReflectionPlugin)
      .dependsOn(LocalProject("scalaEeReflectionApi"), LocalProject("scalaEeReflectionRuntime") % "runtime->compile")
      .settings(
        name := "ap0-phase5-size" + (if (kind.isEmpty) "" else "-" + kind) + n,
        ReflectionBuild.reflected,
        Compile / sourceGenerators += Def.task(Phase5Size.generate(n, (Compile / sourceManaged).value / "phase5size", classes, forms)).taskValue
      )
  }

  /** ap0Phase5Size100's `sizeMeasure`: native size per shape (1, 10, 100) and first use of a shape. */
  lazy val measureSettings: Seq[Setting[?]] = Seq(
    sizeMeasure := {
      val c = fileConverter.value
      def cp(entries: Seq[Attributed[xsbti.HashedVirtualFileRef]]) = entries.map(e => c.toPath(e.data).toFile)
      Phase5Size.measure(
        Seq(
          1   -> cp((LocalProject("ap0Phase5Size1") / Runtime / fullClasspath).value),
          10  -> cp((LocalProject("ap0Phase5Size10") / Runtime / fullClasspath).value),
          100 -> cp((Runtime / fullClasspath).value)
        ),
        target.value / "ap0" / "phase5-size",
        streams.value.log
      )
    }
  )

  /** ap0Phase5SizeClasses100's `sizeMeasureClasses`: the same with open classes (generated proxies, milestone 6). */
  lazy val measureClassesSettings: Seq[Setting[?]] = Seq(
    sizeMeasureClasses := {
      val c = fileConverter.value
      def cp(entries: Seq[Attributed[xsbti.HashedVirtualFileRef]]) = entries.map(e => c.toPath(e.data).toFile)
      Phase5Size.measure(
        Seq(
          1   -> cp((LocalProject("ap0Phase5SizeClasses1") / Runtime / fullClasspath).value),
          10  -> cp((LocalProject("ap0Phase5SizeClasses10") / Runtime / fullClasspath).value),
          100 -> cp((Runtime / fullClasspath).value)
        ),
        target.value / "ap0" / "phase5-size-classes",
        streams.value.log,
        classes = true
      )
    }
  )

  /** ap0Phase5SizeDelegating100's and ap0Phase5SizeIntercepted100's `sizeMeasureForms` (phase 6a): open classes that
    * request only the delegating (`forms` "delegating") or only the intercepted forms ("intercepted"), 1 and 100.
    */
  def measureFormsSettings(forms: String): Seq[Setting[?]] = Seq(
    sizeMeasureForms := {
      val c = fileConverter.value
      def cp(entries: Seq[Attributed[xsbti.HashedVirtualFileRef]]) = entries.map(e => c.toPath(e.data).toFile)
      Phase5Size.measure(
        Seq(1 -> cp((LocalProject("ap0Phase5Size" + forms.capitalize + "1") / Runtime / fullClasspath).value), 100 -> cp((Runtime / fullClasspath).value)),
        target.value / "ap0" / ("phase5-size-" + forms),
        streams.value.log,
        classes = true,
        forms = forms
      )
    }
  )
}
