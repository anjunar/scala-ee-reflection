package com.anjunar.scalaee.reflection.runtime.proxy

import scala.collection.mutable

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.anjunar.scalaee.reflection.runtime.{ClassDescriptorImpl, Registry}
import com.anjunar.scalaee.reflection.spi.MetadataModule
import com.anjunar.scalaee.reflection.internal.{InterceptedSpec, ProxyShapeSpec}

/** One shape a module registers (11.4), resolved against the registry: its interfaces' descriptors in canonical order,
  * the module that registers it, the shape's position in that module's index, which is the case of the module's
  * generated `newProxy`, and its specification with the members of its proxy class. `key` is the joined binary names,
  * by which a request is looked up. A shape whose single interface is a class is the class's delegating proxy (S5;
  * generated proxies, milestone 3).
  */
private[runtime] final class ShapeEntry(val shape: ProxyShape, val module: MetadataModule, val local: Int, val key: String, val spec: ProxyShapeSpec):
  val interfaces: Vector[ClassDescriptorImpl[?]] = shape.interfaces.iterator.map(_.asInstanceOf[ClassDescriptorImpl[?]]).toVector

  /** `Proxy[a.B, c.D]`, the default `toString` of a proxy of this shape (11.2). */
  val label: String = "Proxy[" + key.replace(",", ", ") + "]"

/** One class with an intercepted subclass (S4; generated proxies, milestone 3), resolved against the registry: its
  * descriptor, the module that registers it, its position among the module's intercepted classes, which is the case of
  * the module's generated `newIntercepted`, and its specification with the members the subclass intercepts. `id` is its
  * position among the intercepted classes of every module.
  */
private[runtime] final class InterceptedEntry(val id: Int, val cls: ClassDescriptorImpl[?], val module: MetadataModule, val local: Int, val spec: InterceptedSpec):
  val label: String = "Intercepted[" + cls.binaryName + "]"

/** The platform-neutral part of the proxy factory (11.4, 11.6; phase 5): the shapes of every module, resolved against
  * the registry, and the questions that need no proxy: which shape a class has, whether a trait is proxyable and why
  * not, and which registered shape a request names. Everything comes from the module indexes (`x s`, `x p`, `x q`,
  * and since milestone 3 `x i`, `x u`, `x v`): no metadata class is loaded.
  *
  * A shape whose interface no module describes (a module missing from the class path) is left out and remembered with
  * the reason; a request for it fails with that reason. Two modules that register the same combination list it once,
  * the first in module id order. An intercepted class is registered by the module that owns it; two modules that
  * register one list it once.
  */
