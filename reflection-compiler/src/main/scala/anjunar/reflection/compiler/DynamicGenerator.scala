package anjunar.reflection.compiler

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path

import scala.collection.mutable
import scala.jdk.CollectionConverters.*

import anjunar.reflection.{AnnotationValue, IntegralWidth, Type}
import anjunar.reflection.dynamic.{AnnotationArg, AnnotationBinding, BindingCodec, ClassBinding, MemberBinding, Resources, ValueClassBinding}
import anjunar.reflection.spi.{ClassSpec, ConstructorSpec, MethodSpec, ParameterClause, PropertySpec, SpecCodec, TypeFactory}

/** The generator's output for the dynamic backend (AP0-R prototype, docs/ap0r/prototype.md).
  *
  * Input: the same validated model the static backend renders (so both backends use the same member indices), plus
  * the JVM references the extractor derived. Every reference is checked against the class files with
  * [[ClassFileCheck]]; only confirmed ones are written. Output, all resources, no generated source:
  *
  *  - `META-INF/scala-ee-reflection/modules`: the module id (the name every module JAR uses);
  *  - `META-INF/scala-ee-reflection/<module>/index`: the ABI 2 module index, byte-identical to the static backend's;
  *  - `META-INF/scala-ee-reflection/<module>/<slot>`: the ABI 2 class specification followed by the JVM binding
  *    (`anjunar-jvm 1`, [[BindingCodec]]);
  *  - `META-INF/native-image/scala-ee-reflection/<module>/reachability-metadata.json`: one entry per class the
  *    backend names, per member it executes and per resource it reads; no blanket flag.
  *
  * Without the opt-in (`--extensions false`) the specification is the static backend's: a member the static backend
  * cannot execute is refused with the same reason, whatever the dynamic backend could do. With the opt-in, members only
  * the dynamic backend can execute get their dispatch index (diagnostic R106). A member the static backend executes and
  * the class file does not confirm is refused by the dynamic backend with the reason (R107): a parity difference.
  */
