package anjunar.reflection.runtime

import anjunar.reflection.*
import anjunar.reflection.spi.*

/** Everything a descriptor learns from its metadata class, built once on first member access. */
private[runtime] final class Loaded[T](
    val metadata: ClassMetadata[Any],
    val spec: ClassSpec,
    val typeParameters: Vector[TypeParameter],
    val tpe: Type,
    val superTypes: Vector[Type],
    val baseTypes: Vector[Type],
    val annotations: Vector[Annotation],
    val constructors: Vector[Constructor[T]],
    val properties: Vector[Property[T, ?]],
    val methods: Vector[Method[T]]
):
  val propertyByName: Map[String, Property[T, ?]] = properties.iterator.map(p => p.name -> p).toMap

/** Descriptor of a class or trait. Identity, names and kind come from the module index; members are loaded from the
  * metadata class on first use (double-checked, no `lazy val`).
  */
private[runtime] class ClassDescriptorImpl[T](val registry: Registry, val slot: Slot) extends ClassDescriptor[T], AnnotationSupport:

  @volatile private var loaded: Loaded[T] = null

  protected[runtime] final def state: Loaded[T] =
    val s = loaded
    if s ne null then s else load()

  private def load(): Loaded[T] = this.synchronized {
    if loaded eq null then
      val metadata = slot.module.load(slot.local).asInstanceOf[ClassMetadata[Any]]
      val spec     = metadata.spec(registry.types)
      if spec.id != slot.entry.id then
        throw new MetadataAbiException(
          s"Metadata module '${slot.module.id}', slot ${slot.local}: index names ${slot.entry.id}, metadata class describes ${spec.id}"
        )
      loaded = build(metadata, spec)
    loaded
  }

  private def build(metadata: ClassMetadata[Any], spec: ClassSpec): Loaded[T] =
    val types   = registry.types
    val tparams = Vector.tabulate(spec.typeParameters.length)(i => new TypeParameterImpl(id, i, spec.typeParameters(i)))
    val self =
      if kind == ClassKind.Object then types.singleton(id.value)
      else if tparams.isEmpty then types.cls(id.value)
      else types.applied(types.cls(id.value), tparams.map(_.ref)*)
    new Loaded[T](
      metadata,
      spec,
      tparams,
      self,
      Arrays.vector(spec.parents),
      Arrays.vector(spec.baseTypes),
      Arrays.map(spec.annotations)(a => new AnnotationImpl(a, metadata)),
      Arrays.map(spec.constructors)(c => new ConstructorImpl[T](this, c, metadata)),
      Arrays.map(spec.properties)(p => new PropertyImpl[T](this, p, metadata)),
      Arrays.map(spec.methods)(m => new MethodImpl[T](this, m, metadata))
    )

  final val id: SymbolId           = SymbolId(slot.entry.id)
  final def name: String           = id.simpleName
  final def fullName: String       = slot.entry.fullName
  final def binaryName: String     = slot.entry.binaryName
  final def packageName: String    = id.packageName
  final def kind: ClassKind        = slot.entry.kind
  final def runtimeClass: Class[T] = state.spec.runtimeClass.asInstanceOf[Class[T]]

  final def annotations: Seq[Annotation]       = state.annotations
  final def typeParameters: Seq[TypeParameter] = state.typeParameters
  final def tpe: Type                          = state.tpe
  final def superTypes: Seq[Type]              = state.superTypes
  final def baseTypes: Seq[Type]               = state.baseTypes

  final def typeArgumentsOf[B](using token: TypeToken[B]): Option[Seq[Type]] =
    token.tpe.classSymbol.flatMap(symbol => state.baseTypes.find(_.classSymbol.contains(symbol)).map(_.typeArguments))

  final def isSubclassOf(other: ClassDescriptor[?]): Boolean = state.baseTypes.exists(_.classSymbol.contains(other.id))

  final def constructors: Seq[Constructor[T]]         = state.constructors
  final def primaryConstructor: Option[Constructor[T]] = state.constructors.find(_.isPrimary)
  final def properties: Seq[Property[T, ?]]            = state.properties
  final def property(name: String): Option[Property[T, ?]] = state.propertyByName.get(name)
  final def methods: Seq[Method[T]]                    = state.methods
  final def methodsNamed(name: String): Seq[Method[T]] = state.methods.filter(_.name == name)

  final def method(name: String, parameterTypes: Type*): Option[Method[T]] =
    state.methods.find(m => m.name == name && m.parameters.map(_.tpe) == parameterTypes)

  final def isInstance(value: Any): Boolean = value != null && runtimeClass.isInstance(value)

  override def toString: String = s"ClassDescriptor($fullName)"

