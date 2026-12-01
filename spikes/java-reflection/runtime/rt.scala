package rt

import java.lang.reflect.{AccessibleObject, Constructor as JCtor, Field as JField, InvocationHandler, InvocationTargetException, Method as JMethod, Modifier, Proxy}
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import scala.collection.mutable

// ------------------------------------------------------------------------------------------------- errors (7.5)

class ReflectionException(msg: String) extends RuntimeException(msg)
final class UnknownTypeException(msg: String) extends ReflectionException(msg)
final class MemberNotFoundException(msg: String) extends ReflectionException(msg)
final class InaccessibleMemberException(msg: String) extends ReflectionException(msg)
final class NotInvocableException(msg: String) extends ReflectionException(msg)
final class ArgumentCountException(msg: String) extends ReflectionException(msg)
final class ArgumentTypeException(msg: String) extends ReflectionException(msg)
final class ReadOnlyPropertyException(msg: String) extends ReflectionException(msg)
final class RegistryConflictException(msg: String) extends ReflectionException(msg)
final class MetadataAbiException(msg: String) extends ReflectionException(msg)
final class UnregisteredProxyShapeException(msg: String) extends ReflectionException(msg)
final class UnmappedProxyMethodException(msg: String) extends ReflectionException(msg)

/** Marks an omitted argument; its parameter's default getter supplies the value. */
object Default

// ---------------------------------------------------------------------------------------------- record format

private[rt] final case class Rec(kind: String, f: Map[String, String]):
  def apply(k: String): String = f.getOrElse(k, "")
  def bool(k: String): Boolean = f.get(k).contains("true")

private[rt] object Rec:
  def unesc(s: String): String =
    if s.indexOf('%') < 0 then s
    else
      val b = new StringBuilder
      var i = 0
      while i < s.length do
        val c = s.charAt(i)
        if c == '%' && s.charAt(i + 1) == 'u' then { b.append(Integer.parseInt(s.substring(i + 2, i + 6), 16).toChar); i += 6 }
        else if c == '%' then { b.append(Integer.parseInt(s.substring(i + 1, i + 3), 16).toChar); i += 3 }
        else { b.append(c); i += 1 }
      b.toString

  def parse(line: String): Rec =
    val cols = line.split("\t", -1)
    Rec(cols(0), cols.iterator.drop(1).map { c => val e = c.indexOf('='); c.substring(0, e) -> unesc(c.substring(e + 1)) }.toMap)

  def read(loader: ClassLoader, resource: String): Vector[Rec] =
    val in = loader.getResourceAsStream(resource)
    if in == null then throw new MetadataAbiException("metadata resource missing: " + resource)
    try readLines(new String(in.readAllBytes(), StandardCharsets.UTF_8))
    finally in.close()

  def readLines(text: String): Vector[Rec] =
    text.split("\n").iterator.map(_.stripSuffix("\r")).filter(l => l.nonEmpty && !l.startsWith("scala-ee-reflection")).map(parse).toVector

// ------------------------------------------------------------------------------------------- descriptors -> classes

