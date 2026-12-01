package anjunar.reflection.dynamic

import java.lang.reflect.{Constructor as JConstructor, Field, InvocationTargetException, Method as JMethod}
import java.nio.charset.StandardCharsets.US_ASCII
import java.util.concurrent.atomic.AtomicReferenceArray

import anjunar.reflection.{MetadataAbiException, NotInvocableException, RegistryConflictException}
import anjunar.reflection.spi.{Abi, ClassMetadata, MetadataModule, MetadataModuleSource}

/** Names of the resources the dynamic backend reads (AP0-R prototype, docs/ap0r/prototype.md). */
object Resources:

  /** One per module JAR (or class directory): the ids of the modules it contains, one per line. Every JAR uses this
    * name, so `ClassLoader.getResources` finds them all; the backend's own JAR registers the name for native images.
    */
  final val Modules = "META-INF/scala-ee-reflection/modules"

  /** The encoded ABI 2 module index of module `id`. */
  def index(id: String): String = "META-INF/scala-ee-reflection/" + id + "/index"

  /** The ABI 2 specification of slot `slot` of module `id`, followed by its JVM binding (`anjunar-jvm 1`). */
  def slot(id: String, slot: Int): String = "META-INF/scala-ee-reflection/" + id + "/" + slot

  /** Reads a resource as ASCII text, or fails naming it. */
  def read(loader: ClassLoader, name: String): String =
    val in = loader.getResourceAsStream(name)
    if in == null then throw new MetadataAbiException("Resource " + name + " of the dynamic reflection backend is missing")
    try new String(in.readAllBytes(), US_ASCII)
    finally in.close()

/** The dynamic backend's entry point, registered in `META-INF/services/anjunar.reflection.spi.MetadataModuleSource`.
  *
  * Discovery reads the resources named [[Resources.Modules]] through `ClassLoader.getResources` (no class-path
  * scanning), sorts the module ids and refuses an id found twice. It loads no metadata and no application class.
  */
final class DynamicModuleSource extends MetadataModuleSource:

  def modules: Array[MetadataModule] =
    val context = Thread.currentThread.getContextClassLoader
    val loader  = if context != null then context else classOf[DynamicModuleSource].getClassLoader
    val ids     = scala.collection.mutable.ArrayBuffer.empty[String]
    val urls    = loader.getResources(Resources.Modules)
    while urls.hasMoreElements do
      val url = urls.nextElement()
      val in  = url.openStream()
      val text =
        try new String(in.readAllBytes(), US_ASCII)
        finally in.close()
      text.split('\n').iterator.map(_.trim).filter(l => l.nonEmpty && !l.startsWith("#")).foreach(ids += _)
    val sorted = ids.sorted
    var i      = 1
    while i < sorted.size do
      if sorted(i) == sorted(i - 1) then
        throw new RegistryConflictException(s"Two metadata modules with id '${sorted(i)}' on the classpath (dynamic backend)")
      i += 1
    val out = new Array[MetadataModule](sorted.size)
    i = 0
    while i < sorted.size do
      out(i) = new DynamicModule(sorted(i), loader)
      i += 1
    out

/** One module of the dynamic backend: the ABI 2 index from a resource, and per slot a [[DynamicClassMetadata]] built
  * from the slot's resource.
  */
