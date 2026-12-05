package com.anjunar.scalaee.reflection.runtime

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.spi.*
import com.anjunar.scalaee.reflection.internal.*

/** Everything a descriptor learns from its metadata class, built once on first member access: the decoded
  * specification (ABI 2, [[SpecCodec]]), the class tokens it refers to by position, and the member descriptors.
  */
private[runtime] final class Loaded[T](
    val metadata: ClassMetadata,
    val spec: ClassSpec,
    val runtimeClass: Class[?],
    val typeParameters: Vector[TypeParameter],
    val tpe: Type,
    val superTypes: Vector[Type],
    val baseTypes: Vector[Type],
    val annotations: Vector[AnnotationImpl],
    val copiedAnnotations: Vector[AnnotationImpl],
    val constructors: Vector[Constructor[T]],
    val properties: Vector[Property[T, ?]],
    val methods: Vector[Method[T]]
):
  // 1.1.0 (RR-V8, docs/v1-1/report.md): the first read of a class builds this, so its code creates no closures: in a cold
  // JVM every lambda call site is linked on its first execution (LambdaMetafactory spins a class), which cost more than
  // the decoding itself. The same rule holds for the rest of the first-read path below and in `SpecCodec`.
  val propertyByName: Map[String, Property[T, ?]] =
    val b = Map.newBuilder[String, Property[T, ?]]
    var i = 0
    while i < properties.length do
      val p = properties(i)
      b += ((p.name, p))
      i += 1
    b.result()

  /** Properties and methods by `SymbolId`: the targets of override references (8.7). */
  val memberById: Map[String, InheritingMember] =
    val b = Map.newBuilder[String, InheritingMember]
    var i = 0
    while i < properties.length do
      properties(i) match
        case p: InheritingMember => b += ((p.id.value, p))
        case _                   => ()
      i += 1
    i = 0
    while i < methods.length do
      methods(i) match
        case m: InheritingMember => b += ((m.id.value, m))
        case _                   => ()
      i += 1
    b.result()

/** The class a target of a member must be an instance of: the described class; `Object` for the members of the
  * companion that holds a Java class's statics (7.4; phase 2), which ignore their target, so that any non-null value,
  * [[JavaStatics]] included, is accepted.
  */
private[runtime] def targetClass(spec: ClassSpec, classes: Array[Class[?]]): Class[?] =
  if spec.javaStatics then classOf[Object] else classes(spec.runtimeClass)

/** The `instance` of a companion that holds a Java class's statics (7.4; phase 2): there is no object, and the static
  * members ignore their target, so a marker stands in for it.
  */
private[runtime] object JavaStatics:
  override def toString: String = "<static members of a Java class>"

/** Descriptor of a class or trait. Identity, names and kind come from the module index; members are decoded from the
  * metadata class's encoded specification on first use (double-checked, no `lazy val`).
  */