private[runtime] final class ProxyShapes(registry: Registry, moduleShapes: Vector[(MetadataModule, Seq[ProxyShapeSpec], Seq[InterceptedSpec])]):

  private val broken = mutable.ArrayBuffer.empty[(String, String)]

  val entries: Vector[ShapeEntry] =
    val out  = Vector.newBuilder[ShapeEntry]
    val seen = mutable.HashSet.empty[String]
    var id   = 0
    moduleShapes.foreach { (module, specs, _) =>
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
          if descriptors.size > 1 && descriptors.exists(d => !isInterface(d)) then
            throw new MetadataAbiException("Metadata module '" + module.id + "', proxy shape " + local + " combines a class with other types: " + names.mkString(", "))
          val key = names.mkString(",")
          if seen.add(key) then
            out += new ShapeEntry(new ProxyShape(id, descriptors.toVector), module, local, key, specs(local))
            id += 1
        local += 1
    }
    out.result()

  /** The intercepted classes of every module (milestone 3), by the binary name of the class. */
  val intercepted: Vector[InterceptedEntry] =
    val out  = Vector.newBuilder[InterceptedEntry]
    val seen = mutable.HashSet.empty[String]
    var id   = 0
    moduleShapes.foreach { (module, _, specs) =>
      var local = 0
      while local < specs.size do
        registry.bySymbol(SymbolId(specs(local).cls)) match
          case Some(d) if !isInterface(d) =>
            if seen.add(d.binaryName) then
              out += new InterceptedEntry(id, impl(d), module, local, specs(local))
              id += 1
          case Some(d) =>
            throw new MetadataAbiException("Metadata module '" + module.id + "', intercepted class " + local + " is not a class: " + d.fullName)
          case None =>
            broken += (fullNameOf(specs(local).cls) -> ("module '" + module.id + "' registers its intercepted subclass, but no module on the class path describes it"))
        local += 1
    }
    out.result()

  private val byKey: Map[String, ShapeEntry]               = entries.iterator.map(e => e.key -> e).toMap
  private val byClass: Map[String, InterceptedEntry]       = intercepted.iterator.map(e => e.cls.binaryName -> e).toMap

  def shapes: Seq[ProxyShape] = entries.map(_.shape)

  private def fullNameOf(id: String): String = SymbolId(id).fullName

  /** A trait or Java interface: what a generated trait proxy implements. */
  def isInterface(d: ClassDescriptor[?]): Boolean = d.kind == ClassKind.Trait || d.kind == ClassKind.JavaInterface

  private def impl(d: ClassDescriptor[?]): ClassDescriptorImpl[?] = d.asInstanceOf[ClassDescriptorImpl[?]]

  /** `None` if the trait or Java interface is proxyable (index flag `x p`), else why not. */
  def notProxyable(d: ClassDescriptor[?]): Option[String] =
    if !isInterface(d) then Some(d.fullName + " is a " + d.kind.toString.toLowerCase + ", not a trait or Java interface: a proxy implements traits and Java interfaces (11.1)")
    else
      val e = impl(d).slot.entry
      if e.proxyable then None
      else Some(d.fullName + " is not proxyable: " + e.notProxyable.getOrElse("its module records no proxyability for it (generated before phase 5?)"))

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
        Left(cls.fullName + " implements no proxyable trait or Java interface: a proxy needs one (11.5); inject the class directly, or let it expose a trait")
      else
        val names = set.map(_.binaryName)
        byKey.get(names.mkString(",")) match
          case Some(e) => Right(e.shape)
          case None    => Left(cls.fullName + ": " + unregistered(names))

  // ---- Class proxies (milestone 3) ---------------------------------------------------------------------------------

  /** Why a class has no class proxy of one form: what its index entry records (`x u`, `x v`), or that it requests none. */
  private def classReason(cls: ClassDescriptor[?], recorded: Option[String], form: String): String =
    val why = recorded.getOrElse(
      broken.find(_._1 == cls.fullName).map(_._2)
        .getOrElse("it requests no proxy: a module generates class proxies for its own classes that carry an annotation whose class carries @proxied (11.4)")
    )
    cls.fullName + " has no " + form + ": " + why

  /** The delegating class proxy of `cls` (S5, decision D2), or why it has none. */
  def classShape(cls: ClassDescriptor[?]): Either[String, ProxyShape] =
    if cls == null then Left("no class (null)")
    else if isInterface(cls) then Left(cls.fullName + " is a " + cls.kind.toString.toLowerCase + ", not a class: its proxy shape is the trait's own (shapeOf)")
    else
      byKey.get(cls.binaryName) match
        case Some(e) => Right(e.shape)
        case None    => Left(classReason(cls, impl(cls).slot.entry.notDelegable, "delegating class proxy (S5)"))

  /** The intercepted subclass of `cls` (S4, decision D1), or why it has none. */
  def interceptedEntry(cls: ClassDescriptor[?]): Either[String, InterceptedEntry] =
    if cls == null then Left("no class (null)")
    else if isInterface(cls) then Left(cls.fullName + " is a " + cls.kind.toString.toLowerCase + ", not a class: only a class has an intercepted subclass")
    else
      byClass.get(cls.binaryName) match
        case Some(e) => Right(e)
        case None    => Left(classReason(cls, impl(cls).slot.entry.notInterceptable, "intercepted subclass (S4)"))
