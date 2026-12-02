package ap0.dump

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.util.hashing.MurmurHash3

import com.anjunar.scalaee.reflection.*

/** A complete, deterministic dump of a registry through the public API only: the oracle that proves two metadata
  * layouts equivalent (docs/phase1/abi2.md). It records everything a descriptor reports, every query of 9.4 the
  * registry supports, and, for every constructor and method, whether it is invocable. The probe never runs
  * application code: it passes one argument too many (constructors) or a `null` target (methods), so an invocable
  * member fails argument validation and a member without dispatch case raises `NotInvocableException` first.
  *
  * Two sections: `module` lines describe the metadata modules (their ids and ABI version are expected to change between
  * layouts); every other line describes the described classes and must not change.
  *
  * The dump creates the typed annotation instances and the object instances of described objects, which exercises the
  * generated `annotationInstance` and `instance` dispatch. It is not part of any measurement.
  */
object RegistryDump:

  /** Writes the dump to `file` and returns a one-line summary with the digests of the class section and of the whole. */
  def write(registry: ClassRegistry, file: String): String =
    val all     = lines(registry)
    val classes = all.filterNot(_.startsWith("module "))
    val path    = Path.of(file)
    if path.getParent != null then Files.createDirectories(path.getParent)
    Files.write(path, all.mkString("", "\n", "\n").getBytes(UTF_8))
    "registry dump: " + all.size + " lines, class section digest " + hex(MurmurHash3.stringHash(classes.mkString("\n"))) +
      ", full digest " + hex(MurmurHash3.stringHash(all.mkString("\n"))) + ", " + file

  def lines(registry: ClassRegistry): Vector[String] =
    val out = Vector.newBuilder[String]
    registry.modules.foreach { m =>
      out += "module " + m.id + " abi=" + m.abiVersion + " classes=" + m.classes.map(_.value).mkString(",")
    }
    val classes = registry.classes
    out += "classes " + classes.size
    classes.foreach(describe(registry, _, out))

    val annotationTypes = classes.flatMap(_.annotations.map(_.annotationType.value)).distinct.sorted
    annotationTypes.foreach { a =>
      out += "query annotatedWith " + a + " = " + ids(registry.annotatedWith(using token(Type.Class(SymbolId(a)))))
      // 8.7: the declared view next to the effective one.
      out += "query declaredAnnotatedWith " + a + " = " + ids(registry.declaredAnnotatedWith(using token(Type.Class(SymbolId(a)))))
      // Phase 2 (8.5, 9.4): stereotypes.
      out += "query metaAnnotatedWith " + a + " = " + ids(registry.metaAnnotatedWith(using token(Type.Class(SymbolId(a)))))
    }
    val baseSymbols = classes.flatMap(_.baseTypes.flatMap(_.classSymbol).map(_.value)).distinct.sorted
    baseSymbols.foreach { b =>
      out += "query subtypesOf " + b + " = " + ids(registry.subtypesOf(using token(Type.Class(SymbolId(b)))))
    }
    val appliedBases = classes.flatMap(_.baseTypes.collect { case t: Type.Applied => t }).distinct.sortBy(_.toString)
    appliedBases.foreach { t =>
      out += "query subtypesOf " + t + " = " + ids(registry.subtypesOf(using token(t)))
    }
    val packages = classes.map(_.packageName).distinct.sorted
    packages.foreach(p => out += "query packageOf " + p + " = " + ids(registry.packageOf(p)))
    out += "query find(unknown) = " + registry.find("no.such.Type").map(_.id.value)
    out.result()

  private def token(t: Type): TypeToken[Any] = new TypeToken[Any](t)

  private def ids(ds: Seq[ClassDescriptor[?]]): String = ds.map(_.id.value).mkString("[", ",", "]")

  private def describe(registry: ClassRegistry, d: ClassDescriptor[?], out: collection.mutable.Growable[String]): Unit =
    out += "class " + d.id.value
    out += "  name=" + d.name + " fullName=" + d.fullName + " binaryName=" + d.binaryName + " package=" + d.packageName +
      " kind=" + d.kind + " object=" + d.isInstanceOf[ObjectDescriptor[?]] + " toString=" + d
    out += "  runtimeClass=" + d.runtimeClass.getName + " isInstance(null)=" + d.isInstance(null)
    out += "  find=" + registry.find(d.fullName).map(_.id.value) + " findObject=" + registry.findObject(d.fullName).map(_.id.value) +
      " bySymbol=" + registry.bySymbol(d.id).map(_.id.value) + " forClass=" + registry.forClass(d.runtimeClass).map(_.id.value) +
      " same=" + registry.bySymbol(d.id).exists(_ eq d)
    out += "  tpe " + d.tpe
    // Phase 1b: trait descriptors and sealed children (7.2).
    out += "  trait=" + d.isInstanceOf[TraitDescriptor[?]] + " sealedChildren=" + ids(d.sealedChildren)
    d.typeParameters.foreach { t =>
      out += "  typeParameter " + t.index + " " + t.name + " " + t.variance + " lower=" + t.lowerBound + " upper=" + t.upperBound + " ref=" + t.ref
      t.annotations.foreach(a => annotation("    ", a, out))
    }
    d.superTypes.foreach(t => out += "  superType " + t)
    d.baseTypes.foreach(t => out += "  baseType " + t)
    d.baseTypes.flatMap(_.classSymbol).distinct.foreach { s =>
      out += "  typeArgumentsOf " + s.value + " = " + d.typeArgumentsOf(using token(Type.Class(s)))
    }
    d.annotations.foreach(a => annotation("  ", a, out))
    d match
      case o: ObjectDescriptor[?] => out += "  instance " + attempt(o.instance.getClass.getName)
      case _                      => ()
    out += "  primaryConstructor=" + d.primaryConstructor.map(_.id.value)
    d.constructors.foreach { c =>
      out += "  constructor " + c.id.value + " name=" + c.name + " primary=" + c.isPrimary + " declaringClass=" +
        c.declaringClass.id.value + " toString=" + c
      out += "    probe " + attempt(c.newInstance(Seq.fill(c.parameters.size + 1)(null)*))
      c.annotations.foreach(a => annotation("    ", a, out))
      c.parameters.foreach(p => parameter(p, out))
    }
    d.properties.foreach { p =>
      out += "  property " + p.id.value + " name=" + p.name + " kind=" + p.kind + " tpe=" + p.tpe + " runtimeClass=" +
        p.runtimeClass.getName + " writable=" + p.isWritable + " declaringClass=" + p.declaringClass.id.value + " toString=" + p +
        " lookup=" + d.property(p.name).exists(_ eq p)
      // Phase 1b: the constructor parameter, and `typed` at the property's own type (the same member).
      out += "    constructorParameter=" + p.constructorParameter.map(c => c.index + " " + c.name) + " typed=" + p.typed(using token(p.tpe)).exists(_ eq p)
      out += "    probe set " + attempt(p.asInstanceOf[Property[Any, Any]].setAny(null, null))
      p.annotations.foreach(a => annotation("    ", a, out))
    }
    // Phase 1b: fields (7.3), declared ones counted.
    out += "  fields=" + d.fields.size + " declared=" + d.declared.fields.size
    d.fields.foreach { f =>
      out += "  field " + f.id.value + " name=" + f.name + " tpe=" + f.tpe + " mutable=" + f.isMutable + " lazy=" + f.isLazy +
        " static=" + f.isStatic + " inherited=" + f.isInherited + " visibility=" + f.visibility + " declaringClass=" + f.declaringClass.id.value +
        " toString=" + f
      f.annotations.foreach(a => annotation("    ", a, out))
    }
    d.methods.foreach { m =>
      out += "  method " + m.id.value + " name=" + m.name + " returnType=" + m.returnType + " declaringClass=" +
        m.declaringClass.id.value + " toString=" + m + " lookup=" + d.method(m.name, m.parameters.map(_.tpe)*).map(_.id.value) +
        " overloads=" + d.methodsNamed(m.name).size
      out += "    probe " + attempt(m.asInstanceOf[Method[Any]].invoke(null, Seq.fill(m.parameters.size + 1)(null)*))
      m.annotations.foreach(a => annotation("    ", a, out))
      // Phase 2: annotations of the method's type parameters (site TypeParameter).
      m.typeParameters.foreach(t => t.annotations.foreach(a => annotation("    typeParameter " + t.name + " ", a, out)))
      m.parameters.foreach(p => parameter(p, out))
    }

  private def parameter(p: Parameter, out: collection.mutable.Growable[String]): Unit =
    out += "    parameter " + p.index + " " + p.name + " tpe=" + p.tpe + " runtimeClass=" + p.runtimeClass.getName + " toString=" + p
    p.annotations.foreach(a => annotation("      ", a, out))

  private def annotation(indent: String, a: Annotation, out: collection.mutable.Growable[String]): Unit =
    val values   = a.values.toSeq.sortBy(_._1).map((k, v) => k + "=" + v).mkString("[", ", ", "]")
    val explicit = a.values.keys.toSeq.sorted.filter(a.isExplicit).mkString("[", ",", "]")
    out += indent + "annotation " + a.annotationType.value + " values=" + values + " explicit=" + explicit +
      " instance=" + attempt(a.instance.map(_.getClass.getName)) + " source=" + a.source.value + " inherited=" + a.isInherited +
      // Phase 2 (8.1, 8.4, 8.5): site, declared targets, the classes of the meta-annotations.
      " site=" + a.site + (if a.targets.isEmpty then "" else " targets=" + a.targets.map(_.value).mkString("[", ",", "]")) +
      " meta=" + a.metaAnnotations.map(_.annotationType.value).mkString("[", ",", "]")

  /** The result of `body`, or the exception it raised, as text. */
  private def attempt(body: => Any): String =
    try "ok " + body
    catch case e: Throwable => "throws " + e.getClass.getSimpleName + ": " + e.getMessage

  private def hex(h: Int): String =
    val s = Integer.toHexString(h)
    "0" * (8 - s.length) + s