private[runtime] class ClassDescriptorImpl[T](val registry: Registry, val slot: Slot) extends ClassDescriptor[T], AnnotationSupport:

  @volatile private var loaded: Loaded[T] = null

  protected[runtime] final def state: Loaded[T] =
    val s = loaded
    if s ne null then s else load()

  private def load(): Loaded[T] = this.synchronized {
    if loaded eq null then
      val metadata = slot.module.load(slot.local).asInstanceOf[ClassMetadata]
      val classes  = metadata.classes
      // Built with `concat`, not `+`: Scala 3 compiles `+` on strings to an invokedynamic call site, which a cold JVM
      // links on first use (RR-V8).
      val source =
        "module '".concat(slot.module.id).concat("', slot ").concat(Integer.toString(slot.local)).concat(" (").concat(slot.entry.id).concat(")")
      val spec = SpecCodec.decodeClass(metadata.encoded, registry.types, classes.length, source)
      if spec.id != slot.entry.id then
        throw new MetadataAbiException(
          s"Metadata module '${slot.module.id}', slot ${slot.local}: index names ${slot.entry.id}, metadata class describes ${spec.id}"
        )
      // ADR-027: the generated class delegates private members to the class author's accessor, which is compiled with
      // the class; both must have been made for the same layout, compared once per class before anything dispatches.
      if spec.accessorLayout.isDefined then
        val expected = spec.accessorLayout.get
        val actual   = metadata.accessorLayout
        if actual != expected then
          throw new MetadataAbiException(
            "stale private accessor for " + slot.entry.fullName + " (module '" + slot.module.id + "'): the generated metadata expects the layout [" +
              expected + "], the accessor in the companion was expanded for [" + actual + "]; compile the module again"
          )
      loaded = build(metadata, spec, classes)
    loaded
  }

  private def build(metadata: ClassMetadata, spec: ClassSpec, classes: Array[Class[?]]): Loaded[T] =
    val types   = registry.types
    val tparams = typeParametersOf(id, spec.typeParameters, metadata, registry)
    val self =
      if kind == ClassKind.Object then types.singleton(id.value)
      else if tparams.isEmpty then types.cls(id.value)
      else
        val refs = Vector.newBuilder[Type]
        var i    = 0
        while i < tparams.length do
          refs += tparams(i).asInstanceOf[TypeParameterImpl].ref
          i += 1
        types.applied(types.cls(id.value), refs.result()*)
    val target       = targetClass(spec, classes)
    val constructors = Vector.newBuilder[Constructor[T]]
    var i            = 0
    while i < spec.constructors.length do
      constructors += new ConstructorImpl[T](this, spec.constructors(i), metadata, classes)
      i += 1
    val properties = Vector.newBuilder[Property[T, ?]]
    i = 0
    while i < spec.properties.length do
      properties += new PropertyImpl[T](this, spec.properties(i), metadata, classes, target)
      i += 1
    val methods = Vector.newBuilder[Method[T]]
    i = 0
    while i < spec.methods.length do
      methods += new MethodImpl[T](this, spec.methods(i), metadata, classes, target)
      i += 1
    new Loaded[T](
      metadata,
      spec,
      classes(spec.runtimeClass),
      tparams,
      self,
      spec.parents.toVector,
      spec.baseTypes.toVector,
      AnnotationImpl.declared(spec.annotations, metadata, id, registry),
      AnnotationImpl.copied(spec.copiedAnnotations, metadata, registry),
      constructors.result(),
      properties.result(),
      methods.result()
    )

  final val id: SymbolId           = SymbolId(slot.entry.id)
  final def name: String           = id.simpleName
  final def fullName: String       = slot.entry.fullName
  final def binaryName: String     = slot.entry.binaryName
  final def packageName: String    = id.packageName
  final def kind: ClassKind        = slot.entry.kind
  final def modifiers: Modifiers   = state.spec.modifiers

  /** The described object `p/C.` of a class `p/C#` (7.4 "Companion objects"); none for an object. */
  def companion: Option[ObjectDescriptor[?]] =
    if kind == ClassKind.Object then None
    else registry.bySymbol(SymbolId(id.value.stripSuffix("#") + ".")).collect { case o: ObjectDescriptor[?] => o }
  /** 7.2, 7.4 (milestone 3c): the owner in the `SymbolId` is an object (`p/O.N#` has `p/O.`) for a nested declaration,
    * a package (`p/`) for a top-level one.
    */
  final def enclosing: Option[ClassDescriptor[?]] =
    val owner = SymbolIds.owner(id.value)
    if owner.isEmpty || owner.endsWith("/") then None else registry.bySymbol(SymbolId(owner))

  final def nested: Seq[ClassDescriptor[?]] = registry.nestedIn(id)

  /** 7.2 (phase 1b): the children the specification lists (`x h`), each the descriptor the registry holds for it.
    *
    * The code of phase 1b in the runtime uses loops rather than collection operations with closures: it is reachable in
    * a native image as soon as metadata exists, so every byte of it counts against the size budget per class (14.4;
    * docs/phase1/phase1b.md, milestone 1).
    */
  final def sealedChildren: Seq[ClassDescriptor[?]] =
    val ids = state.spec.sealedChildren
    if ids.isEmpty then Vector.empty
    else
      val b = Vector.newBuilder[ClassDescriptor[?]]
      var i = 0
      while i < ids.length do
        val d = registry.bySymbol(SymbolId(ids(i)))
        if d.isDefined then b += d.get
        i += 1
      b.result()

  final def runtimeClass: Class[T] = state.runtimeClass.asInstanceOf[Class[T]]

  final def declaredAnnotations: Seq[Annotation] = state.annotations

  /** The effective view (8.7), assembled on first use and published through a volatile field (7.7). Two threads may
    * both assemble it; the results are equal.
    */
  @volatile private var effective: Vector[Annotation] = null

  final def annotations: Seq[Annotation] =
    val e = effective
    if e ne null then e
    else
      val assembled = assembleEffective()
      effective = assembled
      assembled

  /** Declared, then those of each base class in linearisation order, every base class once: from its descriptor where
    * it has one, otherwise the copies the generator made of it.
    */
  private def assembleEffective(): Vector[Annotation] =
    val s     = state
    val b     = Vector.newBuilder[Annotation]
    b ++= s.annotations
    val bases = s.baseTypes
    var k     = 1
    while k < bases.length do
      val symbol = bases(k).classSymbol
      if symbol.isDefined then
        val base = symbol.get
        registry.bySymbol(base) match
          case Some(d: ClassDescriptorImpl[?]) =>
            val as = d.state.annotations
            var i  = 0
            while i < as.length do
              val a = as(i)
              if registry.inheritable(a) then b += a.inherited
              i += 1
          case _ =>
            val cs = s.copiedAnnotations
            var i  = 0
            while i < cs.length do
              val a = cs(i)
              if a.source == base then b += a
              i += 1
      k += 1
    b.result()

  final def typeParameters: Seq[TypeParameter] = state.typeParameters
  final def tpe: Type                          = state.tpe
  final def superTypes: Seq[Type]              = state.superTypes
  final def baseTypes: Seq[Type]               = state.baseTypes

  final def typeArgumentsOf[B](using token: TypeToken[B]): Option[Seq[Type]] =
    val symbol = token.tpe.classSymbol
    if symbol.isEmpty then None
    else
      val b = baseOf(symbol.get)
      if b.isDefined then Some(b.get.typeArguments) else None

  final def isSubclassOf(other: ClassDescriptor[?]): Boolean = baseOf(other.id).isDefined

  final def baseType(base: ClassDescriptor[?]): Option[Type] = baseOf(base.id)

  /** The base type whose class is `symbol` (loops rather than closures on the first-read path, 1.1.0, RR-V8). */
  private def baseOf(symbol: SymbolId): Option[Type] =
    val bases = state.baseTypes
    var i     = 0
    while i < bases.length do
      val s = bases(i).classSymbol
      if s.isDefined && s.get == symbol then return Some(bases(i))
      i += 1
    None

  final def constructors: Seq[Constructor[T]]         = state.constructors
  final def primaryConstructor: Option[Constructor[T]] =
    val cs = state.constructors
    var i  = 0
    while i < cs.length && !cs(i).isPrimary do i += 1
    if i < cs.length then Some(cs(i)) else None
  final def properties: Seq[Property[T, ?]]            = members.properties
  final def property(name: String): Option[Property[T, ?]] = members.propertyByName.get(name)
  final def methods: Seq[Method[T]]                    = members.methods
  final def methodsNamed(name: String): Seq[Method[T]] = ClassDescriptorImpl.named(members.methods, name)

  final def method(name: String, parameterTypes: Type*): Option[Method[T]] =
    members.methods.find(m => m.name == name && m.parameters.map(_.tpe) == parameterTypes)

  final def resolveMethod(name: String, arguments: Seq[Any]): Method[T] =
    Overloads.resolve(this, name, members.methods.filter(_.name == name), arguments)

  /** 7.2 `declared`: the members the class's own specification records (its own and those flattened into it). */
  final val declared: DeclaredMembers[T] = new DeclaredMembers[T]:
    def constructors: Seq[Constructor[T]]             = state.constructors
    def properties: Seq[Property[T, ?]]               = state.properties
    def property(name: String): Option[Property[T, ?]] = state.propertyByName.get(name)
    def methods: Seq[Method[T]]                       = state.methods
    def methodsNamed(name: String): Seq[Method[T]]    = ClassDescriptorImpl.named(state.methods, name)
    def fields: Seq[Field[T, ?]]                      = declaredFields
    override def toString: String                     = s"DeclaredMembers($fullName)"

  /** The fields of the class's own specification (phase 1b), built on first use under the descriptor's lock, so that
    * every caller sees the same field objects; separate from [[state]], so that a program that never asks for fields
    * does not reach their code (native image size, 14.4).
    */
  @volatile private var ownFields: Vector[Field[T, ?]] = null

  private[runtime] final def declaredFields: Vector[Field[T, ?]] =
    val f = ownFields
    if f ne null then f
    else
      this.synchronized {
        if ownFields eq null then
          val properties = state.properties
          val b          = Vector.newBuilder[Field[T, ?]]
          var i          = 0
          while i < properties.length do
            properties(i) match
              case p: PropertyImpl[?] =>
                val spec = p.fieldSpec
                if spec.isDefined then b += new FieldImpl[T](this, p.asInstanceOf[PropertyImpl[T]], spec.get)
              case _ => ()
            i += 1
          ownFields = b.result()
        ownFields
      }

  /** Declared, flattened and inherited fields (phase 1b), assembled on first use under the descriptor's lock. */
  @volatile private var allFields: Vector[Field[T, ?]] = null

  final def fields: Seq[Field[T, ?]] =
    val f = allFields
    if f ne null then f
    else
      this.synchronized {
        if allFields eq null then allFields = InheritedMembers.fields(this)
        allFields
      }

  /** Declared and inherited members (7.4, ADR-012), assembled on first use under the descriptor's lock, so that every
    * caller sees the same member objects (7.7). The lock order follows the linearisation (a class assembles from its
    * bases' declared members, never the other way), so two descriptors cannot wait for each other.
    */
  @volatile private var all: InheritedMembers.All[T] = null

  private def members: InheritedMembers.All[T] =
    val a = all
    if a ne null then a
    else
      this.synchronized {
        if all eq null then all = InheritedMembers.assemble(this)
        all
      }

  final def isInstance(value: Any): Boolean = value != null && runtimeClass.isInstance(value)

  /** 7.2, 11.4 (phase 5): from the module indexes, through the registry's proxy factory. */
  final def proxyShape: Option[com.anjunar.scalaee.reflection.intercept.ProxyShape] = registry.proxies.shapeOf(this)

  final def newArray(length: Int): Array[T] =
    val s = state
    if !s.spec.newArray then
      throw new NotInvocableException(
        s"$fullName.newArray is not available: " +
          (if kind == ClassKind.Object then "objects have no array creation"
           else
             "array creation is generated only for classes that are the element type of an array in a described signature of " +
               "their own module, and for classes annotated with @com.anjunar.scalaee.reflection.annotation.arrays (7.2)")
      )
    s.metadata.newArray(length).asInstanceOf[Array[T]]

  override def toString: String = s"ClassDescriptor($fullName)"

private[runtime] object ClassDescriptorImpl:

  /** The methods of `ms` named `name`, in order (a loop rather than `filter` with a closure, 1.1.0, RR-V8). */
  def named[T](ms: Vector[Method[T]], name: String): Vector[Method[T]] =
    val b = Vector.newBuilder[Method[T]]
    var i = 0
    while i < ms.length do
      if ms(i).name == name then b += ms(i)
      i += 1
    b.result()

/** A trait (phase 1b): the descriptor of a class of kind `Trait`. */
private[runtime] final class TraitDescriptorImpl[T](registry: Registry, slot: Slot)
    extends ClassDescriptorImpl[T](registry, slot),
      TraitDescriptor[T]

private[runtime] final class ObjectDescriptorImpl[T](registry: Registry, slot: Slot)
    extends ClassDescriptorImpl[T](registry, slot),
      ObjectDescriptor[T]:
  /** For the companion holding a Java class's statics (7.4; phase 2): a marker, since static members ignore their target. */
  def instance: T = (if state.spec.javaStatics then JavaStatics else state.metadata.instance).asInstanceOf[T]
  def companionClass: Option[ClassDescriptor[?]] = registry.bySymbol(SymbolId(id.value.stripSuffix(".") + "#"))

/** An enum (milestone 3d): its cases from the specification (`x n`), built on first use under the descriptor's lock. */
private[runtime] final class EnumDescriptorImpl[T](registry: Registry, slot: Slot)
    extends ClassDescriptorImpl[T](registry, slot),
      EnumDescriptor[T]:

  @volatile private var built: Vector[EnumCase[T]] = null

  def cases: Seq[EnumCase[T]] =
    val c = built
    if c ne null then c
    else
      this.synchronized {
        if built eq null then
          val s = state
          built = s.spec.enumCases.iterator.zipWithIndex.map((c, i) => new EnumCaseImpl[T](this, c, i, s.metadata)).toVector
        built
      }

  def valueOf(name: String): Option[T] = cases.find(_.name == name).flatMap(_.value)

private[runtime] final class EnumCaseImpl[T](owner: EnumDescriptorImpl[T], spec: EnumCaseSpec, val ordinal: Int, metadata: ClassMetadata)
    extends EnumCase[T]:
  def name: String                          = spec.name
  def value: Option[T]                      = if spec.index < 0 then None else Some(metadata.enumCase(spec.index).asInstanceOf[T])
  def caseClass: Option[ClassDescriptor[?]] = spec.caseClass.flatMap(c => owner.registry.bySymbol(SymbolId(c)))
  override def toString: String             = s"${owner.fullName}.$name (ordinal $ordinal)"