private[runtime] final class ObjectDescriptorImpl[T](registry: Registry, slot: Slot)
    extends ClassDescriptorImpl[T](registry, slot),
      ObjectDescriptor[T]:
  def instance: T = state.metadata.instance.asInstanceOf[T]

private[runtime] final class TypeParameterImpl(owner: SymbolId, val index: Int, spec: TypeParameterSpec) extends TypeParameter:
  def name: String       = spec.name
  def variance: Variance = spec.variance
  def lowerBound: Type   = spec.lowerBound
  def upperBound: Type   = spec.upperBound
  val ref: Type.Param    = Type.Param(owner, index)

private[runtime] final class AnnotationImpl(spec: AnnotationSpec, metadata: ClassMetadata[Any]) extends Annotation:

  val annotationType: SymbolId = SymbolId(spec.annotationType)

  val values: Map[String, AnnotationValue] =
    var m = Map.empty[String, AnnotationValue]
    var i = 0
    while i < spec.names.length do
      m = m.updated(spec.names(i), spec.values(i))
      i += 1
    m

  def isExplicit(name: String): Boolean = values.contains(name)

  def instance: Option[Any] = if spec.instance < 0 then None else Some(metadata.annotationInstance(spec.instance))

  override def toString: String = s"@${annotationType.simpleName}(${values.map((k, v) => s"$k = $v").mkString(", ")})"

private[runtime] trait AnnotationSupport extends AnnotatedElement:

  private def matching(token: TypeToken[?]): Seq[Annotation] = token.tpe.classSymbol match
    case Some(symbol) => annotations.filter(_.annotationType == symbol)
    case None         => Vector.empty

  private def instanceOf(a: Annotation): Any = a.instance.getOrElse(
    throw new AnnotationInstanceUnavailable(s"No typed instance was generated for @${a.annotationType.value} on $this")
  )

  final def annotation[A](using token: TypeToken[A]): Option[A] =
    matching(token).headOption.map(a => instanceOf(a).asInstanceOf[A])

  final def annotationsOf[A](using token: TypeToken[A]): Seq[A] = matching(token).map(a => instanceOf(a).asInstanceOf[A])

  final def findAnnotation[A](using token: TypeToken[A]): Option[Annotation] = matching(token).headOption

  final def isAnnotated[A](using token: TypeToken[A]): Boolean = matching(token).nonEmpty

private[runtime] final class ParameterImpl(spec: ParameterSpec, val index: Int, metadata: ClassMetadata[Any]) extends Parameter, AnnotationSupport:
  def name: String                   = spec.name
  def tpe: Type                      = spec.tpe
  def runtimeClass: Class[?]         = spec.runtimeClass
  val annotations: Seq[Annotation]   = Arrays.map(spec.annotations)(a => new AnnotationImpl(a, metadata))
  override def toString: String      = s"$name: ${tpe.show}"

/** `Owner.name(p1: T1, p2: T2)`, for messages. */
private def signature(owner: ClassDescriptor[?], name: String, parameters: Array[ParameterSpec]): String =
  val b = new StringBuilder(owner.fullName).append('.').append(name).append('(')
  var i = 0
  while i < parameters.length do
    if i > 0 then b.append(", ")
    b.append(parameters(i).name).append(": ").append(parameters(i).tpe.show)
    i += 1
  b.append(')').toString

private[runtime] final class PropertyImpl[T](owner: ClassDescriptorImpl[T], spec: PropertySpec, metadata: ClassMetadata[Any])
    extends Property[T, Any],
      AnnotationSupport:

  val id: SymbolId                       = SymbolId(spec.id)
  def name: String                       = spec.name
  def declaringClass: ClassDescriptor[?] = owner
  def tpe: Type                          = spec.tpe
  def runtimeClass: Class[?]             = spec.runtimeClass
  def kind: PropertyKind                 = spec.kind
  def isWritable: Boolean                = spec.setter >= 0
  val annotations: Seq[Annotation]       = Arrays.map(spec.annotations)(a => new AnnotationImpl(a, metadata))

  private def where = s"property ${owner.fullName}.${spec.name}"

  def get(target: T): Any =
    Validation.target(owner, where, target)
    metadata.get(spec.getter, target)

  def set(target: T, value: Any): Unit = setAny(target, value)

  def setAny(target: T, value: Any): Unit =
    if spec.setter < 0 then throw new ReadOnlyPropertyException(s"$where is read-only")
    Validation.target(owner, where, target)
    Validation.value(where, "value", spec.runtimeClass, value)
    metadata.set(spec.setter, target, value)

  override def toString: String = s"$where: ${tpe.show}"