private[rt] object Jvm:
  val primitives: Map[String, Class[?]] = Map(
    "Z" -> java.lang.Boolean.TYPE, "B" -> java.lang.Byte.TYPE, "C" -> java.lang.Character.TYPE, "S" -> java.lang.Short.TYPE,
    "I" -> java.lang.Integer.TYPE, "J" -> java.lang.Long.TYPE, "F" -> java.lang.Float.TYPE, "D" -> java.lang.Double.TYPE,
    "V" -> java.lang.Void.TYPE)
  val boxes: Map[Class[?], Class[?]] = Map(
    java.lang.Boolean.TYPE -> classOf[java.lang.Boolean], java.lang.Byte.TYPE -> classOf[java.lang.Byte],
    java.lang.Character.TYPE -> classOf[java.lang.Character], java.lang.Short.TYPE -> classOf[java.lang.Short],
    java.lang.Integer.TYPE -> classOf[java.lang.Integer], java.lang.Long.TYPE -> classOf[java.lang.Long],
    java.lang.Float.TYPE -> classOf[java.lang.Float], java.lang.Double.TYPE -> classOf[java.lang.Double])
  val byName: Map[String, Class[?]] = Map(
    "boolean" -> java.lang.Boolean.TYPE, "byte" -> java.lang.Byte.TYPE, "char" -> java.lang.Character.TYPE,
    "short" -> java.lang.Short.TYPE, "int" -> java.lang.Integer.TYPE, "long" -> java.lang.Long.TYPE,
    "float" -> java.lang.Float.TYPE, "double" -> java.lang.Double.TYPE)

  def split(params: String): List[String] =
    val out = mutable.ListBuffer[String]()
    var i = 0
    while i < params.length do
      val start = i
      while params.charAt(i) == '[' do i += 1
      if params.charAt(i) == 'L' then i = params.indexOf(';', i) + 1 else i += 1
      out += params.substring(start, i)
    out.toList

  def paramsOf(desc: String): List[String] = split(desc.substring(1, desc.indexOf(')')))
  def resultOf(desc: String): String = desc.substring(desc.indexOf(')') + 1)

  def classFor(desc: String, loader: ClassLoader): Class[?] =
    primitives.get(desc) match
      case Some(c) => c
      case None =>
        val name = if desc.startsWith("L") then desc.substring(1, desc.length - 1).replace('/', '.') else desc.replace('/', '.')
        Class.forName(name, false, loader)

  def descOf(c: Class[?]): String =
    if c.isPrimitive then primitives.collectFirst { case (d, p) if p == c => d }.get
    else if c.isArray then c.getName.replace('.', '/')
    else "L" + c.getName.replace('.', '/') + ";"

// ------------------------------------------------------------------------------------------------- registry

final case class ModuleInfo(id: String, source: String, classes: Vector[Rec], proxies: Vector[Vector[String]])

object Registry:
  val IndexResource = "META-INF/scala-ee-reflection/module.index"

  /** Enumerates every module index of the given name through ClassLoader.getResources: no ServiceLoader, no scanning. */
  def discover(loader: ClassLoader, resource: String = IndexResource): (Vector[ModuleInfo], Vector[String]) =
    val urls = loader.getResources(resource)
    val found = mutable.ArrayBuffer[ModuleInfo]()
    while urls.hasMoreElements do
      val url = urls.nextElement()
      val in = url.openStream()
      val recs = try Rec.readLines(new String(in.readAllBytes(), StandardCharsets.UTF_8)) finally in.close()
      val id = recs.find(_.kind == "module").map(_("id")).getOrElse(throw new MetadataAbiException("index without module record: " + url))
      found += ModuleInfo(id, url.toString, recs.filter(_.kind == "class"), recs.filter(_.kind == "proxy").map(r => r("interfaces").split(",").toVector))
    val raw = found.map(_.id).toVector
    val dups = found.groupBy(_.id).filter(_._2.size > 1)
    if dups.nonEmpty then
      val (id, ms) = dups.toList.minBy(_._1)
      throw new RegistryConflictException("module id '" + id + "' is declared by " + ms.size + " index resources named " + resource)
    (found.sortBy(_.id).toVector, raw)

  def load(loader: ClassLoader = classOf[Registry].getClassLoader, resource: String = IndexResource): Registry =
    val (mods, raw) = discover(loader, resource)
    new Registry(loader, mods, raw)