private[runtime] final class TypeParameterImpl(owner: SymbolId, val index: Int, spec: TypeParameterSpec, metadata: ClassMetadata, registry: Registry)
    extends TypeParameter,
      AnnotationSupport:
  def name: String       = spec.name
  def variance: Variance = spec.variance
  def lowerBound: Type   = spec.lowerBound
  def upperBound: Type   = spec.upperBound
  val ref: Type.Param    = Type.Param(owner, index)
  /** Phase 2: written on the type parameter (site `TypeParameter`); the source is the class or method that declares it. */
  val declaredAnnotations: Seq[Annotation] = AnnotationImpl.declared(spec.annotations, metadata, owner, registry)
  /** Type parameters have no override relation: the effective view is the declared one (8.7). */
  def annotations: Seq[Annotation] = declaredAnnotations
  override def toString: String = name

/** One annotation occurrence (8.1). `metadata` is the metadata class of the class whose specification records it: for
  * an occurrence inherited from a described ancestor that is the ancestor's, which also creates its typed instance.
  */
private[runtime] final class AnnotationImpl(val spec: AnnotationSpec, metadata: ClassMetadata, val source: SymbolId, val isInherited: Boolean, registry: Registry)
    extends Annotation:

  val annotationType: SymbolId = SymbolId(spec.annotationType)

  /** The explicit arguments (8.1). */
  private val explicit: Map[String, AnnotationValue] =
    var m = Map.empty[String, AnnotationValue]
    var i = 0
    while i < spec.names.length do
      m = m.updated(spec.names(i), spec.values(i))
      i += 1
    m

  def data: AnnotationData = AnnotationData(annotationType, spec.names, spec.values)

  def site: AnnotationSite = spec.site

  def targets: Seq[SymbolId] = if spec.targets.isEmpty then Vector.empty else spec.targets.map(SymbolId(_))

  /** Explicit arguments and the known defaults of the others (8.1; phase 2), assembled on first use: the defaults come
    * from the annotation class's descriptor, which is decoded then and not before, and are those of the constructor the
    * occurrence calls (phase 6, P8 of phase 2).
    */
  @volatile private var withDefaults: Map[String, AnnotationValue] = null

  def values: Map[String, AnnotationValue] =
    val v = withDefaults
    if v ne null then v
    else
      val defaults = registry.annotationDefaults(spec.annotationType, spec.constructor)
      var m        = explicit
      var i        = 0
      while i < defaults.length do
        val n = defaults(i)._1
        if !m.contains(n) then m = m.updated(n, defaults(i)._2)
        i += 1
      withDefaults = m
      m

  def isExplicit(name: String): Boolean = explicit.contains(name)

  def metaAnnotations: Seq[Annotation] = registry.metaAnnotationsOf(spec.annotationType)

  def instance: Option[Any] = if spec.instance < 0 || (metadata eq null) then None else Some(metadata.annotationInstance(spec.instance))

  /** The same occurrence as seen from a subclass or an overriding member. */
  def inherited: AnnotationImpl = if isInherited then this else new AnnotationImpl(spec, metadata, source, true, registry)

  override def toString: String = s"@${annotationType.simpleName}(${explicit.map((k, v) => s"$k = $v").mkString(", ")})"

private[runtime] object AnnotationImpl:

  /** Annotations written on the element `owner` (for a parameter, its executable). */
  def declared(specs: Seq[AnnotationSpec], metadata: ClassMetadata, owner: SymbolId, registry: Registry): Vector[AnnotationImpl] =
    if specs.isEmpty then Vector.empty
    else
      val b = Vector.newBuilder[AnnotationImpl]
      var i = 0
      while i < specs.length do
        b += new AnnotationImpl(specs(i), metadata, owner, false, registry)
        i += 1
      b.result()

  /** Annotations the generator copied from ancestors without descriptor; each carries its source. */
  def copied(specs: Seq[AnnotationSpec], metadata: ClassMetadata, registry: Registry): Vector[AnnotationImpl] =
    if specs.isEmpty then Vector.empty
    else
      val b = Vector.newBuilder[AnnotationImpl]
      var i = 0
      while i < specs.length do
        val a = specs(i)
        b += new AnnotationImpl(a, metadata, SymbolId(a.source), true, registry)
        i += 1
      b.result()

private[runtime] trait AnnotationSupport extends AnnotatedElement:

  private def matching(token: TypeToken[?]): Seq[Annotation] = token.tpe.classSymbol match
    case Some(symbol) =>
      val as = annotations
      val b  = Vector.newBuilder[Annotation]
      var i  = 0
      while i < as.length do
        val a = as(i)
        if a.annotationType == symbol then b += a
        i += 1
      b.result()
    case None => Vector.empty

  // No `getOrElse`, `map` or `headOption.map`: their closures are call sites a cold JVM links on first use (RR-V8).
  private def instanceOf(a: Annotation): Any =
    val i = a.instance
    if i.isDefined then i.get
    else throw new AnnotationInstanceUnavailable(s"No typed instance was generated for @${a.annotationType.value} on $this")

  final def annotation[A](using token: TypeToken[A]): Option[A] =
    val as = matching(token)
    if as.isEmpty then None else Some(instanceOf(as(0)).asInstanceOf[A])

  final def annotationsOf[A](using token: TypeToken[A]): Seq[A] =
    val as = matching(token)
    val b  = Vector.newBuilder[A]
    var i  = 0
    while i < as.length do
      b += instanceOf(as(i)).asInstanceOf[A]
      i += 1
    b.result()

  final def findAnnotation[A](using token: TypeToken[A]): Option[Annotation] = matching(token).headOption

  final def isAnnotated[A](using token: TypeToken[A]): Boolean = matching(token).nonEmpty

/** A property or method: the members it overrides (8.7) and how to reach them. */
private[runtime] trait InheritingMember extends Member:
  /** Its own annotations, as written. */
  def declaredAnnotationImpls: Vector[AnnotationImpl]
  /** Parameter `index` of clause `clause`, for methods; `None` for properties or where there is none. */
  def parameterAt(clause: Int, index: Int): Option[ParameterImpl]
  /** The `SymbolId`s of the members it overrides, as recorded (8.7). */
  def overrideRefs: Seq[String]

/** The effective views of members and parameters (8.7): declared, then those of every overridden member in the order
  * of the override chain, read from the overridden member's descriptor where its owner has one, otherwise taken from the
  * copies the generator made; each published through a volatile field on first use (7.7).
  */
private[runtime] object Inheritance:

  /** The member a reference names, if its owner is described and describes it. */
  def member(registry: Registry, ref: String): Option[InheritingMember] =
    registry.bySymbol(SymbolId(SymbolIds.owner(ref))) match
      case Some(d: ClassDescriptorImpl[?]) => d.state.memberById.get(ref)
      case _                               => None

  def ofMember(registry: Registry, declared: Vector[AnnotationImpl], overrides: Seq[String], copies: Vector[AnnotationImpl]): Vector[Annotation] =
    if overrides.isEmpty then declared
    else
      val b = Vector.newBuilder[Annotation]
      b ++= declared
      var o = 0
      while o < overrides.length do
        val ref = overrides(o)
        member(registry, ref) match
          case Some(m) => inheritedFrom(registry, m.declaredAnnotationImpls, b)
          case None    => copiesOf(copies, ref, b)
        o += 1
      b.result()

  def ofParameter(registry: Registry, declared: Vector[AnnotationImpl], overrides: Seq[String], clause: Int, index: Int, copies: Vector[AnnotationImpl]): Vector[Annotation] =
    if overrides.isEmpty then declared
    else
      val b = Vector.newBuilder[Annotation]
      b ++= declared
      var o = 0
      while o < overrides.length do
        val ref = overrides(o)
        member(registry, ref) match
          case Some(m) =>
            val p = m.parameterAt(clause, index)
            if p.isDefined then inheritedFrom(registry, p.get.declaredImpls, b)
          case None => copiesOf(copies, ref, b)
        o += 1
      b.result()

  /** The inheritable ones of `as`, as seen from a subclass or an overriding member, into `b`. */
  private def inheritedFrom(registry: Registry, as: Vector[AnnotationImpl], b: scala.collection.mutable.ReusableBuilder[Annotation, Vector[Annotation]]): Unit =
    var i = 0
    while i < as.length do
      val a = as(i)
      if registry.inheritable(a) then b += a.inherited
      i += 1

  /** The copies the generator made of the overridden member `ref`, into `b`. */
  private def copiesOf(copies: Vector[AnnotationImpl], ref: String, b: scala.collection.mutable.ReusableBuilder[Annotation, Vector[Annotation]]): Unit =
    var i = 0
    while i < copies.length do
      val a = copies(i)
      if a.source.value == ref then b += a
      i += 1

