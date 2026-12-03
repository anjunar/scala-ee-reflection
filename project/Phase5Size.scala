import java.io.File

import sbt.*
import sbt.util.Logger

/** Phase 5 (14.4 "Proxy shapes", 11.8): synthetic modules with `n` proxy shapes, as AP0-P's check 11, now with the
  * real generator. Per shape `i` a trait `sz<n>.T<i>` with four methods and a parameterless `def`, and its
  * implementation `C<i>`, which requests the shape [T<i>] through an annotation meta-annotated `@proxied`.
  *
  * Mains: `ProxyMain` (every member once through a proxy of each shape), `MetadataMain` (every member once through the
  * descriptors, no proxy: the baseline of the size comparison; its image does not reach the generated proxy classes),
  * `FirstCallMain` (per shape: the first proxy, its first and second call, a second proxy).
  */
object Phase5Size {

  @transient val sizeMeasure = taskKey[Unit]("Phase 5: native executable size per proxy shape (1, 10, 100 shapes) and first use of a shape")

  def generate(n: Int, dir: File): Seq[File] = {
    val pkg = s"sz$n"
    val sb  = new StringBuilder
    sb.append("// GENERATED for phase 5 (native size per proxy shape, first use of a shape). Do not edit.\n")
    sb.append(s"package $pkg\n\n")
    sb.append("import com.anjunar.scalaee.reflection.*\n")
    sb.append("import com.anjunar.scalaee.reflection.intercept.*\n\n")
    sb.append("@com.anjunar.scalaee.reflection.annotation.proxied\nfinal class Req extends scala.annotation.StaticAnnotation\n")
    for (i <- 0 until n) {
      sb.append(s"\ntrait T$i:\n  def m0(a: Int): Int\n  def m1(s: String): String\n  def m2(a: Long, b: Boolean): Long\n  def m3(): String\n  def v: Int\n")
      sb.append(
        s"\n@Req\nfinal class C$i extends T$i:\n  def m0(a: Int): Int = a + $i\n  def m1(s: String): String = s\n" +
          s"  def m2(a: Long, b: Boolean): Long = if b then a else -a\n  def m3(): String = \"c$i\"\n  def v: Int = $i\n"
      )
    }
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
         |      val proxy  = factory.newProxy(factory.shapeOf(c).get, TargetSource.fixed(target.asInstanceOf[AnyRef]), (_: Member) => Nil)
         |      sum += Common.exercise(proxy, t)
         |    }
         |    println("shapes " + factory.shapes.size + ", checksum " + sum)
         |
         |object MetadataMain:
         |  def main(args: Array[String]): Unit =
         |    var sum = 0L
         |    Common.pairs().foreach { (c, t) => sum += Common.exercise(c.primaryConstructor.get.newInstance().asInstanceOf[AnyRef], t) }
         |    println("shapes " + Common.Count + ", checksum " + sum)
         |
         |object FirstCallMain:
         |  def main(args: Array[String]): Unit =
         |    val t0      = System.nanoTime()
         |    val factory = Reflection.registry.proxies
         |    val pairs   = Common.pairs()
         |    val t1      = System.nanoTime()
         |    val proxy   = new Array[Long](pairs.size)
         |    val first   = new Array[Long](pairs.size)
         |    val second  = new Array[Long](pairs.size)
         |    val again   = new Array[Long](pairs.size)
         |    var i = 0
         |    while i < pairs.size do
         |      val (c, t) = pairs(i)
         |      val target = c.primaryConstructor.get.newInstance().asInstanceOf[AnyRef]
         |      val shape  = factory.shapeOf(c).get
         |      val a = System.nanoTime()
         |      val p = factory.newProxy(shape, TargetSource.fixed(target), (_: Member) => Nil)
         |      val b = System.nanoTime()
         |      val m0 = t.methods.find(_.name == "m0").get.asInstanceOf[Method[Any]]
         |      m0.invoke(p, 1)
         |      val d = System.nanoTime()
         |      m0.invoke(p, 2)
         |      val e = System.nanoTime()
         |      factory.newProxy(shape, TargetSource.fixed(target), (_: Member) => Nil)
         |      val f = System.nanoTime()
         |      proxy(i) = b - a; first(i) = d - b; second(i) = e - d; again(i) = f - e
         |      i += 1
         |    def median(xs: Array[Long]): Long = if xs.length <= 1 then xs.headOption.getOrElse(0L) else xs.drop(1).sorted.apply((xs.length - 1) / 2)
         |    def us(n: Long): String = String.format(java.util.Locale.ROOT, "%.1f", java.lang.Double.valueOf(n / 1000.0))
         |    println("platform: " + (if System.getProperty("org.graalvm.nativeimage.imagecode") != null then "native image" else "JVM"))
         |    println("registry, factory and descriptors: " + us(t1 - t0) + " us")
         |    println("shape 1: first proxy " + us(proxy(0)) + " us, first call " + us(first(0)) + " us, second call " + us(second(0)) + " us, second proxy " + us(again(0)) + " us")
         |    println("shapes 2.." + pairs.size + " (median): first proxy " + us(median(proxy)) + " us, first call " + us(median(first)) + " us, second call " + us(median(second)) + " us, second proxy " + us(median(again)) + " us")
         |    println("total for " + pairs.size + " shapes (proxy and first call): " + us(proxy.sum + first.sum) + " us")
         |""".stripMargin
    )
    val f = dir / pkg / "Shapes.scala"
    if (!f.exists || IO.read(f) != sb.toString) IO.write(f, sb.toString)
    Seq(f)
  }

  /** Builds and runs, per size, the proxy image and the descriptor-only image, and the first-use main on the JVM (five
    * fresh JVMs) and in a native image of the largest module. With generated proxy classes (milestone 2 of
    * docs/proxies/generated-proxies.md) no module contributes reachability metadata, so both images use the same class
    * path; until then the descriptor-only image was built without the generated JSON.
    */
  def measure(sizes: Seq[(Int, Seq[File])], out: File, log: Logger): Unit = {
    IO.createDirectory(out)
    val lines = Seq.newBuilder[String]
    lines += "Native executable size per proxy shape (14.4, 11.8): per size, the proxy image (ProxyMain, generated proxy classes)"
    lines += "and the descriptor-only image (MetadataMain, the same calls through descriptors), both --exact-reachability-metadata, no metadata on the class path."
    val rows = sizes.map { case (n, cp) =>
      val found         = Phase5.nativeImageMetadata(cp)
      if (found.nonEmpty) sys.error(s"size $n: reachability metadata on the class path: " + found.mkString(", "))
      val proxies       = Ap0.buildNative(cp, out, log, s"sz$n.ProxyMain", s"size$n-proxies")
      val metadata      = Ap0.buildNative(cp, out, log, s"sz$n.MetadataMain", s"size$n-descriptors")
      val rp            = Ap0.runNative(proxies, out, log, s"size$n-proxies")
      val rm            = Ap0.runNative(metadata, out, log, s"size$n-descriptors")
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
    val (nMax, cpMax) = sizes.last
    lines += s"First use of a shape (FirstCallMain over $nMax shapes): five fresh JVMs (default JIT), then the native image"
    (1 to 5).foreach { k =>
      val r = Ap0.runJvm(cpMax, out, log, s"sz$nMax.FirstCallMain", s"first-call-jvm-$k")
      r.stdout.foreach(l => lines += s"  jvm $k: $l")
    }
    val firstNative = Ap0.buildNative(cpMax, out, log, s"sz$nMax.FirstCallMain", s"first-call-$nMax")
    Ap0.runNative(firstNative, out, log, "first-call-native").stdout.foreach(l => lines += s"  native: $l")
    val text = lines.result()
    IO.write(out / "size-and-first-use.txt", text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[phase5-size] " + l))
  }
}
