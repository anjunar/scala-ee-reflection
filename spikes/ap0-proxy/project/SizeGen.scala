import java.io.File

import sbt.*

/** Check 11: synthetic module with `n` proxy shapes, in the form of the hand-written fixture metadata.
  *
  * Per shape `i`: a trait `sz.T<i>` with four methods and one parameterless `def` (keys `m0(I)`, `m1(Ljava/lang/String;)`,
  * `m2(JZ)`, `m3()`, `v()`), an implementation `sz.C<i>`, and its trait metadata with key table and dispatcher. One
  * module class with `n` index entries, `n` shape specs and an `n`-case `@switch` of constant-array call sites.
  *
  * Mains: `sz.ProxyMain` (every method once through a proxy per shape), `sz.MetadataMain` (every method once through
  * the descriptors, no proxy: the baseline for the size comparison), `sz.FirstCallMain` (first call per shape).
  */
object SizeGen {

  def generate(n: Int, dir: File): Seq[File] = {
    val order = (0 until n).sortBy(i => s"sz/T$i#") // SymbolId order = slot order = canonical shape order
    def write(path: String, text: String): File = {
      val f = dir / path
      if (!f.exists || IO.read(f) != text) IO.write(f, text)
      f
    }
    val header = "// GENERATED for AP0-P check 11 (synthetic size module). Do not edit.\n"

    val traits = new StringBuilder(header + "package sz\n")
    val impls  = new StringBuilder(header + "package sz\n")
    for (i <- 0 until n) {
      traits.append(s"\ntrait T$i:\n  def m0(a: Int): Int\n  def m1(s: String): String\n  def m2(a: Long, b: Boolean): Long\n  def m3(): String\n  def v: Int\n")
      impls.append(
        s"\nfinal class C$i extends T$i:\n  def m0(a: Int): Int = a + $i\n  def m1(s: String): String = s\n" +
          s"  def m2(a: Long, b: Boolean): Long = if b then a else -a\n  def m3(): String = \"c$i\"\n  def v: Int = $i\n"
      )
    }

    val R = "_root_.anjunar.reflection"
    val meta = new StringBuilder(header + "package sz\n")
    for (i <- 0 until n) {
      val T = s"_root_.sz.T$i"
      def p(name: String, t: String, c: String) = s"new $R.spi.ParameterSpec(\"$name\", $t, _root_.scala.Predef.classOf[$c], _root_.scala.Array[$R.spi.AnnotationSpec]())"
      def m(name: String, idx: Int, params: Seq[String], ret: String) =
        s"        new $R.spi.MethodSpec(\"sz/T$i#$name().\", \"$name\", $idx, _root_.scala.Array[$R.spi.ParameterSpec](${params.mkString(", ")}), $ret, _root_.scala.Array[$R.spi.AnnotationSpec]())"
      meta.append(
        s"""
           |final class `T$i$$$$Reflection` extends $R.spi.ProxyClassMetadata[$T]:
           |
           |  override def spec(types: $R.spi.TypeFactory): $R.spi.ClassSpec =
           |    val t0 = types.cls("java/lang/Object#")
           |    val t1 = types.cls("sz/T$i#")
           |    val t2 = types.cls("scala/Matchable#")
           |    val t3 = types.cls("scala/Any#")
           |    val t4 = types.cls("scala/Int#")
           |    val t5 = types.cls("java/lang/String#")
           |    val t6 = types.cls("scala/Long#")
           |    val t7 = types.cls("scala/Boolean#")
           |    new $R.spi.ClassSpec(
           |      "sz/T$i#", "sz.T$i", "sz.T$i", $R.ClassKind.Trait, _root_.scala.Predef.classOf[$T],
           |      _root_.scala.Array[$R.spi.TypeParameterSpec](),
           |      _root_.scala.Array[$R.Type](t0),
           |      _root_.scala.Array[$R.Type](t1, t0, t2, t3),
           |      _root_.scala.Array[$R.spi.AnnotationSpec](),
           |      _root_.scala.Array[$R.spi.ConstructorSpec](),
           |      _root_.scala.Array[$R.spi.PropertySpec](
           |        new $R.spi.PropertySpec("sz/T$i#v().", "v", $R.PropertyKind.Def, t4, _root_.scala.Predef.classOf[_root_.scala.Int], 0, -1, _root_.scala.Array[$R.spi.AnnotationSpec]())
           |      ),
           |      _root_.scala.Array[$R.spi.MethodSpec](
           |${m("m0", 0, Seq(p("a", "t4", "_root_.scala.Int")), "t4")},
           |${m("m1", 1, Seq(p("s", "t5", "_root_.java.lang.String")), "t5")},
           |${m("m2", 2, Seq(p("a", "t6", "_root_.scala.Long"), p("b", "t7", "_root_.scala.Boolean")), "t6")},
           |${m("m3", 3, Nil, "t5")}
           |      )
           |    )
           |
           |  override def get(index: _root_.scala.Int, target: $T): _root_.scala.Any =
           |    (index: @_root_.scala.annotation.switch) match
           |      case 0 => target.v
           |      case _ => noSuchMember(index)
           |
           |  override def invoke(index: _root_.scala.Int, target: $T, args: _root_.scala.Array[_root_.scala.Any]): _root_.scala.Any =
           |    (index: @_root_.scala.annotation.switch) match
           |      case 0 => target.m0(args(0).asInstanceOf[_root_.scala.Int])
           |      case 1 => target.m1(args(0).asInstanceOf[_root_.java.lang.String])
           |      case 2 => target.m2(args(0).asInstanceOf[_root_.scala.Long], args(1).asInstanceOf[_root_.scala.Boolean])
           |      case 3 => target.m3()
           |      case _ => noSuchMember(index)
           |
           |  override def proxyKeys: _root_.scala.Array[_root_.java.lang.String] =
           |    _root_.scala.Array[_root_.java.lang.String]("m0(I)", "m1(Ljava/lang/String;)", "m2(JZ)", "m3()", "v()")
           |
           |  override def proxyIndices: _root_.scala.Array[_root_.scala.Int] =
           |    _root_.scala.Array[_root_.scala.Int](0, 1, 2, 3, -1)
           |""".stripMargin
      )
    }

    val id     = s"size_$n"
    val module = new StringBuilder(header + s"package anjunar.reflection.generated.$id\n\nfinal class Module extends $R.spi.ProxyMetadataModule:\n\n")
    module.append(s"  override def id: _root_.java.lang.String = \"$id\"\n\n  override def abiVersion: _root_.scala.Int = 1\n\n")
    module.append(s"  override def index: $R.spi.ModuleIndex =\n    new $R.spi.ModuleIndex(\n      _root_.scala.Array[$R.spi.IndexEntry](\n")
    module.append(order.map(i =>
      s"        new $R.spi.IndexEntry(\"sz/T$i#\", \"sz.T$i\", \"sz.T$i\", $R.ClassKind.Trait, _root_.scala.Array[_root_.java.lang.String](), _root_.scala.Array[_root_.java.lang.String](\"java/lang/Object#\", \"scala/Matchable#\", \"scala/Any#\"))"
    ).mkString(",\n"))
    module.append("\n      )\n    )\n\n")
    module.append(s"  override def load(slot: _root_.scala.Int): $R.spi.ClassMetadata[?] =\n    (slot: @_root_.scala.annotation.switch) match\n")
    order.zipWithIndex.foreach { case (i, k) => module.append(s"      case $k => new _root_.sz.`T$i$$$$Reflection`()\n") }
    module.append("      case _ => noSuchSlot(slot)\n\n")
    module.append(s"  override def proxyShapes: _root_.scala.Array[$R.spi.ProxyShapeSpec] =\n    _root_.scala.Array[$R.spi.ProxyShapeSpec](\n")
    module.append(order.map(i => s"      new $R.spi.ProxyShapeSpec(_root_.scala.Array[_root_.java.lang.String](\"sz/T$i#\"))").mkString(",\n"))
    module.append("\n    )\n\n")
    module.append(s"  override def newProxyInstance(shape: _root_.scala.Int, handler: _root_.java.lang.reflect.InvocationHandler): _root_.scala.AnyRef =\n    (shape: @_root_.scala.annotation.switch) match\n")
    order.zipWithIndex.foreach { case (i, k) =>
      module.append(
        s"      case $k =>\n        _root_.java.lang.reflect.Proxy.newProxyInstance(\n          _root_.scala.Predef.classOf[_root_.sz.T$i].getClassLoader,\n" +
          s"          _root_.scala.Array[_root_.java.lang.Class[?]](_root_.scala.Predef.classOf[_root_.sz.T$i]),\n          handler\n        )\n"
      )
    }
    module.append("      case _ => noSuchShape(shape)\n")

    val cases = (0 until n)
    val mains = new StringBuilder(header)
    mains.append(
      s"""package sz
         |
         |import scala.annotation.switch
         |
         |import anjunar.reflection.{Method, Property, Reflection}
         |import anjunar.reflection.intercept.TargetSource
         |import anjunar.reflection.runtime.proxy.ProxyRuntime
         |
         |object Targets:
         |  def of(i: Int): AnyRef = (i: @switch) match
         |${cases.map(i => s"    case $i => new C$i").mkString("\n")}
         |    case _ => throw new IllegalArgumentException("no target " + i)
         |
         |object Calls:
         |  def all(i: Int, p: AnyRef): Long = (i: @switch) match
         |${cases.map(i => s"    case $i =>\n      val t = p.asInstanceOf[T$i]\n      t.m0(1).toLong + t.m1(\"a\").length + t.m2(2L, true) + t.m3().length + t.v").mkString("\n")}
         |    case _ => throw new IllegalArgumentException("no shape " + i)
         |
         |  def first(i: Int, p: AnyRef): Int = (i: @switch) match
         |${cases.map(i => s"    case $i => p.asInstanceOf[T$i].m0(1)").mkString("\n")}
         |    case _ => throw new IllegalArgumentException("no shape " + i)
         |
         |object ProxyMain:
         |  def main(args: Array[String]): Unit =
         |    val factory = ProxyRuntime.factory(Reflection.registry)
         |    var acc     = 0L
         |    for s <- factory.shapes do
         |      val i = s.interfaces.head.name.drop(1).toInt
         |      val p = factory.newProxy(s, TargetSource.fixed(Targets.of(i)), _ => Nil)
         |      acc += Calls.all(i, p)
         |    println("proxies for " + factory.shapes.size + " shapes, checksum " + acc)
         |
         |object MetadataMain:
         |  def main(args: Array[String]): Unit =
         |    var acc = 0L
         |    var classes = 0
         |    for d <- Reflection.registry.classes if d.packageName == "sz" do
         |      classes += 1
         |      val t = Targets.of(d.name.drop(1).toInt)
         |      for m <- d.methods.asInstanceOf[Seq[Method[Any]]] do
         |        acc += (m.name match
         |          case "m0" => m.invoke(t, 1).asInstanceOf[Int].toLong
         |          case "m1" => m.invoke(t, "a").asInstanceOf[String].length.toLong
         |          case "m2" => m.invoke(t, 2L, true).asInstanceOf[Long]
         |          case _    => m.invoke(t).asInstanceOf[String].length.toLong
         |        )
         |      for pr <- d.properties.asInstanceOf[Seq[Property[Any, Any]]] do acc += pr.get(t).asInstanceOf[Int].toLong
         |    println("descriptors for " + classes + " traits, checksum " + acc)
         |
         |/** First call per shape. Per shape, in this order: the JDK proxy class alone (generated call site, trivial handler:
         |  * on HotSpot the JDK generates the class here); the Anjunar proxy (class cached: loads the trait metadata and
         |  * builds the shape's member table and handler); first call (method-table miss); second call; a second proxy.
         |  */
         |object FirstCallMain:
         |  private final class Trivial extends java.lang.reflect.InvocationHandler:
         |    def invoke(p: AnyRef, m: java.lang.reflect.Method, a: Array[AnyRef]): AnyRef = null
         |
         |  def main(args: Array[String]): Unit =
         |    val t0      = System.nanoTime()
         |    val factory = ProxyRuntime.factory(Reflection.registry)
         |    val shapes  = factory.shapes
         |    val t1      = System.nanoTime()
         |    val n       = shapes.size
         |    val jdk     = new Array[Long](n)
         |    val create  = new Array[Long](n)
         |    val first   = new Array[Long](n)
         |    val second  = new Array[Long](n)
         |    val again   = new Array[Long](n)
         |    var sink    = 0L
         |    var k       = 0
         |    while k < n do
         |      val s      = shapes(k)
         |      val rs     = factory.registered(s)
         |      val i      = s.interfaces.head.name.drop(1).toInt
         |      val target = Targets.of(i)
         |      val z      = System.nanoTime()
         |      val raw    = rs.module.newProxyInstance(rs.local, new Trivial)
         |      val a      = System.nanoTime()
         |      val p      = factory.newProxy(s, TargetSource.fixed(target), _ => Nil)
         |      val b      = System.nanoTime()
         |      sink += Calls.first(i, p)
         |      val c      = System.nanoTime()
         |      sink += Calls.first(i, p)
         |      val d      = System.nanoTime()
         |      val p2     = factory.newProxy(s, TargetSource.fixed(target), _ => Nil)
         |      val e      = System.nanoTime()
         |      sink += (p2.hashCode & 1) + (System.identityHashCode(raw) & 1)
         |      jdk(k) = a - z
         |      create(k) = b - a
         |      first(k) = c - b
         |      second(k) = d - c
         |      again(k) = e - d
         |      k += 1
         |    def us(ns: Long): String = String.format(java.util.Locale.ROOT, "%.1f", java.lang.Double.valueOf(ns / 1000.0))
         |    def stats(label: String, xs: Array[Long]): String =
         |      val rest = xs.drop(1).sorted
         |      if rest.isEmpty then label + ": shape 1 " + us(xs(0)) + " us"
         |      else label + ": shape 1 " + us(xs(0)) + " us; shapes 2.." + n + " median " + us(rest(rest.length / 2)) + " us, p90 " + us(rest((rest.length * 9) / 10)) + " us, max " + us(rest.last) + " us"
         |    println("shapes " + n + ", registry and factory " + us(t1 - t0) + " us")
         |    println(stats("JDK proxy class + instance (call site, trivial handler)", jdk))
         |    println(stats("Anjunar proxy (member table, handler)", create))
         |    println(stats("first call (method-table miss)", first))
         |    println(stats("second call", second))
         |    println(stats("second Anjunar proxy of the shape", again))
         |    println("total for all shapes " + us(jdk.sum + create.sum + first.sum) + " us (sink " + sink + ")")
         |""".stripMargin
    )

    Seq(
      write("sz/Traits.scala", traits.toString),
      write("sz/Impls.scala", impls.toString),
      write("sz/Metadata.scala", meta.toString),
      write(s"anjunar/reflection/generated/$id/Module.scala", module.toString),
      write("sz/Mains.scala", mains.toString)
    )
  }

  def serviceFile(n: Int, dir: File): Seq[File] = {
    val f    = dir / "META-INF" / "services" / "anjunar.reflection.spi.MetadataModule"
    val text = s"anjunar.reflection.generated.size_$n.Module\n"
    if (!f.exists || IO.read(f) != text) IO.write(f, text)
    Seq(f)
  }
}