/** `SymbolId` helpers of the runtime (SemanticDB syntax, ADR-010). */
private[runtime] object SymbolIds:

  /** The owner of a member symbol: `com/acme/User#greet(+1).` gives `com/acme/User#`, `com/acme/Obj.name.` gives
    * `com/acme/Obj.`; a backquoted name may contain any character but a backquote.
    */
  def owner(member: String): String =
    var i = member.length - 2 // before the final '.'
    if i >= 0 && member.charAt(i) == ')' then i = member.lastIndexOf('(', i) - 1
    if i >= 0 && member.charAt(i) == '`' then i = member.lastIndexOf('`', i - 1) - 1
    else
      while i >= 0 && member.charAt(i) != '#' && member.charAt(i) != '.' && member.charAt(i) != '/' do i -= 1
    member.substring(0, i + 1)

private[runtime] final class ParameterImpl(
    spec: ParameterSpec,
    val index: Int,
    val clause: Int,
    val position: Int,
    val runtimeClass: Class[?],
    metadata: ClassMetadata,
    executable: SymbolId,
    registry: Registry,
    overrides: Seq[String]
) extends Parameter,
      AnnotationSupport:
  def name: String                       = spec.name
  def tpe: Type                          = spec.tpe
  def hasDefault: Boolean                = spec.hasDefault
  def isByName: Boolean                  = spec.tpe.isInstanceOf[Type.ByName]
  def isRepeated: Boolean                = spec.tpe.isInstanceOf[Type.Repeated]
  /** The parameter's type is a value class: `null` is rejected (10.3; phase 6). */
  private[runtime] def rejectsNull: Boolean = spec.rejectsNull
  val declaredImpls: Vector[AnnotationImpl] = AnnotationImpl.declared(spec.annotations, metadata, executable, registry)
  def declaredAnnotations: Seq[Annotation] = declaredImpls
  private val copies                     = AnnotationImpl.copied(spec.copiedAnnotations, metadata, registry)
  @volatile private var effective: Vector[Annotation] = null
  def annotations: Seq[Annotation] =
    val e = effective
    if e ne null then e
    else
      val assembled = Inheritance.ofParameter(registry, declaredImpls, overrides, clause, position, copies)
      effective = assembled
      assembled
  override def toString: String = s"$name: ${tpe.show}"

/** The parameters of a constructor or method, flattened over its clauses, with their run-time classes resolved and
  * their position (clause, index within the clause) recorded for the override chain (8.7).
  */
/** The parameter lists of an executable (7.3), the flattened parameters grouped by clause. */
private def parameterListsOf(clauses: Seq[ParameterClause], params: Vector[ParameterImpl]): Seq[ParameterList] =
  val lists = Vector.newBuilder[ParameterList]
  var c     = 0
  while c < clauses.length do
    val kind = clauses(c).kind match
      case ClauseKind.Plain    => ParameterListKind.Regular
      case ClauseKind.Using    => ParameterListKind.Using
      case ClauseKind.Implicit => ParameterListKind.Implicit
    val ps = Vector.newBuilder[ParameterImpl]
    var i  = 0
    while i < params.length do
      if params(i).clause == c then ps += params(i)
      i += 1
    lists += new ParameterList(kind, ps.result())
    c += 1
  lists.result()

/** The type parameters of a class or method (built without a closure, RR-V8). */
private def typeParametersOf(owner: SymbolId, specs: Seq[TypeParameterSpec], metadata: ClassMetadata, registry: Registry): Vector[TypeParameter] =
  if specs.isEmpty then Vector.empty
  else
    val b = Vector.newBuilder[TypeParameter]
    var i = 0
    while i < specs.length do
      b += new TypeParameterImpl(owner, i, specs(i), metadata, registry)
      i += 1
    b.result()

private def invocabilityOf(index: Int, reason: Option[String]): Invocability =
  if index >= 0 then Invocability.Invocable else Invocability.NotInvocable(reason.getOrElse("no reason recorded"))

private def parametersOf(
    clauses: Seq[ParameterClause],
    metadata: ClassMetadata,
    classes: Array[Class[?]],
    executable: SymbolId,
    registry: Registry,
    overrides: Seq[String]
): Vector[ParameterImpl] =
  val b = Vector.newBuilder[ParameterImpl]
  var i = 0
  var c = 0
  while c < clauses.size do
    val ps = clauses(c).parameters
    var j  = 0
    while j < ps.size do
      val p = ps(j)
      b += new ParameterImpl(p, i, c, j, classes(p.runtimeClass), metadata, executable, registry, overrides)
      i += 1
      j += 1
    c += 1
  b.result()


/** `Owner.name(p1: T1, p2: T2)`, for messages. Built only when a message needs it (docs/phase1/spi-finalisation.md,
  * milestone 5).
  */
private def signature(owner: ClassDescriptor[?], name: String, parameters: Vector[ParameterImpl]): String =
  val b = new StringBuilder(owner.fullName).append('.').append(name).append('(')
  var i = 0
  while i < parameters.length do
    if i > 0 then b.append(", ")
    b.append(parameters(i).name).append(": ").append(parameters(i).tpe.show)
    i += 1
  b.append(')').toString

/** The run-time check of one value against a parameter or property class (10.3), computed once per member
  * (docs/phase1/spi-finalisation.md, milestone 5): `null` is accepted for reference types only, primitives are compared
  * through their boxes, no numeric widening.
  *
  * `cls` is the class a non-null value must be an instance of (the box for a primitive), or `null` when every value,
  * `null` included, passes: a parameter whose run-time class is `Object` (`Any`, `AnyRef`, a type parameter, a union).
  * `primitive` rejects `null`: a primitive, or a value class (`valueClass`; phase 6), whose generated unboxing would
  * throw a `NullPointerException` instead.
  */
private[runtime] final class ValueCheck(declared: Class[?], valueClass: Boolean = false):
  val primitive: Boolean = Primitives.isPrimitive(declared) || valueClass
  val cls: Class[?]      = if declared eq classOf[Object] then null else Primitives.boxed(declared)

  /** Whether `v` passes; the same decision as `Validation.value`. */
  def accepts(v: Any): Boolean =
    if v == null then !primitive
    else (cls eq null) || cls.isInstance(v)

/** The precomputed checks of the arguments of one constructor or method. */
private[runtime] final class ArgumentChecks(parameters: Vector[ParameterImpl]):

  val count: Int = parameters.length

  // Parallel arrays rather than one object per parameter: the loop below reads two arrays and calls `isInstance`.
  private val classes: Array[Class[?]] =
    val a = new Array[Class[?]](count)
    var i = 0
    while i < count do
      a(i) = ValueCheck(parameters(i).runtimeClass).cls
      i += 1
    a

  private val primitive: Array[Boolean] =
    val a = new Array[Boolean](count)
    var i = 0
    while i < count do
      a(i) = Primitives.isPrimitive(parameters(i).runtimeClass) || parameters(i).rejectsNull
      i += 1
    a

  /** The position of the first argument that fails its check, `-1` if every argument passes. `args.length == count`.
    * Up to four arguments without a loop (phase 6b, docs/phase6/performance.md section 4): every index into `args` is
    * then a constant, and a JIT that inlines the call keeps the caller's fresh argument array out of the heap; escape
    * analysis does not replace an array that is read at a variable index. One small method per count, so that each
    * stays under C2's limit for inlining a hot method (`FreqInlineSize`, 325 bytes of bytecode): a single method with
    * every case was 647 bytes, which C2 called out of line, so that the array escaped even with no argument.
    */
  def firstFailure(args: Array[Any]): Int =
    (count: @scala.annotation.switch) match
      case 0 => -1
      case 1 => first1(args)
      case 2 => first2(args)
      case 3 => first3(args)
      case 4 => first4(args)
      case _ => firstOfMany(args)

  private def first1(args: Array[Any]): Int = if fails(0, args(0)) then 0 else -1
  private def first2(args: Array[Any]): Int = if fails(0, args(0)) then 0 else if fails(1, args(1)) then 1 else -1
  private def first3(args: Array[Any]): Int =
    if fails(0, args(0)) then 0 else if fails(1, args(1)) then 1 else if fails(2, args(2)) then 2 else -1
  private def first4(args: Array[Any]): Int =
    if fails(0, args(0)) then 0 else if fails(1, args(1)) then 1 else if fails(2, args(2)) then 2 else if fails(3, args(3)) then 3 else -1
  private def firstOfMany(args: Array[Any]): Int =
    var i = 0
    while i < count do
      if fails(i, args(i)) then return i
      i += 1
    -1

  private inline def fails(i: Int, v: Any): Boolean =
    if v == null then primitive(i)
    else
      val c = classes(i)
      (c ne null) && !c.isInstance(v)

  /** As [[firstFailure]], skipping the positions whose bit is set in `omitted` (they take their defaults). */
  def firstFailure(args: Array[Any], omitted: Long): Int =
    var i = 0
    while i < count do
      if (omitted & (1L << i)) == 0L then
        val v = args(i)
        if v == null then
          if primitive(i) then return i
        else
          val c = classes(i)
          if (c ne null) && !c.isInstance(v) then return i
      i += 1
    -1

