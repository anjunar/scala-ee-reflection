package anjunar.reflection.runtime

import anjunar.reflection.*
import anjunar.reflection.spi.*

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
    val annotations: Vector[Annotation],
    val constructors: Vector[Constructor[T]],
    val properties: Vector[Property[T, ?]],
    val methods: Vector[Method[T]]
):
  val propertyByName: Map[String, Property[T, ?]] = properties.iterator.map(p => p.name -> p).toMap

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
      val source   = "module '" + slot.module.id + "', slot " + slot.local + " (" + slot.entry.id + ")"
      val spec     = SpecCodec.decodeClass(metadata.encoded, registry.types, classes.length, source)
      if spec.id != slot.entry.id then
        throw new MetadataAbiException(
          s"Metadata module '${slot.module.id}', slot ${slot.local}: index names ${slot.entry.id}, metadata class describes ${spec.id}"
        )
      loaded = build(metadata, spec, classes)
    loaded
  }

  private def build(metadata: ClassMetadata, spec: ClassSpec, classes: Array[Class[?]]): Loaded[T] =
    val types   = registry.types
    val tparams = Vector.tabulate(spec.typeParameters.length)(i => new TypeParameterImpl(id, i, spec.typeParameters(i)))
    val self =
      if kind == ClassKind.Object then types.singleton(id.value)
      else if tparams.isEmpty then types.cls(id.value)
      else types.applied(types.cls(id.value), tparams.map(_.ref)*)
    new Loaded[T](
      metadata,
      spec,
      classes(spec.runtimeClass),
      tparams,
      self,
      spec.parents.toVector,
      spec.baseTypes.toVector,
      spec.annotations.iterator.map(a => new AnnotationImpl(a, metadata)).toVector,
      spec.constructors.iterator.map(c => new ConstructorImpl[T](this, c, metadata, classes)).toVector,
      spec.properties.iterator.map(p => new PropertyImpl[T](this, p, metadata, classes, classes(spec.runtimeClass))).toVector,
      spec.methods.iterator.map(m => new MethodImpl[T](this, m, metadata, classes, classes(spec.runtimeClass))).toVector
    )

  final val id: SymbolId           = SymbolId(slot.entry.id)
  final def name: String           = id.simpleName
  final def fullName: String       = slot.entry.fullName
  final def binaryName: String     = slot.entry.binaryName
  final def packageName: String    = id.packageName
  final def kind: ClassKind        = slot.entry.kind
  final def runtimeClass: Class[T] = state.runtimeClass.asInstanceOf[Class[T]]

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

private[runtime] final class AnnotationImpl(spec: AnnotationSpec, metadata: ClassMetadata) extends Annotation:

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

private[runtime] final class ParameterImpl(spec: ParameterSpec, val index: Int, val runtimeClass: Class[?], metadata: ClassMetadata)
    extends Parameter,
      AnnotationSupport:
  def name: String                 = spec.name
  def tpe: Type                    = spec.tpe
  val annotations: Seq[Annotation] = spec.annotations.iterator.map(a => new AnnotationImpl(a, metadata)).toVector
  override def toString: String    = s"$name: ${tpe.show}"

/** The parameters of a constructor or method, flattened over its clauses, with their run-time classes resolved. */
private def parametersOf(specs: Seq[ParameterSpec], metadata: ClassMetadata, classes: Array[Class[?]]): Vector[ParameterImpl] =
  val b = Vector.newBuilder[ParameterImpl]
  var i = 0
  specs.foreach { p =>
    b += new ParameterImpl(p, i, classes(p.runtimeClass), metadata)
    i += 1
  }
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
  * `primitive` rejects `null`.
  */
private[runtime] final class ValueCheck(declared: Class[?]):
  val primitive: Boolean = Primitives.isPrimitive(declared)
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
      a(i) = Primitives.isPrimitive(parameters(i).runtimeClass)
      i += 1
    a

  /** The position of the first argument that fails its check, `-1` if every argument passes. `args.length == count`. */
  def firstFailure(args: Array[Any]): Int =
    var i = 0
    while i < count do
      val v = args(i)
      if v == null then
        if primitive(i) then return i
      else
        val c = classes(i)
        if (c ne null) && !c.isInstance(v) then return i
      i += 1
    -1