final class DynamicModule(val id: String, val loader: ClassLoader) extends MetadataModule:

  def abiVersion: Int = Abi.Version

  override def backend: String = "dynamic"

  def index: Array[String] = Array[String](Resources.read(loader, Resources.index(id)))

  def load(slot: Int): ClassMetadata =
    val text = Resources.read(loader, Resources.slot(id, slot))
    val cut  = text.indexOf("\n" + BindingCodec.Header + "\n")
    if cut < 0 then throw new MetadataAbiException(s"Metadata module '$id', slot $slot: the resource has no JVM binding")
    val source = "module '" + id + "', slot " + slot
    new DynamicClassMetadata(this, text.substring(0, cut + 1), BindingCodec.decode(text.substring(cut + 1), source), source)

  /** The class of a JVM descriptor element or of a binary name, without initialising it (rule 9 of the pre-study). */
  private[dynamic] def classOf(name: String): Class[?] = name match
    case "int"     => java.lang.Integer.TYPE
    case "long"    => java.lang.Long.TYPE
    case "boolean" => java.lang.Boolean.TYPE
    case "double"  => java.lang.Double.TYPE
    case "float"   => java.lang.Float.TYPE
    case "short"   => java.lang.Short.TYPE
    case "byte"    => java.lang.Byte.TYPE
    case "char"    => java.lang.Character.TYPE
    case "void"    => java.lang.Void.TYPE
    case _         => Class.forName(name, false, loader)

  /** The classes of a field descriptor (`I`, `[J`, `Ljava/lang/String;`). */
  private[dynamic] def descriptorClass(d: String): Class[?] = d.charAt(0) match
    case 'I' => java.lang.Integer.TYPE
    case 'J' => java.lang.Long.TYPE
    case 'Z' => java.lang.Boolean.TYPE
    case 'D' => java.lang.Double.TYPE
    case 'F' => java.lang.Float.TYPE
    case 'S' => java.lang.Short.TYPE
    case 'B' => java.lang.Byte.TYPE
    case 'C' => java.lang.Character.TYPE
    case 'V' => java.lang.Void.TYPE
    case 'L' => classOf(d.substring(1, d.length - 1).replace('/', '.'))
    case '[' => classOf(d.replace('/', '.'))
    case _   => throw new MetadataAbiException("bad descriptor " + d)

  /** Parameter classes and result class of a method descriptor `(..)R`. */
  private[dynamic] def methodClasses(desc: String): (Array[Class[?]], Class[?]) =
    val close  = desc.indexOf(')')
    val params = scala.collection.mutable.ArrayBuffer.empty[Class[?]]
    var i      = 1
    while i < close do
      var j = i
      while desc.charAt(j) == '[' do j += 1
      if desc.charAt(j) == 'L' then j = desc.indexOf(';', j)
      params += descriptorClass(desc.substring(i, j + 1))
      i = j + 1
    val array = new Array[Class[?]](params.size)
    var k     = 0
    while k < array.length do
      array(k) = params(k)
      k += 1
    (array, descriptorClass(desc.substring(close + 1)))

/** Execution plans, resolved on first use of an index and published through an `AtomicReferenceArray`. */
private[dynamic] final class Unbox(val position: Int, val accessor: JMethod)

private[dynamic] final class Box(val constructor: JConstructor[?])

private[dynamic] final class ExecPlan(
    val method: JMethod,
    val constructor: JConstructor[?],
    val field: Field,
    val unbox: Array[Unbox],
    val box: Box,
    val void: Boolean,
    val parameterTypes: Array[Class[?]]
)

/** The reflective implementation of [[ClassMetadata]], one instance per described class, built from the class's
  * ABI 2 specification and its JVM binding. It follows the rules of section 1 of the pre-study: members are looked
  * up only by name and parameter classes on their declaring class, classes only with `Class.forName(name, false,
  * loader)`; a resolved method's result type is checked against the binding (bridges); `InvocationTargetException`
  * is unwrapped; value classes and `Unit` are adapted; final fields are never written. Validation of arguments stays
  * above the SPI, in `reflection-runtime`.
  */