/** Dynamic overload selection (10.4). */
private[runtime] object Overloads:

  def resolve[T](owner: ClassDescriptor[T], name: String, overloads: Seq[Method[T]], arguments: Seq[Any]): Method[T] =
    val args = arguments.toVector
    def accepts(m: Method[T]): Boolean =
      m.parameters.length == args.length && m.parameters.indices.forall(i => ValueCheck(m.parameters(i).runtimeClass, rejectsNull(m.parameters(i))).accepts(args(i)))
    val candidates = overloads.filter(accepts)
    if candidates.isEmpty then
      throw new MemberNotFoundException(
        if overloads.isEmpty then s"${owner.fullName} has no method named '$name'"
        else s"${owner.fullName}.$name: no overload accepts ${describe(args)}; overloads: ${overloads.mkString("; ")}"
      )
    else if candidates.size == 1 then candidates.head
    else
      // Most specific: every parameter class is a subclass of the other candidate's at the same position (boxes for
      // primitives); exactly one such candidate is selected.
      def classes(m: Method[T]): Seq[Class[?]] = m.parameters.map(p => Primitives.boxed(p.runtimeClass))
      def atLeastAsSpecific(a: Method[T], b: Method[T]): Boolean =
        classes(a).zip(classes(b)).forall((ca, cb) => cb.isAssignableFrom(ca))
      val most = candidates.filter(c => candidates.forall(o => (o eq c) || atLeastAsSpecific(c, o)))
      if most.size == 1 then most.head
      else
        throw new AmbiguousOverloadException(
          s"${owner.fullName}.${candidates.head.name}: ${candidates.size} overloads accept ${describe(args)} and none is most specific; candidates: ${candidates.mkString("; ")}"
        )

  private def rejectsNull(p: Parameter): Boolean = p match
    case impl: ParameterImpl => impl.rejectsNull
    case _                   => false

  private def describe(args: Vector[Any]): String =
    args.map(a => if a == null then "null" else a.asInstanceOf[AnyRef].getClass.getName).mkString("(", ", ", ")")

/** Positional and named arguments ([[com.anjunar.scalaee.reflection.Arguments]], 7.3) resolved against a parameter list: one value
  * per parameter in a fresh array, and the bit mask of the parameters that take their defaults (10.3).
  */
private[runtime] object ArgumentResolution:

  /** Fills `values` (one element per parameter) and returns the mask of omitted parameters. `where` names the
    * executable in messages. Throws for too many positional values, unknown names, a parameter given twice, a missing
    * value for a parameter without default, and omissions beyond the 64 parameters a mask can hold.
    */
  def resolve(where: () => String, params: Vector[ParameterImpl], args: Arguments, values: Array[Any]): Long =
    val n = params.length
    if args.positional.length > n then
      throw new ArgumentCountException(s"${where()}: expected at most $n argument(s), got ${args.positional.length}")
    // `supplied`: a value was given. A position given positionally (also as `Omitted`) or by name cannot be named again.
    val supplied = new Array[Boolean](n)
    var i     = 0
    while i < args.positional.length do
      val v = args.positional(i)
      if v.asInstanceOf[AnyRef] ne Arguments.Omitted then
        values(i) = v
        supplied(i) = true
      i += 1
    val named = new Array[Boolean](n)
    args.named.foreach { (name, v) =>
      val p = params.indexWhere(_.name == name)
      if p < 0 then
        throw new MemberNotFoundException(s"${where()}: no parameter named '$name' (parameters: ${params.map(_.name).mkString(", ")})")
      if p < args.positional.length || named(p) then
        throw new ArgumentCountException(s"${where()}: parameter '$name' is given twice")
      named(p) = true
      if v.asInstanceOf[AnyRef] ne Arguments.Omitted then
        values(p) = v
        supplied(p) = true
    }
    var mask = 0L
    i = 0
    while i < n do
      if !supplied(i) then
        val p = params(i)
        if !p.hasDefault then
          throw new ArgumentCountException(s"${where()}: no argument for parameter '${p.name}', which has no default")
        if i >= com.anjunar.scalaee.reflection.spi.ClassMetadata.MaxDefaultParameters then
          throw new NotInvocableException(
            s"${where()}: parameter '${p.name}' at position $i cannot take its default: defaults are filled for the first " +
              s"${com.anjunar.scalaee.reflection.spi.ClassMetadata.MaxDefaultParameters} parameters only (10.3)"
          )
        mask |= 1L << i
      i += 1
    mask

/** Arguments as the dispatch methods take them (docs/phase1/spi-finalisation.md, milestone 5). */
private[runtime] object ArgumentArrays:

  /** Shared by every call without arguments: generated code only reads the array. */
  val Empty: Array[Any] = new Array[Any](0)

  /** The array passed to the dispatcher. A call site `m.invoke(t, a, b)` passes its arguments as an immutable
    * `ArraySeq` over a fresh array: that array is passed on as it is, after validation, and nobody writes it (generated
    * code only reads it). Any other sequence (`list*`, `vector*`; varargs are immutable
    * sequences) is copied once, element by element, so that what is validated is what is dispatched.
    *
    * `arr*` with the caller's own `Array[Any]` also arrives as an `ArraySeq` over that array, without a copy: a caller
    * that changes the array from another thread during the call races with its own call, as with any argument it
    * shares; the dispatcher's cast then fails as user code would (ADR-014), and on Scala.js in `fullLinkJS` it is not
    * checked at all (docs/platforms/spike.md, PF6).
    */
  def array(args: Seq[Any]): Array[Any] = args match
    case a: scala.collection.immutable.ArraySeq.ofRef[?] => a.unsafeArray.asInstanceOf[Array[Any]]
    case _ =>
      val n = args.length
      if n == 0 then Empty
      else
        val copy = new Array[Any](n)
        val it   = args.iterator
        var i    = 0
        while i < n do
          copy(i) = it.next()
          i += 1
        copy

private[runtime] final class PropertyImpl[T](owner: ClassDescriptorImpl[T], spec: PropertySpec, metadata: ClassMetadata, classes: Array[Class[?]], ownerClass: Class[?])
    extends Property[T, Any],
      AnnotationSupport,
      InheritingMember:

  val id: SymbolId                       = SymbolId(spec.id)
  def name: String                       = spec.name
  def declaringClass: ClassDescriptor[?] = owner
  /** A member flattened from an ancestor without descriptor is inherited; the class's own are not (7.4). */
  def isInherited: Boolean               = spec.inheritedFrom.isDefined
  def overrideRefs: Seq[String]          = spec.overrides
  def visibility: Visibility             = spec.visibility
  def tpe: Type                          = spec.tpe
  val runtimeClass: Class[?]             = classes(spec.runtimeClass)
  def kind: PropertyKind                 = spec.kind
  def isWritable: Boolean                = spec.setter >= 0
  val declaredAnnotationImpls: Vector[AnnotationImpl] = AnnotationImpl.declared(spec.annotations, metadata, id, owner.registry)
  def declaredAnnotations: Seq[Annotation]           = declaredAnnotationImpls
  private val copies                                 = AnnotationImpl.copied(spec.copiedAnnotations, metadata, owner.registry)
  @volatile private var effective: Vector[Annotation] = null
  def annotations: Seq[Annotation] =
    val e = effective
    if e ne null then e
    else
      val assembled = Inheritance.ofMember(owner.registry, declaredAnnotationImpls, spec.overrides, copies)
      effective = assembled
      assembled
  def parameterAt(clause: Int, index: Int): Option[ParameterImpl] = None

  private val getter: Int   = spec.getter
  private val setter: Int   = spec.setter
  private val check         = ValueCheck(runtimeClass, spec.rejectsNull)
  private def where: String = s"property ${owner.fullName}.${spec.name}"

  def isReadable: Boolean = readable
  private val readable: Boolean = spec.notReadable.isEmpty

  def get(target: T): Any =
    if !readable || (target == null) || !ownerClass.isInstance(target) then rejectGet(target)
    metadata.get(getter, target.asInstanceOf[AnyRef])

  /** A property without getter case (milestone 8): its reason; otherwise the target checks. */
  private def rejectGet(target: Any): Unit =
    spec.notReadable.foreach(r => throw new NotInvocableException(s"$where is not readable through generated code: $r"))
    Validation.target(owner, where, target)

  def set(target: T, value: Any): Unit = setAny(target, value)

  def setAny(target: T, value: Any): Unit =
    if (setter < 0) || (target == null) || !ownerClass.isInstance(target) || !check.accepts(value) then rejectSet(target, value)
    metadata.set(setter, target.asInstanceOf[AnyRef], value)

  /** The checks of `setAny` in the order of draft 0.7, with their messages; returns only if all of them pass. */
  private def rejectSet(target: Any, value: Any): Unit =
    if setter < 0 then throw new ReadOnlyPropertyException(s"$where is read-only")
    Validation.target(owner, where, target)
    Validation.value(where, "value", runtimeClass, value, spec.rejectsNull)

  /** The field behind the property, if it has storage (phase 1b). */
  private[runtime] def fieldSpec: Option[FieldSpec] = spec.field

  /** Looked up on each call, not in the constructor: the property is built while its descriptor's state is (7.7). */
  def constructorParameter: Option[Parameter] =
    val i = spec.constructorParameter
    if i < 0 then None
    else
      val constructors = owner.state.constructors
      var k            = 0
      while k < constructors.length && !constructors(k).isPrimary do k += 1
      if k < constructors.length then Some(constructors(k).parameters(i)) else None

  def typed[W](using token: TypeToken[W]): Option[Property[T, W]] =
    if token.tpe == spec.tpe then Some(this.asInstanceOf[Property[T, W]]) else None

  private val updater: Int  = spec.updater
  def isUpdatable: Boolean  = updater >= 0

  def updated(target: T, value: Any): T = updatedAny(target, value)

  def updatedAny(target: T, value: Any): T =
    if (updater < 0) || (target == null) || !ownerClass.isInstance(target) || !check.accepts(value) then rejectUpdate(target, value)
    metadata.update(updater, target.asInstanceOf[AnyRef], value).asInstanceOf[T]

  /** The checks of `updatedAny`, in the order of `setAny`'s; returns only if all of them pass. */
  private def rejectUpdate(target: Any, value: Any): Unit =
    if updater < 0 then
      throw new NotInvocableException(s"$where is not updatable: it is not a parameter of a public copy method of a case class (7.4)")
    Validation.target(owner, where, target)
    Validation.value(where, "value", runtimeClass, value, spec.rejectsNull)

  override def toString: String = s"$where: ${tpe.show}"

