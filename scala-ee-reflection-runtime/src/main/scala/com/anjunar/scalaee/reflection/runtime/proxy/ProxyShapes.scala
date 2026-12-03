package com.anjunar.scalaee.reflection.runtime.proxy

import scala.collection.mutable

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.anjunar.scalaee.reflection.runtime.{ClassDescriptorImpl, Registry}
import com.anjunar.scalaee.reflection.spi.{MetadataModule, ProxyShapeSpec}

/** One shape a module registers (11.4), resolved against the registry: its interfaces' descriptors in canonical order,
  * the module that registers it and the shape's position in that module's index, which is the case of the module's
  * generated call sites. `key` is the joined binary names, by which a request is looked up.
  */
private[runtime] final class ShapeEntry(val shape: ProxyShape, val module: MetadataModule, val local: Int, val key: String):
  val interfaces: Vector[ClassDescriptorImpl[?]] = shape.interfaces.iterator.map(_.asInstanceOf[ClassDescriptorImpl[?]]).toVector

  /** `Proxy[a.B, c.D]`, the default `toString` of a proxy of this shape (11.2). */
  val label: String = "Proxy[" + key.replace(",", ", ") + "]"

/** The platform-neutral part of the proxy factory (11.4, 11.6; phase 5): the shapes of every module, resolved against
  * the registry, and the questions that need no proxy: which shape a class has, whether a trait is proxyable and why
  * not, and which registered shape a request names. Everything comes from the module indexes (`x s`, `x p`, `x q`): no
  * metadata class is loaded.
  *
  * A shape whose interface no module describes (a module missing from the class path) is left out and remembered with
  * the reason; a request for it fails with that reason. Two modules that register the same combination list it once,
  * the first in module id order.
  */