final class Registry private[rt] (val loader: ClassLoader, val modules: Vector[ModuleInfo], val discoveryOrder: Vector[String]):
  private val entries: Map[String, (ModuleInfo, Rec)] =
    modules.flatMap(m => m.classes.flatMap(r => List(r("binary") -> (m, r), r("scala") -> (m, r)))).toMap
  private val cache = new ConcurrentHashMap[String, ClassDescriptor]()
  val proxyShapes: Vector[Vector[String]] = modules.flatMap(_.proxies)

  def classNames: Vector[String] = modules.flatMap(_.classes.map(_("binary")))

  def describe(name: String): ClassDescriptor =
    val (mod, rec) = entries.getOrElse(name, throw new UnknownTypeException("no reflection metadata for type '" + name + "'"))
    val key = rec("binary")
    val hit = cache.get(key)
    if hit != null then hit
    else
      val d = new ClassDescriptor(this, mod.id, Rec.read(loader, rec("resource")))
      val prev = cache.putIfAbsent(key, d)
      if prev != null then prev else d

  def of(cls: Class[?]): ClassDescriptor = describe(cls.getName)

  def member(id: String): Member = describe(id.substring(0, id.lastIndexOf('#'))).byId(id)

  /** Closed world for proxies: only shapes the metadata registers, on the JVM as in a native image. */
  def newProxy(interfaces: Seq[String], handler: InvocationHandler): AnyRef =
    val shape = interfaces.sorted.toVector
    if !proxyShapes.contains(shape) then
      throw new UnregisteredProxyShapeException("proxy shape " + shape.mkString("[", ", ", "]") + " is not registered")
    val classes = shape.map(n => Class.forName(n, false, loader)).toArray
    Proxy.newProxyInstance(loader, classes, handler)

// ---------------------------------------------------------------------------------------------- descriptors

final class ClassDescriptor private[rt] (val registry: Registry, val module: String, recs: Vector[Rec]):
  private val cls = recs.find(_.kind == "class").get
  val binaryName: String = cls("binary")
  val scalaName: String = cls("scala")
  val kind: String = cls("kind")
  val isModule: Boolean = cls.bool("module")
  val privateAccess: Boolean = cls.bool("privateAccess")
  private val paramRecs = recs.filter(_.kind == "param").groupBy(_("member"))
  val members: Vector[Member] = recs.filter(_.kind == "member").map(r => new Member(this, r, paramRecs.getOrElse(r("id"), Vector()).map(Param(_))))
  val byId: Map[String, Member] = members.map(m => m.id -> m).toMap
  val properties: Vector[Property] = recs.filter(_.kind == "prop").map(r => new Property(this, r))
  private[rt] val annotationRecs: Vector[Rec] = recs.filter(_.kind == "annot")
  private[rt] val vcAccessor: String = cls("vcAccessor")
  private[rt] val vcCtor: String = cls("vcCtor")

  @volatile private var runtimeClass0: Class[?] = null
  def runtimeClass: Class[?] =
    if runtimeClass0 == null then runtimeClass0 = Class.forName(binaryName, false, registry.loader)
    runtimeClass0

  def constructors: Vector[Member] = members.filter(_.role == "ctor")
  def constructor: Member = constructors.find(_.primary).getOrElse(throw new MemberNotFoundException(scalaName + " has no primary constructor in the reflection metadata"))
  def methods(name: String): Vector[Member] = members.filter(m => m.name == name && (m.role == "method" || m.role == "getter" || m.role == "default"))
  def method(name: String, arity: Int = -1): Member =
    val ms = methods(name).filter(m => arity < 0 || m.params.size == arity)
    ms match
      case Vector(m) => m
      case Vector()  => throw new MemberNotFoundException(scalaName + " has no method '" + name + "' in the reflection metadata")
      case _         => throw new MemberNotFoundException(scalaName + " has " + ms.size + " overloads of '" + name + "'; select by arity or parameter types")
  def methodWith(name: String, paramTypes: String*): Member =
    methods(name).find(_.params.map(_.scalaType) == paramTypes).getOrElse(
      throw new MemberNotFoundException(scalaName + " has no method '" + name + "' with parameters " + paramTypes.mkString("(", ", ", ")")))
  def property(name: String): Property =
    properties.find(_.name == name).getOrElse(throw new MemberNotFoundException(scalaName + " has no property '" + name + "' in the reflection metadata"))

  /** The singleton of an object, through its MODULE$ field. */
  def instance: Any =
    members.find(_.role == "module").getOrElse(throw new MemberNotFoundException(scalaName + " is not an object")).fieldValue(null)

  def newArray(length: Int): AnyRef = java.lang.reflect.Array.newInstance(runtimeClass, length)

  def annotations: Vector[Annotation] = annotationRecs.map(r => new Annotation(this, r("site"), r("value")))
  def annotationsOn(memberId: String): Vector[Annotation] = annotations.filter(_.site == memberId)

  // value-class adapters (10.3): the descriptor representation is the boxed value class, the JVM signature its underlying value
  private[rt] def unboxVC(v: Any): AnyRef = byId(vcAccessor).rawInvoke(v.asInstanceOf[AnyRef], Array.empty[AnyRef])
  private[rt] def boxVC(u: AnyRef): AnyRef = byId(vcCtor).rawNew(Array(u))

  override def toString: String = "ClassDescriptor(" + scalaName + ")"