final class DynamicClassMetadata(module: DynamicModule, specText: String, binding: ClassBinding, source: String) extends ClassMetadata:

  private val NoArguments = new Array[AnyRef](0)

  private val loader = module.loader

  private def size(op: Char): Int =
    var n = 0
    binding.members.foreach(m => if m.op == op && m.index + 1 > n then n = m.index + 1)
    n

  private def table(op: Char): Array[MemberBinding] =
    val a = new Array[MemberBinding](size(op))
    binding.members.foreach(m => if m.op == op then a(m.index) = m)
    a

  private val constructorBindings = table('k')
  private val getterBindings      = table('g')
  private val setterBindings      = table('s')
  private val methodBindings      = table('m')

  private val constructorPlans = new AtomicReferenceArray[ExecPlan](constructorBindings.length)
  private val getterPlans      = new AtomicReferenceArray[ExecPlan](getterBindings.length)
  private val setterPlans      = new AtomicReferenceArray[ExecPlan](setterBindings.length)
  private val methodPlans      = new AtomicReferenceArray[ExecPlan](methodBindings.length)

  @volatile private var tokens: Array[Class[?]] = null
  @volatile private var ownerClass: Class[?]    = null

  def encoded: Array[String] = Array[String](specText)

  def classes: Array[Class[?]] =
    var t = tokens
    if t == null then
      t = new Array[Class[?]](binding.tokens.size)
      var i = 0
      while i < t.length do
        t(i) = module.classOf(binding.tokens(i))
        i += 1
      tokens = t
    t.clone()

  private def owner: Class[?] =
    var o = ownerClass
    if o == null then
      o = module.classOf(binding.owner)
      ownerClass = o
    o

  // -------------------------------------------------------------------------------------------------------------
  // Resolution

  private def plan(plans: AtomicReferenceArray[ExecPlan], bindings: Array[MemberBinding], index: Int): ExecPlan =
    if index < 0 || index >= bindings.length || bindings(index) == null then noSuchMember(index)
    val p = plans.get(index)
    if p != null then p
    else
      val created = resolve(bindings(index))
      plans.compareAndSet(index, null, created)
      plans.get(index)

  private def resolve(b: MemberBinding): ExecPlan =
    b.reason.foreach(r => throw new NotInvocableException(s"$source: ${binding.owner} member ${b.op}${b.index} is not executable by the dynamic backend: $r"))
    try
      val unbox =
        if b.unbox.isEmpty then null
        else
          val u = new Array[Unbox](b.unbox.size)
          var k = 0
          while k < u.length do
            u(k) = new Unbox(b.unbox(k)._1, accessor(b.unbox(k)._2))
            k += 1
          u
      val box   = b.box.map(vc => new Box(valueClassConstructor(vc))).orNull
      b.op match
        case 'k' =>
          val (params, _) = module.methodClasses(b.descriptor)
          val c           = owner.getDeclaredConstructor(params*)
          if b.privileged then c.setAccessible(true)
          new ExecPlan(null, c, null, unbox, box, false, params)
        case ('g' | 's') if b.field =>
          val declaring = if b.owner.isEmpty then owner else module.classOf(b.owner)
          val f         = declaring.getDeclaredField(b.name)
          if f.getType != module.descriptorClass(b.descriptor) then
            throw new MetadataAbiException(s"$source: field ${binding.owner}.${b.name} has type ${f.getType.getName}, the binding says ${b.descriptor}")
          if b.op == 's' && java.lang.reflect.Modifier.isFinal(f.getModifiers) then
            throw new MetadataAbiException(s"$source: field ${binding.owner}.${b.name} is final and is never written (JEP 500)")
          if b.privileged then f.setAccessible(true)
          val types = new Array[Class[?]](1)
          types(0) = f.getType
          new ExecPlan(null, null, f, unbox, box, false, types)
        case _ =>
          val (params, result) = module.methodClasses(b.descriptor)
          val m                = owner.getDeclaredMethod(b.name, params*)
          // Lookup by exact parameters returns the non-bridge method; a result that differs from the binding means
          // the metadata does not describe this class file (pre-study 5.1, oracle/graal#14824).
          if m.getReturnType != result then
            throw new MetadataAbiException(s"$source: ${binding.owner}.${b.name}${b.descriptor} resolved to a method returning ${m.getReturnType.getName}")
          if b.privileged then m.setAccessible(true)
          new ExecPlan(m, null, null, unbox, box, result == java.lang.Void.TYPE, params)
    catch
      case e: ReflectiveOperationException =>
        throw new MetadataAbiException(s"$source: cannot resolve ${binding.owner} member ${b.op}${b.index} (${b.name}${b.descriptor}): $e")

  private def accessor(vc: ValueClassBinding): JMethod =
    val m = module.classOf(vc.cls).getDeclaredMethod(vc.accessor)
    if !java.lang.reflect.Modifier.isPublic(m.getModifiers) then m.setAccessible(true)
    m

  private def valueClassConstructor(vc: ValueClassBinding): JConstructor[?] =
    module.classOf(vc.cls).getDeclaredConstructor(module.descriptorClass(vc.underlying))

  // -------------------------------------------------------------------------------------------------------------
  // Execution

  /** The arguments as the JVM member takes them: value classes replaced by their underlying value. */
  private def adapt(p: ExecPlan, args: Array[Any]): Array[AnyRef] =
    val a = args.asInstanceOf[Array[AnyRef]]
    if p.unbox == null then a
    else
      val copy = a.clone()
      var i    = 0
      while i < p.unbox.length do
        val u = p.unbox(i)
        copy(u.position) = u.accessor.invoke(copy(u.position))
        i += 1
      copy

  private def result(p: ExecPlan, r: AnyRef): Any =
    if p.box != null then p.box.constructor.newInstance(r)
    else if p.void then scala.runtime.BoxedUnit.UNIT
    else r

  /** Maps failures of the reflective call itself; the callee's own exceptions are rethrown unchanged (ADR-014). */
  private def failure(p: ExecPlan, args: Array[AnyRef], e: Throwable): Nothing = e match
    case t: InvocationTargetException => throw t.getCause
    case _: IllegalArgumentException =>
      // A reference argument that the validation above the SPI accepted (its run-time class is erased less precisely
      // than the JVM parameter, for example a union) but the JVM member does not: the static backend fails with the
      // ClassCastException of its cast at this point, so this backend does too.
      var i = 0
      while i < args.length && i < p.parameterTypes.length do
        val c = p.parameterTypes(i)
        if args(i) != null && !c.isPrimitive && !c.isInstance(args(i)) then
          throw new ClassCastException(s"class ${args(i).getClass.getName} cannot be cast to class ${c.getName}")
        i += 1
      throw new MetadataAbiException(s"$source: reflective call failed: $e")
    case _: IllegalAccessException => throw new MetadataAbiException(s"$source: reflective call failed: $e")
    case other                     => throw other

  override def construct(index: Int, args: Array[Any]): Any =
    val p = plan(constructorPlans, constructorBindings, index)
    val a = adapt(p, args)
    try p.constructor.newInstance(a*).asInstanceOf[Any]
    catch case e: Exception => failure(p, a, e)

  override def get(index: Int, target: AnyRef): Any =
    val p = plan(getterPlans, getterBindings, index)
    val r =
      try if p.field != null then p.field.get(target) else p.method.invoke(target)
      catch case e: Exception => failure(p, NoArguments, e)
    result(p, r)

  override def set(index: Int, target: AnyRef, value: Any): Unit =
    val p = plan(setterPlans, setterBindings, index)
    val single = new Array[Any](1)
    single(0) = value
    val a = adapt(p, single)
    try
      if p.field != null then p.field.set(target, a(0))
      else p.method.invoke(target, a*)
    catch case e: Exception => failure(p, a, e)

  override def invoke(index: Int, target: AnyRef, args: Array[Any]): Any =
    val p = plan(methodPlans, methodBindings, index)
    val a = adapt(p, args)
    val r =
      try p.method.invoke(target, a*)
      catch case e: Exception => failure(p, a, e)
    result(p, r)

  @volatile private var instanceFieldRef: Field = null

  /** Reads `MODULE$`: initialises the object exactly where a direct access would (pre-study 4.8). */
  override def instance: Any =
    binding.instanceField match
      case Some(name) =>
        try
          var f = instanceFieldRef
          if f == null then
            f = owner.getDeclaredField(name)
            instanceFieldRef = f
          f.get(null)
        catch case e: ReflectiveOperationException => throw new MetadataAbiException(s"$source: cannot read ${binding.owner}.$name: $e")
      case None => throw new UnsupportedOperationException(s"${binding.owner} does not describe an object")

  override def annotationInstance(index: Int): Any =
    val b = binding.annotations.find(_.instance == index).getOrElse(noSuchMember(index))
    try
      val cls         = module.classOf(b.cls)
      val (params, _) = module.methodClasses(b.descriptor)
      val ctor        = cls.getDeclaredConstructor(params*)
      val args        = new Array[AnyRef](params.length)
      var i           = 0
      while i < args.length do
        args(i) = b.args(i) match
          case AnnotationArg.Default(getter) =>
            val companion = module.classOf(b.cls + "$")
            companion.getDeclaredMethod(getter).invoke(companion.getDeclaredField("MODULE$").get(null))
          case AnnotationArg.Literal(tag, text) => literal(tag, text)
        i += 1
      ctor.newInstance(args*)
    catch
      case e: InvocationTargetException   => throw e.getCause
      case e: ReflectiveOperationException => throw new MetadataAbiException(s"$source: cannot create annotation instance $index of ${b.cls}: $e")

  private def literal(tag: Char, text: String): AnyRef = tag match
    case 's' => text
    case 'z' => java.lang.Boolean.valueOf(text == "1")
    case 'b' => java.lang.Byte.valueOf(text.toByte)
    case 'h' => java.lang.Short.valueOf(text.toShort)
    case 'c' => java.lang.Character.valueOf(text.toInt.toChar)
    case 'i' => java.lang.Integer.valueOf(text.toInt)
    case 'j' => java.lang.Long.valueOf(text.toLong)
    case 'f' => java.lang.Float.valueOf(text.toFloat)
    case 'd' => java.lang.Double.valueOf(text.toDouble)
    case 'y' => module.classOf(text)
    case t   => throw new MetadataAbiException(s"$source: unknown annotation literal tag '$t'")

  override def toString: String = "DynamicClassMetadata(" + binding.owner + ")"