/** Arguments as the dispatch methods take them (docs/phase1/spi-finalisation.md, milestone 5). */
private[runtime] object Arguments:

  /** Shared by every call without arguments: generated code and the dynamic backend only read the array. */
  val Empty: Array[Any] = new Array[Any](0)

  /** The array passed to the dispatcher. A call site `m.invoke(t, a, b)` passes its arguments as an immutable
    * `ArraySeq` over a fresh array: that array is passed on as it is, after validation, and nobody writes it (generated
    * code and the dynamic backend only read it). Any other sequence (`list*`, `vector*`; varargs are immutable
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
      AnnotationSupport:

  val id: SymbolId                       = SymbolId(spec.id)
  def name: String                       = spec.name
  def declaringClass: ClassDescriptor[?] = owner
  def tpe: Type                          = spec.tpe
  val runtimeClass: Class[?]             = classes(spec.runtimeClass)
  def kind: PropertyKind                 = spec.kind
  def isWritable: Boolean                = spec.setter >= 0
  val annotations: Seq[Annotation]       = spec.annotations.iterator.map(a => new AnnotationImpl(a, metadata)).toVector

  private val getter: Int   = spec.getter
  private val setter: Int   = spec.setter
  private val check         = ValueCheck(runtimeClass)
  private def where: String = s"property ${owner.fullName}.${spec.name}"

  def get(target: T): Any =
    if (target == null) || !ownerClass.isInstance(target) then Validation.target(owner, where, target)
    metadata.get(getter, target.asInstanceOf[AnyRef])

  def set(target: T, value: Any): Unit = setAny(target, value)

  def setAny(target: T, value: Any): Unit =
    if (setter < 0) || (target == null) || !ownerClass.isInstance(target) || !check.accepts(value) then rejectSet(target, value)
    metadata.set(setter, target.asInstanceOf[AnyRef], value)

  /** The checks of `setAny` in the order of draft 0.7, with their messages; returns only if all of them pass. */
  private def rejectSet(target: Any, value: Any): Unit =
    if setter < 0 then throw new ReadOnlyPropertyException(s"$where is read-only")
    Validation.target(owner, where, target)
    Validation.value(where, "value", runtimeClass, value)

  override def toString: String = s"$where: ${tpe.show}"

private[runtime] final class ConstructorImpl[T](owner: ClassDescriptorImpl[T], spec: ConstructorSpec, metadata: ClassMetadata, classes: Array[Class[?]])
    extends Constructor[T],
      AnnotationSupport:

  val id: SymbolId                       = SymbolId(spec.id)
  def name: String                       = "<init>"
  def declaringClass: ClassDescriptor[?] = owner
  def isPrimary: Boolean                 = spec.primary
  private val params                     = parametersOf(spec.parameters, metadata, classes)
  def parameters: Seq[Parameter]         = params
  val annotations: Seq[Annotation]       = spec.annotations.iterator.map(a => new AnnotationImpl(a, metadata)).toVector

  private val index: Int = spec.index
  private val checks     = new ArgumentChecks(params)

  def newInstance(args: Any*): T =
    val values = Arguments.array(args)
    if (index < 0) || (values.length != checks.count) || (checks.firstFailure(values) >= 0) then reject(values)
    metadata.construct(index, values).asInstanceOf[T]

  /** The checks of `newInstance` in the order of draft 0.7, with their messages; returns only if all of them pass. */
  private def reject(values: Array[Any]): Unit =
    val where = signature(owner, "<init>", params)
    if index < 0 then throw new NotInvocableException(where + " is not invocable: " + spec.notInvocable.getOrElse("no reason recorded"))
    Validation.arguments(where, params, values)

  override def toString: String = signature(owner, "<init>", params)

private[runtime] final class MethodImpl[T](owner: ClassDescriptorImpl[T], spec: MethodSpec, metadata: ClassMetadata, classes: Array[Class[?]], ownerClass: Class[?])
    extends Method[T],
      AnnotationSupport:

  val id: SymbolId                       = SymbolId(spec.id)
  def name: String                       = spec.name
  def declaringClass: ClassDescriptor[?] = owner
  def returnType: Type                   = spec.returnType
  private val params                     = parametersOf(spec.parameters, metadata, classes)
  def parameters: Seq[Parameter]         = params
  val annotations: Seq[Annotation]       = spec.annotations.iterator.map(a => new AnnotationImpl(a, metadata)).toVector

  private val index: Int = spec.index
  private val checks     = new ArgumentChecks(params)

  def invoke(target: T, args: Any*): Any =
    val values = Arguments.array(args)
    if (index < 0) || (target == null) || !ownerClass.isInstance(target) || (values.length != checks.count) || (checks.firstFailure(values) >= 0) then
      reject(target, values)
    metadata.invoke(index, target.asInstanceOf[AnyRef], values)

  /** The checks of `invoke` in the order of draft 0.7, with their messages; returns only if all of them pass. */
  private def reject(target: Any, values: Array[Any]): Unit =
    val where = signature(owner, spec.name, params)
    if index < 0 then throw new NotInvocableException(where + " is not invocable: " + spec.notInvocable.getOrElse("no reason recorded"))
    Validation.target(owner, where, target)
    Validation.arguments(where, params, values)

  override def toString: String = signature(owner, spec.name, params)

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
      value(where, s"parameter '${p.name}'", p.runtimeClass, args(i))
      i += 1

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