final case class Param(name: String, scalaType: String, list: Int, listKind: String, default: String, byName: Boolean, repeated: Boolean, vc: String)
object Param:
  private[rt] def apply(r: Rec): Param =
    Param(r("name"), r("type"), r("list").toInt, r("listKind"), r("default"), r.bool("byName"), r.bool("repeated"), r("vc"))

final class Member private[rt] (val owner: ClassDescriptor, r: Rec, val params: Vector[Param]):
  val id: String = r("id")
  val role: String = r("role")
  val name: String = r("name")
  val display: String = r("display")
  val access: String = r("access")
  val status: String = r("status")
  val reason: String = r("reason")
  val primary: Boolean = r.bool("primary")
  private val kind = r("kind")
  private val jvmOwner = r("owner")
  private val jvmName = r("jvmName")
  private val desc = r("desc")
  private val jvmAccess = r("jvmAccess")
  private val resultVC = r("resultVC")
  private val resultUnit = r.bool("resultUnit")
  private def loader = owner.registry.loader
  private def where = owner.scalaName + "." + display

  @volatile private var resolved: AnyRef = null

  private def check(): Unit = status match
    case "ok" => ()
    case "no" => throw new NotInvocableException(where + " is not invocable: " + reason)
    case "metadata" => throw new InaccessibleMemberException(where + " is a field; fields are accessible only with the class author's opt-in")
    case _ => throw new InaccessibleMemberException(where + " is " + access + "; only public members are accessible without the class author's opt-in")

  /** Resolves the JVM member from the metadata alone: one Class.forName and one getDeclared… lookup, then cached. */
  def jvmMember: AnyRef =
    check()
    val cached = resolved
    if cached != null then cached
    else
      val c = Class.forName(jvmOwner, false, loader)
      val m: AccessibleObject = kind match
        case "ctor" => c.getDeclaredConstructor(Jvm.paramsOf(desc).map(Jvm.classFor(_, loader))*)
        case "field" | "staticfield" | "module" => c.getDeclaredField(jvmName)
        case _ =>
          val m = c.getDeclaredMethod(jvmName, Jvm.paramsOf(desc).map(Jvm.classFor(_, loader))*)
          val got = Jvm.descOf(m.getReturnType)
          if got != Jvm.resultOf(desc) then
            throw new MetadataAbiException(where + ": getDeclaredMethod returned " + m + " with result " + got + ", expected " + Jvm.resultOf(desc) + (if m.isBridge then " (a bridge)" else ""))
          m
      if jvmAccess != "public" || !Modifier.isPublic(c.getModifiers) then m.setAccessible(true)
      resolved = m
      m

  // ---- call plan: parameter kinds and classes, computed once, so that a call parses and loads nothing
  private final class Plan(val kinds: Array[Int], val classes: Array[Class[?]], val expected: Array[String],
                           val vcs: Array[ClassDescriptor], val resultVcd: ClassDescriptor)
  @volatile private var plan0: Plan = null
  private def plan: Plan =
    val existing = plan0
    if existing != null then existing
    else
      val jvmParams = if desc.startsWith("(") then Jvm.paramsOf(desc) else Nil
      val n = params.size
      val kinds = new Array[Int](n); val classes = new Array[Class[?]](n); val expected = new Array[String](n)
      val vcs = new Array[ClassDescriptor](n)
      for i <- 0 until n do
        val p = params(i)
        if p.vc.nonEmpty then
          val vcd = owner.registry.describe(p.vc)
          vcs(i) = vcd; classes(i) = vcd.runtimeClass; expected(i) = vcd.scalaName
          kinds(i) = if jvmParams(i) == "L" + p.vc.replace('.', '/') + ";" then Member.VcPass else Member.VcUnbox
        else if p.byName then
          kinds(i) = Member.ByName; classes(i) = classOf[Function0[?]]; expected(i) = "scala.Function0 (by-name argument)"
        else
          val c = Jvm.classFor(jvmParams(i), loader)
          expected(i) = c.getName
          if c.isPrimitive then { kinds(i) = Member.Prim; classes(i) = Jvm.boxes(c) } else { kinds(i) = Member.Ref; classes(i) = c }
      val p = new Plan(kinds, classes, expected, vcs, if resultVC.nonEmpty then owner.registry.describe(resultVC) else null)
      plan0 = p
      p

  // ---- validation (10.3)
  private def validate(args: Seq[Any]): Array[AnyRef] =
    val n = params.size
    if args.size != n then throw new ArgumentCountException(where + " takes " + n + " argument(s), got " + args.size)
    val pl = plan
    val out = new Array[AnyRef](n)
    var i = 0
    while i < n do
      val a = args(i).asInstanceOf[AnyRef]
      pl.kinds(i) match
        case Member.Ref =>
          if a != null && !pl.classes(i).isInstance(a) then fail(params(i), pl.expected(i), a)
          out(i) = a
        case Member.Prim =>
          if a == null || (a.getClass ne pl.classes(i)) then fail(params(i), pl.expected(i), a)
          out(i) = a
        case Member.VcPass =>
          if a == null || !pl.classes(i).isInstance(a) then fail(params(i), pl.expected(i), a)
          out(i) = a
        case Member.VcUnbox =>
          if a == null || !pl.classes(i).isInstance(a) then fail(params(i), pl.expected(i), a)
          out(i) = pl.vcs(i).unboxVC(a)
        case _ =>
          if !a.isInstanceOf[Function0[?]] then fail(params(i), pl.expected(i), a)
          out(i) = a
      i += 1
    out

  private def fail(p: Param, expected: String, a: Any): Nothing =
    throw new ArgumentTypeException(where + ": parameter '" + p.name + "' expects " + expected + ", got " +
      (if a == null then "null" else a.getClass.getName))

  private def adaptResult(r: AnyRef): Any =
    if resultUnit then scala.runtime.BoxedUnit.UNIT
    else if resultVC.nonEmpty && r != null && r.getClass.getName != resultVC then plan.resultVcd.boxVC(r)
    else r

  // ---- raw calls: no validation; exceptions of the callee arrive unchanged (ADR-014)
  private[rt] def rawInvoke(target: AnyRef, args: Array[AnyRef]): AnyRef =
    try jvmMember.asInstanceOf[JMethod].invoke(target, args*)
    catch case e: InvocationTargetException => throw e.getCause

  private[rt] def rawNew(args: Array[AnyRef]): AnyRef =
    try jvmMember.asInstanceOf[JCtor[?]].newInstance(args*).asInstanceOf[AnyRef]
    catch case e: InvocationTargetException => throw e.getCause

  private def receiver(target: Any): AnyRef =
    if kind == "static" then null
    else if owner.isModule && target == null then owner.instance.asInstanceOf[AnyRef]
    else
      if target == null || !owner.runtimeClass.isInstance(target) then
        throw new ArgumentTypeException(where + ": target must be a " + owner.scalaName + ", got " + (if target == null then "null" else target.getClass.getName))
      target.asInstanceOf[AnyRef]

  // ---- public operations
  @scala.annotation.varargs def invoke(target: Any, args: Any*): Any =
    if role == "ctor" then throw new NotInvocableException(where + " is a constructor; use newInstance")
    check()
    val a = validate(args)
    adaptResult(rawInvoke(receiver(target), a))

  @scala.annotation.varargs def newInstance(args: Any*): Any =
    if role != "ctor" then throw new NotInvocableException(where + " is not a constructor")
    check()
    rawNew(validate(args))

  /** Arguments may be `Default`: the parameter's default getter computes the value, with the earlier lists' values. */
  def invokeWithDefaults(target: Any, args: Any*): Any =
    val filled = fillDefaults(target, args)
    if role == "ctor" then newInstance(filled*) else invoke(target, filled*)

  private def fillDefaults(target: Any, args: Seq[Any]): Seq[Any] =
    if args.size != params.size then throw new ArgumentCountException(where + " takes " + params.size + " argument(s), got " + args.size)
    val values = args.toArray
    for i <- params.indices if values(i) == Default do
      val p = params(i)
      if p.default.isEmpty then throw new ArgumentTypeException(where + ": parameter '" + p.name + "' has no default")
      val getter = owner.registry.member(p.default)
      val earlier = params.indices.filter(j => params(j).list < p.list).map(values(_))
      values(i) = if role == "ctor" then getter.invoke(null, earlier*) else getter.invoke(target, earlier*)
    values.toSeq

  private[rt] def fieldValue(target: AnyRef): Any = jvmMember.asInstanceOf[JField].get(target)

  /** The value of a field member: a static field (enum case, MODULE$) with `null`, an instance field with its target. */
  def value(target: Any): Any =
    if kind != "field" && kind != "staticfield" && kind != "module" then throw new NotInvocableException(where + " is not a field")
    fieldValue(if kind == "field" then receiver(target) else null)

  def jvmSignature: String = jvmOwner + "." + jvmName + desc
  override def toString: String = where

