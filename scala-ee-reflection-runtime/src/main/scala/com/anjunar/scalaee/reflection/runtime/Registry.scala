package com.anjunar.scalaee.reflection.runtime

import java.util.concurrent.atomic.AtomicReferenceArray

import scala.collection.mutable

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.ProxyFactory
import com.anjunar.scalaee.reflection.spi.MetadataModule
import com.anjunar.scalaee.reflection.internal.{InterceptedSpec, MetaAnnotationEntry, ProxyShapeSpec, SpecCodec}

/** The immutable registry (9.3, 9.4, 9.7). Index maps are filled in the constructor and never changed afterwards;
  * they are published through the final fields of this instance. Descriptors are created on first access to their slot;
  * a descriptor loads its metadata class on first access to its members.
  */
private[runtime] final class Registry(
    moduleList: Vector[MetadataModule],
    slots: Vector[Slot],
    notInherited: Set[String] = Set.empty,
    metaEntries: Vector[(MetaAnnotationEntry, Slot)] = Vector.empty,
    moduleShapes: Vector[(MetadataModule, Seq[ProxyShapeSpec], Seq[InterceptedSpec])] = Vector.empty,
    membersUnindexed: Set[String] = Set.empty,
    warningList: Vector[String] = Vector.empty
) extends ClassRegistry:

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
    moduleList.map(m => new ModuleInfo(m.id, m.abiVersion, slots.filter(_.module eq m).map(s => SymbolId(s.entry.id))))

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
        else if s.entry.kind == ClassKind.Enum || s.entry.kind == ClassKind.JavaEnum then new EnumDescriptorImpl[Any](this, s)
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
    // Matches rather than `map` and `orElse`, here and in the lookups below: lookups are on the first-read path, where a
    // closure costs a linked call site in a cold JVM (1.1.0, RR-V8).
    byName.get(name) match
      case Some(slot) => Some(descriptor(slot))
      case None =>
        byObjectName.get(name) match
          case Some(slot) => Some(descriptor(slot))
          case None       => None

  def findObject(name: String): Option[ObjectDescriptor[?]] =
    byObjectName.get(name).map(slot => descriptor(slot).asInstanceOf[ObjectDescriptor[?]])

  def bySymbol(id: SymbolId): Option[ClassDescriptor[?]] =
    bySymbolId.get(id.value) match
      case Some(slot) => Some(descriptor(slot))
      case None       => None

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
    byBinaryName.get(cls.getName) match
      case Some(slot) => Some(descriptor(slot).asInstanceOf[ClassDescriptor[T]])
      case None       => None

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

  // ---------------------------------------------------------------------------------------------------------------
  // Meta-annotations and defaults of annotation classes (8.1, 8.5, 9.4; phase 2)

  /** Annotation class to the annotation classes written on it (its meta-annotation types), from the module indexes
    * alone: a described class's declared class annotations, and the `x m` entries of annotation classes without
    * descriptor. Built on the first query, published through a volatile field (7.7).
    */
  @volatile private var metaTypeIndex: Map[String, Vector[String]] = null

  private def metaTypes: Map[String, Vector[String]] =
    val existing = metaTypeIndex
    if existing ne null then existing
    else
      val m    = mutable.HashMap.empty[String, Vector[String]]
      var slot = 0
      while slot < slots.size do
        val e = slots(slot).entry
        if e.annotations.nonEmpty then m(e.id) = e.annotations.toVector
        slot += 1
      metaEntries.foreach((entry, _) => if !m.contains(entry.annotationType) then m(entry.annotationType) = entry.metaTypes.toVector)
      val built = m.toMap
      metaTypeIndex = built
      built

  /** `A` and every annotation class that is annotated with `A`, directly or through annotation classes that are,
    * transitively; cycles end the search.
    */
  private def stereotypesOf(a: String): Vector[String] =
    val reverse = mutable.HashMap.empty[String, mutable.ArrayBuffer[String]]
    metaTypes.foreach((t, ms) => ms.foreach(meta => reverse.getOrElseUpdate(meta, mutable.ArrayBuffer.empty) += t))
    val found   = mutable.LinkedHashSet(a)
    val pending = mutable.ArrayBuffer(a)
    while pending.nonEmpty do
      val next = pending.remove(pending.size - 1)
      reverse.get(next).foreach(_.foreach(t => if found.add(t) then pending += t))
    found.toVector

  def metaAnnotatedWith[A](using token: TypeToken[A]): Seq[ClassDescriptor[?]] =
    // Slot order is SymbolId order (9.4); a flag per slot rather than a sorted set (no new collection type on a path
    // the runtime reaches, 14.4).
    val index   = effectiveByAnnotation
    val matched = new Array[Boolean](slots.size)
    stereotypesOf(symbolOf(token).value).foreach(t => index.get(t).foreach(_.foreach(s => matched(s) = true)))
    val b = Vector.newBuilder[ClassDescriptor[?]]
    var s = 0
    while s < matched.length do
      if matched(s) then b += descriptor(s)
      s += 1
    b.result()

  // ---------------------------------------------------------------------------------------------------------------
  // Member annotations (phase 6a, CDI requirement RR-24)

  /** Annotation class to the slots whose class has a constructor, property, method or parameter that carries it: the
    * `x M` records, or for a module generated before them (`membersUnindexed`) the class's specification, decoded here.
    * Built on the first query, published through a volatile field (7.7).
    */
  @volatile private var memberIndex: Map[String, Vector[Int]] = null

  private def byMemberAnnotation: Map[String, Vector[Int]] =
    val existing = memberIndex
    if existing ne null then existing
    else
      val m    = mutable.HashMap.empty[String, mutable.ArrayBuffer[Int]]
      var slot = 0
      while slot < slots.size do
        val s = slots(slot)
        val add: String => Unit = a => m.getOrElseUpdate(a, mutable.ArrayBuffer.empty) += slot
        // Each branch through the foreach of its own collection type, calls the runtime already pins
        // (collectionUsageCheck); one `Iterable` value would add `Iterable.foreach`.
        if membersUnindexed.contains(s.module.id) then memberTypes(descriptor(slot).state.spec).foreach(add)
        else s.entry.memberAnnotations.foreach(add)
        slot += 1
      val built = m.iterator.map((k, v) => k -> v.toVector).toMap
      memberIndex = built
      built

  /** What the generator records as `x M` (`Generator.memberAnnotationTypes`), from a decoded specification. */
  private def memberTypes(spec: internal.ClassSpec): mutable.LinkedHashSet[String] =
    val found = mutable.LinkedHashSet.empty[String]
    def add(as: Seq[internal.AnnotationSpec]): Unit = as.foreach(a => found += a.annotationType)
    def parameters(cs: Seq[internal.ParameterClause]): Unit = cs.foreach(_.parameters.foreach(p => { add(p.annotations); add(p.copiedAnnotations) }))
    spec.constructors.foreach { k => add(k.annotations); parameters(k.clauses) }
    spec.properties.foreach { p => add(p.annotations); add(p.copiedAnnotations) }
    spec.methods.foreach { m => add(m.annotations); add(m.copiedAnnotations); parameters(m.clauses) }
    found

  def memberAnnotatedWith[A](using token: TypeToken[A]): Seq[ClassDescriptor[?]] =
    byMemberAnnotation.get(symbolOf(token).value) match
      case Some(list) => list.map(descriptor)
      case None       => Vector.empty

  def memberMetaAnnotatedWith[A](using token: TypeToken[A]): Seq[ClassDescriptor[?]] =
    val index   = byMemberAnnotation
    val matched = new Array[Boolean](slots.size)
    stereotypesOf(symbolOf(token).value).foreach(t => index.get(t).foreach(_.foreach(s => matched(s) = true)))
    val b = Vector.newBuilder[ClassDescriptor[?]]
    var s = 0
    while s < matched.length do
      if matched(s) then b += descriptor(s)
      s += 1
    b.result()

  /** The meta-annotations of annotation class `annotationType` (8.5): the declared class annotations of its descriptor,
    * or the ones a module carries for it when it has none ([[internal.ClassSpec.carriedMetaAnnotations]]). Cached.
    */
  private val metaCache = new java.util.concurrent.ConcurrentHashMap[String, Vector[Annotation]]()

  def metaAnnotationsOf(annotationType: String): Vector[Annotation] =
    val cached = metaCache.get(annotationType)
    if cached ne null then cached
    else
      val found: Vector[Annotation] = bySymbolId.get(annotationType) match
        case Some(slot) => descriptor(slot).state.annotations
        case None =>
          var e = 0
          while e < metaEntries.length && metaEntries(e)._1.annotationType != annotationType do e += 1
          if e == metaEntries.length then Vector.empty
          else
            bySymbolId.get(metaEntries(e)._2.entry.id) match
              case Some(slot) =>
                val carrier = descriptor(slot).state
                val carried = carrier.spec.carriedMetaAnnotations
                val b       = Vector.newBuilder[Annotation]
                var i       = 0
                while i < carried.length do
                  val a = carried(i)
                  if a.source == annotationType then b += new AnnotationImpl(a, carrier.metadata, SymbolId(annotationType), false, this)
                  i += 1
                b.result()
              case None => Vector.empty
      val previous = metaCache.putIfAbsent(annotationType, found)
      if previous == null then found else previous

  /** The defaults of a constructor of annotation class `annotationType` that the build could read (8.1, 8.3), by
    * parameter name: of `constructor`, the `SymbolId` of the constructor an occurrence calls, or of the primary
    * constructor if it is empty (P8 of phase 2, built in phase 6). Empty for an annotation class without descriptor and
    * for a constructor it does not describe. Cached, by the annotation class for the primary constructor, else by the
    * constructor.
    */
  private val defaultsCache = new java.util.concurrent.ConcurrentHashMap[String, Vector[(String, AnnotationValue)]]()

  /** As name and value pairs in declaration order, each name once (1.1.0: a vector rather than a map, so that the first
    * read of an annotation's values iterates over it without a closure, RR-V8).
    */
  def annotationDefaults(annotationType: String, constructor: String = ""): Vector[(String, AnnotationValue)] =
    val key    = if constructor.isEmpty then annotationType else constructor
    val cached = defaultsCache.get(key)
    if cached ne null then cached
    else
      val found = bySymbolId.get(annotationType) match
        case Some(slot) =>
          val constructors = descriptor(slot).state.spec.constructors
          var k            = 0
          while k < constructors.length && !(if constructor.isEmpty then constructors(k).primary else constructors(k).id == constructor) do k += 1
          if k == constructors.length then Vector.empty
          else
            val b       = Vector.newBuilder[(String, AnnotationValue)]
            val clauses = constructors(k).clauses
            var c       = 0
            while c < clauses.length do
              val ps = clauses(c).parameters
              var i  = 0
              while i < ps.length do
                val p = ps(i)
                if p.defaultValue.isDefined then b += ((p.name, p.defaultValue.get))
                i += 1
              c += 1
            b.result()
        case None => Vector.empty
      val previous = defaultsCache.putIfAbsent(key, found)
      if previous == null then found else previous

  def subtypesOf[T](using token: TypeToken[T]): Seq[ClassDescriptor[?]] =
    val symbol    = symbolOf(token)
    val arguments = token.tpe.typeArguments
    // Without type arguments, or with unbounded wildcards only, every class with the base class conforms: no
    // specification is decoded (9.4).
    if arguments.forall(_ == Type.unbounded) then descriptorsOf(byBaseClass.get(symbol.value))
    else subtypeCandidates(token.tpe).collect { case c if c.conformance == Conformance.Yes => c.descriptor }

  def subtypeCandidates(tpe: Type): Seq[SubtypeCandidate] =
    val symbol = tpe.classSymbol.getOrElse(throw new UnknownTypeException(s"${tpe.show} does not denote a class or object"))
    descriptorsOf(byBaseClass.get(symbol.value)).flatMap { d =>
      val answer = TypeAlgebra.conforms(d.tpe, tpe, this)
      if answer.isNo then None else Some(new SubtypeCandidate(d, answer))
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Type information (phase 4; 6.5, 9.4)

  /** The [[TypeInfo]] of each described class, built from its descriptor on first use. */
  private val describedInfos = new java.util.concurrent.ConcurrentHashMap[String, TypeInfo]()

  /** The modules' type information by symbol, decoded on the first query that needs it and published through a volatile
    * field (9.7); where two modules record the same symbol, the first in module order wins.
    */
  @volatile private var moduleTypes: collection.Map[String, TypeInfo] = null

  private def moduleTypeInfo: collection.Map[String, TypeInfo] =
    val existing = moduleTypes
    if existing ne null then existing
    else
      this.synchronized {
        if moduleTypes eq null then
          val m = mutable.HashMap.empty[String, TypeInfo]
          moduleList.foreach { module =>
            val chunks = module.types
            if chunks != null then
              SpecCodec.decodeTypes(chunks, types, "module " + module.id).foreach(i => if !m.contains(i.symbol.value) then m(i.symbol.value) = i)
          }
          moduleTypes = m
        moduleTypes
      }

  def typeInfo(symbol: SymbolId): Option[TypeInfo] =
    bySymbolId.get(symbol.value) match
      case Some(slot) =>
        val cached = describedInfos.get(symbol.value)
        if cached != null then Some(cached)
        else
          val d = descriptor(slot)
          val info = new TypeInfo.ClassInfo(
            d.id, d.kind, TypeInfoLevel.Full,
            d.typeParameters.map(tp => TypeParameterInfo(tp.name, tp.variance, tp.lowerBound, tp.upperBound)),
            d.superTypes, d.baseTypes, d.modifiers
          )
          val previous = describedInfos.putIfAbsent(symbol.value, info)
          Some(if previous == null then info else previous)
      case None => moduleTypeInfo.get(symbol.value)

  /** Type parameters of classes, opaque types and aliases through [[typeInfo]]; those of a described method or
    * constructor (`Type.Param(method, index)`) through its class's descriptor.
    */
  override def typeParameter(owner: SymbolId, index: Int): Option[TypeParameterInfo] =
    val value = owner.value
    if value.endsWith(").") then
      bySymbolId.get(SymbolIds.owner(value)).flatMap { slot =>
        val d = descriptor(slot)
        val executable: Option[Executable] = d.declared.methods.find(_.id == owner).orElse(d.declared.constructors.find(_.id == owner))
        executable.flatMap(e => Type.at(e.typeParameters, index)).map(tp => TypeParameterInfo(tp.name, tp.variance, tp.lowerBound, tp.upperBound))
      }
    else super.typeParameter(owner, index)

  def packageOf(name: String): Seq[ClassDescriptor[?]] = descriptorsOf(byPackage.get(name))

  def modules: Seq[ModuleInfo] = moduleInfos

  /** The warnings of assembly (Q-42), collected by [[RegistryAssembly]]. */
  override def warnings: Seq[String] = warningList

  /** The proxy factory (11.6; phase 5, generated proxies), created on first use and published through a volatile field
    * (7.7): the shapes of every module from their indexes. A module's proxy classes are reached on the first proxy of
    * one of its shapes. A program that never asks for it pays nothing at registry assembly.
    */
  @volatile private var proxyFactory: ProxyFactory = null

  def proxies: ProxyFactory =
    val existing = proxyFactory
    if existing ne null then existing
    else
      this.synchronized {
        if proxyFactory eq null then proxyFactory = new proxy.GeneratedProxyFactory(this, new proxy.ProxyShapes(this, moduleShapes))
        proxyFactory
      }

  /** The shapes and intercepted classes of every module (phase 5, milestone 3), for the proxy factory and its tests. */
  private[runtime] def proxyShapeSpecs: Vector[(MetadataModule, Seq[ProxyShapeSpec], Seq[InterceptedSpec])] = moduleShapes