private[runtime] final class ConstructorImpl[T](owner: ClassDescriptorImpl[T], spec: ConstructorSpec, metadata: ClassMetadata, classes: Array[Class[?]])
    extends Constructor[T],
      AnnotationSupport:

  val id: SymbolId                       = SymbolId(spec.id)
  def name: String                       = "<init>"
  def declaringClass: ClassDescriptor[?] = owner
  def isInherited: Boolean               = false
  def visibility: Visibility             = spec.visibility
  def isPrimary: Boolean                 = spec.primary
  private val params                     = parametersOf(spec.clauses, metadata, classes, id, owner.registry, Nil)
  def parameters: Seq[Parameter]         = params
  def parameterLists: Seq[ParameterList] = parameterListsOf(spec.clauses, params)
  def typeParameters: Seq[TypeParameter] = Vector.empty
  def invocability: Invocability         = invocabilityOf(spec.index, spec.notInvocable)
  val declaredAnnotations: Seq[Annotation] = AnnotationImpl.declared(spec.annotations, metadata, id, owner.registry)
  /** Constructors have no override relation: the effective view is the declared one (8.7). */
  def annotations: Seq[Annotation]         = declaredAnnotations

  private val index: Int = spec.index
  private val checks     = new ArgumentChecks(params)

  def newInstance(args: Any*): T =
    val values = ArgumentArrays.array(args)
    if (index < 0) || (values.length != checks.count) || (checks.firstFailure(values) >= 0) then reject(values)
    metadata.construct(index, values).asInstanceOf[T]

  /** `args` in descriptor representation, validated like the arguments of `newInstance`, whether or not the generated
    * dispatcher can call the constructor: the arguments of a generated intercepted subclass's constructor (generated
    * proxies, milestone 3), which calls the class's constructor itself.
    */
  private[runtime] def validatedArguments(args: Seq[Any]): Array[Any] =
    val values = ArgumentArrays.array(args)
    if (values.length != checks.count) || (checks.firstFailure(values) >= 0) then Validation.arguments(signature(owner, "<init>", params), params, values)
    values

  /** The checks of `newInstance` in the order of draft 0.7, with their messages; returns only if all of them pass. */
  private def reject(values: Array[Any]): Unit =
    val where = signature(owner, "<init>", params)
    if index < 0 then throw new NotInvocableException(where + " is not invocable: " + spec.notInvocable.getOrElse("no reason recorded"))
    Validation.arguments(where, params, values)

  private val defaultsIndex: Int = spec.defaultsIndex

  def newInstanceWith(args: Arguments): T =
    if index < 0 then reject(ArgumentArrays.Empty)
    val values  = new Array[Any](checks.count)
    val omitted = ArgumentResolution.resolve(() => signature(owner, "<init>", params), params, args, values)
    if omitted == 0L then
      if checks.firstFailure(values) >= 0 then reject(values)
      metadata.construct(index, values).asInstanceOf[T]
    else
      if defaultsIndex < 0 then Validation.noDefaults(signature(owner, "<init>", params), spec.visibility)
      if checks.firstFailure(values, omitted) >= 0 then Validation.arguments(signature(owner, "<init>", params), params, values, omitted)
      metadata.constructWithDefaults(defaultsIndex, values, omitted).asInstanceOf[T]

  override def toString: String = signature(owner, "<init>", params)

private[runtime] final class MethodImpl[T](owner: ClassDescriptorImpl[T], spec: MethodSpec, metadata: ClassMetadata, classes: Array[Class[?]], ownerClass: Class[?])
    extends Method[T],
      AnnotationSupport,
      InheritingMember:

  val id: SymbolId                       = SymbolId(spec.id)
  def name: String                       = spec.name
  def declaringClass: ClassDescriptor[?] = owner
  /** A member flattened from an ancestor without descriptor is inherited; the class's own are not (7.4). */
  def isInherited: Boolean               = spec.inheritedFrom.isDefined
  def overrideRefs: Seq[String]          = spec.overrides
  def visibility: Visibility             = spec.visibility
  def returnType: Type                   = spec.returnType
  private val params                     = parametersOf(spec.clauses, metadata, classes, id, owner.registry, spec.overrides)
  def parameters: Seq[Parameter]         = params
  def parameterLists: Seq[ParameterList] = parameterListsOf(spec.clauses, params)
  val typeParameters: Seq[TypeParameter] = typeParametersOf(id, spec.typeParameters, metadata, owner.registry)
  def invocability: Invocability         = invocabilityOf(spec.index, spec.notInvocable)
  def modifiers: MethodModifiers         = spec.modifiers
  def overridden: Seq[Method[?]]         = spec.overrides.flatMap(ref => Inheritance.member(owner.registry, ref).toList).collect { case m: Method[?] => m }
  val declaredAnnotationImpls: Vector[AnnotationImpl] = AnnotationImpl.declared(spec.annotations, metadata, id, owner.registry)
  def declaredAnnotations: Seq[Annotation]           = declaredAnnotationImpls
  private val copies                                 = AnnotationImpl.copied(spec.copiedAnnotations, metadata, owner.registry)
  @volatile private var effective: Vector[Annotation] = null
  def annotations: Seq[Annotation] =
    val e = effective
    if e ne null then e
    else
      val assembled = Inheritance.ofMember(owner.registry, declaredAnnotationImpls, spec.overrides, copies)
      effective = assembled
      assembled
  def parameterAt(clause: Int, index: Int): Option[ParameterImpl] =
    var i = 0
    while i < params.length && !(params(i).clause == clause && params(i).position == index) do i += 1
    if i < params.length then Some(params(i)) else None

  private val index: Int = spec.index
  private val checks     = new ArgumentChecks(params)

  def invoke(target: T, args: Any*): Any =
    val values = ArgumentArrays.array(args)
    if (index < 0) || (target == null) || !ownerClass.isInstance(target) || (values.length != checks.count) || (checks.firstFailure(values) >= 0) then
      reject(target, values)
    metadata.invoke(index, target.asInstanceOf[AnyRef], values)

  /** The checks of `invoke` in the order of draft 0.7, with their messages; returns only if all of them pass. */
  private def reject(target: Any, values: Array[Any]): Unit =
    val where = signature(owner, spec.name, params)
    if index < 0 then throw new NotInvocableException(where + " is not invocable: " + spec.notInvocable.getOrElse("no reason recorded"))
    Validation.target(owner, where, target)
    Validation.arguments(where, params, values)

  private val defaultsIndex: Int = spec.defaultsIndex

  def invokeWith(target: T, args: Arguments): Any =
    if (index < 0) || (target == null) || !ownerClass.isInstance(target) then
      val where = signature(owner, spec.name, params)
      if index < 0 then throw new NotInvocableException(where + " is not invocable: " + spec.notInvocable.getOrElse("no reason recorded"))
      Validation.target(owner, where, target)
    val values  = new Array[Any](checks.count)
    val omitted = ArgumentResolution.resolve(() => signature(owner, spec.name, params), params, args, values)
    if omitted == 0L then
      if checks.firstFailure(values) >= 0 then reject(target, values)
      metadata.invoke(index, target.asInstanceOf[AnyRef], values)
    else
      if defaultsIndex < 0 then Validation.noDefaults(signature(owner, spec.name, params), spec.visibility)
      if checks.firstFailure(values, omitted) >= 0 then Validation.arguments(signature(owner, spec.name, params), params, values, omitted)
      metadata.invokeWithDefaults(defaultsIndex, target.asInstanceOf[AnyRef], values, omitted)

  override def toString: String = signature(owner, spec.name, params)