object Member:
  // parameter kinds of a call plan
  final val Ref = 0
  final val Prim = 1
  final val VcPass = 2
  final val VcUnbox = 3
  final val ByName = 4

final class Property private[rt] (val owner: ClassDescriptor, r: Rec):
  val name: String = r("name")
  val kind: String = r("kind")
  val scalaType: String = r("type")
  private val getterId = r("getter")
  private val setterId = r("setter")
  private val fieldId = r("field")
  private val copyIndex = r("copy").toInt
  private def where = owner.scalaName + "." + name

  private val fieldMember: Member = if fieldId.isEmpty then null else owner.byId(fieldId)
  private val getterMember: Member = if getterId.isEmpty then null else owner.byId(getterId)
  private val getterUsable = getterMember != null && getterMember.status == "ok"
  private def field: Member = fieldMember

  def isWritable: Boolean = setterId.nonEmpty && owner.byId(setterId).status == "ok" ||
    fieldId.nonEmpty && field.status == "ok" && !Modifier.isFinal(field.jvmMember.asInstanceOf[JField].getModifiers)

  def get(target: Any): Any =
    if getterUsable then getterMember.invoke(target)
    else if fieldId.nonEmpty && field.status == "ok" then field.value(target) // opt-in: private val without getter
    else if getterId.nonEmpty then owner.byId(getterId).invoke(target)       // throws the getter's reason
    else if fieldId.nonEmpty then field.value(target)                          // throws the field's reason
    else throw new NotInvocableException(where + " has no getter")

  def set(target: Any, value: Any): Unit =
    if setterId.nonEmpty && owner.byId(setterId).status == "ok" then owner.byId(setterId).invoke(target, value)
    else if fieldId.nonEmpty && field.status == "ok" then
      val f = field.jvmMember.asInstanceOf[JField]
      // JEP 500: final fields are not written, not even with setAccessible
      if Modifier.isFinal(f.getModifiers) then throw new ReadOnlyPropertyException(where + " is a final field; it is never written reflectively")
      if f.getType.isPrimitive && (value == null || value.getClass != Jvm.boxes(f.getType)) then
        throw new ArgumentTypeException(where + " expects " + f.getType.getName + ", got " + (if value == null then "null" else value.getClass.getName))
      f.set(target, value)
    else throw new ReadOnlyPropertyException(where + " is not writable")

  def isUpdatable: Boolean = copyIndex >= 0

  /** Immutable update through `copy`, the other arguments from the `copy$default$N` getters. */
  def updated(target: Any, value: Any): Any =
    if copyIndex < 0 then throw new ReadOnlyPropertyException(where + " is not a case-class field; no copy")
    val copy = owner.method("copy")
    val args = copy.params.indices.map(i => if i == copyIndex then value else Default)
    copy.invokeWithDefaults(target, args*)

