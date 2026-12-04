package com.anjunar.scalaee.reflection.compiler

import com.anjunar.scalaee.reflection.{AnnotationValue, Type}
import com.anjunar.scalaee.reflection.spi.*
import com.anjunar.scalaee.reflection.internal.*

/** The decoded model of a module in a readable, stable form (architecture document 10.9, "Inspection"): what the
  * runtime reads, decoded from the generated chunks. Golden tests compare it, together with the generated dispatch
  * code; the encoded text itself is not meant to be read.
  *
  * Types are written in their canonical rendering with full `SymbolId`s (`Type.canonicalKey`), member ids relative to
  * their class (`greet(+1).`), class tokens as `#n` with the class literals of the generated `classes` array. The
  * additions of 8.7 (override references, copied annotations, `@notInherited` classes) are printed only where a class
  * or module has them, so that the report of a module without them is the one of before.
  */
object Report:

  def render(
      moduleId: String,
      abi: Int,
      index: ModuleIndex,
      classes: Seq[(ClassSpec, Vector[String], Int)],
      indexBytes: Int,
      javaAnnotations: Seq[JavaAnnotationUse] = Nil,
      typeInfos: Seq[com.anjunar.scalaee.reflection.TypeInfo] = Nil,
      typeBytes: Int = 0,
      typeProblems: Seq[(String, String)] = Nil
  ): String =
    val sb = new StringBuilder
    // One record per line: line ends and other control characters in names, types and reasons are escaped.
    def line(indent: Int, text: String): Unit = sb ++= " " * indent ++= escapeControl(text) ++= "\n"
    line(0, "# Decoded model of module " + moduleId + " (ABI " + abi + ", format " + SpecCodec.FormatVersion + "): " + index.entries.size + " classes")
    line(0, "index (" + indexBytes + " bytes encoded)")
    if index.notInherited.nonEmpty then line(2, "notInherited " + index.notInherited.mkString("[", ", ", "]"))
    // Phase 2: annotation classes without descriptor, their meta-annotation classes and the slot that carries them.
    index.metaAnnotations.foreach(m => line(2, "metaAnnotations " + m.annotationType + " carrier " + m.carrier + " " + m.metaTypes.mkString("[", ", ", "]")))
    // Phase 5: the proxy shapes of the module (11.4).
    index.proxyShapes.zipWithIndex.foreach { (s, i) =>
      line(2, "proxyShape " + i + " " + s.interfaces.mkString("[", ", ", "]"))
      // Generated proxies: the members of the shape's proxy class, in index order.
      s.members.zipWithIndex.foreach((m, k) => line(4, "member " + k + " " + Seq("invoke", "get", "set")(m.kind) + " " + m.owner + " " + m.member))
    }
    // Milestone 3: the classes with an intercepted subclass (S4) and the members it intercepts.
    index.intercepted.zipWithIndex.foreach { (s, i) =>
      line(2, "intercepted " + i + " " + s.cls)
      s.members.zipWithIndex.foreach((m, k) => line(4, "member " + k + " " + Seq("invoke", "get", "set")(m.kind) + " " + m.owner + " " + m.member))
    }
    index.entries.zipWithIndex.foreach { (e, slot) =>
      line(2, "slot " + slot + " " + e.id + " " + e.kind + " " + e.fullName + " " + e.binaryName)
      line(4, "annotations " + e.annotations.mkString("[", ", ", "]"))
      line(4, "baseClasses " + e.baseClasses.mkString("[", ", ", "]"))
      if e.copiedAnnotations.nonEmpty then line(4, "copiedAnnotations " + e.copiedAnnotations.mkString("[", ", ", "]"))
      if e.proxyable then line(4, "proxyable")
      e.notProxyable.foreach(r => line(4, "notProxyable " + r))
      e.notDelegable.foreach(r => line(4, "notDelegable " + r))
      e.notInterceptable.foreach(r => line(4, "notInterceptable " + r))
    }
    classes.foreach { (spec, tokens, bytes) =>
      def rel(id: String): String = if id.startsWith(spec.id) && id.length > spec.id.length then id.substring(spec.id.length) else id
      def tpe(t: Type): String    = Type.canonicalKey(t)
      def cls(n: Int): String     = "#" + n
      def annotations(indent: Int, as: Seq[AnnotationSpec]): Unit =
        as.foreach { a =>
          val args = a.names.zip(a.values).map((n, v) => n + " = " + value(v))
          val from = if a.source.isEmpty then "" else " copied from " + a.source
          // Phase 2: the site and the declared targets of every occurrence (8.1, 8.4).
          val targets = if a.targets.isEmpty then "" else " targets " + a.targets.mkString("[", ", ", "]")
          line(indent, "annotation " + a.annotationType + " instance " + idx(a.instance) + args.mkString(" (", ", ", ")") + from + " site " + a.site + targets)
        }
      def clauses(indent: Int, cs: Seq[ParameterClause]): Unit =
        cs.foreach { c =>
          line(indent, "clause " + c.kind.toString.toLowerCase)
          c.parameters.foreach { p =>
            line(indent + 2, "parameter " + p.name + ": " + tpe(p.tpe) + " class " + cls(p.runtimeClass) + (if p.hasDefault then " default" else "") +
              p.defaultValue.fold("")(v => " = " + value(v)))
            annotations(indent + 4, p.annotations)
            annotations(indent + 4, p.copiedAnnotations)
          }
        }
      def typeParameter(indent: Int, tp: TypeParameterSpec): Unit =
        line(indent, "typeParameter " + tp.name + " " + tp.variance + " >: " + tpe(tp.lowerBound) + " <: " + tpe(tp.upperBound))
        annotations(indent + 2, tp.annotations)
      def overrides(indent: Int, refs: Seq[String]): Unit =
        if refs.nonEmpty then line(indent, "overrides " + refs.mkString("[", ", ", "]"))

      line(0, "class " + spec.id + " (" + bytes + " bytes encoded)")
      line(2, "fullName " + spec.fullName + "; binaryName " + spec.binaryName + "; kind " + spec.kind + "; runtimeClass " + cls(spec.runtimeClass))
      line(2, "classes " + tokens.zipWithIndex.map((t, i) => "#" + i + " " + t).mkString(", "))
      spec.typeParameters.foreach(typeParameter(2, _))
      spec.parents.foreach(t => line(2, "parent " + tpe(t)))
      spec.baseTypes.foreach(t => line(2, "base " + tpe(t)))
      annotations(2, spec.annotations)
      annotations(2, spec.copiedAnnotations)
      spec.accessorLayout.foreach(l => line(2, "privateAccess " + l))
      if spec.javaStatics then line(2, "javaStatics")
      if spec.carriedMetaAnnotations.nonEmpty then
        line(2, "carriedMetaAnnotations")
        spec.carriedMetaAnnotations.foreach { a =>
          val args = a.names.zip(a.values).map((n, v) => n + " = " + value(v))
          line(4, "annotation " + a.annotationType + " instance " + idx(a.instance) + args.mkString(" (", ", ", ")") + " on " + a.source + " site " + a.site)
        }
      if spec.newArray then line(2, "newArray")
      spec.enumCases.zipWithIndex.foreach((e, i) => line(2, "case " + i + " " + e.name + e.caseClass.fold(" value " + e.index)(c => " class " + c)))
      if spec.sealedChildren.nonEmpty then line(2, "sealedChildren " + spec.sealedChildren.mkString("[", ", ", "]"))
      if spec.modifiers != com.anjunar.scalaee.reflection.Modifiers.Empty then
        val m = spec.modifiers
        line(2, "modifiers " + Seq(m.isAbstract -> "abstract", m.isFinal -> "final", m.isSealed -> "sealed", m.isCase -> "case", m.isOpen -> "open", m.isValueClass -> "value").collect { case (true, w) => w }.mkString(" "))
      spec.constructors.foreach { k =>
        line(2, "constructor " + rel(k.id) + " index " + idx(k.index) + (if k.primary then " primary" else "") + defaults(k.parameters, k.defaultsIndex) + vis(k.visibility) + why(k.notInvocable))
        annotations(4, k.annotations)
        clauses(4, k.clauses)
      }
      spec.properties.foreach { p =>
        line(2, "property " + rel(p.id) + " " + p.name + " " + p.kind + ": " + tpe(p.tpe) + " class " + cls(p.runtimeClass) +
          " get " + idx(p.getter) + " set " + idx(p.setter) + (if p.updater >= 0 then " update " + p.updater else "") + vis(p.visibility) +
          p.notReadable.fold("")(r => " (not readable: " + r + ")") + p.inheritedFrom.fold("")(b => " flattened from " + b))
        // Phase 1b: the field behind the property and the constructor parameter it is the val or var of.
        p.field.foreach { f =>
          line(4, "field" + (if f.isStatic then " static" else "") + (if f.annotations.nonEmpty then " annotations " + f.annotations.mkString("[", ", ", "]") else "") +
            (if p.constructorParameter >= 0 then " constructorParameter " + p.constructorParameter else ""))
        }
        if p.field.isEmpty && p.constructorParameter >= 0 then line(4, "constructorParameter " + p.constructorParameter)
        annotations(4, p.annotations)
        overrides(4, p.overrides)
        annotations(4, p.copiedAnnotations)
      }
      spec.methods.foreach { m =>
        line(2, "method " + rel(m.id) + " " + m.name + " index " + idx(m.index) + " returns " + tpe(m.returnType) + defaults(m.parameters, m.defaultsIndex) + vis(m.visibility) + why(m.notInvocable) + m.inheritedFrom.fold("")(b => " flattened from " + b))
        if m.modifiers != com.anjunar.scalaee.reflection.MethodModifiers.Empty then
          val mm = m.modifiers
          line(4, "modifiers " + Seq(mm.isAbstract -> "abstract", mm.isFinal -> "final", mm.isOverride -> "override", mm.isInline -> "inline", mm.isExtension -> "extension", mm.isInfix -> "infix").collect { case (true, w) => w }.mkString(" "))
        m.typeParameters.foreach(typeParameter(4, _))
        annotations(4, m.annotations)
        overrides(4, m.overrides)
        annotations(4, m.copiedAnnotations)
        clauses(4, m.clauses)
      }
    }
    // Phase 2 (ADR-022, milestone 4): Java annotations on described elements, not modelled; listed so that nothing is
    // dropped unnoticed. Printed only where a module has some.
    if javaAnnotations.nonEmpty then
      line(0, "java annotations (not modelled, ADR-022): " + javaAnnotations.size)
      javaAnnotations.distinct.sortBy(j => (j.element, j.annotationType, j.position)).foreach(j => line(2, j.element + " @" + j.annotationType + " at " + j.position))
    // Phase 4 (6.5, 9.4): the module's type information, decoded; printed only where a module has some.
    if typeInfos.nonEmpty || typeProblems.nonEmpty then
      import com.anjunar.scalaee.reflection.{TypeInfo, TypeParameterInfo}
      def key(t: Type): String = Type.canonicalKey(t)
      def params(ps: Seq[TypeParameterInfo]): String =
        if ps.isEmpty then ""
        else ps.map(p => p.name + " " + p.variance + " " + key(p.lowerBound) + " .. " + key(p.upperBound)).mkString(" [", ", ", "]")
      line(0, "types (" + typeInfos.size + " declarations, " + typeBytes + " bytes encoded)")
      typeInfos.foreach {
        case c: TypeInfo.ClassInfo =>
          val m = c.modifiers
          val mods = Seq(m.isAbstract -> "abstract", m.isFinal -> "final", m.isSealed -> "sealed", m.isCase -> "case", m.isOpen -> "open", m.isValueClass -> "value")
            .collect { case (true, w) => " " + w }.mkString
          line(2, "skeleton " + c.symbol.value + " " + c.kind + mods + params(c.typeParameters))
          if c.parents.nonEmpty then line(4, "parents " + c.parents.map(key).mkString(", "))
          line(4, "bases " + c.baseTypes.map(key).mkString(", "))
        case o: TypeInfo.OpaqueInfo => line(2, "opaque " + o.symbol.value + params(o.typeParameters) + " <: " + key(o.upperBound) + " = " + key(o.underlying))
        case a: TypeInfo.AliasInfo  => line(2, "alias " + a.symbol.value + params(a.typeParameters) + " = " + key(a.alias))
        case v: TypeInfo.ValueInfo  => line(2, "value " + v.symbol.value + ": " + key(v.widened))
      }
      typeProblems.foreach((s, r) => line(2, "no type information for " + s + ": " + r))
    sb.toString

  private def idx(i: Int): String = if i < 0 then "-" else i.toString

  /** The `…WithDefaults` index of an executable that has defaults (10.3); nothing for one without. */
  private def defaults(ps: Seq[ParameterSpec], index: Int): String = if ps.exists(_.hasDefault) then " withDefaults " + idx(index) else ""

  private def vis(v: com.anjunar.scalaee.reflection.Visibility): String = if v == com.anjunar.scalaee.reflection.Visibility.Public then "" else " " + v.toString.toLowerCase

  private def why(reason: Option[String]): String = reason.fold("")(r => " (not invocable: " + r + ")")

  private def value(v: AnnotationValue): String = v match
    case AnnotationValue.ClassRef(t) => "classOf[" + Type.canonicalKey(t) + "]"
    case AnnotationValue.Arr(es)     => es.map(value).mkString("Arr(", ", ", ")")
    case AnnotationValue.Nested(d)   => d.names.zip(d.values).map((n, v) => n + " = " + value(v)).mkString("Nested(@" + d.annotationType.value + "(", ", ", "))")
    case AnnotationValue.EnumCase(t, n) => "EnumCase(" + t.value + ", " + n + ")"
    case other                       => other.toString

  private def escapeControl(s: String): String =
    if s.forall(_ >= ' ') then s
    else
      val sb = new StringBuilder
      s.foreach {
        case '\n'          => sb ++= "\\n"
        case '\r'          => sb ++= "\\r"
        case '\t'          => sb ++= "\\t"
        case c if c < ' '  => sb ++= "\\x" ++= Integer.toHexString(c.toInt)
        case c             => sb += c
      }
      sb.toString