/** Inherited members (7.4, ADR-012; milestone 3b). A class's specification records its declared members and those it
  * flattened from ancestors without descriptor; the members of described base classes are taken from their descriptors,
  * in linearisation order, with types as seen from the class (the base type's arguments substituted for the base
  * class's type parameters). A base member is left out when a member already collected overrides it (by the recorded
  * override references), has its id (a member flattened into two described bases), or has its name (properties) or its
  * name and parameter types as seen from the class (methods). Private members of a base class are not inherited.
  */
private[runtime] object InheritedMembers:

  final class All[T](val properties: Vector[Property[T, ?]], val methods: Vector[Method[T]]):
    // The first property of a name wins, as `reverseIterator.toMap` gave before (loops rather than closures, RR-V8).
    val propertyByName: Map[String, Property[T, ?]] =
      val b = Map.newBuilder[String, Property[T, ?]]
      var i = properties.length - 1
      while i >= 0 do
        val p = properties(i)
        b += ((p.name, p))
        i -= 1
      b.result()

  /** Loops rather than collection operations with closures: the first read of a class with described bases runs this
    * once, in a cold JVM, where every closure's call site is linked on first use (1.1.0, RR-V8).
    */
  def assemble[T](c: ClassDescriptorImpl[T]): All[T] =
    val s      = c.state
    val bases  = s.baseTypes
    val dbs    = Vector.newBuilder[Type]
    val ds     = Vector.newBuilder[ClassDescriptorImpl[?]]
    var any    = false
    var k      = 1
    while k < bases.length do
      val bt     = bases(k)
      val symbol = bt.classSymbol
      if symbol.isDefined then
        c.registry.bySymbol(symbol.get) match
          case Some(d: ClassDescriptorImpl[?]) =>
            dbs += bt
            ds += d
            any = true
          case _ => ()
      k += 1
    if !any then new All(s.properties, s.methods)
    else
      val baseTypes   = dbs.result()
      val described   = ds.result()
      val hidden      = scala.collection.mutable.HashSet.empty[String]
      val names       = scala.collection.mutable.HashSet.empty[String]
      val signatures  = scala.collection.mutable.HashSet.empty[(String, Seq[Type])]
      def note(m: Member): Unit =
        hidden += m.id.value
        m match
          case i: InheritingMember => hidden ++= i.overrideRefs
          case _                   => ()
      val ownProps = s.properties
      var i        = 0
      while i < ownProps.length do
        val p = ownProps(i)
        note(p)
        names += p.name
        i += 1
      val ownMethods = s.methods
      i = 0
      while i < ownMethods.length do
        val m = ownMethods(i)
        note(m)
        signatures += ((m.name, parameterTypes(m.parameters)))
        i += 1
      val props = Vector.newBuilder[Property[T, ?]]
      val meths = Vector.newBuilder[Method[T]]
      props ++= ownProps
      meths ++= ownMethods
      var b = 0
      while b < described.length do
        val d    = described(b)
        val args = baseTypes(b).typeArguments
        val dps  = d.state.properties
        i = 0
        while i < dps.length do
          val p = dps(i).asInstanceOf[PropertyImpl[Any]]
          if p.visibility != Visibility.Private && !hidden(p.id.value) && !names(p.name) then
            note(p)
            names += p.name
            props += new InheritedProperty[T](c, p, seen(p.tpe, d, args))
          i += 1
        val dms = d.state.methods
        i = 0
        while i < dms.length do
          val m = dms(i).asInstanceOf[MethodImpl[Any]]
          val params =
            if args.isEmpty then m.parameters.toVector
            else
              val ps = m.parameters
              val pb = Vector.newBuilder[Parameter]
              var j  = 0
              while j < ps.length do
                val p = ps(j)
                pb += new InheritedParameter(p, seen(p.tpe, d, args))
                j += 1
              pb.result()
          val key = (m.name, parameterTypes(params))
          if m.visibility != Visibility.Private && !hidden(m.id.value) && !signatures(key) then
            note(m)
            signatures += key
            meths += new InheritedMethod[T](c, m, params, seen(m.returnType, d, args))
          i += 1
        b += 1
      new All(props.result(), meths.result())

  /** `t` as seen from a class whose base type of `d` has the arguments `args`. */
  private def seen(t: Type, d: ClassDescriptorImpl[?], args: Seq[Type]): Type = if args.isEmpty then t else t.substitute(d.id, args)

  /** The types of `ps`, for the signature a method is compared by. */
  private def parameterTypes(ps: Seq[Parameter]): Vector[Type] =
    val b = Vector.newBuilder[Type]
    var i = 0
    while i < ps.length do
      b += ps(i).tpe
      i += 1
    b.result()

  /** The target check of an inherited member: an instance of the class asked, with its message. */
  def target(owner: ClassDescriptorImpl[?], where: => String, target: Any): Unit =
    if (target == null) || !owner.runtimeClass.isInstance(target) then Validation.target(owner, where, target)

  /** Fields (phase 1b): the class's own and flattened ones, then the non-private fields of the described base classes in
    * linearisation order with their types as seen from the class. A field is storage, so an overriding `val` does not
    * hide the field of the one it overrides; a field reached along two paths (flattened into two described bases) is
    * listed once, by its id.
    */
  def fields[T](c: ClassDescriptorImpl[T]): Vector[Field[T, ?]] =
    val own   = c.declaredFields
    val bases = c.state.baseTypes
    var b: scala.collection.mutable.ReusableBuilder[Field[T, ?], Vector[Field[T, ?]]] = null
    var seen: java.util.HashSet[String] = null
    var k = 1
    while k < bases.length do
      val bt = bases(k)
      val symbol = bt.classSymbol
      if symbol.isDefined then
        c.registry.bySymbol(symbol.get) match
          case Some(d: ClassDescriptorImpl[?]) =>
            if b eq null then
              b = Vector.newBuilder[Field[T, ?]]
              b ++= own
              seen = new java.util.HashSet[String]()
              var i = 0
              while i < own.length do
                seen.add(own(i).id.value)
                i += 1
            val args  = bt.typeArguments
            val there = d.declaredFields
            var i     = 0
            while i < there.length do
              val f = there(i).asInstanceOf[FieldImpl[Any]]
              if f.visibility != Visibility.Private && seen.add(f.id.value) then
                b += new InheritedField[T](f, if args.isEmpty then f.tpe else f.tpe.substitute(d.id, args))
              i += 1
          case _ => ()
      k += 1
    if b eq null then own else b.result()

/** The declared storage behind a property (7.3; phase 1b). Its identity, visibility and type are the property's; its
  * annotations are the property's occurrences that the specification places on the field.
  */
private[runtime] final class FieldImpl[T](owner: ClassDescriptorImpl[T], property: PropertyImpl[T], spec: FieldSpec)
    extends Field[T, Any],
      AnnotationSupport:
  def id: SymbolId                       = property.id
  def name: String                       = property.name
  def declaringClass: ClassDescriptor[?] = owner
  def isInherited: Boolean               = property.isInherited
  def visibility: Visibility             = property.visibility
  def tpe: Type                          = property.tpe
  def isMutable: Boolean                 = property.kind == PropertyKind.Var || (property.kind == PropertyKind.JavaField && property.isWritable)
  def isLazy: Boolean                    = property.kind == PropertyKind.LazyVal
  def isStatic: Boolean                  = spec.isStatic
  val declaredAnnotations: Seq[Annotation] =
    val positions = spec.annotations
    if positions.isEmpty then Vector.empty
    else
      val b = Vector.newBuilder[Annotation]
      var i = 0
      while i < positions.length do
        b += property.declaredAnnotationImpls(positions(i))
        i += 1
      b.result()
  /** Fields have no override relation: the effective view is the declared one (8.7). */
  def annotations: Seq[Annotation] = declaredAnnotations
  override def toString: String    = s"field ${owner.fullName}.$name: ${tpe.show}"

