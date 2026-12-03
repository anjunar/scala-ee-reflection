package p5.keys

import java.lang.reflect.{InvocationTargetException, Method as JvmMethod, Modifier}

import scala.collection.mutable

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.TargetSource
import com.anjunar.scalaee.reflection.runtime.proxy.ProxyTesting
import com.anjunar.scalaee.reflection.spi.{ClassMetadata, ClassSpec, SpecCodec, TypeFactory}

/** Architecture 11.3 and 19 (phase 5): the generated key tables against the JVM, for every trait and Java interface of
  * the fixture corpus (ap0 domain and app, phase 1, phase 2 with its Java classes, the extension corpus, the annotation
  * fixtures, and the phase-5 modules). Test code may use reflection (11.3); the framework does not.
  *
  *  1. Every stored JVM method (name and descriptor, return type included) of a proxyable trait is a method of
  *     `Class.getMethods()` of that trait: no stale or wrong key.
  *  2. Every method of `Class.getMethods()` of a proxyable trait (instance methods not declared by `Object`, without the
  *     compiler-added initialiser of a concrete trait `val`) is in the merged table of the trait and its described base
  *     traits, with its descriptor, and reaches a member of its JVM name.
  *  3. The run-time classes of the parameters equal the JVM's, except for value classes, which the handler converts.
  *  4. Every method of every registered proxy class resolves; the initialiser of a concrete trait `val` does not, and
  *     raises `UnmappedProxyMethodException`.
  */