// ---------------------------------------------------------------------------------------------- annotations (8)

final class Annotation private[rt] (owner: ClassDescriptor, val site: String, encoded: String):
  def annotationType: String = AnnotationCodec.typeOf(encoded)
  def encodedValue: String = encoded
  /** The typed instance, built through the annotation class's registered constructor; defaults from its default getters. */
  def instance: Any = AnnotationCodec.build(owner.registry, encoded)

private[rt] object AnnotationCodec:
  def typeOf(s: String): String = new P(s).str()

  def build(reg: Registry, s: String): Any =
    val p = new P(s)
    val v = p.annot(reg)
    v

  private final class P(s: String):
    var i = 0
    def peek: Char = s.charAt(i)
    def expect(c: Char): Unit = { if s.charAt(i) != c then throw new MetadataAbiException("annotation encoding: expected " + c + " at " + i + " in " + s); i += 1 }
    def str(): String =
      expect('"')
      val b = new StringBuilder
      while peek != '"' do
        if peek == '\\' then
          i += 1
          peek match
            case 'n' => b.append('\n'); i += 1
            case 't' => b.append('\t'); i += 1
            case 'u' => b.append(Integer.parseInt(s.substring(i + 1, i + 5), 16).toChar); i += 5
            case c   => b.append(c); i += 1
        else { b.append(peek); i += 1 }
      i += 1
      b.toString
    def token(): String =
      val start = i
      while i < s.length && ",)]".indexOf(peek) < 0 do i += 1
      s.substring(start, i)

    def annot(reg: Registry): Any =
      val tpe = str()
      expect('(')
      val explicit = mutable.LinkedHashMap[String, Any]()
      while peek != ')' do
        val eq = s.indexOf('=', i)
        val name = s.substring(i, eq)
        i = eq + 1
        explicit(name) = value(reg)
        if peek == ',' then i += 1
      i += 1
      val d = reg.describe(tpe)
      val ctor = d.constructor
      val args = ctor.params.map(p => explicit.getOrElse(p.name, Default))
      ctor.invokeWithDefaults(null, args*)

    def value(reg: Registry): Any =
      val tag = peek
      i += 1
      tag match
        case 's' => str()
        case 'i' => token().toInt
        case 'j' => token().toLong
        case 'z' => token().toBoolean
        case 'd' => token().toDouble
        case 'f' => token().toFloat
        case 'c' => token().toInt.toChar
        case 'b' => token().toByte
        case 'h' => token().toShort
        case 'C' =>
          val n = str()
          Jvm.byName.getOrElse(n, Class.forName(n, false, reg.loader))
        case 'E' =>
          val enumClass = str(); val caseName = str()
          val module = reg.describe(enumClass + "$")
          module.members.find(m => m.role == "enumcase" && m.name == caseName)
            .getOrElse(throw new MemberNotFoundException(enumClass + " has no case " + caseName)).fieldValue(null)
        case 'A' =>
          val elem = str()
          val elemClass = Jvm.byName.getOrElse(elem, Class.forName(elem, false, reg.loader))
          expect('[')
          val vs = mutable.ArrayBuffer[Any]()
          while peek != ']' do
            vs += value(reg)
            if peek == ',' then i += 1
          i += 1
          val arr = java.lang.reflect.Array.newInstance(elemClass, vs.size)
          vs.indices.foreach(k => java.lang.reflect.Array.set(arr, k, vs(k)))
          arr
        case 'N' => annot(reg)
        case 'U' => throw new ReflectionException("annotation argument outside the supported subset: " + str())
        case other => throw new MetadataAbiException("annotation encoding: unknown tag " + other)

// ------------------------------------------------------------------------------------- backend marker (addendum 3a)

/** Reached when an application activates the reflection backend. Generated registrations may carry
  * `"condition": {"typeReached": "rt.ReflectionBackend$"}`, so that they cost nothing in an image that never activates it.
  */
object ReflectionBackend:
  @volatile private var active = false
  def activate(): Unit = active = true
  def isActive: Boolean = active