/** A field of a described base class as seen from a subclass: its type with the base type's arguments. */
private[runtime] final class InheritedField[T](base: FieldImpl[Any], val tpe: Type) extends Field[T, Any], AnnotationSupport:
  def id: SymbolId                         = base.id
  def name: String                         = base.name
  def declaringClass: ClassDescriptor[?]   = base.declaringClass
  def isInherited: Boolean                 = true
  def visibility: Visibility               = base.visibility
  def isMutable: Boolean                   = base.isMutable
  def isLazy: Boolean                      = base.isLazy
  def isStatic: Boolean                    = base.isStatic
  def declaredAnnotations: Seq[Annotation] = base.declaredAnnotations
  def annotations: Seq[Annotation]         = base.annotations
  override def toString: String            = s"field ${base.declaringClass.fullName}.$name: ${tpe.show} (inherited)"

/** A property of a described base class as seen from a subclass: its type with the base type's arguments; access, checks
  * and annotations are the base property's.
  */
private[runtime] final class InheritedProperty[T](owner: ClassDescriptorImpl[T], base: PropertyImpl[Any], val tpe: Type)
    extends Property[T, Any],
      AnnotationSupport:
  def id: SymbolId                         = base.id
  def name: String                         = base.name
  def declaringClass: ClassDescriptor[?]   = base.declaringClass
  def isInherited: Boolean                 = true
  def visibility: Visibility               = base.visibility
  def runtimeClass: Class[?]               = base.runtimeClass
  def kind: PropertyKind                   = base.kind
  def isWritable: Boolean                  = base.isWritable
  def isReadable: Boolean                  = base.isReadable
  def isUpdatable: Boolean                 = base.isUpdatable
  def declaredAnnotations: Seq[Annotation] = base.declaredAnnotations
  def annotations: Seq[Annotation]         = base.annotations
  def constructorParameter: Option[Parameter] = base.constructorParameter
  private def where: String                = s"property ${owner.fullName}.$name"

  /** Checked against the type as seen from the subclass (`A` of `Box[A]` is `Int` in `IntBox`). */
  def typed[W](using token: TypeToken[W]): Option[Property[T, W]] =
    if token.tpe == tpe then Some(this.asInstanceOf[Property[T, W]]) else None

  def get(target: T): Any =
    InheritedMembers.target(owner, where, target)
    base.get(target)
  def set(target: T, value: Any): Unit = setAny(target, value)
  def setAny(target: T, value: Any): Unit =
    InheritedMembers.target(owner, where, target)
    base.setAny(target, value)
  def updated(target: T, value: Any): T = updatedAny(target, value)
  def updatedAny(target: T, value: Any): T =
    InheritedMembers.target(owner, where, target)
    base.updatedAny(target, value).asInstanceOf[T]

  override def toString: String = s"$where: ${tpe.show} (inherited from ${base.declaringClass.fullName})"

/** A parameter of an inherited method, with its type as seen from the subclass. */
private[runtime] final class InheritedParameter(base: Parameter, val tpe: Type) extends Parameter, AnnotationSupport:
  def name: String                         = base.name
  def index: Int                           = base.index
  def runtimeClass: Class[?]               = base.runtimeClass
  def hasDefault: Boolean                  = base.hasDefault
  def isByName: Boolean                    = base.isByName
  def isRepeated: Boolean                  = base.isRepeated
  def declaredAnnotations: Seq[Annotation] = base.declaredAnnotations
  def annotations: Seq[Annotation]         = base.annotations
  override def toString: String            = s"$name: ${tpe.show}"

/** A method of a described base class as seen from a subclass, as [[InheritedProperty]]. */
private[runtime] final class InheritedMethod[T](owner: ClassDescriptorImpl[T], base: MethodImpl[Any], params: Vector[Parameter], val returnType: Type)
    extends Method[T],
      AnnotationSupport:
  def id: SymbolId                         = base.id
  def name: String                         = base.name
  def declaringClass: ClassDescriptor[?]   = base.declaringClass
  def isInherited: Boolean                 = true
  def visibility: Visibility               = base.visibility
  def parameters: Seq[Parameter]           = params
  def parameterLists: Seq[ParameterList]   = base.parameterLists.map(l => new ParameterList(l.kind, l.parameters.map(p => params(p.index))))
  def typeParameters: Seq[TypeParameter]   = base.typeParameters
  def invocability: Invocability           = base.invocability
  def modifiers: MethodModifiers           = base.modifiers
  def overridden: Seq[Method[?]]           = base.overridden
  def declaredAnnotations: Seq[Annotation] = base.declaredAnnotations
  def annotations: Seq[Annotation]         = base.annotations
  private def where: String                = s"${owner.fullName}.$name"

  def invoke(target: T, args: Any*): Any =
    InheritedMembers.target(owner, where, target)
    base.invoke(target, args*)
  def invokeWith(target: T, args: Arguments): Any =
    InheritedMembers.target(owner, where, target)
    base.invokeWith(target, args)

  override def toString: String =
    s"$where${params.map(_.toString).mkString("(", ", ", ")")} (inherited from ${base.declaringClass.fullName})"

/** Argument validation before dispatch (10.3, ADR-014). The members decide with their precomputed checks and call these
  * methods only when a check fails: they repeat the checks of draft 0.7 in its order and throw its exceptions with its
  * messages, which are built here and nowhere on the successful path.
  */
private[runtime] object Validation:

  def target(owner: ClassDescriptorImpl[?], where: String, target: Any): Unit =
    if target == null then throw new ArgumentTypeException(s"$where: target is null")
    if !owner.runtimeClass.isInstance(target) then
      throw new ArgumentTypeException(s"$where: target must be a ${owner.fullName}, got ${className(target)}")

  /** Checks count and run-time classes, in order, and throws for the first that fails. */
  def arguments(where: String, parameters: Vector[ParameterImpl], args: Array[Any]): Unit =
    if args.length != parameters.length then
      throw new ArgumentCountException(s"$where: expected ${parameters.length} argument(s), got ${args.length}")
    var i = 0
    while i < parameters.length do
      val p = parameters(i)
      value(where, s"parameter '${p.name}'", p.runtimeClass, args(i), p.rejectsNull)
      i += 1

  /** As above, for the parameters whose bit is not set in `omitted`. */
  def arguments(where: String, parameters: Vector[ParameterImpl], args: Array[Any], omitted: Long): Unit =
    var i = 0
    while i < parameters.length do
      if (omitted & (1L << i)) == 0L then
        val p = parameters(i)
        value(where, s"parameter '${p.name}'", p.runtimeClass, args(i), p.rejectsNull)
      i += 1

  /** An argument was omitted, but the generated metadata has no `…WithDefaults` case for the executable. */
  def noDefaults(where: String, visibility: Visibility): Nothing =
    val why =
      if visibility != Visibility.Public then "defaults of a private or protected member are not filled (the class author's accessor has no entry point for them, ADR-027)"
      else "the generated metadata has no entry point for its defaults (a module generated before defaults were supported, or a default getter the generator could not call; see the build's R109 diagnostic)"
    throw new NotInvocableException(s"$where: omitted arguments cannot take their defaults: $why")

  /** `null` is accepted for reference types only, not for primitives and value classes (`valueClass`, phase 6); no
  * numeric widening (an `Int` is not a `Long`).
  */
  def value(where: String, what: String, cls: Class[?], v: Any, valueClass: Boolean = false): Unit =
    if v == null then
      if Primitives.isPrimitive(cls) then throw new ArgumentTypeException(s"$where: $what of type ${cls.getName} does not accept null")
      if valueClass then throw new ArgumentTypeException(s"$where: $what of value class ${cls.getName} does not accept null")
    else if !Primitives.boxed(cls).isInstance(v) then
      throw new ArgumentTypeException(s"$where: $what expects ${cls.getName}, got ${className(v)}")

  private def className(v: Any): String = v.asInstanceOf[AnyRef].getClass.getName

/** Primitive classes and their boxes, compared by class literal. */
private[runtime] object Primitives:

  def boxed(c: Class[?]): Class[?] =
    if c eq classOf[Int] then classOf[java.lang.Integer]
    else if c eq classOf[Long] then classOf[java.lang.Long]
    else if c eq classOf[Boolean] then classOf[java.lang.Boolean]
    else if c eq classOf[Double] then classOf[java.lang.Double]
    else if c eq classOf[Float] then classOf[java.lang.Float]
    else if c eq classOf[Short] then classOf[java.lang.Short]
    else if c eq classOf[Byte] then classOf[java.lang.Byte]
    else if c eq classOf[Char] then classOf[java.lang.Character]
    else if c eq classOf[Unit] then classOf[scala.runtime.BoxedUnit]
    else c

  def isPrimitive(c: Class[?]): Boolean = boxed(c) ne c