private[runtime] final class ProxyShapes(registry: Registry, moduleShapes: Vector[(MetadataModule, Seq[ProxyShapeSpec])]):

  private val broken = mutable.ArrayBuffer.empty[(String, String)]

  val entries: Vector[ShapeEntry] =
    val out  = Vector.newBuilder[ShapeEntry]
    val seen = mutable.HashSet.empty[String]
    var id   = 0
    moduleShapes.foreach { (module, specs) =>
      var local = 0
      while local < specs.size do
        val ids         = specs(local).interfaces
        val descriptors = ids.flatMap(i => registry.bySymbol(SymbolId(i)).toList)
        if descriptors.size != ids.size then
          val missing = ids.filter(i => registry.bySymbol(SymbolId(i)).isEmpty)
          broken += (ids.map(fullNameOf).mkString(",") -> ("module '" + module.id + "' registers it, but no module on the class path describes " + missing.map(fullNameOf).mkString(", ")))
        else
          val names = descriptors.map(_.binaryName)
          if names != names.sorted then
            throw new MetadataAbiException("Metadata module '" + module.id + "', proxy shape " + local + " is not in canonical order: " + names.mkString(", "))
          val key = names.mkString(",")
          if seen.add(key) then
            out += new ShapeEntry(new ProxyShape(id, descriptors.toVector), module, local, key)
            id += 1
        local += 1
    }
    out.result()

  private val byKey: Map[String, ShapeEntry] = entries.iterator.map(e => e.key -> e).toMap

  def shapes: Seq[ProxyShape] = entries.map(_.shape)

  private def fullNameOf(id: String): String = SymbolId(id).fullName

  /** A trait or Java interface: what a JDK proxy implements. */
  def isInterface(d: ClassDescriptor[?]): Boolean = d.kind == ClassKind.Trait || d.kind == ClassKind.JavaInterface

  private def impl(d: ClassDescriptor[?]): ClassDescriptorImpl[?] = d.asInstanceOf[ClassDescriptorImpl[?]]

  /** `None` if the trait or Java interface is proxyable (index flag `x p`), else why not. */
  def notProxyable(d: ClassDescriptor[?]): Option[String] =
    if !isInterface(d) then Some(d.fullName + " is a " + d.kind.toString.toLowerCase + ", not a trait or Java interface: a JDK proxy implements interfaces only (11.1)")
    else
      val e = impl(d).slot.entry
      if e.proxyable then None
      else Some(d.fullName + " is not proxyable: " + e.notProxyable.getOrElse("its module records no proxy keys for it (generated before phase 5?)"))

  /** The minimal set of proxyable traits and Java interfaces `d` implements, in canonical order (11.4): for a trait,
    * itself; a trait that is a base trait of another member of the set is left out.
    */
  def minimalSet(d: ClassDescriptor[?]): Vector[ClassDescriptorImpl[?]] =
    if isInterface(d) then (if notProxyable(d).isEmpty then Vector(impl(d)) else Vector.empty)
    else
      val candidates = impl(d).slot.entry.baseClasses.iterator
        .flatMap(b => registry.bySymbol(SymbolId(b)).iterator)
        .filter(b => isInterface(b) && notProxyable(b).isEmpty)
        .map(impl)
        .toVector
        .distinct
      candidates.filterNot(t => candidates.exists(o => (o ne t) && o.slot.entry.baseClasses.contains(t.id.value))).sortBy(_.binaryName)

  /** The registered shape of a request: its interfaces canonicalised (11.4), or why there is none. */
  def lookup(shape: ProxyShape): Either[String, ShapeEntry] =
    if shape == null then Left("no shape (null)")
    else
      val names = shape.interfaces.map(_.binaryName).distinct.sorted
      val key   = names.mkString(",")
      byKey.get(key) match
        case Some(e) => Right(e)
        case None    => Left(unregistered(names))

  def unregistered(names: Seq[String]): String =
    val key    = names.mkString(",")
    val reason = broken.find(_._1 == key).map(b => " The shape cannot be used: " + b._2 + ".").getOrElse("")
    "No proxy shape [" + names.mkString(", ") + "] is registered (registered: " +
      (if entries.isEmpty then "none" else entries.map(e => "[" + e.key.replace(",", ", ") + "]").mkString(", ")) + ")." + reason +
      " A class requests its shape through an annotation whose class carries @proxied (on the class or a member, also through" +
      " meta-annotations); combinations known only at assembly are declared with reflectionProxyShapes (11.4)."

  def registered(shape: ProxyShape): ShapeEntry =
    lookup(shape) match
      case Right(e)  => e
      case Left(why) => throw new UnregisteredProxyShapeException(why)

  def shapeOf(cls: ClassDescriptor[?]): Option[ProxyShape] = proxyability(cls).toOption

  def shapeFor(interfaces: Seq[ClassDescriptor[?]]): Option[ProxyShape] =
    if interfaces == null || interfaces.isEmpty || interfaces.contains(null) then None
    else byKey.get(interfaces.map(_.binaryName).distinct.sorted.mkString(",")).map(_.shape)

  def proxyability(cls: ClassDescriptor[?]): Either[String, ProxyShape] =
    if cls == null then Left("no class (null)")
    else if isInterface(cls) && notProxyable(cls).isDefined then Left(notProxyable(cls).get)
    else
      val set = minimalSet(cls)
      if set.isEmpty then
        Left(cls.fullName + " implements no proxyable trait or Java interface: a JDK proxy needs one (11.5); inject the class directly, or let it expose a trait")
      else
        val names = set.map(_.binaryName)
        byKey.get(names.mkString(",")) match
          case Some(e) => Right(e.shape)
          case None    => Left(cls.fullName + ": " + unregistered(names))

/** A factory for platforms without JDK proxies (Scala.js, Scala Native; 11.1, 13.7): shapes are listed and looked up,
  * nothing is created. A request for an unregistered shape fails as on the JVM, before the platform's limit is reported.
  */
private[runtime] final class ListingProxyFactory(data: ProxyShapes) extends ProxyFactory:
  def shapes: Seq[ProxyShape]                                         = data.shapes
  def shapeOf(cls: ClassDescriptor[?]): Option[ProxyShape]            = data.shapeOf(cls)
  def proxyability(cls: ClassDescriptor[?]): Either[String, ProxyShape] = data.proxyability(cls)
  def shapeFor(interfaces: Seq[ClassDescriptor[?]]): Option[ProxyShape]   = data.shapeFor(interfaces)

  private def unsupported(shape: ProxyShape): Nothing =
    val e = data.registered(shape)
    throw new UnsupportedOperationException(
      "Proxy shape " + e.label + " is registered, but this platform has no JDK proxies: proxies exist on the JVM and in a native image only (11.1, 13.7)"
    )

  def newProxy(shape: ProxyShape, source: TargetSource[AnyRef], interceptors: Member => Seq[Interceptor], objectMethods: ObjectMethods): AnyRef =
    unsupported(shape)

  def newTargetless(shape: ProxyShape, handler: ProxyHandler): AnyRef = unsupported(shape)

  def isProxy(value: Any): Boolean = false
