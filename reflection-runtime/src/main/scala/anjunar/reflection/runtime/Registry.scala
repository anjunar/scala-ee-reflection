package anjunar.reflection.runtime

import java.util.concurrent.atomic.AtomicReferenceArray

import scala.collection.mutable

import anjunar.reflection.*
import anjunar.reflection.spi.MetadataModule

/** The immutable registry (9.3, 9.4, 9.7). Index maps are filled in the constructor and never changed afterwards;
  * they are published through the final fields of this instance. Descriptors are created on first access to their slot;
  * a descriptor loads its metadata class on first access to its members.
  */
private[runtime] final class Registry(moduleList: Vector[MetadataModule], slots: Vector[Slot]) extends ClassRegistry:

  val types: InterningTypeFactory = new InterningTypeFactory

  private val descriptors = new AtomicReferenceArray[ClassDescriptorImpl[?]](slots.size)

  private val bySymbolId   = mutable.HashMap.empty[String, Int]
  private val byName       = mutable.HashMap.empty[String, Int]
  private val byObjectName = mutable.HashMap.empty[String, Int]
  private val byBinaryName = mutable.HashMap.empty[String, Int]
  private val byAnnotation = mutable.HashMap.empty[String, mutable.ArrayBuffer[Int]]
  private val byBaseClass  = mutable.HashMap.empty[String, mutable.ArrayBuffer[Int]]
  private val byPackage    = mutable.HashMap.empty[String, mutable.ArrayBuffer[Int]]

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
      slot += 1
  }

  private val moduleInfos: Vector[ModuleInfo] =
    moduleList.map(m => ModuleInfo(m.id, m.abiVersion, slots.filter(_.module eq m).map(s => SymbolId(s.entry.id)), m.backend))

  /** The descriptor of a slot, created on first access. Creation is cheap and idempotent; the first published
    * instance wins.
    */
  def descriptor(slot: Int): ClassDescriptorImpl[?] =
    val existing = descriptors.get(slot)
    if existing != null then existing
    else
      val s = slots(slot)
      val created: ClassDescriptorImpl[?] =
        if s.entry.kind == ClassKind.Object then new ObjectDescriptorImpl[Any](this, s) else new ClassDescriptorImpl[Any](this, s)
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
        throw new UnknownTypeException(
          s"${token.tpe.show} (${symbol.value}) is not registered; modules: ${moduleInfos.map(_.id).mkString(", ")}. " +
            "The module that declares it must be built with reflection metadata."
        )

  def forClass[T](cls: Class[T]): Option[ClassDescriptor[T]] =
    byBinaryName.get(cls.getName).map(slot => descriptor(slot).asInstanceOf[ClassDescriptor[T]])

  def annotatedWith[A](using token: TypeToken[A]): Seq[ClassDescriptor[?]] =
    descriptorsOf(byAnnotation.get(symbolOf(token).value))

  def subtypesOf[T](using token: TypeToken[T]): Seq[ClassDescriptor[?]] =
    val symbol    = symbolOf(token)
    val all       = descriptorsOf(byBaseClass.get(symbol.value))
    val arguments = token.tpe.typeArguments
    if arguments.forall(_ == Type.unbounded) then all
    else all.filter(_.baseTypes.contains(token.tpe))

  def packageOf(name: String): Seq[ClassDescriptor[?]] = descriptorsOf(byPackage.get(name))

  def modules: Seq[ModuleInfo] = moduleInfos
