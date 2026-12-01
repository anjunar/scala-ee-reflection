package com.acme.proxy.keys

import java.lang.reflect.{InvocationTargetException, Method as JvmMethod, Modifier}

import scala.collection.mutable

import anjunar.reflection.{ClassDescriptor, Method, Property, Reflection}
import anjunar.reflection.intercept.{TargetSource, UnmappedProxyMethodException}
import anjunar.reflection.runtime.proxy.ProxyRuntime
import anjunar.reflection.spi.ProxyClassMetadata
import com.acme.proxy.*

/** Check 1 on the JVM (architecture 17.9, A-13): the generated key tables against the keys a generator derives from
  * TASTy, against `Class.getMethods()`, and against the methods of the proxy classes the JDK creates. Test code may
  * use reflection.
  */
class KeyTableSuite extends munit.FunSuite:

  private final case class TraitCase(
      cls: Class[?],
      metadata: ProxyClassMetadata[?],
      tasty: List[(String, String, List[String])]
  ):
    def name: String = cls.getName

  private val traits = List(
    TraitCase(classOf[Base[?]], new `Base$$Reflection`, TastyKeys.declared[Base[?]]),
    TraitCase(classOf[UserRepo], new `UserRepo$$Reflection`, TastyKeys.declared[UserRepo]),
    TraitCase(classOf[Auditable], new `Auditable$$Reflection`, TastyKeys.declared[Auditable]),
    TraitCase(classOf[Greeter], new `Greeter$$Reflection`, TastyKeys.declared[Greeter]),
    TraitCase(classOf[RemoteCatalog], new `RemoteCatalog$$Reflection`, TastyKeys.declared[RemoteCatalog]),
    TraitCase(classOf[Exotic], new `Exotic$$Reflection`, TastyKeys.declared[Exotic])
  )

  private val byClass: Map[Class[?], TraitCase] = traits.map(t => t.cls -> t).toMap

  private def jvmKey(m: JvmMethod): String = m.getName + m.getParameterTypes.map(_.descriptorString).mkString("(", "", ")")

  /** Methods a JDK proxy implements for `cls`: public, not static; the setter of a concrete trait `val` excluded (11.3). */
  private def proxied(cls: Class[?]): List[JvmMethod] =
    cls.getMethods.toList.filter(m => !Modifier.isStatic(m.getModifiers) && m.getDeclaringClass != classOf[Object])

  private def isTraitValSetter(m: JvmMethod): Boolean = m.getName.contains("$_setter_$")

  private def table(t: TraitCase): Map[String, Int] = t.metadata.proxyKeys.toList.zip(t.metadata.proxyIndices.toList).toMap

  /** The table of `cls` merged with those of its base traits, as the runtime merges them (most specific first). */
  private def merged(cls: Class[?]): Map[String, (TraitCase, Int)] =
    val order = mutable.ArrayBuffer.empty[Class[?]]
    def visit(c: Class[?]): Unit = if !order.contains(c) then
      order += c
      c.getInterfaces.foreach(visit)
    visit(cls)
    order.toList.flatMap(byClass.get).foldLeft(Map.empty[String, (TraitCase, Int)]) { (acc, t) =>
      table(t).foldLeft(acc)((m, kv) => if m.contains(kv._1) then m else m.updated(kv._1, (t, kv._2)))
    }

  private def descriptor(t: TraitCase): ClassDescriptor[?] = Reflection.registry.find(t.name).get

  /** JVM name of the member a reference reaches, as `proxyIndices` encodes it. */
  private def memberJvmName(t: TraitCase, ref: Int, key: String): String =
    val d = descriptor(t)
    if ref >= 0 then scala.reflect.NameTransformer.encode(d.methods(ref).name)
    else
      val p = d.properties(~ref).name
      if key.endsWith("()") then p else scala.reflect.NameTransformer.encode(p + "_=")

  test("A-13: the hand-written tables equal the keys derived from TASTy (own and overridden)") {
    for t <- traits do
      val derived = t.tasty.flatMap((_, own, overridden) => own :: overridden).distinct.sorted
      assertEquals(t.metadata.proxyKeys.toList, derived, t.name)
      assertEquals(t.metadata.proxyKeys.toList, t.metadata.proxyKeys.toList.sorted, t.name + ": keys sorted")
  }

  test("A-13: every method of Class.getMethods() maps to a member with the same JVM name and arity") {
    val report = mutable.ArrayBuffer.empty[String]
    for t <- traits do
      val m = merged(t.cls)
      for jm <- proxied(t.cls) if !isTraitValSetter(jm) do
        val k = jvmKey(jm)
        assert(m.contains(k), t.name + ": no key for " + k + " declared in " + jm.getDeclaringClass.getName)
        val (owner, ref) = m(k)
        assertEquals(memberJvmName(owner, ref, k), jm.getName, t.name + ": " + k)
        report += t.cls.getSimpleName + " " + k + " -> " + owner.cls.getSimpleName + "." + memberJvmName(owner, ref, k)
    report.foreach(l => println("  " + l))
  }

  test("A-13: no stale keys: every key of a trait is a method of that trait") {
    for t <- traits do
      val jvm = proxied(t.cls).map(jvmKey).toSet
      for k <- t.metadata.proxyKeys do assert(jvm.contains(k), t.name + ": key " + k + " is not a JVM method")
  }

  test("A-13: parameter classes: generated runtime classes equal the JVM parameter types except for value classes") {
    val differences = mutable.ArrayBuffer.empty[String]
    for t <- traits do
      val d  = descriptor(t)
      val jm = proxied(t.cls).filter(m => m.getDeclaringClass == t.cls && !isTraitValSetter(m))
      for m <- jm do
        table(t).get(jvmKey(m)).filter(_ >= 0).foreach { ref =>
          val generated = d.methods(ref).parameters.map(_.runtimeClass)
          val jvm       = m.getParameterTypes.toSeq
          if generated != jvm && d.methods(ref).name == m.getName then
            differences += t.cls.getSimpleName + "." + m.getName + ": generated " + generated.map(_.getName).mkString(",") + ", JVM " + jvm.map(_.getName).mkString(",")
        }
    println("  differences: " + differences.mkString("; "))
    assertEquals(differences.toList, List("Exotic.length: generated com.acme.proxy.Meters, JVM double"))
  }

  test("check 1 at the proxy class: every method of each registered proxy class is mapped; the trait-val setter is not") {
    val factory = ProxyRuntime.factory(Reflection.registry)
    for shape <- factory.shapes do
      val p    = factory.newProxy(shape, TargetSource.fixed(new AnyRef), _ => Nil)
      val keys = factory.registered(shape).keyTable().map(_.takeWhile(_ != ' ')).toSet
      val methods = p.getClass.getDeclaredMethods.toList.filter(m => !Modifier.isStatic(m.getModifiers))
      for m <- methods if !isTraitValSetter(m) do assert(keys.contains(jvmKey(m)), shape.toString + ": " + jvmKey(m))
      val setters = methods.filter(isTraitValSetter)
      for s <- setters do
        val e = intercept[InvocationTargetException](s.invoke(p, "x"))
        assert(e.getCause.isInstanceOf[UnmappedProxyMethodException], e.getCause.toString)
        println("  " + e.getCause.getMessage)
      println("  " + shape + ": " + methods.size + " proxy-class methods, " + setters.size + " trait-val setter(s) unmapped")
  }

  test("negative: deriving binary names by splitting the signature name gives a key the JVM does not have") {
    val naive = TastyKeys.naiveNestedKey
    assertEquals(naive, "nested(Lcom/acme/proxy/Outer$/Inner;)")
    assert(!proxied(classOf[Exotic]).map(jvmKey).contains(naive))
    val viaClassSymbol = TastyKeys.classSymbolNestedKey
    assertEquals(viaClassSymbol, "nested(Lcom/acme/proxy/Outer$/Inner;)")
    println("  naive split: " + naive + "; Symbol.classSymbol: " + viaClassSymbol + "; JVM: nested(Lcom/acme/proxy/Outer$Inner;)")
  }

  test("negative: the proxy's erased value-class argument does not fit the dispatcher's descriptor representation") {
    val meta = new `Exotic$$Reflection`
    val e    = intercept[ClassCastException](meta.invoke(0, new ExoticImpl, Array[Any](java.lang.Double.valueOf(2.0))))
    println("  " + e)
  }

  test("negative: a cast to Array[Any] for a generic array parameter rejects int[]") {
    def naive(t: Exotic, a: Any): Any = t.first[Any](a.asInstanceOf[Array[Any]])
    val e = intercept[ClassCastException](naive(new ExoticImpl, Array(1, 2)))
    println("  " + e)
  }
