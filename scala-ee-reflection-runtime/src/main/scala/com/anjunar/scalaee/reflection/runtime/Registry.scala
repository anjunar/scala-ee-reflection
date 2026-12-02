package com.anjunar.scalaee.reflection.runtime

import java.util.concurrent.atomic.AtomicReferenceArray

import scala.collection.mutable

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.spi.MetadataModule

/** The immutable registry (9.3, 9.4, 9.7). Index maps are filled in the constructor and never changed afterwards;
  * they are published through the final fields of this instance. Descriptors are created on first access to their slot;
  * a descriptor loads its metadata class on first access to its members.
  */
private[runtime] final class Registry(moduleList: Vector[MetadataModule], slots: Vector[Slot], notInherited: Set[String] = Set.empty) extends ClassRegistry:

  val types: InterningTypeFactory = new InterningTypeFactory

  private val descriptors = new AtomicReferenceArray[ClassDescriptorImpl[?]](slots.size)

  private val bySymbolId   = mutable.HashMap.empty[String, Int]
  private val byName       = mutable.HashMap.empty[String, Int]
  private val byObjectName = mutable.HashMap.empty[String, Int]
  private val byBinaryName = mutable.HashMap.empty[String, Int]
  private val byAnnotation = mutable.HashMap.empty[String, mutable.ArrayBuffer[Int]]
  private val byBaseClass  = mutable.HashMap.empty[String, mutable.ArrayBuffer[Int]]
  private val byPackage    = mutable.HashMap.empty[String, mutable.ArrayBuffer[Int]]
  private val byOwner      = mutable.HashMap.empty[String, mutable.ArrayBuffer[Int]]

  locally {
    var slot = 0
    while slot < slots.size do
      val e = slots(slot).entry
      bySymbolId(e.id) = slot
      if e.kind == ClassKind.Object then byObjectName(e.fullName) = slot else byName(e.fullName) = slot
      byBinaryName(e.binaryName) = slot
      e.annotations.distinct.foreach(a => byAnnotation.getOrElseUpdate(a, mutable.ArrayBuffer.empty) += slot)
      e.baseClasses.foreach(b => byBaseClass.getOrElseUpdate(b, mutable.ArrayBuffer.empty) += slot)
      byPackage.getOrElseUpdate(SymbolId(e.id).packageName, mutable.ArrayBuffer.empty) += slot
      val owner = SymbolIds.owner(e.id)
      if owner.nonEmpty && !owner.endsWith("/") then byOwner.getOrElseUpdate(owner, mutable.ArrayBuffer.empty) += slot
      slot += 1
  }

  /** The described declarations nested in the object `owner` (7.2 `nested`, milestone 3c), in slot order. */
  def nestedIn(owner: SymbolId): Seq[ClassDescriptor[?]] = descriptorsOf(byOwner.get(owner.value))

  private val moduleInfos: Vector[ModuleInfo] =
    moduleList.map(m => ModuleInfo(m.id, m.abiVersion, slots.filter(_.module eq m).map(s => SymbolId(s.entry.id))))

  /** The descriptor of a slot, created on first access. Creation is cheap and idempotent; the first published
    * instance wins.
    */
  def descriptor(slot: Int): ClassDescriptorImpl[?] =
    val existing = descriptors.get(slot)
    if existing != null then existing
    else
      val s = slots(slot)
      val created: ClassDescriptorImpl[?] =
        if s.entry.kind == ClassKind.Object then new ObjectDescriptorImpl[Any](this, s)
        else if s.entry.kind == ClassKind.Enum then new EnumDescriptorImpl[Any](this, s)
        else if s.entry.kind == ClassKind.Trait then new TraitDescriptorImpl[Any](this, s)
        else new ClassDescriptorImpl[Any](this, s)
      if descriptors.compareAndSet(slot, null, created) then created else descriptors.get(slot)

  private def descriptorsOf(slotList: Option[mutable.ArrayBuffer[Int]]): Seq[ClassDescriptor[?]] =
    slotList match
      case Some(list) => list.iterator.map(descriptor).toVector
      case None       => Vector.empty

  private def symbolOf(token: TypeToken[?]): SymbolId =
    token.tpe.classSymbol.getOrElse(throw new UnknownTypeException(s"${token.tpe.show} does not denote a class or object"))

  def classes: Seq[ClassDescriptor[?]] = Vector.tabulate(slots.size)(descriptor)

  def find(name: String): Option[ClassDescriptor[?]] =
    byName.get(name).orElse(byObjectName.get(name)).map(descriptor)

  def findObject(name: String): Option[ObjectDescriptor[?]] =
    byObjectName.get(name).map(slot => descriptor(slot).asInstanceOf[ObjectDescriptor[?]])

  def bySymbol(id: SymbolId): Option[ClassDescriptor[?]] = bySymbolId.get(id.value).map(descriptor)

  def resolve[T](using token: TypeToken[T]): ClassDescriptor[T] =
    val symbol = symbolOf(token)
    bySymbolId.get(symbol.value) match
      case Some(slot) => descriptor(slot).asInstanceOf[ClassDescriptor[T]]
      case None =>
        // 9.4 and R12: name the plugin and the settings to check (phase 3: the published plugin and the scope settings
        // of 9.1 and 12.2).
        throw new UnknownTypeException(
          if moduleInfos.isEmpty then
            s"${token.tpe.show} (${symbol.value}) is not registered: no metadata module was found on the class path. " +
              "Build the module that declares it with the sbt plugin sbt-scala-ee-reflection (enablePlugins(ScalaEeReflectionPlugin)) " +
              "and put its classes on the run-time class path; an IDE's own build does not run the plugin (12.4)."
          else
            s"${token.tpe.show} (${symbol.value}) is not registered; modules: ${moduleInfos.map(_.id).mkString(", ")}. " +
              "The module that declares it must be built with the sbt plugin sbt-scala-ee-reflection (enablePlugins(ScalaEeReflectionPlugin)), " +
              "and its settings must include it: reflectionScope (Annotated describes only classes that carry @reflect or an " +
              "annotation marked @reflect, and the types their signatures reach), reflectionInclude, reflectionExclude, @unreflected. " +
              "Only public classes, traits, objects and enums, top-level or nested in objects, are described, not inner classes of " +
              "class instances, local or anonymous classes, nor the wrappers of top-level definitions (7.4)."
        )

  def forClass[T](cls: Class[T]): Option[ClassDescriptor[T]] =
    byBinaryName.get(cls.getName).map(slot => descriptor(slot).asInstanceOf[ClassDescriptor[T]])

  /** Whether an occurrence of `a`'s class is passed on to subclasses and overriding members (8.7): not if its class
    * carries `@notInherited` according to the index of any module.
    */
  def inheritable(a: Annotation): Boolean = !notInherited.contains(a.annotationType.value)

  /** Annotation class to the slots whose effective class annotations contain it (8.7, 9.4), from the module indexes
    * alone: the declared annotations of the class, the ones its generator copied from base classes without descriptor,
    * and the inheritable declared annotations of every described base class. Built on the first query and published
    * through a volatile field (7.7).
    */
  @volatile private var effectiveIndex: Map[String, Vector[Int]] = null

  private def effectiveByAnnotation: Map[String, Vector[Int]] =
    val existing = effectiveIndex
    if existing ne null then existing
    else
      val m    = mutable.HashMap.empty[String, mutable.ArrayBuffer[Int]]
      var slot = 0
      while slot < slots.size do
        val e     = slots(slot).entry
        val types = mutable.LinkedHashSet.empty[String]
        types ++= e.annotations
        types ++= e.copiedAnnotations
        e.baseClasses.foreach { b =>
          bySymbolId.get(b).foreach(s => slots(s).entry.annotations.foreach(a => if !notInherited.contains(a) then types += a))
        }
        types.foreach(a => m.getOrElseUpdate(a, mutable.ArrayBuffer.empty) += slot)
        slot += 1
      val built = m.iterator.map((k, v) => k -> v.toVector).toMap
      effectiveIndex = built
      built

  def annotatedWith[A](using token: TypeToken[A]): Seq[ClassDescriptor[?]] =
    effectiveByAnnotation.get(symbolOf(token).value) match
      case Some(list) => list.map(descriptor)
      case None       => Vector.empty

  def declaredAnnotatedWith[A](using token: TypeToken[A]): Seq[ClassDescriptor[?]] =
    descriptorsOf(byAnnotation.get(symbolOf(token).value))

  def subtypesOf[T](using token: TypeToken[T]): Seq[ClassDescriptor[?]] =
    val symbol    = symbolOf(token)
    val all       = descriptorsOf(byBaseClass.get(symbol.value))
    val arguments = token.tpe.typeArguments
    if arguments.forall(_ == Type.unbounded) then all
    else all.filter(_.baseTypes.contains(token.tpe))

  def packageOf(name: String): Seq[ClassDescriptor[?]] = descriptorsOf(byPackage.get(name))

  def modules: Seq[ModuleInfo] = moduleInfos