private[runtime] final class ConstructorImpl[T](owner: ClassDescriptorImpl[T], spec: ConstructorSpec, metadata: ClassMetadata[Any])
    extends Constructor[T],
      AnnotationSupport:

  val id: SymbolId                       = SymbolId(spec.id)
  def name: String                       = "<init>"
  def declaringClass: ClassDescriptor[?] = owner
  def isPrimary: Boolean                 = spec.primary
  val parameters: Seq[Parameter]         = Vector.tabulate(spec.parameters.length)(i => new ParameterImpl(spec.parameters(i), i, metadata))
  val annotations: Seq[Annotation]       = Arrays.map(spec.annotations)(a => new AnnotationImpl(a, metadata))

  def newInstance(args: Any*): T =
    if spec.index < 0 then throw new NotInvocableException(signature(owner, "<init>", spec.parameters) + " is not invocable (see the build diagnostics)")
    val values = Validation.arguments(signature(owner, "<init>", spec.parameters), spec.parameters, args)
    metadata.construct(spec.index, values).asInstanceOf[T]

  override def toString: String = signature(owner, "<init>", spec.parameters)

private[runtime] final class MethodImpl[T](owner: ClassDescriptorImpl[T], spec: MethodSpec, metadata: ClassMetadata[Any])
    extends Method[T],
      AnnotationSupport:

  val id: SymbolId                       = SymbolId(spec.id)
  def name: String                       = spec.name
  def declaringClass: ClassDescriptor[?] = owner
  def returnType: Type                   = spec.returnType
  val parameters: Seq[Parameter]         = Vector.tabulate(spec.parameters.length)(i => new ParameterImpl(spec.parameters(i), i, metadata))
  val annotations: Seq[Annotation]       = Arrays.map(spec.annotations)(a => new AnnotationImpl(a, metadata))

  def invoke(target: T, args: Any*): Any =
    val where = signature(owner, spec.name, spec.parameters)
    if spec.index < 0 then throw new NotInvocableException(where + " is not invocable (see the build diagnostics)")
    Validation.target(owner, where, target)
    metadata.invoke(spec.index, target, Validation.arguments(where, spec.parameters, args))

  override def toString: String = signature(owner, spec.name, spec.parameters)

/** Argument validation before dispatch (10.3, ADR-014). */
private[runtime] object Validation:

  def target(owner: ClassDescriptorImpl[?], where: String, target: Any): Unit =
    if target == null then throw new ArgumentTypeException(s"$where: target is null")
    if !owner.runtimeClass.isInstance(target) then
      throw new ArgumentTypeException(s"$where: target must be a ${owner.fullName}, got ${className(target)}")

  /** Checks count and run-time classes and copies the arguments into the array passed to generated code. */
  def arguments(where: String, parameters: Array[ParameterSpec], args: Seq[Any]): Array[Any] =
    if args.length != parameters.length then
      throw new ArgumentCountException(s"$where: expected ${parameters.length} argument(s), got ${args.length}")
    val values = new Array[Any](parameters.length)
    var i      = 0
    while i < parameters.length do
      val p = parameters(i)
      value(where, s"parameter '${p.name}'", p.runtimeClass, args(i))
      values(i) = args(i)
      i += 1
    values

  /** `null` is accepted for reference types only; no numeric widening (an `Int` is not a `Long`). */
  def value(where: String, what: String, cls: Class[?], v: Any): Unit =
    if v == null then
      if Primitives.isPrimitive(cls) then throw new ArgumentTypeException(s"$where: $what of type ${cls.getName} does not accept null")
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

/** Array helpers that need no `ClassTag` (13.1 rule 3). */
private[runtime] object Arrays:

  def vector[A <: AnyRef](array: Array[A]): Vector[A] =
    val b = Vector.newBuilder[A]
    var i = 0
    while i < array.length do
      b += array(i)
      i += 1
    b.result()

  def map[A <: AnyRef, B](array: Array[A])(f: A => B): Vector[B] =
    val b = Vector.newBuilder[B]
    var i = 0
    while i < array.length do
      b += f(array(i))
      i += 1
    b.result()