object DynamicGenerator:

  /** Where one member stands. */
  private final case class Verdict(staticOk: Boolean, staticReason: String, dynamicOk: Boolean, dynamicReason: String):
    def availability: String = (staticOk, dynamicOk) match
      case (true, true)   => "both"
      case (true, false)  => "static"
      case (false, true)  => "dynamic"
      case (false, false) => "neither"

  /** A confirmed reference. */
  private final case class Confirmed(ref: JvmRef, name: String, privileged: Boolean, isFinal: Boolean)

  def generate(opts: Options, classes: List[Described], diagnostics: mutable.ArrayBuffer[Diagnostic], start: Long, extractedAt: Long): Result =
    val check = new ClassFileCheck((opts.classes.toString :: opts.classpath).asJava)
    val registrations = new Registrations
    val availability  = Vector.newBuilder[String]
    val counts        = mutable.TreeMap.empty[String, Int]
    var bytes         = 0L
    val files         = mutable.LinkedHashMap.empty[Path, String]
    val decodedForReport = Vector.newBuilder[(ClassSpec, Vector[String], Int)]
    val bound =
      try classes.map(c => bind(c, check, opts, diagnostics, registrations, availability, counts))
      finally check.close()
    val checkedAt = System.nanoTime()

    def resource(name: String): Path = name.split('/').foldLeft(opts.resourcesOut)(_.resolve(_))
    if classes.nonEmpty then
      val indexText = SpecCodec.encodeIndex(classes.map(_.entry))
      if SpecCodec.decodeIndex(Array(indexText), opts.moduleId) != classes.map(_.entry).toVector then
        throw new GeneratorException("round trip of the encoded module index changed it")
      bytes += indexText.length
      files(resource(Resources.Modules)) = opts.moduleId + "\n"
      files(resource(Resources.index(opts.moduleId))) = indexText
      registrations.resource(Resources.index(opts.moduleId))
      bound.zipWithIndex.foreach { case ((c, spec, binding), slot) =>
        val specText = SpecCodec.encodeClass(spec)
        val back     = SpecCodec.decodeClass(Array(specText), new TypeFactory, binding.tokens.size, c.id)
        if back != spec then throw new GeneratorException("round trip of the encoded specification of " + c.id + " changed the model: " + Generator.difference(spec, back))
        val bindingText = BindingCodec.encode(binding)
        if BindingCodec.decode(bindingText, c.id) != binding then throw new GeneratorException("round trip of the JVM binding of " + c.id + " changed it")
        files(resource(Resources.slot(opts.moduleId, slot))) = specText + bindingText
        registrations.resource(Resources.slot(opts.moduleId, slot))
        bytes += specText.length + bindingText.length
        decodedForReport += ((back, binding.tokens, specText.length))
      }
      files(resource("META-INF/native-image/scala-ee-reflection/" + opts.moduleId + "/reachability-metadata.json")) = registrations.json
      opts.report.foreach { f =>
        val decodedIndex = SpecCodec.decodeIndex(Array(indexText), opts.moduleId)
        Generator.replace(f, Report.render(opts.moduleId, decodedIndex, decodedForReport.result().toList, indexText.length).getBytes(UTF_8))
      }

    val (written, unchanged) = Generator.write(files)
    val keep    = files.keySet.map(_.toAbsolutePath.normalize).toSet
    val deleted = List(opts.sourcesOut, opts.resourcesOut).map(Generator.prune(_, keep)).sum
    val sortedDiagnostics = diagnostics.toList.sortBy(d => (d.position, d.code, d.message))
    opts.diagnostics.foreach(f => Generator.replace(f, sortedDiagnostics.map(_.render + "\n").mkString.getBytes(UTF_8)))
    val countLine = counts.map((k, v) => k + "=" + v).mkString(" ")
    opts.availability.foreach { f =>
      val header = Vector(
        "# Backend availability of every member of module " + opts.moduleId + " (AP0-R prototype, docs/ap0r/prototype.md)",
        "# both: both backends execute it; static: only generated dispatchers; dynamic: only Java reflection (needs the opt-in);",
        "# neither: no backend. Dynamic-only members are executable only with reflectionDynamicExtensions := true;",
        "# opt-in " + (if opts.extensions then "on" else "off") + ". Totals: " + countLine
      )
      Generator.replace(f, (header ++ availability.result()).mkString("", "\n", "\n").getBytes(UTF_8))
    }
    val end = System.nanoTime()
    Result(classes.size, written, unchanged, deleted, sortedDiagnostics, (end - start) / 1000000L, bytes,
      " backend=dynamic extract-ms=" + (extractedAt - start) / 1000000L + " check-ms=" + (checkedAt - extractedAt) / 1000000L +
        " write-ms=" + (end - checkedAt) / 1000000L + " availability: " + countLine)

  // -------------------------------------------------------------------------------------------------------------

  private def bind(
      c: Described,
      check: ClassFileCheck,
      opts: Options,
      diagnostics: mutable.ArrayBuffer[Diagnostic],
      registrations: Registrations,
      availability: mutable.Growable[String],
      counts: mutable.Map[String, Int]
  ): (Described, ClassSpec, ClassBinding) =
    val jc = c.jvm.getOrElse(throw new GeneratorException("no JVM information for " + c.id))
    // Every class token must exist: the static backend's class literal would not compile otherwise.
    jc.tokens.foreach { t =>
      if !isPrimitive(t) && !check.classExists(internalOfName(t)) then
        throw new GeneratorException("class token " + t + " of " + c.id + " has no class file (generator defect: JvmNames disagrees with Renderer)")
    }
    val owner = jc.owner
    registrations.tpe(owner)
    jc.tokens.foreach(t => if !isPrimitive(t) then registrations.tpe(jsonName(t)))

    def confirm(ref: JvmRef): Either[String, Confirmed] =
      val r = check.check(ref.owner, ref.kind, ref.name, ref.desc, ref.strategy)
      r(0) match
        case "VERIFIED" | "VERIFIED_ALT" => Right(Confirmed(ref, r(1), r(3) != "public", r(4) == "final"))
        case "ABSENT"                    => Left("absent from the class file: " + ref.name + ref.desc + " (" + r(5) + ")")
        case _                           => Left("the class file does not confirm " + ref.owner.replace('/', '.') + "." + ref.name + ref.desc + ": " + r(5))

    def first(refs: Vector[JvmRef]): Either[String, Confirmed] =
      var problem = "no JVM member"
      refs.iterator.map(confirm).collectFirst { case Right(x) => x } match
        case Some(x) => Right(x)
        case None =>
          refs.headOption.foreach(r => problem = confirm(r).left.toOption.getOrElse(problem))
          Left(problem)

    def valueClass(vc: JvmValueClass): Either[String, ValueClassBinding] =
      for
        acc  <- confirm(vc.accessor)
        ctor <- confirm(vc.constructor)
      yield ValueClassBinding(vc.cls, acc.name, vc.underlying)

    /** The binding of one member, or the reason why the dynamic backend cannot execute it. */
    def member(op: Char, index: Int, jm: JvmMember, setter: Boolean): Either[String, MemberBinding] =
      jm.problem match
        case Some(p) => Left(p)
        case None =>
          for
            confirmed <- first(jm.refs)
            _         <- if setter && confirmed.ref.kind == "field" && confirmed.isFinal then Left("final field " + confirmed.name + " is never written (JEP 500)") else Right(())
            unbox     <- sequence(jm.unbox.map((i, vc) => valueClass(vc).map(i -> _)))
            box       <- jm.box match
              case Some(vc) => valueClass(vc).map(Some(_))
              case None     => Right(None)
          yield
            val isField       = confirmed.ref.kind == "field" || confirmed.ref.kind == "staticfield"
            val declaringName = confirmed.ref.owner.replace('/', '.')
            MemberBinding(op, index, confirmed.privileged, isField, confirmed.name, confirmed.ref.desc, unbox, box, None,
              if declaringName == owner then "" else declaringName)

    def register(b: MemberBinding, jm: JvmMember): Unit =
      if b.reason.isEmpty then
        if b.field then registrations.field(if b.owner.isEmpty then owner else b.owner, b.name, b.descriptor)
        else registrations.method(owner, b.name, b.descriptor)
        (b.unbox.map(_._2) ++ b.box.toVector).foreach { vc =>
          registrations.method(vc.cls, vc.accessor, "()" + vc.underlying)
          registrations.method(vc.cls, "<init>", "(" + vc.underlying + ")V")
        }

    val spec       = c.spec
    val topLevel   = jc.topLevel
    val extensions = opts.extensions
    val tokens     = mutable.ArrayBuffer.from(jc.tokens)
    def token(name: String): Int =
      val i = tokens.indexOf(name)
      if i >= 0 then i
      else
        tokens += name
        if !isPrimitive(name) then registrations.tpe(jsonName(name))
        tokens.size - 1

    val members = Vector.newBuilder[MemberBinding]
    def note(kind: String, id: String, v: Verdict, applied: Boolean): Unit =
      val a = v.availability
      counts(a) = counts.getOrElse(a, 0) + 1
      val detail = a match
        case "both"    => ""
        case "static"  => " (dynamic: " + v.dynamicReason + ")"
        case "dynamic" => " (static: " + v.staticReason + ")" + (if applied then "; enabled by the opt-in" else "; refused without the opt-in")
        case _         => " (static: " + v.staticReason + "; dynamic: " + v.dynamicReason + ")"
      // one record per line: type descriptions from TASTy can contain line breaks (P1-F6 of docs/phase1/abi2.md)
      availability += ("  " + kind + " " + id + " " + a + detail).split('\n').map(_.trim).mkString(" ")
      if a == "static" then
        diagnostics += Diagnostic(Diagnostic.StaticOnly, "warning", c.position(id), kind + " " + id + " is executed by the static backend but not by the dynamic backend: " + v.dynamicReason)
      if a == "dynamic" && applied then
        diagnostics += Diagnostic(Diagnostic.DynamicOnly, "info", c.position(id), kind + " " + id + " is executable by the dynamic backend only (opt-in): static: " + v.staticReason)

    availability += "class " + c.id + (if topLevel then " (top-level definitions: described for the dynamic backend only)" else "")

    def staticReason(id: String, index: Int, reason: Option[String]): (Boolean, String) =
      if topLevel then (false, "top-level definitions are not described by the static backend")
      else if jc.extra(id) then (false, "private or protected member: the static backend never executes it (ADR-008)")
      else if index >= 0 then (true, "")
      else (false, reason.getOrElse("not invocable"))

    /** A reason both backends share: the dynamic backend cannot do better (no class-file member, no Function0). */
    def fundamental(reason: Option[String], parameters: Seq[anjunar.reflection.spi.ParameterSpec]): Option[String] =
      reason.filter(r => r == "abstract class" || r == "inline method")
        .orElse(parameters.find(_.tpe.isInstanceOf[Type.ByName]).map(p => "by-name parameter " + p.name + ": the run-time class of the argument is that of the value, not of a Function0 (10.3)"))

    def refine(params: Seq[anjunar.reflection.spi.ParameterSpec], descs: Vector[String], unboxed: Set[Int]): Seq[anjunar.reflection.spi.ParameterSpec] =
      params.zipWithIndex.map { (p, i) =>
        val d = descs.lift(i).getOrElse("Ljava/lang/Object;")
        if tokens(p.runtimeClass) == "java.lang.Object" && d != "Ljava/lang/Object;" && !unboxed(i) then p.copy(runtimeClass = token(JvmNames.fromDescriptor(d)))
        else p
      }

    def clauses(cs: Seq[ParameterClause], descs: Vector[String], unboxed: Set[Int]): Seq[ParameterClause] =
      var offset = 0
      cs.map { cl =>
        val refined = refine(cl.parameters, descs.drop(offset), unboxed.collect { case i if i >= offset => i - offset })
        offset += cl.parameters.size
        cl.copy(parameters = refined)
      }

    val constructors = spec.constructors.zipWithIndex.map { (k, i) =>
      val jm             = jc.members.getOrElse("k:" + k.id, JvmMember.unsupported("no JVM information"))
      val (sOk, sReason) = staticReason(k.id, k.index, k.notInvocable)
      val dyn            = fundamental(k.notInvocable, k.parameters).toLeft(()).flatMap(_ => member('k', i, jm, false))
      val v              = Verdict(sOk, sReason, dyn.isRight, dyn.left.getOrElse(""))
      val applied        = !sOk && dyn.isRight && extensions
      note("constructor", k.id, v, applied)
      if sOk || applied then
        dyn match
          case Right(b) => members += b; register(b, jm)
          case Left(r)  => if sOk then members += MemberBinding('k', i, false, false, "", "", Vector.empty, None, Some(r))
      if applied then k.copy(index = i, notInvocable = None, clauses = clauses(k.clauses, jm.paramDescs, jm.unbox.map(_._1).toSet))
      else if !sOk && k.index >= 0 then k.copy(index = -1, notInvocable = Some(dyn.left.getOrElse(sReason)))
      else k
    }

    val properties = spec.properties.zipWithIndex.map { (p, i) =>
      val gm   = jc.members.getOrElse("g:" + p.id, JvmMember.unsupported("no JVM information"))
      val gDyn = member('g', i, gm, false)
      val gStatic = !topLevel && !jc.extra(p.id)
      val gv   = Verdict(gStatic, staticReason(p.id, p.getter, None)._2, gDyn.isRight, gDyn.left.getOrElse(""))
      note("getter", p.id, gv, !gStatic && gDyn.isRight && extensions)
      gDyn match
        case Right(b) => members += b; register(b, gm)
        case Left(r)  => members += MemberBinding('g', i, false, false, "", "", Vector.empty, None, Some(r))
      val sm = jc.members.get("s:" + p.id)
      sm match
        case None => p
        case Some(sjm) =>
          val sDyn    = member('s', i, sjm, true)
          val sStatic = gStatic && p.setter >= 0
          val sReason = if !gStatic then staticReason(p.id, -1, None)._2 else if p.setter < 0 then "its type " + p.tpe.show + " is outside the renderable subset (R105)" else ""
          val applied = !sStatic && sDyn.isRight && extensions
          note("setter", p.id, Verdict(sStatic, sReason, sDyn.isRight, sDyn.left.getOrElse("")), applied)
          if sStatic || applied then
            sDyn match
              case Right(b) => members += b; register(b, sjm)
              case Left(r)  => members += MemberBinding('s', i, false, false, "", "", Vector.empty, None, Some(r))
          if applied then
            val refinedClass =
              if tokens(p.runtimeClass) == "java.lang.Object" && sjm.unbox.isEmpty && sjm.paramDescs.headOption.exists(_ != "Ljava/lang/Object;") then token(JvmNames.fromDescriptor(sjm.paramDescs.head))
              else p.runtimeClass
            p.copy(setter = i, runtimeClass = refinedClass)
          else if !sStatic && p.setter >= 0 then p.copy(setter = -1)
          else p
    }

    val methods = spec.methods.zipWithIndex.map { (m, i) =>
      val jm             = jc.members.getOrElse("m:" + m.id, JvmMember.unsupported("no JVM information"))
      val (sOk, sReason) = staticReason(m.id, m.index, m.notInvocable)
      val dyn            = fundamental(m.notInvocable, m.parameters).toLeft(()).flatMap(_ => member('m', i, jm, false))
      val v              = Verdict(sOk, sReason, dyn.isRight, dyn.left.getOrElse(""))
      val applied        = !sOk && dyn.isRight && extensions
      note("method", m.id, v, applied)
      if sOk || applied then
        dyn match
          case Right(b) => members += b; register(b, jm)
          case Left(r)  => if sOk then members += MemberBinding('m', i, false, false, "", "", Vector.empty, None, Some(r))
      if applied then m.copy(index = i, notInvocable = None, clauses = clauses(m.clauses, jm.paramDescs, jm.unbox.map(_._1).toSet))
      else if !sOk && m.index >= 0 then m.copy(index = -1, notInvocable = Some(dyn.left.getOrElse(sReason)))
      else m
    }

    // Typed annotation instances: the annotation class's constructor with the explicit arguments and the compiler's
    // default getters for the others, as `new A(name = value)` compiles in the static backend.
    val withMembers = spec.copy(constructors = constructors, properties = properties, methods = methods)
    val annotations = Emitter.annotationsInOrder(withMembers).filter(_.instance >= 0).flatMap { a =>
      jc.annotations.get(a.annotationType) match
        case None =>
          diagnostics += Diagnostic(Diagnostic.StaticOnly, "warning", c.tasty, "annotation instance " + a.instance + " (@" + a.annotationType + ") of " + c.id + ": no JVM constructor derived; the dynamic backend cannot create it")
          None
        case Some(ac) =>
          val ctorOk = confirm(ac.constructor)
          val args = ac.params.map { (name, getter) =>
            val i = a.names.indexOf(name)
            if i >= 0 then literal(a.values(i))
            else getter match
              case Some(g) => confirm(g).map(x => AnnotationArg.Default(x.name))
              case None    => Left("parameter " + name + " has neither an argument nor a default")
          }
          sequence(ctorOk.map(_ => ()) +: args.map(_.map(_ => ()))) match
            case Left(problem) =>
              diagnostics += Diagnostic(Diagnostic.StaticOnly, "warning", c.tasty, "annotation instance " + a.instance + " (@" + a.annotationType + ") of " + c.id + ": " + problem)
              None
            case Right(_) =>
              registrations.method(ac.cls, "<init>", ac.constructor.desc)
              ac.params.foreach { (name, g) =>
                if !a.names.contains(name) then g.foreach { gr =>
                  registrations.method(gr.owner.replace('/', '.'), gr.name, gr.desc)
                  registrations.field(gr.owner.replace('/', '.'), "MODULE$", "L" + gr.owner + ";")
                }
              }
              args.foreach { case Right(AnnotationArg.Literal('y', cls)) => registrations.tpe(jsonName(cls)); case _ => () }
              Some(AnnotationBinding(a.instance, ac.cls, ac.constructor.desc, args.map(_.toOption.get)))
    }

    jc.instance.foreach { ref =>
      confirm(ref) match
        case Right(_) => registrations.field(owner, ref.name, ref.desc)
        case Left(problem) => throw new GeneratorException("object " + c.id + ": " + problem)
    }

    val finalSpec = withMembers
    val binding = ClassBinding(owner, jc.instance.map(_.name), tokens.toVector, members.result(), annotations.toVector)
    (c, finalSpec, binding)

  private def literal(v: AnnotationValue): Either[String, AnnotationArg] = v match
    case AnnotationValue.Str(s)               => Right(AnnotationArg.Literal('s', s))
    case AnnotationValue.Bool(b)              => Right(AnnotationArg.Literal('z', if b then "1" else "0"))
    case AnnotationValue.Integral(n, w)       =>
      val tag = w match
        case IntegralWidth.Byte  => 'b'
        case IntegralWidth.Short => 'h'
        case IntegralWidth.Char  => 'c'
        case IntegralWidth.Int   => 'i'
        case IntegralWidth.Long  => 'j'
      Right(AnnotationArg.Literal(tag, n.toString))
    case AnnotationValue.Floating(d, isFloat) => Right(if isFloat then AnnotationArg.Literal('f', d.toFloat.toString) else AnnotationArg.Literal('d', d.toString))
    case AnnotationValue.ClassRef(t)          => JvmNames.erasure(t, Renderer.Env.empty).toRight("class literal " + t.show + " has no JVM class").map(AnnotationArg.Literal('y', _))
    case other                                => Left("argument " + other + " has no literal form")

  private def sequence[A](xs: Seq[Either[String, A]]): Either[String, Vector[A]] =
    xs.collectFirst { case Left(e) => e } match
      case Some(e) => Left(e)
      case None    => Right(xs.collect { case Right(a) => a }.toVector)

  private val PrimitiveNames = Set("int", "long", "boolean", "double", "float", "short", "byte", "char", "void")

  private def isPrimitive(name: String): Boolean = PrimitiveNames(name)

  /** Internal name of the class a `Class.forName` name refers to (the element class of an array). */
  private def internalOfName(name: String): String =
    if name.startsWith("[") then
      val element = name.dropWhile(_ == '[')
      if element.startsWith("L") then element.substring(1, element.length - 1).replace('.', '/') else "java/lang/Object"
    else name.replace('.', '/')

  /** `[Ljava.lang.String;` gives `java.lang.String[]`, `[I` gives `int[]`; other names stay. */
  private[compiler] def jsonName(name: String): String =
    if !name.startsWith("[") then name
    else
      val dims    = name.takeWhile(_ == '[').length
      val element = name.substring(dims)
      val base =
        if element.startsWith("L") then element.substring(1, element.length - 1)
        else JvmNames.fromDescriptor(element)
      base + "[]" * dims

  /** The native-image registrations of one module, collected while binding and written as one JSON file. */
  private final class Registrations:
    private val types     = mutable.TreeSet.empty[String]
    private val methods   = mutable.TreeMap.empty[String, mutable.TreeSet[String]]
    private val fields    = mutable.TreeMap.empty[String, mutable.TreeSet[String]]
    private val resources = mutable.TreeSet.empty[String]

    def tpe(javaName: String): Unit = types += javaName

    private def descriptorType(d: String): Unit =
      if d.startsWith("L") || d.startsWith("[") then tpe(jsonName(JvmNames.fromDescriptor(d)))

    /** `owner` is a binary name; `desc` a method descriptor. Registers the owner, the parameter and result types. */
    def method(owner: String, name: String, desc: String): Unit =
      tpe(owner)
      val params = JvmNames.parameters(desc)
      params.foreach(descriptorType)
      descriptorType(desc.substring(desc.indexOf(')') + 1))
      val json = "{\"name\": " + quote(name) + ", \"parameterTypes\": [" + params.map(p => quote(jsonName(JvmNames.fromDescriptor(p)))).mkString(", ") + "]}"
      methods.getOrElseUpdate(owner, mutable.TreeSet.empty) += json

    def field(owner: String, name: String, desc: String): Unit =
      tpe(owner)
      descriptorType(desc)
      fields.getOrElseUpdate(owner, mutable.TreeSet.empty) += "{\"name\": " + quote(name) + "}"

    def resource(name: String): Unit = resources += name

    def json: String =
      val sb = new StringBuilder("{\n  \"reflection\": [\n")
      val entries = types.toVector.map { t =>
        val ms = methods.get(t).map(s => ", \"methods\": [\n        " + s.mkString(",\n        ") + "\n      ]").getOrElse("")
        val fs = fields.get(t).map(s => ", \"fields\": [" + s.mkString(", ") + "]").getOrElse("")
        "    {\"type\": " + quote(t) + ms + fs + "}"
      }
      sb ++= entries.mkString(",\n")
      sb ++= "\n  ],\n  \"resources\": [\n"
      sb ++= resources.toVector.map(r => "    {\"glob\": " + quote(globEscape(r)) + "}").mkString(",\n")
      sb ++= "\n  ]\n}\n"
      sb.toString

    private def globEscape(s: String): String = s.flatMap(ch => if "*?[]{}\\".contains(ch) then "\\" + ch else ch.toString)

    private def quote(s: String): String =
      val b = new StringBuilder("\"")
      s.foreach {
        case '"'                    => b ++= "\\\""
        case '\\'                   => b ++= "\\\\"
        case c if c < 32 || c > 126 => b ++= "\\u" + "%04x".format(c.toInt)
        case c                      => b += c
      }
      (b += '"').toString