class KeyTableSuite extends munit.FunSuite:

  private final case class TraitKeys(descriptor: ClassDescriptor[?], cls: Class[?], spec: ClassSpec, proxyable: Boolean, reason: Option[String]):
    /** Full JVM method descriptors by member JVM name. */
    def stored: Seq[(String, String)] =
      spec.properties.flatMap(p => p.proxyKeys.map(k => (memberName(p.name, k), k))) ++ spec.methods.flatMap(m => m.proxyKeys.map(k => (scala.reflect.NameTransformer.encode(m.name), k)))

  private def memberName(property: String, key: String): String =
    val name = key.substring(0, key.indexOf('('))
    name // a property's keys carry their own JVM names (getter, setter, Java bean accessors)

  private val registry = Reflection.registry

  /** Every trait and Java interface the registry describes, with its decoded specification. */
  private val traits: Seq[TraitKeys] =
    registry.classes.filter(d => d.kind == ClassKind.Trait || d.kind == ClassKind.JavaInterface).map { d =>
      val metadata = Class.forName(d.binaryName + "$$Reflection").getDeclaredConstructor().newInstance().asInstanceOf[ClassMetadata]
      val spec     = SpecCodec.decodeClass(metadata.encoded, new TypeFactory, metadata.classes.length, d.fullName)
      val proxyability = registry.proxies.proxyability(d)
      val reason = proxyability.left.toOption.filter(_.contains("is not proxyable"))
      TraitKeys(d, d.runtimeClass, spec, spec.properties.exists(_.proxyKeys.nonEmpty) || spec.methods.exists(_.proxyKeys.nonEmpty) || reason.isEmpty, reason)
    }

  private val byClass: Map[Class[?], TraitKeys] = traits.map(t => t.cls -> t).toMap

  private def jvmKey(m: JvmMethod): String = m.getName + m.getParameterTypes.map(_.descriptorString).mkString("(", "", ")")

  private def jvmDescriptor(m: JvmMethod): String = jvmKey(m) + m.getReturnType.descriptorString

  /** The class a stored descriptor returns (test code: loads it by name). */
  private def returnClass(descriptor: String): Class[?] =
    val r = descriptor.substring(descriptor.indexOf(')') + 1)
    r match
      case "Z" => classOf[Boolean]
      case "B" => classOf[Byte]
      case "C" => classOf[Char]
      case "S" => classOf[Short]
      case "I" => classOf[Int]
      case "J" => classOf[Long]
      case "F" => classOf[Float]
      case "D" => classOf[Double]
      case "V" => classOf[Unit]
      case a if a.startsWith("[") => Class.forName(a.replace('/', '.'))
      case o => Class.forName(o.substring(1, o.length - 1).replace('/', '.'))

  /** The instance methods a JDK proxy implements for `cls`; the compiler-added initialiser of a concrete trait `val`
    * excluded (11.3).
    */
  private def proxied(cls: Class[?]): Seq[JvmMethod] =
    cls.getMethods.toSeq.filter(m => !Modifier.isStatic(m.getModifiers) && m.getDeclaringClass != classOf[Object])

  private def isTraitValSetter(m: JvmMethod): Boolean = m.getName.contains("$_setter_$")

  /** The stored descriptors of `cls` and its described base traits, by key, most specific first. */
  private def merged(cls: Class[?]): Map[String, Seq[(TraitKeys, String, String)]] =
    val order = mutable.ArrayBuffer.empty[Class[?]]
    def visit(c: Class[?]): Unit = if !order.contains(c) then
      order += c
      c.getInterfaces.foreach(visit)
    visit(cls)
    order.toSeq.flatMap(byClass.get).filter(_.proxyable).flatMap(t => t.stored.map((n, d) => (d.substring(0, d.indexOf(')') + 1), (t, n, d)))).groupMap(_._1)(_._2)

  private val proxyableTraits = traits.filter(_.proxyable)

  test("the corpus has proxyable and non-proxyable traits; the non-proxyable ones carry their reason") {
    println("  " + traits.size + " traits and Java interfaces, " + proxyableTraits.size + " proxyable")
    traits.filterNot(_.proxyable).foreach(t => println("  not proxyable: " + t.descriptor.fullName + ": " + t.reason.getOrElse("?")))
    assert(proxyableTraits.size >= 12, "proxyable traits: " + proxyableTraits.map(_.descriptor.fullName))
    traits.filterNot(_.proxyable).foreach(t => assert(t.reason.isDefined, t.descriptor.fullName))
    for n <- Seq("com.acme.proxy.UserRepo", "com.acme.proxy.Base", "com.acme.proxy.Exotic", "com.acme.proxy.Greeter", "com.acme.proxy.RemoteCatalog",
        "com.acme.proxy.Auditable", "com.acme.proxy.Counter", "com.acme.proxy.UserFinder", "com.acme.proxy.Finder", "p5.lib.Clock", "p5.lib.JNamed") do
      assert(proxyableTraits.exists(_.descriptor.fullName == n), n + " is proxyable")
  }

  test("11.3: every stored JVM method of a proxyable trait is a method of Class.getMethods(), descriptor and return type included") {
    val checked = mutable.ArrayBuffer.empty[String]
    for t <- proxyableTraits do
      val jvm = proxied(t.cls).map(jvmDescriptor).toSet
      for (_, d) <- t.stored do
        assert(jvm.contains(d), t.descriptor.fullName + ": stored " + d + " is no JVM method; the JVM has " + jvm.toSeq.sorted.mkString(", "))
        checked += d
    println("  " + checked.size + " stored JVM methods of " + proxyableTraits.size + " traits found among Class.getMethods()")
  }

  test("11.3: every method of Class.getMethods() of a proxyable trait is in its merged table, with its descriptor, and reaches a member of its JVM name") {
    val report = mutable.ArrayBuffer.empty[String]
    for t <- proxyableTraits do
      val table = merged(t.cls)
      for m <- proxied(t.cls) if !isTraitValSetter(m) do
        val key = jvmKey(m)
        assert(table.contains(key), t.descriptor.fullName + ": no key for " + jvmDescriptor(m) + " declared in " + m.getDeclaringClass.getName)
        val candidates = table(key)
        assert(candidates.exists(_._2 == m.getName), t.descriptor.fullName + ": " + key + " reaches " + candidates.map(_._2).mkString(", "))
        // The exact descriptor, or a covariant return: the JVM also has the method with a supertype as its return type
        // (a bridge, or the base trait's), which shares the key, and only the most specific declaration is stored.
        assert(
          candidates.exists(_._3 == jvmDescriptor(m)) || candidates.exists(c => m.getReturnType.isAssignableFrom(returnClass(c._3))),
          t.descriptor.fullName + ": " + jvmDescriptor(m) + " against " + candidates.map(_._3).mkString(", ")
        )
        report += t.cls.getSimpleName + " " + jvmDescriptor(m) + " -> " + candidates.head._1.descriptor.name + "." + candidates.head._2
    report.sorted.foreach(l => println("  " + l))
    println("  " + report.size + " JVM methods mapped")
  }

  test("10.3, 11.2: parameter classes accept what the JVM passes: equal, or more general (unions erased to Object), or a value class the handler converts") {
    val differences = mutable.ArrayBuffer.empty[String]
    for t <- proxyableTraits; m <- t.descriptor.methods if m.declaringClass eq t.descriptor do
      val jvm = proxied(t.cls).filter(j => j.getName == scala.reflect.NameTransformer.encode(m.name) && (j.getDeclaringClass eq t.cls) && j.getParameterCount == m.parameters.size)
      val generated = m.parameters.map(_.runtimeClass)
      if jvm.nonEmpty && !jvm.exists(_.getParameterTypes.toSeq == generated) then
        differences += t.cls.getSimpleName + "." + m.name + ": generated " + generated.map(_.getName).mkString(",") + ", JVM " + jvm.map(_.getParameterTypes.map(_.getName).mkString(",")).mkString(" | ")
    differences.foreach(d => println("  " + d))
    for t <- proxyableTraits; m <- t.descriptor.methods if m.declaringClass eq t.descriptor do
      val generated = m.parameters.map(_.runtimeClass)
      val jvm = proxied(t.cls).filter(j => j.getName == scala.reflect.NameTransformer.encode(m.name) && (j.getDeclaringClass eq t.cls) && j.getParameterCount == generated.size)
      if jvm.nonEmpty then
        assert(
          jvm.exists(j => j.getParameterTypes.toSeq.zip(generated).forall((jp, gp) => (gp eq jp) || gp.isAssignableFrom(jp) || (gp.getName.endsWith("Meters") && jp == classOf[Double]) || (gp.getName.endsWith("UserId") && jp == classOf[Long]))),
          t.cls.getSimpleName + "." + m.name + ": generated " + generated.map(_.getName).mkString(",") + " does not accept the JVM's " + jvm.map(_.getParameterTypes.map(_.getName).mkString(",")).mkString(" | ")
        )
  }

  test("check 1 at the proxy class: every method of every registered proxy class resolves; the trait-val initialiser raises UnmappedProxyMethodException") {
    val factory = registry.proxies
    var methods = 0
    for shape <- factory.shapes do
      val p    = factory.newProxy(shape, TargetSource.fixed(new AnyRef), _ => Nil)
      val keys = ProxyTesting.keyTable(factory, shape).map(_.takeWhile(_ != ' ')).toSet
      val declared = p.getClass.getDeclaredMethods.toSeq.filter(m => !Modifier.isStatic(m.getModifiers))
      for m <- declared if !isTraitValSetter(m) do
        assert(keys.contains(jvmKey(m)), shape.toString + ": " + jvmKey(m))
        methods += 1
      for s <- declared.filter(isTraitValSetter) do
        val e = intercept[InvocationTargetException](s.invoke(p, "x"))
        assert(e.getCause.isInstanceOf[UnmappedProxyMethodException], e.getCause.toString)
        println("  " + e.getCause.getMessage)
    println("  " + factory.shapes.size + " registered shapes, " + methods + " proxy-class methods resolved")
  }

  test("11.4, phase-5 follow-up: for one key with two return types the JDK passes the same Method to both proxy methods, unless the generic interface is foremost") {
    import KeyTableSuite.{Holder, TagHolder}
    val holder    = classOf[Holder[?]]
    val tagHolder = classOf[TagHolder]
    // Which java.lang.reflect.Method reaches the handler when `get` is called through Holder (get()Object) and through
    // TagHolder (get()String, the value class Tag erased to its underlying String).
    def passed(shape: Array[Class[?]]): Seq[String] =
      val seen    = mutable.ArrayBuffer.empty[String]
      val handler = new java.lang.reflect.InvocationHandler:
        def invoke(proxy: AnyRef, m: JvmMethod, args: Array[AnyRef]): AnyRef =
          seen += m.getDeclaringClass.getSimpleName + "." + m.getName + ":" + m.getReturnType.getSimpleName
          null
      val p = java.lang.reflect.Proxy.newProxyInstance(getClass.getClassLoader, shape, handler)
      holder.getMethod("get").invoke(p)
      tagHolder.getMethod("get").invoke(p)
      seen.toSeq
    // The shape the generator would register: [TagHolder]. Both calls arrive with TagHolder.get()String, so the handler
    // cannot know whether the caller expects the underlying String or the boxed Tag: decision 2 (b) cannot work.
    assertEquals(passed(Array(tagHolder)), Seq("TagHolder.get:String", "TagHolder.get:String"))
    // Only with the generic interface foremost does each proxy method pass its own Method (Proxy's "foremost interface").
    assertEquals(passed(Array(holder, tagHolder)), Seq("Holder.get:Object", "TagHolder.get:String"))
    assertEquals(passed(Array(tagHolder, holder)), Seq("TagHolder.get:String", "TagHolder.get:String"))
    println("  [TagHolder] and [TagHolder, Holder]: TagHolder.get()String for both calls; [Holder, TagHolder]: Holder.get()Object and TagHolder.get()String")
  }

object KeyTableSuite:
  /** A value class over a reference type and a generic trait it fixes (the shape of `neg.NameBox`), for the JDK test. */
  final class Tag(val text: String) extends AnyVal
  trait Holder[T]:
    def get(): T
  trait TagHolder extends Holder[Tag]:
    override def get(): Tag
