package com.anjunar.scalaee.reflection.compiler

import java.nio.file.{Files, Path, Paths}

import scala.collection.mutable
import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.quoted.*
import scala.tasty.inspector.*
import scala.util.Using

import com.anjunar.scalaee.reflection.{AnnotationSite, AnnotationValue, ClassKind, IntegralWidth, MethodModifiers, Modifiers, PropertyKind, Type, TypeAlgebra, TypeInfo, TypeInfoLevel, Variance, Visibility}
import com.anjunar.scalaee.reflection.internal.{AnnotationSpec, ClassSpec, ClauseKind, ConstructorSpec, FieldSpec, IndexEntry, MethodSpec, ParameterClause, ParameterSpec, PropertySpec, ProxyMemberSpec, TypeParameterSpec}
import com.anjunar.scalaee.reflection.internal.quoted.{PrivateLayout, TypeConversion}

/** Stages 1 and 2 of the pipeline (architecture document 4.1, 4.2, 9.1): discovers the public classes,
  * traits and objects of the inspected `.tasty` files and extracts them into the specification model of
  * `com.anjunar.scalaee.reflection.spi` ([[Described]]: index entry, class specification, class tokens, positions).
  *
  * Discovery is tree traversal over the compilation units: package clauses are entered, class definitions are taken,
  * method and value bodies are never entered, so local and anonymous classes are never seen. Skipped: compiler
  * synthesised companions (`Synthetic | Module`), the class the compiler writes for a `@main` method (`Invisible`,
  * which source cannot name; 1.0.2, F-AS21), non-public classes. The wrapper of a file's top-level definitions
  * (`<file>$package`) is described as an object since phase 6, where it declares a public term.
  * Classes nested in objects are described (milestone 3c); inner classes of classes and traits are reported (R104).
  *
  * Annotations (8.7, ADR-025): the declared annotations of every element in source order (`Symbol.annotations` lists
  * them in reverse), compiler-internal ones (`scala.annotation.internal`) and Java ones left out; per property and
  * method the members it overrides (`Symbol.allOverriddenSymbols`); and the annotations of ancestors that have no
  * descriptor, copied with their source. An ancestor has a descriptor if this run describes it or if a build manifest on
  * the dependency classpath lists it ([[MetadataLookup]]; phase 3, 9.2).
  *
  * Not thread-safe; one instance per inspector run.
  */
final class Extractor(
    classDirectory: Path,
    classpath: List[String] = Nil,
    javaClasses: List[(String, String)] = Nil,
    val selection: Selection = Selection.All,
    val adoptedRoot: Option[Path] = None,
    ownUnreadableIsError: Boolean = true,
    val requestedShapes: List[List[String]] = Nil,
    val signatureSkeletons: Boolean = true,
    adoptedJava: List[String] = Nil
) extends Inspector:

  val classes: ArrayBuffer[Described]       = ArrayBuffer.empty
  val diagnostics: ArrayBuffer[Diagnostic] = ArrayBuffer.empty

  /** Phase 6a (RR-15): the class files of the Java classes adopted from `reflectionAdopt` (the `tasty` of their
    * [[Described]]), which the generator marks adopted with a fingerprint (9.6).
    */
  val adoptedJavaFiles: mutable.Set[String] = mutable.LinkedHashSet.empty

  /** `SymbolId`s of the annotation classes marked `@notInherited` that the declared annotations of this module use. */
  val notInherited: mutable.TreeSet[String] = mutable.TreeSet.empty

  /** Phase 3 (Q-24, 8.7): the hash of the inheritable annotations of every ancestor without descriptor whose
    * annotations this module copied, by the ancestor's Scala full name; recorded in the module's build manifest.
    */
  val ancestorHashes: mutable.TreeMap[String, String] = mutable.TreeMap.empty

  /** The manifests of the dependency classpath, read once. */
  lazy val lookup: MetadataLookup = new MetadataLookup(classpath)

  /** Java annotations on described elements (ADR-022; phase 2 milestone 4): not modelled, listed in the report. */
  val javaAnnotations: ArrayBuffer[JavaAnnotationUse] = ArrayBuffer.empty

  /** Annotation classes without descriptor that the module's annotations use, transitively through their
    * meta-annotations (8.5; phase 2 milestone 2): the class that carries the structural data (its `SymbolId`; the
    * generator turns it into a slot) and the annotation classes of the meta-annotations. Their data is in the carrier's
    * `ClassSpec.carriedMetaAnnotations`.
    */
  val metaAnnotations: ArrayBuffer[(String, String, List[String])] = ArrayBuffer.empty

  /** Phase 5 (11.4): the proxy shapes this module registers, by key (their interfaces' binary names), from the requests of
    * its classes and traits and from `reflectionProxyShapes` ([[requestedShapes]]).
    */
  val proxyShapes: mutable.TreeMap[String, ProxyShapeOut] = mutable.TreeMap.empty

  /** Phase 5 (11.4): the proxyability of every described trait and Java interface, by `SymbolId`: `None` for a proxyable
    * one, the reason otherwise.
    */
  val proxyability: mutable.TreeMap[String, Option[String]] = mutable.TreeMap.empty

  /** Generated proxies: the members of the own shape of every proxyable trait and Java interface, by `SymbolId`, for the
    * module's build manifest (`r` records): downstream modules build proxy classes of shapes with these traits.
    */
  val proxyMembers: mutable.TreeMap[String, Vector[ProxyMemberRecord]] = mutable.TreeMap.empty

  /** Phase 4 (6.5, 9.4): the module's type information by `SymbolId`, for [[com.anjunar.scalaee.reflection.internal.SpecCodec.encodeTypes]]:
    * skeletons of the ancestors without descriptor, opaque types, aliases and stable values (`ExtractionRun.typeInformation`).
    */
  val typeInfos: mutable.TreeMap[String, TypeInfo] = mutable.TreeMap.empty

  /** Phase 4: declarations whose type information could not be computed (the compiler threw), with the reason. */
  val typeInfoProblems: mutable.TreeMap[String, String] = mutable.TreeMap.empty

  /** Generated proxies, milestone 3: the module's classes with an intercepted subclass (S4), by binary name. */
  val intercepted: mutable.TreeMap[String, InterceptedOut] = mutable.TreeMap.empty

  /** Generated proxies, milestone 3: for each class of the module that requests a proxy, by `SymbolId`, why it has no
    * delegating class proxy (S5) and why no intercepted subclass (S4); `None` where it has one.
    */
  val classReasons: mutable.TreeMap[String, (Option[String], Option[String])] = mutable.TreeMap.empty

  /** Phase 6a (CDI requirement RR-29): the members of every described class of the module that a generated class of
    * another module can extend (not final, sealed or an object), by `SymbolId`, for the build manifest (`c` records).
    */
  val classMembers: mutable.TreeMap[String, Vector[ClassMemberRecord]] = mutable.TreeMap.empty

  def inspect(using Quotes)(tastys: List[Tasty[quotes.type]]): Unit =
    val run   = new ExtractionRun[quotes.type](quotes, classDirectory, lookup, this)
    // R4: a compilation unit whose trees cannot be traversed is reported and left out (milestone 7). Only the module's
    // own and adopted TASTy files are described; the carrier file of a module without TASTy (P6) is not.
    val found = tastys.filter(t => run.inModule(t.path)).flatMap { t =>
      try run.discover(t.path, t.ast)
      catch
        case e: VirtualMachineError => throw e
        case e: Throwable =>
          // Q-17: an error for a file of the module's own class directory, a warning for an adopted one.
          val own = _root_.java.nio.file.Paths.get(t.path).toAbsolutePath.normalize.startsWith(classDirectory.toAbsolutePath.normalize)
          diagnostics += Generator.unreadable(own && ownUnreadableIsError, run.relativePath(t.path), "the generator could not read it: " + run.describeError(e))
          Nil
    }
    // Phase 2 (7.4): the Java classes of the module, found by the generator in the class directory.
    val java = run.discoverJava(javaClasses)
    // Phase 6a (RR-15, Q-43): Java classes without TASTy that reflectionAdopt names, JDK interfaces among them.
    val adoptedFromClassFiles = run.discoverAdoptedJava(adoptedJava)
    run.describeAll(found, java ++ adoptedFromClassFiles)
    // Phase 5, generated proxies: verdicts and members of the traits, shape requests, proxy diagnostics (11.3 to 11.5).
    run.proxies(requestedShapes)
    // Phase 4 (6.5, 9.4): skeletons, opaque types, aliases and values, after everything else has been converted.
    run.typeInformation(signatureSkeletons)
    // Phase 3 (Q-24): the hashes of the ancestors this module copied annotations from, and those of the manifests.
    run.recordAncestorHashes()
    run.compareManifestHashes()

/** Whether a class on the dependency classpath has a descriptor: a build manifest on the dependency classpath lists it
  * (9.1, 9.2; phase 3). Until phase 3 the test was a generated `<binary name>$$Reflection.class` next to the class
  * (E-31). Build-time code; reads every directory and JAR of the classpath once.
  */
final class MetadataLookup(classpath: List[String]):
  lazy val read: BuildManifest.Read = BuildManifest.readAll(classpath)
  private lazy val describedClasses: Set[String] = read.manifests.iterator.flatMap(_.manifest.described).toSet

  /** `binaryName` is the JVM binary name of a class, `com.acme.User` or `com.acme.Outer$Inner`. */
  def described(binaryName: String): Boolean = describedClasses(binaryName)

  /** Phase 5: whether a trait or Java interface of a dependency is proxyable, by its JVM binary name, as its module's
    * manifest records it (`p`, `q`): `Some(None)` proxyable, `Some(Some(reason))` not, `None` not recorded.
    */
  def proxyability(binaryName: String): Option[Option[String]] = proxyInfo.get(binaryName)

  /** Generated proxies: the members of the own shape of a proxyable trait or Java interface of a dependency, by its JVM
    * binary name, as its module's manifest records them (`r`); empty if none are recorded.
    */
  def proxyMembers(binaryName: String): Vector[ProxyMemberRecord] = proxyMemberInfo.getOrElse(binaryName, Vector.empty)

  /** Phase 6a (CDI requirement RR-29): the members of a described class of a dependency that a generated class can
    * extend, by its JVM binary name, as its module's manifest records them (`c`); `None` if its module records none (a
    * module generated before phase 6a, or a class no generated class can extend).
    */
  def classMembers(binaryName: String): Option[Vector[ClassMemberRecord]] = classMemberInfo.get(binaryName)

  private lazy val classMemberInfo: Map[String, Vector[ClassMemberRecord]] =
    read.manifests.iterator.flatMap(_.manifest.classMembers).toVector.groupMap(_._1)(_._2)

  private lazy val proxyMemberInfo: Map[String, Vector[ProxyMemberRecord]] =
    read.manifests.iterator.flatMap(_.manifest.proxyMembers).toVector.groupMap(_._1)(_._2)

  private lazy val proxyInfo: Map[String, Option[String]] =
    read.manifests.iterator.flatMap(f => f.manifest.proxyable.map(_ -> Option.empty[String]) ++ f.manifest.notProxyable.map((n, r) => n -> Some(r))).toMap

private final class ExtractionRun[Q <: Quotes](val q: Q, classDirectory: Path, lookup: MetadataLookup, out: Extractor):
  import q.reflect.*

  /** The shared conversion, with one addition: the primary constructor of a generic class has type parameters of its
    * own (distinct symbols, owned by the constructor); references to them are mapped to the class's parameters.
    */
  private object conversion extends TypeConversion[q.type](q):
    import quotes.reflect.*
    override protected def abstractType(tpe: TypeRepr, symbol: Symbol): Type =
      // A reference whose symbol has no denotation (seen in the standard library's TASTy, milestone 8).
      if symbol.isNoSymbol then return Type.Unsupported("unresolved type " + tpe.show)
      val owner = symbol.owner
      if symbol.isTypeParam && owner.isClassConstructor then
        val index = owner.paramSymss.flatten.filter(_.isTypeParam).indexOf(symbol)
        if index >= 0 then Type.Param(symbolId(owner.owner), index) else super.abstractType(tpe, symbol)
      else super.abstractType(tpe, symbol)

    /** Phase 4: every class, object, opaque type and stable value the conversion referenced, in order of first use. */
    val references: ArrayBuffer[(Symbol, TypeRepr)] = ArrayBuffer.empty
    private val referencedSymbols                   = mutable.HashSet.empty[Symbol]
    override protected def referenced(ref: TypeRepr, symbol: Symbol): Unit =
      if referencedSymbols.add(symbol) then references += ((symbol, ref))

    /** The poly type of the generic member being flattened and its id (milestone 3b): its parameters are the member's. */
    var polyOwner: Option[(TypeRepr, String)] = None
    override protected def paramRef(binder: TypeRepr, index: Int, tpe: TypeRepr): Type =
      // Phase 2: in the signature of a Java method as seen through `memberType` the references can name a copy of the
      // poly type rather than the instance itself (seen for `<T> List<T> twice(T)`); within one signature the poly type
      // is identified by its parameter names as well.
      def samePoly: Boolean = (polyOwner.map(_._1), binder) match
        case (Some(a: PolyType), b: PolyType) => a.paramNames == b.paramNames
        case _                                => false
      polyOwner match
        case Some((pt, owner)) if (pt.asInstanceOf[AnyRef] eq binder.asInstanceOf[AnyRef]) || samePoly => Type.Param(com.anjunar.scalaee.reflection.SymbolId(owner), index)
        case _ => super.paramRef(binder, index, tpe)

  private def toType(t: TypeRepr): Type = conversion.toType(t)
  private def id(s: Symbol): String     = conversion.symbolId(s).value

  /** A class this run describes, with the `.tasty` file it comes from. */
  final case class Found(cd: ClassDef, tasty: String, stem: String)

  /** `SymbolId`s of the classes this run describes; set by [[describeAll]] before any class is extracted. */
  private var describedHere: Set[String] = Set.empty

  /** Phase 4 (6.5, 9.4; [[Extractor.typeInfos]]): the module's type information, for the registry's `typeInfo` and its
    * conformance checks:
    *
    *  - the skeleton (kind, type parameters, base types, modifiers) of every base class of a described class that has no
    *    descriptor (6.5 "Skeleton"; built-in classes of the algebra excepted);
    *  - the opaque types the described classes and objects declare, and those their signatures use;
    *  - the public transparent aliases they declare;
    *  - the stable values (not objects) whose singleton types their signatures use;
    *  - with `signatureSkeletons` (Q-7; the default since phase 6), also the skeleton of every class and object their
    *    signatures use.
    *
    * What these entries' own types reference is added in turn. Where the compiler throws for a declaration, it gets no
    * entry ([[Extractor.typeInfoProblems]]) and the algebra answers `Unknown` for what needs it.
    */
  def typeInformation(signatureSkeletons: Boolean): Unit =
    val done = mutable.HashSet.empty[Symbol]
    def record(s: Symbol)(info: => TypeInfo): Unit =
      if done.add(s) then
        try
          val i = info
          if !out.typeInfos.contains(i.symbol.value) then out.typeInfos(i.symbol.value) = i
        catch
          case e: VirtualMachineError => throw e
          case e: Throwable           => out.typeInfoProblems(try id(s) catch case _: Throwable => s.toString) = describeError(e)
    def skeleton(s: Symbol): Unit =
      if s.isClassDef && !TypeAlgebra.builtIn(com.anjunar.scalaee.reflection.SymbolId(id(s))).isDefined && !hasDescriptor(s) then
        record(s)(conversion.classInfo(s, TypeInfoLevel.Skeleton))
    val described = symbolsById.toVector.sortBy(_._1).map(_._2)
    described.foreach(cls => This(cls).tpe.baseClasses.foreach(skeleton))
    described.foreach { cls =>
      // Seen from outside: within its object an opaque type is transparent.
      val prefix = if cls.flags.is(Flags.Module) then cls.companionModule.termRef else This(cls).tpe
      cls.declaredTypes.foreach { t =>
        if t.flags.is(Flags.Opaque) then record(t)(conversion.opaqueInfo(t, prefix))
        else if t.isAliasType && !t.isClassDef && isPublic(t) then record(t)(conversion.aliasInfo(t, prefix))
      }
    }
    // The references of the signatures, and of the entries computed in this loop.
    var i = 0
    while i < conversion.references.size do
      val (s, ref) = conversion.references(i)
      i += 1
      if s.isClassDef then
        if signatureSkeletons then skeleton(s)
      else if s.flags.is(Flags.Opaque) then
        ref match
          case tr: TypeRef => record(s)(conversion.opaqueInfo(s, tr.qualifier))
          case _           => ()
      else if s.isTerm && !s.isPackageDef && !s.flags.is(Flags.Module) then
        ref match
          case tr: TermRef => record(s)(TypeInfo.ValueInfo(conversion.symbolId(s), conversion.toType(tr.widen)))
          case _           => ()

  /** Phase 6a (RR-12): the source files of the compilation units this run reads, the module's own and adopted ones;
    * [[flattened]] writes the position of a member only when its source is one of them.
    */
  private val moduleSources = mutable.HashSet.empty[String]

  /** Stage 1: the describable top-level classes of one compilation unit. */
  def discover(tastyPath: String, ast: Tree): List[Found] =
    moduleSources += ast.pos.sourceFile.path
    val rel  = relative(tastyPath)
    val stem = rel.substring(rel.lastIndexOf('/') + 1).stripSuffix(".tasty")
    val found = ArrayBuffer.empty[Found]
    def walk(tree: Tree): Unit = tree match
      case p: PackageClause => p.stats.foreach(walk)
      case cd: ClassDef     => found ++= topLevel(cd, rel, stem)
      case _                => ()
    walk(ast)
    found.toList

  /** Stage 2, after discovery of the whole module: which ancestors have a descriptor depends on all of it.
    *
    * Error isolation per class (R4, docs/phase1/completion.md, milestone 7): a class whose extraction fails (a symbol
    * TASTy refers to is missing from the class path, a tree the extractor does not expect) is reported as R111 with its
    * position and left out; the other classes are described. Fatal errors (out of memory) are not caught.
    */
  def describeAll(allFound: List[Found], allJava: List[FoundJava] = Nil): Unit =
    // Phase 3: the selection of 9.1 (scope, include, exclude, @unreflected) over Scala and Java classes.
    val (found, java) = select(allFound, allJava)
    describedHere = found.iterator.map(f => id(f.cd.symbol)).toSet ++ java.flatMap(j => id(j.cls) :: (if javaStatics(j.cls).nonEmpty then List(id(j.cls.companionModule.moduleClass)) else Nil))
    found.foreach { f =>
      try
        noClassLiteral(f.cd.symbol) match
          case Some(tp) =>
            // Not even `classOf[C[?, ...]]` type-checks for such a class (the compiler's recursion limit; milestone 8,
            // `scala.collection.IterableFactoryDefaults`), and since phase 6 the lambda to `Nothing` is written where it
            // is enough; where it is not, the class cannot have a metadata class.
            report(Diagnostic.NoClassLiteral, "warning", f.cd.symbol, f.tasty,
              "class " + f.cd.symbol.fullName + " is not described: its higher-kinded type parameter " + tp + " has a bound that refers to the class's type parameters and higher-kinded parameters or a lower bound of its own, so no class literal of it can be written")
          case None if isExperimental(f.cd.symbol) || f.cd.symbol.fullName == "scala.Unit$" =>
            // Experimental definitions can be referenced only from experimental code (milestone 8, scala.CanThrow).
            // scala.Unit: "the Unit companion object is not allowed in source" (Scala 3).
            report(Diagnostic.Experimental, "info", f.cd.symbol, f.tasty, "class " + f.cd.symbol.fullName + " is not described: generated code cannot reference it (experimental, compile-time only, or the Unit companion)")
          case None =>
            val d = describe(f.cd, f.tasty, f.stem)
            out.classes += d
            symbolsById(d.id) = f.cd.symbol
            // 8.5: what the class's annotations use, committed only for a class described completely.
            currentUses.foreach(cls => usedAnnotations.getOrElseUpdate(cls, mutable.TreeSet.empty) += d.id)
      catch
        case e: VirtualMachineError => throw e
        case e: Throwable =>
          val name = try f.cd.symbol.fullName catch case _: Throwable => f.tasty
          val where = try position(f.cd.symbol, f.tasty) catch case _: Throwable => f.tasty
          out.diagnostics += Diagnostic(Diagnostic.Unreadable, "warning", where, "class " + name + " is not described: the generator could not read it: " + describeError(e))
    }
    java.foreach { j =>
      try
        val ds = describeJava(j)
        out.classes ++= ds
        ds.headOption.foreach(d => symbolsById(d.id) = j.cls)
      catch
        case e: VirtualMachineError => throw e
        case e: Throwable =>
          out.diagnostics += Diagnostic(Diagnostic.Unreadable, "warning", j.classFile, "Java class " + j.cls.fullName + " is not described: the generator could not read it: " + describeError(e))
    }
    // Phase 6 (CDI RR-20): the underlying types of the opaque types the described signatures use, for validation.
    val opaques = opaqueUnderlyings()
    if opaques.nonEmpty then out.classes.mapInPlace(_.copy(opaques = opaques))
    metaAnnotationClosure()

  /** The underlying type of every opaque type the conversion has referenced so far, by `SymbolId`, as seen from the prefix
    * of its reference (phase 6, milestone 6 of phase 4). The underlying type of one may reference another, which is then
    * added in turn. Where the compiler throws for one, it has no entry, and a parameter of it stays not invocable.
    */
  private def opaqueUnderlyings(): Map[String, Type] =
    val b = Map.newBuilder[String, Type]
    var i = 0
    while i < conversion.references.size do
      val (s, ref) = conversion.references(i)
      i += 1
      if s.flags.is(Flags.Opaque) then
        ref match
          case tr: TypeRef =>
            try b += id(s) -> conversion.opaqueInfo(s, tr.qualifier).underlying
            catch
              case e: VirtualMachineError => throw e
              case _: Throwable           => ()
          case _ => ()
    b.result()

  // ---------------------------------------------------------------------------------------------------------------
  // Java classes as described types (7.4; phase 2 milestone 5)

  /** A public Java class of the module and its class file (relative to the class directory, for diagnostics). */
  final case class FoundJava(cls: Symbol, classFile: String)

  /** The Java classes of the module: the generator names the top-level ones by the class files of the class directory
    * that have no TASTy (`p/Name.class` without `p/Name.tasty`); the compiler's class-file reader gives their symbols
    * (`Symbol.requiredClass`), and their public static nested classes are found among the members of the companion
    * that holds a Java class's statics. Package-private classes and Java annotation interfaces are not described.
    */
  def discoverJava(classFiles: List[(String, String)]): List[FoundJava] =
    classFiles.flatMap { (name, file) =>
      try
        val s = Symbol.requiredClass(name)
        if s.isNoSymbol || !s.flags.is(Flags.JavaDefined) then Nil else javaClassesIn(s, file)
      catch
        case e: VirtualMachineError => throw e
        case e: Throwable =>
          out.diagnostics += Diagnostic(Diagnostic.Unreadable, "warning", file, "Java class " + name + " is not described: the generator could not read it: " + describeError(e))
          Nil
    }

  /** Phase 6a (CDI requirement RR-15, Q-43): the classes `reflectionAdopt` names literally that have no TASTy on the
    * classpath, such as JDK interfaces (`java.sql.Connection`), found by the compiler's class-file reader and described
    * from their class files as adopted classes (9.6), together with the Java interfaces they extend that declare members
    * and that no module describes: a generated proxy of an interface overrides the members of its base interfaces too,
    * and their dispatch needs descriptors. A class a build manifest lists is not adopted (R123); a name that is not a
    * Java class is reported (R153), a base interface adopted with it as well (R152, an info).
    */
  def discoverAdoptedJava(names: List[String]): List[FoundJava] =
    val adopted = mutable.LinkedHashMap.empty[Symbol, List[FoundJava]]
    def file(s: Symbol): String = binaryNameOf(s).replace('.', '/') + ".class"
    def declaresMembers(b: Symbol): Boolean =
      b.declarations.exists(m => m.isTerm && !m.isClassDef && !m.flags.is(Flags.Module) && !m.flags.is(Flags.JavaStatic) && isPublic(m))
    def visit(s: Symbol, by: Option[Symbol]): Unit =
      if !adopted.contains(s) then
        if hasDescriptor(s) then
          if by.isEmpty then
            out.diagnostics += Diagnostic(Diagnostic.NotAdopted, "info", file(s),
              "class " + fullNameOf(s) + " is not adopted: a build manifest on the classpath lists it, so its own module describes it (9.6)")
        else
          val found = javaClassesIn(s, file(s))
          adopted(s) = found
          if found.nonEmpty then
            out.adoptedJavaFiles += file(s)
            by.foreach { d =>
              out.diagnostics += Diagnostic(Diagnostic.AdoptedBase, "info", file(s),
                "Java interface " + fullNameOf(s) + " is adopted with " + fullNameOf(d) + ", which extends it: a proxy of " +
                  fullNameOf(d) + " overrides its members, and no module describes it (phase 6a)")
            }
            This(s).tpe.baseClasses.drop(1).foreach { b =>
              if b.flags.is(Flags.JavaDefined) && b.flags.is(Flags.Trait) && !PlatformNames(b.fullName) && declaresMembers(b) then visit(b, Some(s))
            }
    names.foreach { n =>
      val s =
        try Symbol.requiredClass(n)
        catch
          case e: VirtualMachineError => throw e
          case _: Throwable           => Symbol.noSymbol
      if s.isNoSymbol || !s.flags.is(Flags.JavaDefined) then
        out.diagnostics += Diagnostic(Diagnostic.AdoptNotFound, "warning", n,
          "reflectionAdopt names " + n + ", which matches no class with TASTy on the classpath and no Java class (phase 6a)")
      else visit(s, None)
    }
    adopted.values.flatten.toList

  private val PlatformNames = Set("java.lang.Object", "java.io.Serializable")

  /** The setter `name` of a Java bean property with getter `getter`, seen from `cls`: the overload with one parameter of
    * the getter's result type (phase 6a: `java.sql.Connection` overloads `setClientInfo`).
    */
  private def javaSetterOf(cls: Symbol, owner: Symbol, name: String, getter: Symbol): Option[Symbol] =
    val self = This(cls).tpe
    val tpe  = self.memberType(getter) match
      case mt: MethodType => mt.resType
      case o              => o
    owner.declarations.find { m =>
      m.isDefDef && m.name == name && (self.memberType(m) match
        case mt: MethodType => mt.paramTypes.size == 1 && mt.paramTypes.head =:= tpe
        case _              => false)
    }

  private def isJavaAnnotation(s: Symbol): Boolean = s.typeRef.baseClasses.exists(_.fullName == "java.lang.annotation.Annotation")

  private def javaClassesIn(s: Symbol, file: String): List[FoundJava] =
    if !isPublic(s) then Nil
    else if isJavaAnnotation(s) then
      out.diagnostics += Diagnostic(Diagnostic.JavaMemberSkipped, "info", file, "Java annotation interface " + s.fullName + " is not described: Java annotations are not modelled (ADR-022)")
      Nil
    else
      s.declarations.filter(d => d.isClassDef && !d.flags.is(Flags.Module) && isPublic(d)).foreach { inner =>
        report(Diagnostic.NestedClass, "info", inner, file, "class " + inner.fullName + " is not described: an inner class of instances of " + s.fullName + " (7.4)")
      }
      val nested = javaCompanionMembers(s).filter(d => d.isClassDef && !d.flags.is(Flags.Module)).flatMap(n => javaClassesIn(n, file))
      FoundJava(s, file) :: nested

  /** The members of the companion that holds a Java class's statics (its module class), if it has one. */
  private def javaCompanionMembers(s: Symbol): List[Symbol] =
    val module = s.companionModule
    if module.isNoSymbol then Nil else module.moduleClass.declarations.filter(_.flags.is(Flags.JavaStatic))

  /** The public static members of a Java class that its statics companion describes: fields other than enum
    * constants (those are the enum's cases), and methods other than the class initialiser.
    */
  private def javaStatics(s: Symbol): List[Symbol] =
    javaCompanionMembers(s).filter { m =>
      m.isTerm && !m.isClassDef && !m.flags.is(Flags.Module) && isPublic(m) && m.flags.is(Flags.JavaDefined) && !m.flags.is(Flags.Synthetic) &&
        m.name != "<clinit>" && !m.flags.is(Flags.Enum)
    }

  /** `getName` gives `name`, `getURL` gives `URL`, as `java.beans.Introspector.decapitalize` (JavaBeans 8.8). */
  private def decapitalize(n: String): String =
    if n.length > 1 && n.charAt(0).isUpper && n.charAt(1).isUpper then n else n.charAt(0).toLower.toString + n.substring(1)

  /** The type parameters, parameter clauses and result of a Java constructor or method from its type as seen from
    * `receiver`. A poly type's parameters become `Param(polyOwner, i)`: the class's for a constructor (the class-file
    * reader gives a generic class's constructor type parameters of its own, like Scala's), the method's otherwise.
    * Parameter names are those of the class file (`MethodParameters`, javac `-parameters`), `x$0` where it has none.
    */
  private def javaSignature(tpe: TypeRepr, polyOwner: String, env0: Renderer.Env, tokens: ClassTokens): (List[TypeParameterSpec], List[ParameterClause], Type, Renderer.Env) =
    val typeParams = ArrayBuffer.empty[TypeParameterSpec]
    val clauses    = ArrayBuffer.empty[ParameterClause]
    var env        = env0
    var t          = tpe
    var done       = false
    try
      while !done do
        t match
          case pt: PolyType =>
            conversion.polyOwner = Some((pt, polyOwner))
            typeParams ++= pt.paramNames.zip(pt.paramBounds).map((n, bd) => TypeParameterSpec(n, Variance.Invariant, toType(bd.low), toType(bd.hi)))
            env = env.withOwner(polyOwner, typeParams.map(_.upperBound).toList)
            t = pt.resType
          case mt: MethodType =>
            clauses += ParameterClause(
              ClauseKind.Plain,
              mt.paramNames.zip(mt.paramTypes).map { (n, pt0) =>
                ParameterSpec(n, toType(pt0), tokens(if mentionsExperimental(pt0) then Renderer.ObjectClass else Renderer.erasure(tokenType(pt0), env).getOrElse(Renderer.ObjectClass)), Nil)
              }
            )
            t = mt.resType
          case _ => done = true
      (typeParams.toList, clauses.toList, toType(t), env)
    finally conversion.polyOwner = None

  /** One Java class (and, if it has public static members, its statics companion): constructors, methods, Java bean
    * properties, record components and public fields of the class; static methods and fields on the companion (7.4).
    * Java annotations are not modelled; they are reported (R103) and listed (ADR-022). Members outside the renderable
    * subset are described and not invocable, as Scala members are (R101).
    */
  private def describeJava(j: FoundJava): List[Described] =
    val s    = j.cls
    val file = j.classFile
    currentUses.clear()
    currentVarargs.clear()
    reportJavaAnnotations(s, file)
    val classId    = id(s)
    val binaryName = binaryNameOf(s)
    generatedPackage = binaryName.lastIndexOf('.') match
      case -1 => ""
      case i  => binaryName.substring(0, i)
    val self   = This(s).tpe
    val bases  = self.baseClasses
    val isInterface = s.flags.is(Flags.Trait)
    val kind =
      if isInterface then ClassKind.JavaInterface
      else if s.flags.is(Flags.Enum) then ClassKind.JavaEnum
      else if bases.exists(_.fullName == "java.lang.Record") then ClassKind.JavaRecord
      else ClassKind.JavaClass
    val typeParameters = s.declaredTypes.filter(_.isTypeParam).map { tp =>
      val (lo, hi) = s.typeRef.memberType(tp) match
        case TypeBounds(l, h) => (toType(l), toType(h))
        case _                => (Type.Class(Type.NothingSymbol), Type.Class(Type.AnySymbol))
      TypeParameterSpec(tp.name, Variance.Invariant, lo, hi)
    }
    val parents = s.tree match
      case cd: ClassDef => cd.parents.map { case t: TypeTree => toType(t.tpe); case t: Term => toType(t.tpe); case o => Type.Unsupported("parent " + o.show) }
      case _            => bases.drop(1).take(1).map(b => toType(self.baseType(b)))
    val tokens   = new ClassTokens
    tokens(Renderer.describedClass(classId, false, typeParameters.size))
    val classEnv = Renderer.Env.empty.withOwner(classId, typeParameters.map(_.upperBound))
    val positions = Map.newBuilder[String, String]
    positions += classId -> file // phase 6a (RR-12): the class itself
    val javaMembers = Map.newBuilder[String, JavaMember]
    def skipped(m: Symbol, why: String): Unit =
      out.diagnostics += Diagnostic(Diagnostic.JavaMemberSkipped, "info", file, "member " + id(m) + " of Java class " + fullNameOf(s) + " is not described: " + why)

    val declared = s.declarations.filter(m => m.isTerm && !m.isClassDef && !m.flags.is(Flags.Module) && m.flags.is(Flags.JavaDefined) && !m.flags.is(Flags.Synthetic))
    declared.foreach(m => reportJavaAnnotations(m, file))
    val publicMembers = declared.filter(isPublic)

    // Constructors: an interface has none; an abstract class's are described and not invocable.
    val ctorSymbols = if isInterface then Nil else publicMembers.filter(_.isClassConstructor)
    val ctorSignatures = ctorSymbols.map(k => k -> javaSignature(self.memberType(k), classId, classEnv, tokens))
    // A record's canonical constructor: the one whose parameters are its components, `n: T` for every accessor `n(): T`.
    val accessorsByName = publicMembers.filter(m => m.isDefDef && !m.isClassConstructor && m.paramSymss == List(Nil)).map(m => m.name -> m).toMap
    val canonical: Option[Symbol] =
      if kind != ClassKind.JavaRecord then None
      else
        ctorSignatures.filter { (_, sig) =>
          val ps = sig._2.flatMap(_.parameters)
          ps.nonEmpty && ps.forall(p => accessorsByName.get(p.name).exists(a => toType(self.memberType(a) match { case mt: MethodType => mt.resType; case o => o }) == p.tpe))
        }.sortBy(-_._2._2.flatMap(_.parameters).size).headOption.map(_._1)
    val constructors = ctorSignatures.zipWithIndex.map { case ((k, (_, cs, _, _)), i) =>
      positions += id(k) -> file
      val reason = if s.flags.is(Flags.Abstract) then Some("abstract class") else None
      ConstructorSpec(id(k), if reason.isDefined then -1 else i, canonical.contains(k), cs, Nil, reason)
    }
    val components: List[String] = canonical.toList.flatMap(k => constructors.find(_.id == id(k)).toList.flatMap(_.parameters.map(_.name)))

    // Properties: record components, Java bean accessors (`getX()`, `isX()` for a boolean, writable with a matching
    // `setX(v)`), public fields. Their accessor methods are not methods as well, as for Scala properties (7.4).
    val instanceMethods = publicMembers.filter(m => m.isDefDef && !m.isClassConstructor)
    def result(m: Symbol): TypeRepr = self.memberType(m) match
      case mt: MethodType => mt.resType
      case o              => o
    def isGetterShape(m: Symbol): Boolean = m.paramSymss == List(Nil) && !(result(m) =:= defn.UnitClass.typeRef)
    val properties = ArrayBuffer.empty[PropertySpec]
    val accessorIds = mutable.HashSet.empty[String]
    def addProperty(m: Symbol, name: String, kind: PropertyKind, tpe0: TypeRepr, setter: Option[Symbol], field: Option[FieldSpec], get: String): Unit =
      if properties.exists(_.name == name) then skipped(m, "a second property named " + name)
      else
        val tpe = tpe0.widen
        val i   = properties.size
        positions += id(m) -> file
        accessorIds += id(m)
        setter.foreach(st => accessorIds += id(st))
        val restricted = mentionsExperimental(tpe)
        javaMembers += id(m) -> JavaMember(get = Some(get), set = setter.map(st => Renderer.name(st.name) + "(").orElse(
          if kind == PropertyKind.JavaField && !m.flags.is(Flags.Final) then Some(Renderer.name(m.name) + " = ") else None))
        val writable = (setter.isDefined || (kind == PropertyKind.JavaField && !m.flags.is(Flags.Final))) && !restricted
        properties += PropertySpec(
          id = id(m), name = name, kind = kind, tpe = toType(tpe),
          runtimeClass = tokens(if restricted then Renderer.ObjectClass else Renderer.erasure(tokenType(tpe), classEnv).getOrElse(Renderer.ObjectClass)),
          getter = i, setter = if writable then i else -1, annotations = Nil,
          notReadable = if restricted then Some("it is or uses an experimental, compile-time-only or inaccessible definition") else None,
          field = field,
          constructorParameter = if kind == PropertyKind.JavaRecordComponent then components.indexOf(name) else -1
        )
    components.foreach(n => accessorsByName.get(n).foreach(a => addProperty(a, n, PropertyKind.JavaRecordComponent, result(a), None, None, Renderer.name(n) + "()")))
    instanceMethods.foreach { m =>
      val n = m.name
      val bean =
        if n.startsWith("get") && n.length > 3 && n.charAt(3).isUpper && isGetterShape(m) && n != "getClass" then Some(decapitalize(n.substring(3)))
        else if n.startsWith("is") && n.length > 2 && n.charAt(2).isUpper && isGetterShape(m) && result(m) =:= defn.BooleanClass.typeRef then Some(decapitalize(n.substring(2)))
        else None
      bean.filterNot(_ => accessorIds(id(m))).foreach { p =>
        val tpe    = result(m)
        val setter = instanceMethods.find { st =>
          st.name == "set" + n.substring(if n.startsWith("get") then 3 else 2) && (self.memberType(st) match
            case mt: MethodType => mt.paramTypes.size == 1 && mt.paramTypes.head =:= tpe && mt.resType =:= defn.UnitClass.typeRef
            case _              => false)
        }
        addProperty(m, p, PropertyKind.JavaBean, tpe, setter, None, Renderer.name(n) + "()")
      }
    }
    publicMembers.filter(m => m.isValDef).foreach { f =>
      addProperty(f, f.name, PropertyKind.JavaField, self.memberType(f), None, Some(FieldSpec(false, Nil)), Renderer.name(f.name))
    }

    // Methods: the other public instance methods, in declaration order (a record's own equals, hashCode and toString,
    // which javac generates, are left out as Scala leaves out a case class's).
    val recordMembers = Set("equals", "hashCode", "toString")
    val methodSymbols = instanceMethods.filterNot(m => accessorIds(id(m)) || (kind == ClassKind.JavaRecord && recordMembers(m.name)))
    val methods = methodSymbols.zipWithIndex.map { (m, i) =>
      val mid = id(m)
      positions += mid -> file
      val (tps, cs, res, _) = javaSignature(self.memberType(m), mid, classEnv, tokens)
      MethodSpec(
        id = mid, name = m.name, index = i, typeParameters = tps, clauses = cs, returnType = res, annotations = Nil,
        modifiers = MethodModifiers.of(m.flags.is(Flags.Deferred), m.flags.is(Flags.Final), false, false, false, false)
      )
    }

    val enumCases =
      if kind != ClassKind.JavaEnum then Nil
      else javaCompanionMembers(s).filter(m => m.flags.is(Flags.Enum) && m.isValDef).zipWithIndex.map((m, i) => com.anjunar.scalaee.reflection.internal.EnumCaseSpec(m.name, i, None))
    val spec = ClassSpec(
      id = classId, fullName = fullNameOf(s), binaryName = binaryName, kind = kind, runtimeClass = 0,
      typeParameters = typeParameters, parents = parents, baseTypes = bases.map(b => toType(self.baseType(b))), annotations = Nil,
      constructors = constructors, properties = properties.toList, methods = methods,
      modifiers = Modifiers.of(s.flags.is(Flags.Abstract) || isInterface, s.flags.is(Flags.Final), false, false, false, false),
      enumCases = enumCases
    )
    val entry     = IndexEntry(classId, spec.fullName, binaryName, kind, Nil, bases.drop(1).map(id))
    val companion = s.companionModule
    val companionPath = if companion.isNoSymbol then None else Renderer.path(id(companion))
    val described = Described(entry, spec, tokens.result, file, file.substring(file.lastIndexOf('/') + 1).stripSuffix(".class").takeWhile(_ != '$'),
      positions.result(), companion = companionPath, javaMembers = javaMembers.result())
    described :: javaStaticsCompanion(s, file, companionPath).toList

  /** The companion of a Java class that describes its public static members (7.4): kind `Object`, no instance (the
    * runtime hands out a marker), its run-time class the Java class; static fields are properties of kind `JavaField`
    * (constants read-only), static methods methods, each reached through the class's path (`_root_.p.C.m(...)`).
    */
  private def javaStaticsCompanion(s: Symbol, file: String, path: Option[String]): Option[Described] =
    val statics = javaStatics(s)
    if statics.isEmpty || path.isEmpty then None
    else
      val module   = s.companionModule.moduleClass
      val classId  = id(module)
      val receiver = path.get
      val tokens   = new ClassTokens
      tokens(Renderer.describedClass(id(s), false, s.declaredTypes.count(_.isTypeParam)))
      val env       = Renderer.Env.empty
      val positions = Map.newBuilder[String, String]
      val members   = Map.newBuilder[String, JavaMember]
      positions += classId -> file // phase 6a (RR-12)
      val fields    = statics.filter(_.isValDef)
      val properties = fields.zipWithIndex.map { (f, i) =>
        positions += id(f) -> file
        val tpe      = s.companionModule.termRef.memberType(f).widen
        val writable = !f.flags.is(Flags.Final)
        members += id(f) -> JavaMember(get = Some(Renderer.name(f.name)), set = if writable then Some(Renderer.name(f.name) + " = ") else None, static = Some(receiver))
        PropertySpec(
          id = id(f), name = f.name, kind = PropertyKind.JavaField, tpe = toType(tpe),
          runtimeClass = tokens(Renderer.erasure(tokenType(tpe), env).getOrElse(Renderer.ObjectClass)),
          getter = i, setter = if writable then i else -1, annotations = Nil, field = Some(FieldSpec(true, Nil))
        )
      }
      val methods = statics.filter(_.isDefDef).zipWithIndex.map { (m, i) =>
        val mid = id(m)
        positions += mid -> file
        members += mid -> JavaMember(static = Some(receiver))
        val (tps, cs, res, _) = javaSignature(s.companionModule.termRef.memberType(m), mid, env, tokens)
        MethodSpec(id = mid, name = m.name, index = i, typeParameters = tps, clauses = cs, returnType = res, annotations = Nil,
          modifiers = MethodModifiers.of(false, m.flags.is(Flags.Final), false, false, false, false))
      }
      val spec = ClassSpec(
        id = classId, fullName = fullNameOf(s), binaryName = binaryNameOf(module), kind = ClassKind.Object, runtimeClass = 0,
        typeParameters = Nil, parents = Nil, baseTypes = Nil, annotations = Nil, constructors = Nil,
        properties = properties, methods = methods, javaStatics = true
      )
      val entry = IndexEntry(classId, spec.fullName, spec.binaryName, ClassKind.Object, Nil, Nil)
      Some(Described(entry, spec, tokens.result, file, file.substring(file.lastIndexOf('/') + 1).stripSuffix(".class").takeWhile(_ != '$'),
        positions.result(), javaMembers = members.result()))

  /** 8.5 (phase 2 milestone 2): the meta-annotations of every annotation class the module's annotations use,
    * transitively through the annotation classes of those meta-annotations; each annotation class is visited once, so
    * cycles end. An annotation class with a descriptor needs nothing stored here: its class annotations are its
    * meta-annotations. For one without, the structural data goes into the specification of the first class, by
    * `SymbolId` (the slot order), that uses it directly or through the closure, and the module index names that carrier
    * and the meta-annotation classes. Java annotation classes are not modelled (ADR-022).
    */
  private def metaAnnotationClosure(): Unit =
    val carrier = mutable.LinkedHashMap.empty[Symbol, String]
    usedAnnotations.foreach((cls, users) => carrier(cls) = users.head)
    val metasOf = mutable.HashMap.empty[Symbol, List[Term]]
    def metas(cls: Symbol): List[Term] = metasOf.getOrElseUpdate(cls, if cls.flags.is(Flags.JavaDefined) then Nil else sourceOrdered(List(cls)))
    // Carriers propagate the smallest id along meta edges, to a fixpoint (the graph is small; cycles are fine).
    var changed = true
    while changed do
      changed = false
      carrier.toList.foreach { (cls, c) =>
        metas(cls).foreach { m =>
          val mc = m.tpe.typeSymbol
          carrier.get(mc) match
            case Some(existing) if existing <= c => ()
            case _ =>
              carrier(mc) = c
              changed = true
        }
      }
    val byId = out.classes.iterator.map(d => d.id -> d).toMap
    val carried = mutable.HashMap.empty[String, ArrayBuffer[AnnotationSpec]]
    carrier.toList.sortBy((cls, _) => id(cls)).foreach { (cls, c) =>
      val ms = metas(cls)
      if ms.nonEmpty && !cls.flags.is(Flags.JavaDefined) && !hasDescriptor(cls) && byId.contains(c) then
        val tasty = byId(c).tasty
        currentVarargs.clear()
        val specs = ms.map { term =>
          val mc = term.tpe.typeSymbol
          annotation(term, mc, cls, tasty).copy(source = id(cls), site = AnnotationSite.Class)
        }
        out.metaAnnotations += ((id(cls), c, ms.map(t => id(t.tpe.typeSymbol))))
        if specs.nonEmpty then
          carried.getOrElseUpdate(c, ArrayBuffer.empty) ++= specs
          // the varargs of the carried meta-annotations' classes, for the carrier's typed instances
          if currentVarargs.nonEmpty then
            val i = out.classes.indexWhere(_.id == c)
            out.classes(i) = out.classes(i).copy(annotationVarargs = out.classes(i).annotationVarargs ++ currentVarargs)
    }
    carried.foreach { (c, specs) =>
      val i = out.classes.indexWhere(_.id == c)
      val d = out.classes(i)
      out.classes(i) = d.copy(spec = d.spec.copy(carriedMetaAnnotations = specs.toList))
    }

  /** The exception in one line; with the system property `com.anjunar.scalaee.reflection.debug` set, its stack trace on stderr. */
  /** The name of a higher-kinded type parameter of `cls` whose bounds refer to a type parameter of `cls`, if any. */
  // Experimental definitions (milestone 8): referenced from generated code, which is not experimental, they fail its
  // compilation; `@compileTimeOnly` ones as well, and since Scala 3.10 `@preview` ones (`scala.annotation.unroll`
  // without `-preview`, found by the corpus run with 3.10.1, docs/phase6/platforms.md). A symbol is restricted if it or
  // an owner carries one of these annotations.
  private val experimentalCache = mutable.HashMap.empty[Symbol, Boolean]
  private def isExperimental(s: Symbol): Boolean =
    if s.isNoSymbol || s.isPackageDef then false
    else
      experimentalCache.getOrElseUpdate(
        s,
        s.annotations.exists { a =>
          val n = a.tpe.typeSymbol.fullName
          n == "scala.annotation.experimental" || n == "scala.annotation.compileTimeOnly" || n == "scala.annotation.internal.preview"
        } || isExperimental(s.maybeOwner)
      )

  /** The package of the class being described: the package of its generated metadata class. */
  private var generatedPackage: String = ""

  /** A class or object that code in [[generatedPackage]] cannot name (found by the final corpus run, milestone 3e): it
    * or an enclosing class is private or protected, or qualified-private to a package that does not contain the
    * generated code (`private[reflect] class ManifestFactory.BooleanManifest`, the inferred type of a public member of
    * `scala.collection.mutable.ArraySeq.ofBoolean`). Such a type is treated like an experimental one.
    */
  private val inaccessibleCache = mutable.HashMap.empty[(Symbol, String), Boolean]
  private def inaccessible(s: Symbol): Boolean =
    if s.isNoSymbol || !(s.isClassDef || s.flags.is(Flags.Module)) then false
    else
      inaccessibleCache.getOrElseUpdate(
        (s, generatedPackage), {
          def blocked(x: Symbol): Boolean =
            val f = x.flags
            f.is(Flags.Private) || f.is(Flags.PrivateLocal) || f.is(Flags.Protected) || x.protectedWithin.isDefined ||
              x.privateWithin.exists { w =>
                val scope = w.typeSymbol
                !(scope.isPackageDef && (generatedPackage == scope.fullName || generatedPackage.startsWith(scope.fullName + ".")))
              }
          var x     = s
          var found = false
          while !found && !x.isNoSymbol && !x.isPackageDef do
            found = blocked(x)
            x = x.owner
          found
        }
      )

  private def mentionsExperimental(t: TypeRepr, depth: Int = 0): Boolean =
    depth < 40 && (t match
      case tr: TypeRef          => isExperimental(tr.typeSymbol) || inaccessible(tr.typeSymbol) || mentionsExperimental(tr.qualifier, depth + 1)
      case tr: TermRef          => isExperimental(tr.termSymbol) || inaccessible(tr.termSymbol) || mentionsExperimental(tr.qualifier, depth + 1)
      case AppliedType(c, as)   => mentionsExperimental(c, depth + 1) || as.exists(mentionsExperimental(_, depth + 1))
      case at: AnnotatedType    => mentionsExperimental(at.underlying, depth + 1)
      case AndType(l, r)        => mentionsExperimental(l, depth + 1) || mentionsExperimental(r, depth + 1)
      case OrType(l, r)         => mentionsExperimental(l, depth + 1) || mentionsExperimental(r, depth + 1)
      case ByNameType(u)        => mentionsExperimental(u, depth + 1)
      case TypeBounds(lo, hi)   => mentionsExperimental(lo, depth + 1) || mentionsExperimental(hi, depth + 1)
      case tl: TypeLambda       => mentionsExperimental(tl.resType, depth + 1)
      case _                    => false
    )

  /** The executable is experimental or mentions an experimental definition in a parameter or its result type. */
  private def usesExperimental(d: DefDef): Boolean =
    isExperimental(d.symbol) || d.termParamss.flatMap(_.params).exists(p => mentionsExperimental(p.tpt.tpe)) ||
      (!d.symbol.isClassConstructor && mentionsExperimental(d.returnTpt.tpe))

  /** Phase 6: an `erased` definition, or a method with an erased parameter, exists only at compile time; a dispatch call
    * to it does not compile ("declared as `erased`, but is in fact used"), as `scala.compiletime.erasedValue` showed once
    * top-level wrappers were described. Such a member is described with the reason ErasedReason. `erasedValue` itself
    * carries no `Erased` flag (the compiler treats it as erased by name); a Scala 2 macro stub (`StringContext.s`,
    * `= macro ???`) carries the flag but is callable, as before phase 6. */
  private def isErased(s: Symbol): Boolean =
    id(s) == ErasedValueId ||
      (!s.flags.is(Flags.Macro) && (s.flags.is(Flags.Erased) || s.paramSymss.exists(_.exists(_.flags.is(Flags.Erased)))))

  private val ErasedValueId = "scala/compiletime/package$package.erasedValue()."

  private val ErasedReason = "erased definition or erased parameter"

  private def isLambda(t: TypeRepr): Boolean = t match
    case _: TypeLambda => true
    case _             => false

  private def fBoundedHigherKinded(cls: Symbol): Option[String] =
    val params = cls.declaredTypes.filter(_.isTypeParam)
    def refers(t: TypeRepr, depth: Int): Boolean =
      depth < 40 && (t match
        case tr: TypeRef               => params.contains(tr.typeSymbol) || refers(tr.qualifier, depth + 1)
        case AppliedType(c, as)        => refers(c, depth + 1) || as.exists(refers(_, depth + 1))
        case tl: TypeLambda            => refers(tl.resType, depth + 1)
        case TypeBounds(lo, hi)        => refers(lo, depth + 1) || refers(hi, depth + 1)
        case AndType(l, r)             => refers(l, depth + 1) || refers(r, depth + 1)
        case OrType(l, r)              => refers(l, depth + 1) || refers(r, depth + 1)
        case Refinement(parent, _, info) => refers(parent, depth + 1) || refers(info, depth + 1)
        case _                         => false
      )
    params.collectFirst {
      case tp if (tp.tree match
            case td: TypeDef =>
              td.rhs match
                case lt: LambdaTypeTree => refers(lt.tpe, 0)
                case b: TypeBoundsTree  => (isLambda(b.low.tpe) || isLambda(b.hi.tpe)) && refers(b.tpe, 0)
                case t: TypeTree =>
                  t.tpe match
                    case TypeBounds(lo, hi) => (isLambda(lo) || isLambda(hi)) && refers(t.tpe, 0)
                    case _                  => false
                case _ => false
            case _ => false) => tp.name
    }

  /** R113 since phase 6: a higher-kinded type parameter whose bound refers to the class's type parameters
    * ([[fBoundedHigherKinded]]) for which [[Renderer.literalArgument]] cannot write the lambda to `Nothing` either: its
    * own parameters are higher-kinded, it has a lower bound, or its bounds are outside the model.
    */
  private def noClassLiteral(cls: Symbol): Option[String] =
    fBoundedHigherKinded(cls).filter { name =>
      val tps   = cls.declaredTypes.filter(_.isTypeParam)
      val specs = tps.map { tp =>
        val (lo, hi) = bounds(tp)
        TypeParameterSpec(tp.name, Variance.Invariant, lo, hi)
      }
      specs.find(_.name == name).forall(tp => Renderer.literalArgument(id(cls), specs.size, tp).forall(_ == "?"))
    }

  /** The arguments of the described class's literal, one per type parameter ([[Renderer.literalArgument]]). */
  private def literalArguments(classId: String, typeParameters: List[TypeParameterSpec]): List[String] =
    typeParameters.map(tp => Renderer.literalArgument(classId, typeParameters.size, tp).getOrElse("?"))

  def describeError(e: Throwable): String =
    if System.getProperty("com.anjunar.scalaee.reflection.debug") != null then e.printStackTrace()
    val first = e.getClass.getName + (if e.getMessage == null then "" else ": " + e.getMessage)
    first.linesIterator.take(3).mkString(" ")

  def relativePath(path: String): String = relative(path)

  /** A TASTy file of the module's class directory or of an adopted class (phase 3); anything else the generator hands
    * the inspector, such as the carrier of a module without TASTy (P6), is not described.
    */
  def inModule(path: String): Boolean =
    val p = Paths.get(path).toAbsolutePath.normalize
    p.startsWith(classDirectory.toAbsolutePath.normalize) || out.adoptedRoot.exists(r => p.startsWith(r.toAbsolutePath.normalize))

  private def relative(path: String): String =
    val p = Paths.get(path).toAbsolutePath.normalize
    val base = classDirectory.toAbsolutePath.normalize
    // Phase 3: an adopted class's TASTy file lies in the adoption directory, under its path in the dependency.
    val adopted = out.adoptedRoot.map(_.toAbsolutePath.normalize).filter(p.startsWith)
    (if p.startsWith(base) then base.relativize(p) else adopted.fold(p.getFileName)(_.relativize(p))).toString.replace('\\', '/')

  // ---------------------------------------------------------------------------------------------------------------
  // Discovery

  private def isPublic(s: Symbol): Boolean =
    val f = s.flags
    !f.is(Flags.Private) && !f.is(Flags.Protected) && !f.is(Flags.PrivateLocal) && !f.is(Flags.Local) &&
      s.privateWithin.isEmpty && s.protectedWithin.isEmpty

  /** A describable class and the classes nested in it (7.4, milestone 3c): public classes, traits and objects nested in
    * an object are described, at any depth of objects; those nested in a class or trait are inner classes of class
    * instances and are reported (R104).
    */
  private def topLevel(cd: ClassDef, tasty: String, stem: String): List[Found] =
    val s = cd.symbol
    val f = s.flags
    val skip =
      f.is(Flags.Synthetic) || // includes synthesised companions (Synthetic | Module)
        f.is(Flags.Invisible) || // the class of a `@main` method (F-AS21): source cannot name it
        !isPublic(s)
    if isTopLevelWrapper(s) then
      // Phase 6 (milestone 6 of phase 4, docs/phase6/types.md): the wrapper of a file's top-level definitions is
      // described as an object of its own, `p.<file>$package`, where it declares a public term; it holds no classes.
      if isPublic(s) && cd.body.exists(d => d.symbol.isTerm && !d.symbol.isClassConstructor && isPublic(d.symbol) && !d.symbol.flags.is(Flags.Synthetic)) then
        List(Found(cd, tasty, stem))
      else Nil
    else if f.is(Flags.Synthetic) && isEnumCompanion(s) && isPublic(s) then
      // Milestone 3d: the compiler-generated companion of an enum is not described; its cases with parameters (case
      // classes flagged `Enum`) are, as classes nested in it.
      cd.body.collect { case c: ClassDef if isEnumCaseClass(c.symbol) && isPublic(c.symbol) => Found(c, tasty, stem) }
    else if skip then
      if !f.is(Flags.Synthetic) && !f.is(Flags.Invisible) then reportHiddenRoot(s, tasty)
      Nil
    else
      val inner = cd.body.flatMap {
        case nested: ClassDef if isPublic(nested.symbol) && !nested.symbol.flags.is(Flags.Synthetic) =>
          if f.is(Flags.Module) then topLevel(nested, tasty, stem)
          else
            report(Diagnostic.NestedClass, "info", nested.symbol, tasty,
              "class " + fullNameOf(nested.symbol) + " is not described: an inner class of instances of " + fullNameOf(s) + " (7.4)")
            Nil
        // R118 for a class nested in an object that is not public (topLevel's `skip` reports it and describes nothing).
        case nested: ClassDef if f.is(Flags.Module) && !nested.symbol.flags.is(Flags.Synthetic) => topLevel(nested, tasty, stem)
        case _ => Nil
      }
      Found(cd, tasty, stem) :: inner

  /** R118 (1.1.0; Scala EE UI's F-UI18-2): a class that is not public is not described (7.4), and where it carries
    * `@reflect`, or is otherwise a root of the `Annotated` scope ([[isRoot]], rules 1 to 3 and 5 of [[select]]: a
    * framework annotation on it, on a base class or on a member), a framework expects it and finds no descriptor, with
    * no word from the build. A warning that names the fix; a class that `@unreflected` or the include and exclude globs
    * leave out is not reported.
    */
  private def reportHiddenRoot(s: Symbol, tasty: String): Unit =
    if !silent && (s.isClassDef || s.flags.is(Flags.Module)) && !carries(s, UnreflectedClass) && out.selection.admits(fullNameOf(s)) then
      val marked = carries(s, ReflectClass)
      val root   = marked || (try isRoot(s) catch { case e: VirtualMachineError => throw e; case _: Throwable => false })
      if root then
        val f = s.flags
        val visibility =
          if f.is(Flags.Protected) || s.protectedWithin.isDefined then "protected"
          else s.privateWithin.map(w => "private[" + w.typeSymbol.name + "]").getOrElse("private")
        val why = if marked then "carries @reflect" else "is a root of the Annotated scope (a framework annotation on it, a base class or a member reaches @reflect, 9.1)"
        report(Diagnostic.HiddenReflectedClass, "warning", s, tasty,
          "class " + fullNameOf(s) + " " + why + ", but it is " + visibility + ": only public classes are described (7.4), so a framework " +
            "that looks it up finds no descriptor; make it public")

  /** The module class of the wrapper the compiler writes around a file's top-level definitions, `<file>$package$`. */
  private def isTopLevelWrapper(s: Symbol): Boolean =
    s.flags.is(Flags.Module) && s.name.endsWith("$package$") && s.owner.isPackageDef

  /** The module class of an enum's companion (compiler-generated unless the author wrote one). */
  private def isEnumCompanion(s: Symbol): Boolean =
    s.flags.is(Flags.Module) && {
      val c = s.companionClass
      !c.isNoSymbol && c.flags.is(Flags.Enum) && !c.flags.is(Flags.Case)
    }

  /** A case of an enum that has parameters: a case class flagged `Enum`. */
  private def isEnumCaseClass(s: Symbol): Boolean =
    s.isClassDef && s.flags.is(Flags.Enum) && s.flags.is(Flags.Case) && !s.flags.is(Flags.Module)

  /** The cases of enum `cls` in declaration order (7.4, milestone 3d), from the body of its companion: singleton cases
    * are values flagged `Enum` (numbered for `enumCase`), cases with parameters are case classes flagged `Enum`.
    */
  private def enumCasesOf(cls: Symbol): List[com.anjunar.scalaee.reflection.internal.EnumCaseSpec] =
    val companion = cls.companionModule
    if companion.isNoSymbol then Nil
    else
      companion.moduleClass.tree match
        case body: ClassDef =>
          var singleton = 0
          body.body.collect {
            case v: ValDef if v.symbol.flags.is(Flags.Enum) && !v.symbol.flags.is(Flags.Module) =>
              singleton += 1
              com.anjunar.scalaee.reflection.internal.EnumCaseSpec(v.name, singleton - 1, None)
            case c: ClassDef if isEnumCaseClass(c.symbol) =>
              com.anjunar.scalaee.reflection.internal.EnumCaseSpec(c.name, -1, Some(id(c.symbol)))
          }
        case _ => Nil

  /** The JVM binary name of a class or object that is top-level or nested in objects: `p.O$N` for class `N` in object
    * `p.O`, `p.O$P$` for object `P` in it (the owner's module class name `O$` followed by the name).
    */
  private def binaryNameOf(s: Symbol): String =
    val o = s.owner
    if o.isPackageDef then (if o.name == "<empty>" then "" else o.fullName + ".") + s.name
    else binaryNameOf(o) + s.name

  /** The Scala full name: `p.O.N`. */
  private def fullNameOf(s: Symbol): String =
    val o = s.owner
    if o.isPackageDef then (if o.name == "<empty>" then "" else o.fullName + ".") + s.name.stripSuffix("$")
    else fullNameOf(o) + "." + s.name.stripSuffix("$")

  /** Top-level, or nested in public objects only (the classes [[topLevel]] describes); the compiler-generated companion
    * of an enum counts as an object here, for the enum's cases with parameters.
    */
  private def staticallyNested(s: Symbol): Boolean =
    val o = s.owner
    o.isPackageDef || (o.flags.is(Flags.Module) && (!o.flags.is(Flags.Synthetic) || isEnumCompanion(o)) && isPublic(o) && staticallyNested(o))

  /** Whether `cls` has a descriptor at run time: described by this run, or a class (top-level or nested in objects)
    * that a build manifest on the dependency classpath lists (9.1, 9.2; phase 3). Since phase 2 that includes Java
    * classes a dependency describes. Inner, local and non-public classes are never described.
    */
  private val hasDescriptorCache = mutable.HashMap.empty[String, Boolean]
  private def hasDescriptor(cls: Symbol): Boolean =
    val cid = id(cls)
    if describedHere(cid) then true
    else
      hasDescriptorCache.getOrElseUpdate(
        cid,
        isPublic(cls) && staticallyNested(cls) && lookup.described(binaryNameOf(cls))
      )

  // ---------------------------------------------------------------------------------------------------------------
  // Extraction

  private def describe(cd: ClassDef, tasty: String, stem: String): Described =
    val s     = cd.symbol
    val f     = s.flags
    val kind =
      if f.is(Flags.Module) then ClassKind.Object
      else if f.is(Flags.Trait) then ClassKind.Trait
      else if f.is(Flags.Enum) && f.is(Flags.Case) then ClassKind.EnumCase // a case with parameters (milestone 3d)
      else if f.is(Flags.Enum) then ClassKind.Enum
      else ClassKind.Class
    val classId    = id(s)
    val binaryName = binaryNameOf(s)
    val fullName   = fullNameOf(s)
    generatedPackage = binaryName.lastIndexOf('.') match
      case -1 => ""
      case i  => binaryName.substring(0, i)
    currentUses.clear()
    currentVarargs.clear()
    // 8.2, phase 2 milestone 3: an annotation class marked @reflect is checked where it is compiled.
    checkReflect(cd, tasty)

    val typeParameters =
      if kind == ClassKind.Object then Nil
      else
        s.declaredTypes.filter(_.isTypeParam).map { tp =>
          val (lo, hi) = bounds(tp)
          val variance =
            if tp.flags.is(Flags.Covariant) then Variance.Covariant
            else if tp.flags.is(Flags.Contravariant) then Variance.Contravariant
            else Variance.Invariant
          // Phase 2: annotations of the type parameter (site TypeParameter).
          TypeParameterSpec(tp.name, variance, lo, hi, annotationsOf(List(tp), tasty, AnnotationSite.TypeParameter))
        }

    val parents = cd.parents.map {
      case t: TypeTree => toType(t.tpe)
      case t: Term     => toType(t.tpe)
      case other       => Type.Unsupported("parent " + other.show)
    }

    val self      = This(s).tpe
    val bases     = self.baseClasses
    val baseTypes = bases.map(b => toType(self.baseType(b)))
    val baseIds   = bases.drop(1).map(id)

    val annotations = annotationsOf(List(s), tasty, AnnotationSite.Class)
    // 8.7: the annotations of base classes without a descriptor, copied in linearisation order.
    val classCopies = bases.drop(1).filterNot(hasDescriptor).flatMap(b => copiesOf(b, s, tasty, AnnotationSite.Class))

    // ADR-027: the class author's private accessor in the companion, and what it reaches (PrivateLayout, the function
    // the macro used).
    val accessor =
      if kind != ClassKind.Object && kind != ClassKind.Trait then accessorOf(s, classId, typeParameters, tasty) else None
    val privateConstructors = accessor.fold(List.empty[Symbol])(_ => PrivateLayout.constructors(using q)(s))
    val privateProperties   = accessor.fold(List.empty[Symbol])(_ => PrivateLayout.properties(using q)(s))
    val privateMethods      = accessor.fold(List.empty[Symbol])(_ => PrivateLayout.methods(using q)(s))
    val privateIndex        = Map.newBuilder[String, Int]
    Seq(privateConstructors, privateProperties, privateMethods).foreach(_.zipWithIndex.foreach((m, i) => privateIndex += id(m) -> i))
    val privateMembers = (privateConstructors ++ privateProperties ++ privateMethods).toSet
    def reached(m: Symbol): Boolean = privateMembers.contains(m)
    def visibilityOf(m: Symbol): Visibility =
      if isPublic(m) then Visibility.Public else if m.flags.is(Flags.Protected) then Visibility.Protected else Visibility.Private
    def privateReason(m: Symbol): Option[String] = if isPublic(m) then None else PrivateLayout.notInvocable(using q)(m)

    // 9.1 (phase 6): a member that carries `@unreflected` is not described, nor is a constructor `val` or `var` whose
    // parameter carries it (8.4), nor the setter of a left-out property; one R122 info per member.
    val primaryParameterSymbols: Map[String, Symbol] =
      if kind == ClassKind.Object || kind == ClassKind.Trait then Map.empty
      else cd.constructor.termParamss.flatMap(_.params).map(p => p.name -> p.symbol).toMap
    def unreflectedMember(m: Symbol): Boolean =
      carries(m, UnreflectedClass) || (m.flags.is(Flags.ParamAccessor) && primaryParameterSymbols.get(m.name).exists(carries(_, UnreflectedClass)))
    val leftOut = mutable.LinkedHashSet.empty[Symbol]
    (cd.constructor :: cd.body).foreach {
      case d: ValDef if unreflectedMember(d.symbol) && (describable(d.symbol) || reached(d.symbol)) && !d.symbol.flags.is(Flags.Module) => leftOut += d.symbol
      case d: DefDef if unreflectedMember(d.symbol) && (describable(d.symbol) || reached(d.symbol))                                      => leftOut += d.symbol
      case _                                                                                                                            => ()
    }
    leftOut.foreach(m => report(Diagnostic.OutOfScope, "info", m, tasty, "member " + id(m) + " of " + fullNameOf(s) + " is not described: @unreflected (9.1)"))
    // 1.0.2 (F-AS23, R117): a private or protected member that carries a framework annotation (one whose class reaches
    // `@reflect`) is not described without the class's PrivateAccess, so no framework sees the annotation, and a
    // container would leave an `@Inject` member unset without a word. Reported; still not described.
    if accessor.isEmpty then
      (cd.constructor :: cd.body).foreach {
        case d @ (_: ValDef | _: DefDef) =>
          val m = d.symbol
          if !isPublic(m) && !unreflectedMember(m) && !m.flags.is(Flags.Synthetic) && !m.flags.is(Flags.Module) && !m.name.contains("$") then
            val framework = m.annotations.map(_.tpe.typeSymbol)
              .filter(a => !isInternalAnnotation(a) && !a.flags.is(Flags.JavaDefined) && reachesReflect(a))
              .map(fullNameOf).distinct
            if framework.nonEmpty then
              val what = if m.flags.is(Flags.Protected) then "protected" else "private"
              val fix =
                if kind != ClassKind.Object && kind != ClassKind.Trait then
                  "add `derives PrivateAccess` to " + fullNameOf(s) + " (ADR-027) or make the member public"
                else "make the member public: " + (if kind == ClassKind.Object then "an object" else "a trait") + " has no PrivateAccess"
              report(Diagnostic.HiddenAnnotatedMember, "warning", m, tasty,
                "member " + id(m) + " of " + fullNameOf(s) + " is " + what + " and carries " + framework.map("@" + _).mkString(", ") +
                  ", a framework annotation (it reaches @reflect), but the member is not described, so no framework sees it: " + fix)
        case _ => ()
      }
    val leftOutNames = leftOut.iterator.filterNot(_.isClassConstructor).map(_.name).toSet
    def kept(m: Symbol): Boolean = !leftOut(m) && !(m.name.endsWith("_=") && leftOutNames(m.name.stripSuffix("_=")))

    // Class tokens: position 0 is the described class itself; every other erased class gets the next position on
    // first use (10.3, 6.9). The environment replaces type parameters by their upper bounds (10.5).
    val tokens = new ClassTokens
    tokens(Renderer.describedClass(classId, kind == ClassKind.Object, literalArguments(classId, typeParameters)))
    val classEnv = Renderer.Env.empty.withOwner(classId, typeParameters.map(_.upperBound))

    val positions = Map.newBuilder[String, String]
    positions += classId -> position(s, tasty) // phase 6a (RR-12): the class itself, for build-time tools

    // 10.3: the compiler's default getters of the public executables that declare defaults. Those of constructors live
    // in the companion object, those of methods in the class.
    val companion = s.companionModule
    val defaults  = Map.newBuilder[String, Either[String, Map[Int, String]]]
    def recordDefaults(d: DefDef): Unit =
      if isPublic(d.symbol) && termParamss(d.symbol).flatten.exists(_.flags.is(Flags.HasDefault)) then
        val owner = if d.symbol.isClassConstructor then (if companion.isNoSymbol then Symbol.noSymbol else companion.moduleClass) else s
        defaults += id(d.symbol) -> defaultGetters(d, owner)

    val constructors =
      if kind != ClassKind.Object && kind != ClassKind.Trait then
        val primary     = cd.constructor
        val secondaries = cd.body.collect { case d: DefDef if d.symbol.isClassConstructor && d.symbol != primary.symbol => d }
        (primary :: secondaries).filter(d => (isPublic(d.symbol) || reached(d.symbol)) && kept(d.symbol)).zipWithIndex.map { (d, i) =>
          positions += id(d.symbol) -> position(d.symbol, tasty)
          recordDefaults(d)
          // A self type that asks for more than the class (`class Namer { this: Typer => }`): only a subclass can be
          // instantiated (milestone 8).
          val selfTyped = cd.self.exists(v => !v.tpt.tpe.baseClasses.toSet.subsetOf(s.typeRef.baseClasses.toSet))
          val reason =
            if f.is(Flags.Abstract) then Some("abstract class")
            else if selfTyped then Some("the class has a self type that it does not conform to: only a subclass can be instantiated")
            else if usesExperimental(d) then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
            else privateReason(d.symbol)
          val cs = clauses(d, tasty, classEnv, tokens, None, AnnotationSite.ConstructorParameter)
          ConstructorSpec(
            id = id(d.symbol),
            index = if reason.isDefined then -1 else i,
            primary = d.symbol == primary.symbol,
            // Phase 2: the defaults of an annotation class's constructor as values (8.1, 8.3); since phase 6 of every
            // constructor, for an occurrence that calls a secondary one (P8). Scala lets one alternative only define
            // defaults, so the default getters `$lessinit$greater$default$n` belong to the one that has some.
            clauses = if isAnnotationClass(s) then withDefaultValues(s, cs) else cs,
            annotations = annotationsOf(List(d.symbol), tasty, AnnotationSite.Constructor),
            notInvocable = reason,
            visibility = visibilityOf(d.symbol)
          )
        }
      else Nil

    val properties = ArrayBuffer.empty[RawProperty]
    val methods    = ArrayBuffer.empty[DefDef]
    val setters    = ArrayBuffer.empty[DefDef]
    val varSetters = mutable.HashMap.empty[String, Symbol]
    val getterTypes = mutable.HashMap.empty[String, TypeRepr]
    cd.body.foreach {
      case d: ValDef if !kept(d.symbol) => ()
      case d: DefDef if !kept(d.symbol) => ()
      // The value of a nested object is not a property: the object is a declaration of its own (`nested`, milestone 3c).
      case v: ValDef if (describable(v.symbol) || reached(v.symbol)) && !v.symbol.flags.is(Flags.Module) =>
        val vf = v.symbol.flags
        val pkind =
          if vf.is(Flags.Mutable) then PropertyKind.Var
          else if vf.is(Flags.Lazy) then PropertyKind.LazyVal
          else PropertyKind.Val
        properties += RawProperty(v.symbol, v.name, pkind, toType(v.tpt.tpe), vf.is(Flags.Mutable), tokenType(v.tpt.tpe), isExperimental(v.symbol) || mentionsExperimental(v.tpt.tpe), rejectsNull(v.tpt.tpe))
      case d: DefDef if d.symbol.flags.is(Flags.FieldAccessor) && d.name.endsWith("_=") && reached(d.symbol.owner.fieldMember(d.name.stripSuffix("_="))) =>
        // The setter of a private var the accessor reaches: folded into its property, like a public var's.
        varSetters(d.name.stripSuffix("_=")) = d.symbol
      case d: DefDef if (describable(d.symbol) || reached(d.symbol)) && !d.symbol.isClassConstructor =>
        if d.name.endsWith("_=") then
          // Setters of vars (FieldAccessor) are folded into the property; user-written setters pair with a def.
          if !d.symbol.flags.is(Flags.FieldAccessor) then setters += d
          else varSetters(d.name.stripSuffix("_=")) = d.symbol
        else if d.paramss.isEmpty then
          properties += RawProperty(d.symbol, d.name, PropertyKind.Def, toType(d.returnTpt.tpe), false, tokenType(d.returnTpt.tpe), isExperimental(d.symbol) || mentionsExperimental(d.returnTpt.tpe), rejectsNull(d.returnTpt.tpe))
          getterTypes(d.name) = d.returnTpt.tpe
        else methods += d
      case _ => ()
    }
    // A public `def x_=(v: T)` next to a parameterless `def x: T` makes `x` writable (7.4); other setters are methods.
    // Since 1.1.0 (Servlet's RR-S1) only a setter that accepts the getter's type: the property is written with a value
    // of that type, so a setter of another type (`def x: Option[String]` with `def x_=(v: String)`) gave a descriptor
    // that did not compile. Such a setter is a method, and `x` is read-only; every pair that compiled before still pairs.
    val pairedSetters = setters.filter { d =>
      val base   = d.name.stripSuffix("_=")
      val single = d.termParamss.size == 1 && d.termParamss.head.params.size == 1 && d.paramss.size == 1
      single && properties.exists(p => p.name == base && p.kind == PropertyKind.Def) &&
      getterTypes.get(base).exists(_ <:< d.termParamss.head.params.head.tpt.tpe)
    }
    val writableDefs = pairedSetters.map(_.name.stripSuffix("_=")).toSet
    // 8.4: a constructor `val` or `var` keeps its annotations on the constructor parameter (E-2).
    val constructorParams: Map[String, Symbol] =
      if kind != ClassKind.Object && kind != ClassKind.Trait then cd.constructor.termParamss.flatMap(_.params).map(p => p.name -> p.symbol).toMap
      else Map.empty
    // 7.4: immutable update through `copy`. A concrete case class whose public `copy` has one parameter clause in which
    // every parameter has a default (the compiler's form: each defaults to the current value) can update each of its
    // constructor properties that is a parameter of `copy` with `t.copy(name = value)`.
    val copyParameters: Set[String] =
      if (kind == ClassKind.Class || kind == ClassKind.EnumCase) && f.is(Flags.Case) && !f.is(Flags.Abstract) then
        s.declaredMethod("copy").filter(isPublic) match
          case List(copy) =>
            termParamss(copy) match
              case List(ps) if ps.forall(_.flags.is(Flags.HasDefault)) => ps.map(_.name).toSet
              case _                                                   => Set.empty
          case _ => Set.empty
      else Set.empty
    // 7.3 `Property.constructorParameter` (phase 1b): a constructor val or var is the parameter of the primary
    // constructor with its name, where that constructor is described.
    val primaryParameters: List[String] = constructors.find(_.primary).fold(Nil)(_.parameters.map(_.name).toList)
    val propertySpecs = properties.toList.zipWithIndex.map { (p, i) =>
      val pid = id(p.symbol)
      positions += pid -> position(p.symbol, tasty)
      val sites =
        p.symbol ::
          (if p.symbol.flags.is(Flags.ParamAccessor) then constructorParams.get(p.name).toList else Nil) :::
          varSetters.get(p.name).toList :::
          pairedSetters.find(_.name == p.name + "_=").map(_.symbol).toList
      val (overrides, copies, _) = inheritance(p.symbol, None, tasty, AnnotationSite.Getter)
      // 8.4, phase 2: the site of each occurrence, from the symbol it sits on and its declared targets.
      val propertyAnnotations = annotationsOf(sites, tasty, (si, targets) =>
        val on = sites(si)
        if on == p.symbol then accessorSite(p.symbol, p.kind, targets)
        else if on.flags.is(Flags.Param) then AnnotationSite.ConstructorParameter
        else AnnotationSite.Setter
      )
      PropertySpec(
        id = pid,
        name = p.name,
        kind = p.kind,
        tpe = p.tpe,
        runtimeClass = tokens(if p.experimental then Renderer.ObjectClass else Renderer.erasure(p.token, classEnv).getOrElse(Renderer.ObjectClass)),
        rejectsNull = p.rejectsNull,
        getter = i,
        // 7.4: an inline parameterless def is described, not readable (milestone 8: a deferred one cannot even be called).
        setter = if !p.symbol.flags.is(Flags.Inline) && !p.experimental && (p.writable || (isPublic(p.symbol) && writableDefs(p.name))) then i else -1,
        annotations = propertyAnnotations,
        overrides = overrides,
        copiedAnnotations = copies,
        visibility = visibilityOf(p.symbol),
        updater = if !p.experimental && isPublic(p.symbol) && p.symbol.flags.is(Flags.ParamAccessor) && copyParameters(p.name) then i else -1,
        notReadable =
          if p.symbol.flags.is(Flags.Inline) then Some("inline method")
          else if isErased(p.symbol) then Some(ErasedReason)
          else if p.experimental then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
          else None,
        field = fieldOf(p.symbol, p.kind, propertyAnnotations),
        constructorParameter = if p.symbol.flags.is(Flags.ParamAccessor) then primaryParameters.indexOf(p.name) else -1
      )
    }
    val methodDefs = cd.body.collect {
      case d: DefDef if methods.contains(d) || (setters.contains(d) && !pairedSetters.contains(d)) => d
    }
    val methodSpecs = methodDefs.zipWithIndex.map { (d, i) =>
      val mid = id(d.symbol)
      positions += mid -> position(d.symbol, tasty)
      recordDefaults(d)
      // Type parameters after a term clause (an extension method's own type parameters, or interleaved ones): the dispatch
      // call puts every type argument after the name, so such a method is not invocable (milestone 8).
      val isTypeClause: ParamClause => Boolean = { case _: TypeParamClause => true; case _ => false }
      val firstTerm   = d.paramss.indexWhere(c => !isTypeClause(c))
      val interleaved = firstTerm >= 0 && d.paramss.lastIndexWhere(isTypeClause) > firstTerm
      val reason =
        if d.symbol.flags.is(Flags.Inline) then Some("inline method")
        else if isErased(d.symbol) then Some(ErasedReason)
        else if interleaved then Some("type parameters after a term parameter clause (extension or interleaved method)")
        else if usesExperimental(d) then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
        // Compiler intrinsics that accept only arguments known at compile time (milestone 8): Arrays.newArray crashes the
        // JVM backend with anything but class literals, StringContext.f needs a static string context.
        else if Intrinsics(d.symbol.fullName) then Some("compiler intrinsic that needs arguments known at compile time")
        else privateReason(d.symbol)
      val typeParams = d.paramss.collect { case c: TypeParamClause =>
        c.params.map { td =>
          val (lo, hi) = bounds(td.symbol)
          TypeParameterSpec(td.name, Variance.Invariant, lo, hi, annotationsOf(List(td.symbol), tasty, AnnotationSite.TypeParameter))
        }
      }.flatten
      val (overrides, copies, parameterCopies) = inheritance(d.symbol, Some(d), tasty, AnnotationSite.Method)
      MethodSpec(
        id = mid,
        name = d.name,
        index = if reason.isDefined then -1 else i,
        typeParameters = typeParams,
        clauses = clauses(d, tasty, classEnv.withOwner(mid, typeParams.map(_.upperBound)), tokens, Some(parameterCopies), AnnotationSite.Parameter),
        returnType = toType(d.returnTpt.tpe),
        annotations = annotationsOf(List(d.symbol), tasty, AnnotationSite.Method),
        notInvocable = reason,
        overrides = overrides,
        copiedAnnotations = copies,
        visibility = visibilityOf(d.symbol),
        // 7.3: modifiers from the symbol's flags (milestone 3a).
        modifiers = MethodModifiers.of(
          isAbstract = d.symbol.flags.is(Flags.Deferred),
          isFinal = d.symbol.flags.is(Flags.Final),
          isOverride = d.symbol.flags.is(Flags.Override),
          isInline = d.symbol.flags.is(Flags.Inline),
          isExtension = d.symbol.flags.is(Flags.ExtensionMethod),
          isInfix = d.symbol.flags.is(Flags.Infix)
        )
      )
    }

    // 7.4, ADR-012: members of ancestors without descriptor, flattened into the first described subclass (milestone 3b).
    val (flatProps, flatMethodsAll) =
      if kind == ClassKind.Object && f.is(Flags.Synthetic) then (Nil, Nil)
      else flattened(s, bases, classEnv, tokens, tasty, propertySpecs.size, methodSpecs.size, positions, defaults)
    // A flattened method overloaded with a method of another owner (declared here, or flattened from another ancestor)
    // with as many parameters in its first clause: the dispatch call `t.name(...)` passes no type arguments and can be
    // ambiguous (final corpus run: scalatest's TableFor1 declares `exists[A](fun)(implicit ...)` next to the flattened
    // `exists(p)` of the collections). Described, not invocable.
    def arity(m: MethodSpec): Int = m.clauses.headOption.fold(0)(_.parameters.size)
    val flatMethods = flatMethodsAll.map { m =>
      (methodSpecs ++ flatMethodsAll).find(o => (o ne m) && o.name == m.name && o.inheritedFrom != m.inheritedFrom && arity(o) == arity(m)) match
        case Some(other) if m.index >= 0 =>
          m.copy(index = -1, notInvocable = Some("overloaded with " + other.id + ", which has as many parameters: the call could be ambiguous"))
        case _ => m
    }

    val spec = ClassSpec(
      id = classId,
      fullName = fullName,
      binaryName = binaryName,
      kind = kind,
      runtimeClass = 0,
      typeParameters = typeParameters,
      parents = parents,
      baseTypes = baseTypes,
      annotations = annotations,
      constructors = constructors,
      properties = propertySpecs ++ flatProps,
      methods = methodSpecs ++ flatMethods,
      copiedAnnotations = classCopies,
      accessorLayout = accessor.map(_._2),
      // 7.2, 10.1: array creation where needed. Here the opt-in; the generator adds the array element types of the
      // module's signatures once every class is extracted.
      newArray = kind != ClassKind.Object && s.annotations.exists(_.tpe.typeSymbol.fullName == ArraysDirective),
      // 7.2: modifiers from the flags; a trait is abstract, a value class extends AnyVal (milestone 3a).
      modifiers = Modifiers.of(
        isAbstract = f.is(Flags.Abstract) || f.is(Flags.Trait),
        isFinal = f.is(Flags.Final),
        isSealed = f.is(Flags.Sealed),
        isCase = f.is(Flags.Case),
        isOpen = f.is(Flags.Open),
        isValueClass = kind == ClassKind.Class && bases.exists(_.fullName == "scala.AnyVal")
      ),
      // 7.4, milestone 3d: the cases of an enum.
      enumCases = if kind == ClassKind.Enum then enumCasesOf(s) else Nil,
      // 7.2, phase 1b: the described children of a sealed class (all in this compilation unit, so in this run).
      sealedChildren = if f.is(Flags.Sealed) then sealedChildrenOf(s) else Nil
    )
    val entry = IndexEntry(classId, fullName, binaryName, kind, annotations.map(_.annotationType), baseIds, classCopies.map(_.annotationType))
    val companionPath = if companion.isNoSymbol then None else Renderer.path(id(companion))
    Described(entry, spec, tokens.result, tasty, stem, positions.result(), accessor.map(_._1), privateIndex.result(), defaults.result(), companionPath,
      annotationVarargs = currentVarargs.toMap)

  /** The default getters of an executable (10.3): for every parameter with a default, by its flattened position, the
    * source name of the getter that computes it. The compiler numbers them from 1 over all clauses and gives the getter
    * of a parameter in clause `k` the type parameters of the executable (of the class, for a constructor) and the clauses
    * `0` to `k - 1` of the executable, so that a default may depend on earlier clauses. `Left` with the reason where a
    * getter cannot be called from generated code.
    */
  private def defaultGetters(d: DefDef, owner: Symbol): Either[String, Map[Int, String]] =
    val clausesOfD = termParamss(d.symbol)
    val flat       = clausesOfD.zipWithIndex.flatMap((c, ci) => c.map(p => (p, ci)))
    val typeParams = if d.symbol.isClassConstructor then d.symbol.owner.declaredTypes.count(_.isTypeParam) else d.symbol.paramSymss.flatten.count(_.isTypeParam)
    if owner.isNoSymbol then Left("no companion object holds the constructor's default getters")
    else if flat.size > com.anjunar.scalaee.reflection.spi.ClassMetadata.MaxDefaultParameters then
      Left("more than " + com.anjunar.scalaee.reflection.spi.ClassMetadata.MaxDefaultParameters + " parameters (10.3)")
    else
      val stem = if d.symbol.isClassConstructor then "$lessinit$greater" else d.name
      val found = flat.zipWithIndex.collect { case ((p, ci), i) if p.flags.is(Flags.HasDefault) =>
        val name   = stem + "$default$" + (i + 1)
        val getter = owner.declaredMethod(name).headOption.orElse(owner.declaredMethod("<init>$default$" + (i + 1)).headOption.filter(_ => d.symbol.isClassConstructor))
        val shape  = clausesOfD.take(ci).map(_.size)
        getter match
          case None => Left("no default getter " + name + " for parameter " + p.name)
          case Some(g) if !isPublic(g) => Left("the default getter of parameter " + p.name + " is not public")
          case Some(g) if termParamss(g).map(_.size) != shape || g.paramSymss.flatten.count(_.isTypeParam) != typeParams =>
            Left("the default getter of parameter " + p.name + " has an unexpected signature")
          case Some(g) if d.termParamss.take(ci).flatMap(_.params).exists(q => q.tpt.tpe match { case ByNameType(_) => true; case _ => false }) =>
            Left("the default of parameter " + p.name + " depends on a by-name parameter")
          case Some(g) if d.termParamss.take(ci).flatMap(_.params).exists(q => toType(q.tpt.tpe).isInstanceOf[Type.Repeated]) =>
            Left("the default of parameter " + p.name + " depends on a repeated parameter")
          case Some(g) => Right(i -> g.name)
      }
      found.collectFirst { case Left(why) => why } match
        case Some(why) => Left(why)
        case None      => Right(found.collect { case Right(e) => e }.toMap)

  /** The class author's `PrivateAccess` in the companion of `cls` (ADR-027), found by its type: a public `val`, `given`
    * or parameterless `def` of the companion whose type has the base type `PrivateAccess[C]`, `C` the class applied to
    * the upper bounds of its type parameters. Returns its source text and the layout `PrivateLayout` computes from
    * TASTy. A polymorphic given (`derives` on a generic class), an accessor of another type, or a second accessor is
    * reported (R108).
    */
  private def accessorOf(cls: Symbol, classId: String, typeParameters: List[TypeParameterSpec], tasty: String): Option[(String, String)] =
    val module = cls.companionModule
    if module.isNoSymbol then None
    else
      val expected =
        if typeParameters.isEmpty then Type.Class(com.anjunar.scalaee.reflection.SymbolId(classId))
        else Type.Applied(Type.Class(com.anjunar.scalaee.reflection.SymbolId(classId)), typeParameters.map(_.upperBound))
      def privateAccessArgument(t: TypeRepr): Option[TypeRepr] =
        val widened = t match
          case ByNameType(u) => u
          case other         => other
        widened.baseClasses.find(_.fullName == PrivateAccessClass).flatMap { pa =>
          widened.baseType(pa) match
            case AppliedType(_, List(arg)) => Some(arg)
            case _                         => None
        }
      val members = module.moduleClass.declarations.filter(m => m.isTerm && !m.isClassConstructor && isPublic(m))
      members.filter(m => m.isDefDef && m.paramSymss.nonEmpty && m.name == "derived$PrivateAccess").foreach { m =>
        report(Diagnostic.PrivateAccessUnusable, "warning", cls, tasty,
          cls.fullName + ": `derives PrivateAccess` on a generic class gives a polymorphic given that no accessor can be built from; " +
            "declare `val access: PrivateAccess[" + cls.name + typeParameters.map(_ => "Any").mkString("[", ", ", "]") + "] = PrivateAccess.derived` in its companion (ADR-027)")
      }
      val candidates = members.filter(m => m.isValDef || (m.isDefDef && m.paramSymss.isEmpty)).flatMap { m =>
        privateAccessArgument(module.termRef.memberType(m)).map(arg => (m, toType(arg)))
      }
      val (usable, other) = candidates.partition(_._2 == expected)
      other.foreach { (m, t) =>
        report(Diagnostic.PrivateAccessUnusable, "warning", m, tasty,
          m.fullName + " is a PrivateAccess[" + t.show + "]; the generated metadata of " + cls.fullName + " needs PrivateAccess[" + expected.show + "]")
      }
      if usable.size > 1 then
        report(Diagnostic.PrivateAccessUnusable, "warning", cls, tasty,
          cls.fullName + " has more than one PrivateAccess in its companion (" + usable.map(_._1.name).mkString(", ") + "); using " + usable.head._1.name)
      usable.headOption.map { (m, _) =>
        val path = Renderer.path(id(module)).getOrElse(throw new GeneratorException("no source path for " + module.fullName))
        (path + "." + Renderer.name(m.name), PrivateLayout.render(using q)(cls))
      }

  /** The storage behind a property (7.3; phase 1b): a `val`, `var` or `lazy val` that is neither abstract nor `inline`.
    * Its annotations are the occurrences of the property's annotations (on `sites`, 8.4) written on the symbol itself.
    */
  private def fieldOf(s: Symbol, kind: PropertyKind, annotations: List[AnnotationSpec]): Option[FieldSpec] =
    if !hasStorage(s, kind) then None
    else
      // Phase 2: the occurrences whose site is the field (8.4): those on the val's own symbol, unless a target sends
      // them to the getter or setter (`@(Column @getter)`).
      val own = annotations.zipWithIndex.collect { case (a, i) if a.site == AnnotationSite.Field => i }.toVector
      Some(FieldSpec(s.annotations.exists(_.tpe.typeSymbol.fullName == StaticAnnotationClass), own))

  private def hasStorage(s: Symbol, kind: PropertyKind): Boolean =
    (kind == PropertyKind.Val || kind == PropertyKind.Var || kind == PropertyKind.LazyVal) && !s.flags.is(Flags.Deferred) && !s.flags.is(Flags.Inline)

  /** The site of an occurrence written on a property's own symbol (8.4; phase 2): its declared target if it has one
    * (`@field`, `@getter`, `@setter`, `@param`; `@beanGetter` and `@beanSetter` count as the getter), otherwise the
    * field for a `val`, `var` or `lazy val` with storage and the getter for anything else.
    */
  private def accessorSite(s: Symbol, kind: PropertyKind, targets: List[String]): AnnotationSite =
    def has(t: String) = targets.contains("scala/annotation/meta/" + t + "#")
    if has("field") then AnnotationSite.Field
    else if has("getter") then AnnotationSite.Getter
    else if has("setter") then AnnotationSite.Setter
    else if has("param") then AnnotationSite.ConstructorParameter
    else if targets.nonEmpty then AnnotationSite.Getter
    else if hasStorage(s, kind) then AnnotationSite.Field
    else AnnotationSite.Getter

  private val StaticAnnotationClass = "scala.annotation.static"

  /** The described direct children of sealed `cls` (7.2; phase 1b), in the order of `Symbol.children`: a class or trait
    * itself, an object through its module class; a singleton enum case is a value and is left out, as is every child
    * this run does not describe. The compiler lists `cls` itself among its children when it has a local child (a marker
    * that a match on it cannot be exhaustive, seen in this work); that entry is left out too.
    */
  private def sealedChildrenOf(cls: Symbol): List[String] =
    cls.children.flatMap { c =>
      val cs = if c.isClassDef then c else if c.flags.is(Flags.Module) then c.moduleClass else Symbol.noSymbol
      if cs.isNoSymbol || cs == cls then None else Some(id(cs)).filter(describedHere)
    }

  private val PrivateAccessClass = "com.anjunar.scalaee.reflection.PrivateAccess"

  private val ArraysDirective = "com.anjunar.scalaee.reflection.annotation.arrays"

  private val Intrinsics = Set("scala.runtime.Arrays$.newArray", "scala.StringContext.f")

  /** A property as found in the class body, before setters are paired with parameterless defs. */
  private final case class RawProperty(symbol: Symbol, name: String, kind: PropertyKind, tpe: Type, writable: Boolean, token: Type, experimental: Boolean, rejectsNull: Boolean)

  /** The type whose erasure is the class token (6.9): the type itself, except the singleton type of a value that is no
    * object (`TimeUnit.DAYS.type`, an enum case), which erases to its widened type (milestone 8, found by the corpus run).
    * If the widened type names a class that generated code cannot access (`ClassTag.Boolean.type` widens to the
    * `private[reflect]` `ManifestFactory.BooleanManifest`; final corpus run), the token is `Object`.
    */
  private def tokenType(t: TypeRepr, depth: Int = 0): Type = t.dealias match
    case tr: TermRef if !tr.termSymbol.flags.is(Flags.Module) =>
      val widened = tr.widen
      if mentionsExperimental(widened) then Type.Class(com.anjunar.scalaee.reflection.SymbolId("java/lang/Object#")) else toType(widened)
    // Phase 6 (milestone 6 of phase 4; CDI RR-20): a value of an opaque type is a value of its underlying type, so the
    // token is the erasure of that (6.9): `Celsius = Double` gives `double`, and the runtime rejects `null` and a `String`
    // for it as it does for a `Double` parameter. The underlying type is read through the alias from outside its scope.
    case d if depth < 8 && opaqueUnderlying(d).isDefined => tokenType(opaqueUnderlying(d).get, depth + 1)
    case _ => toType(t)

  /** Whether a parameter or property of type `t` rejects `null` (10.3; phase 6): its token, the class it erases to seen
    * through aliases, singleton types, opaque types and the upper bounds of type parameters, is a value class. A cast of
    * `null` to a value class unboxes it silently to the zero of the underlying type (`Grams(0.0)`), also where a
    * dispatch case instantiates a type parameter at such a bound, so the rule is the one for primitives: the token
    * decides.
    */
  private def rejectsNull(t: TypeRepr, depth: Int = 0): Boolean =
    depth < 8 && (t.dealias match
      case tr: TermRef if !tr.termSymbol.flags.is(Flags.Module) => rejectsNull(tr.widen, depth + 1)
      case d if opaqueUnderlying(d).isDefined                   => rejectsNull(opaqueUnderlying(d).get, depth + 1)
      case d if upperBoundOf(d).isDefined                       => rejectsNull(upperBoundOf(d).get, depth + 1)
      case d @ (_: TypeRef | _: AppliedType)                    => isValueClassSymbol(d.typeSymbol)
      case _                                                    => false)

  /** The declared upper bound of a reference to a type parameter: a method's (`ParamRef` of a `PolyType`) or one read
    * from its definition's tree (a class's, or a method's in a `DefDef`); `None` for any other type.
    */
  private def upperBoundOf(t: TypeRepr): Option[TypeRepr] = t match
    case p: ParamRef =>
      p.binder match
        case pt: PolyType => Some(pt.paramBounds(p.paramNum).hi)
        case _            => None
    case tr: TypeRef if tr.typeSymbol.isTypeParam =>
      def hi(b: TypeRepr): Option[TypeRepr] = b match
        case TypeBounds(_, h) => Some(h)
        case _                => None
      tr.typeSymbol.tree match
        case td: TypeDef =>
          td.rhs match
            case b: TypeBoundsTree => hi(b.tpe)
            case b: TypeTree       => hi(b.tpe)
            case _                 => None
        case _ => None
    case _ => None

  /** The underlying type of a reference to an opaque type, applied to its arguments; `None` for any other type. */
  private def opaqueUnderlying(t: TypeRepr): Option[TypeRepr] = t match
    case tr: TypeRef if tr.typeSymbol.flags.is(Flags.Opaque) => Some(tr.translucentSuperType)
    case AppliedType(f: TypeRef, args) if f.typeSymbol.flags.is(Flags.Opaque) =>
      f.translucentSuperType match
        case lambda: TypeLambda => Some(lambda.appliedTo(args))
        case _                  => None
    case _ => None

  /** Positions of class literals, in order of first use. */
  private final class ClassTokens:
    private val positions = scala.collection.mutable.LinkedHashMap.empty[String, Int]
    def apply(literal: String): Int = positions.getOrElseUpdate(literal, positions.size)
    def result: Vector[String] = positions.keys.toVector

  /** Ancestors whose members are never flattened (7.4: members of `Any`, `AnyRef`, `Object` and `Product` are excluded;
    * likewise the other universal traits of case classes and enums). Java-defined ancestors wait for phase 2.
    */
  private val NotFlattened = Set(
    "scala.Any", "scala.AnyRef", "java.lang.Object", "scala.Matchable", "scala.Product", "scala.Equals", "java.io.Serializable",
    "scala.Serializable", "scala.AnyVal", "scala.reflect.Enum", "scala.runtime.EnumValue", "java.lang.Enum", "java.lang.Record"
  )

  /** The members of the ancestors of `cls` that have no descriptor, flattened into `cls` (7.4, ADR-012; milestone 3b): an
    * ancestor is flattened into `cls` unless a described base class of `cls` has it among its own base classes (then it
    * is flattened into that one, or described). Its public members that `cls` does not override, with types as seen
    * from `cls` (`memberType` of `cls`'s this-type), get positions after the declared ones; their id is the ancestor's
    * member id and `inheritedFrom` names the ancestor.
    */
  private def flattened(
      cls: Symbol,
      bases: List[Symbol],
      env: Renderer.Env,
      tokens: ClassTokens,
      tasty: String,
      firstProperty: Int,
      firstMethod: Int,
      positions: mutable.Builder[(String, String), Map[String, String]],
      defaults: mutable.Builder[(String, Either[String, Map[Int, String]]), Map[String, Either[String, Map[Int, String]]]]
  ): (List[PropertySpec], List[MethodSpec]) =
    val ancestors = bases.drop(1)
    val described = ancestors.filter(hasDescriptor)
    val flatten = ancestors.filter { b =>
      !hasDescriptor(b) && !NotFlattened(b.fullName) && !b.flags.is(Flags.JavaDefined) &&
        !described.exists(d => d.typeRef.baseClasses.contains(b))
    }
    if flatten.isEmpty then (Nil, Nil)
    else
      val self  = This(cls).tpe
      val props = ArrayBuffer.empty[PropertySpec]
      val meths = ArrayBuffer.empty[MethodSpec]
      val seen  = mutable.HashSet.empty[String]
      flatten.foreach { b =>
        b.declarations.filter(m => m.isTerm && !m.isClassConstructor && !m.flags.is(Flags.Module) && describable(m) && !m.name.endsWith("_=") && !carries(m, UnreflectedClass)).foreach { m =>
          // Scala's member lookup: `m` is the member of `cls` unless a class before `b` in the linearisation declares a
          // matching member (`overridingSymbol` looks at one class's declarations only, so every earlier class is asked;
          // final corpus run: `IterableOps#drop` hides `IterableOnceOps#drop`).
          val hidden = bases.iterator.takeWhile(_ != b).exists { d =>
            val o = m.overridingSymbol(d)
            !o.isNoSymbol && o != m
          }
          val mid        = id(m)
          if !hidden && seen.add(m.name + "/" + mid) then
            try
              // Phase 6a (RR-12): no position for a member of an ancestor from outside the module (the Scala library's
              // `Mirror.Singleton`, `Ordered`): its source is another build's, and its lines change with that version.
              if m.pos.exists(p => moduleSources(p.sourceFile.path)) then positions += mid -> position(m, tasty)
              val isProperty = m.isValDef || (m.isDefDef && m.paramSymss.isEmpty)
              val (refs, copies, _) = inheritance(m, None, tasty, if isProperty then AnnotationSite.Getter else AnnotationSite.Method)
              val memberType = self.memberType(m) match
                case ByNameType(u) => u
                case other         => other
              val restricted = isExperimental(m) || mentionsExperimental(memberType)
              if isProperty then
                val tpe     = toType(memberType)
                val i       = firstProperty + props.size
                val mutable = m.flags.is(Flags.Mutable)
                val pkind   = if mutable then PropertyKind.Var else if m.flags.is(Flags.Lazy) then PropertyKind.LazyVal else if m.isValDef then PropertyKind.Val else PropertyKind.Def
                val own     = annotationsOf(List(m), tasty, (_, targets) => accessorSite(m, pkind, targets))
                props += PropertySpec(
                  id = mid,
                  name = m.name,
                  kind = pkind,
                  field = fieldOf(m, pkind, own),
                  tpe = tpe,
                  runtimeClass = tokens(if restricted then Renderer.ObjectClass else Renderer.erasure(tokenType(memberType), env).getOrElse(Renderer.ObjectClass)),
                  rejectsNull = rejectsNull(memberType),
                  getter = i,
                  setter = if mutable && !restricted then i else -1,
                  annotations = own,
                  overrides = refs,
                  copiedAnnotations = copies,
                  notReadable =
                    if m.flags.is(Flags.Inline) then Some("inline method")
                    else if isErased(m) then Some(ErasedReason)
                    else if restricted then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
                    else None,
                  inheritedFrom = Some(id(b))
                )
              else
                // The signature as seen from `cls`: type parameters, clauses with their kinds, result.
                val typeParams = ArrayBuffer.empty[TypeParameterSpec]
                val clauses    = ArrayBuffer.empty[ParameterClause]
                var t          = memberType
                var syms       = m.paramSymss
                var generic    = false
                var done       = false
                while !done do
                  t match
                    case pt: PolyType =>
                      generic = true
                      conversion.polyOwner = Some((pt, mid))
                      typeParams ++= pt.paramNames.zip(pt.paramBounds).map((n, bd) => TypeParameterSpec(n, Variance.Invariant, toType(bd.low), toType(bd.hi)))
                      t = pt.resType
                      syms = syms.drop(1)
                    case mt: MethodType =>
                      val ps   = syms.headOption.getOrElse(Nil)
                      val kind =
                        if ps.exists(_.flags.is(Flags.Given)) then ClauseKind.Using
                        else if ps.exists(_.flags.is(Flags.Implicit)) then ClauseKind.Implicit
                        else ClauseKind.Plain
                      clauses += ParameterClause(
                        kind,
                        mt.paramNames.zip(mt.paramTypes).zipWithIndex.map { case ((n, pt0), k) =>
                          val ptpe = toType(pt0)
                          val sym  = ps.lift(k)
                          ParameterSpec(
                            n,
                            ptpe,
                            tokens(if mentionsExperimental(pt0) then Renderer.ObjectClass else Renderer.erasure(tokenType(pt0), env).getOrElse(Renderer.ObjectClass)),
                            sym.fold(List.empty[AnnotationSpec])(s => annotationsOf(List(s), tasty, AnnotationSite.Parameter)),
                            Nil,
                            hasDefault = sym.exists(_.flags.is(Flags.HasDefault)),
                            rejectsNull = rejectsNull(pt0)
                          )
                        }
                      )
                      t = mt.resType
                      syms = syms.drop(1)
                    case _ => done = true
                val i = firstMethod + meths.size
                val reason =
                  if m.flags.is(Flags.Inline) then Some("inline method")
                  else if isErased(m) then Some(ErasedReason)
                  else if restricted then Some("it is or uses an experimental, compile-time-only or inaccessible definition")
                  else if generic then Some("generic member of an ancestor without descriptor: described, not invoked in phase 1")
                  else None
                if clauses.exists(_.parameters.exists(_.hasDefault)) then defaults += mid -> Left("member of an ancestor without descriptor (its default getters are not called)")
                meths += MethodSpec(
                  id = mid,
                  name = m.name,
                  index = if reason.isDefined then -1 else i,
                  typeParameters = typeParams.toList,
                  clauses = clauses.toList,
                  returnType = toType(t),
                  annotations = annotationsOf(List(m), tasty, AnnotationSite.Method),
                  notInvocable = reason,
                  overrides = refs,
                  copiedAnnotations = copies,
                  modifiers = MethodModifiers.of(
                    isAbstract = m.flags.is(Flags.Deferred),
                    isFinal = m.flags.is(Flags.Final),
                    isOverride = m.flags.is(Flags.Override),
                    isInline = m.flags.is(Flags.Inline),
                    isExtension = m.flags.is(Flags.ExtensionMethod),
                    isInfix = m.flags.is(Flags.Infix)
                  ),
                  inheritedFrom = Some(id(b))
                )
            catch
              case e: VirtualMachineError => throw e
              case e: Throwable =>
                report(Diagnostic.Unreadable, "warning", m, tasty,
                  "member " + mid + " of " + b.fullName + " is not flattened into " + cls.fullName + ": " + describeError(e))
            finally conversion.polyOwner = None
        }
      }
      (props.toList, meths.toList)

  /** Public, written by the user, not a compiler artefact (default getters and other `$` names). */
  private def describable(s: Symbol): Boolean =
    isPublic(s) && !s.flags.is(Flags.Synthetic) && !s.flags.is(Flags.Artifact) && !s.name.contains('$')

  private def bounds(tp: Symbol): (Type, Type) =
    def of(t: TypeRepr): (Type, Type) = t match
      case TypeBounds(lo, hi) => (toType(lo), toType(hi))
      case other              => (Type.Unsupported("bounds " + other.show), Type.Unsupported("bounds " + other.show))
    tp.tree match
      case td: TypeDef =>
        td.rhs match
          case b: TypeBoundsTree => of(b.tpe)
          case t: TypeTree       => of(t.tpe)
          case other             => (Type.Unsupported("bounds " + other.show), Type.Unsupported("bounds " + other.show))
      case _ => (Type.Unsupported("type parameter without tree"), Type.Unsupported("type parameter without tree"))

  /** The term parameter clauses of a constructor or method; every parameter gets the class token of its erasure in
    * `env` (the class's type parameters and, for a method, its own). `copies` holds the annotations copied into
    * parameters by position (clause, index within the clause), for methods (8.7).
    */
  private def clauses(d: DefDef, tasty: String, env: Renderer.Env, tokens: ClassTokens, copies: Option[Map[(Int, Int), List[AnnotationSpec]]], site: AnnotationSite): List[ParameterClause] =
    d.paramss.collect { case c: TermParamClause => c }.zipWithIndex.map { (c, ci) =>
      val kind = if c.isGiven then ClauseKind.Using else if c.isImplicit then ClauseKind.Implicit else ClauseKind.Plain
      ParameterClause(
        kind,
        c.params.zipWithIndex.map { (p, pi) =>
          val tpe = toType(p.tpt.tpe)
          ParameterSpec(
            p.name,
            tpe,
            tokens(if mentionsExperimental(p.tpt.tpe) then Renderer.ObjectClass else Renderer.erasure(tokenType(p.tpt.tpe), env).getOrElse(Renderer.ObjectClass)),
            annotationsOf(List(p.symbol), tasty, site),
            copies.flatMap(_.get((ci, pi))).getOrElse(Nil),
            hasDefault = p.symbol.flags.is(Flags.HasDefault),
            rejectsNull = rejectsNull(p.tpt.tpe)
          )
        }
      )
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Inheritance of annotations (8.7, ADR-025)

  /** The term parameter clauses of a method symbol, without type parameter clauses. */
  private def termParamss(m: Symbol): List[List[Symbol]] =
    m.paramSymss.filterNot(ps => ps.nonEmpty && ps.head.isTypeParam)

  /** For a property getter or a method: the members it overrides that the runtime can read (their owner has a
    * descriptor and describes them), plus those whose annotations were copied; the copied annotations of the member;
    * and those of its parameters by position.
    */
  private def inheritance(member: Symbol, method: Option[DefDef], tasty: String, site: AnnotationSite): (List[String], List[AnnotationSpec], Map[(Int, Int), List[AnnotationSpec]]) =
    val refs        = ArrayBuffer.empty[String]
    val copies      = ArrayBuffer.empty[AnnotationSpec]
    val paramCopies = mutable.LinkedHashMap.empty[(Int, Int), List[AnnotationSpec]]
    val shape       = method.map(d => termParamss(d.symbol).map(_.size)).getOrElse(Nil)
    member.allOverriddenSymbols.foreach { o =>
      if hasDescriptor(o.owner) && describable(o) then refs += id(o)
      else
        val own = copiesOf(o, member, tasty, site)
        val ps =
          for
            (clause, ci) <- termParamss(o).zipWithIndex
            (p, pi)      <- clause.zipWithIndex
            if ci < shape.size && pi < shape(ci)
            a            <- copiesOf(p, member, tasty, AnnotationSite.Parameter, Some(id(o)))
          yield ((ci, pi), a)
        if own.nonEmpty || ps.nonEmpty then
          refs += id(o)
          copies ++= own
          ps.foreach((k, a) => paramCopies(k) = paramCopies.getOrElse(k, Nil) :+ a)
    }
    (refs.toList, copies.toList, paramCopies.toMap)

  /** The inheritable annotations declared on `ancestor` (a class, a member or a parameter), copied with their source:
    * `ancestor` itself, or `sourceOverride` (for a parameter, its method).
    */
  private def copiesOf(ancestor: Symbol, into: Symbol, tasty: String, site: AnnotationSite, sourceOverride: Option[String] = None): List[AnnotationSpec] =
    // Phase 6 (CDI RR-23): nothing is copied from a Java-defined element. Its Java annotations are not modelled
    // (ADR-022), and its Scala ones are the class-file reader's: the `@throws[Exception]` of `AutoCloseable.close`, which
    // made every `close()` of a Scala class a warning (R102) though nobody wrote it.
    if enclosingClass(ancestor).flags.is(Flags.JavaDefined) then return Nil
    val source = sourceOverride.getOrElse(id(ancestor))
    val copies = sourceOrdered(List(ancestor)).collect {
      // A copy has the site of the kind of element it is copied into and no targets (the format records targets of
      // declared occurrences only; docs/phase2/report.md).
      case term if !isNotInherited(term.tpe.typeSymbol) => annotation(term, term.tpe.typeSymbol, into, tasty).copy(source = source, site = site)
    }
    if copies.nonEmpty then copiedFrom += enclosingClass(ancestor)
    copies

  // ---------------------------------------------------------------------------------------------------------------
  // Annotations (8.1, 8.4, 8.6, ADR-022)

  private val NotInheritedClass = "com.anjunar.scalaee.reflection.annotation.notInherited"

  private def isNotInherited(cls: Symbol): Boolean =
    cls.annotations.exists(_.tpe.typeSymbol.fullName == NotInheritedClass)

  private def isInternalAnnotation(cls: Symbol): Boolean =
    val n = cls.fullName
    n.startsWith("scala.annotation.internal.") || n.startsWith("scala.annotation.unchecked.")

  /** The Scala annotations of `sites` (one element, or the sites of a property, 8.4), in source order: by the start of
    * the annotation tree, then by the element. `Symbol.annotations` lists them in reverse source order
    * (docs/ap0r/prestudy.md 8); the reverse is the fallback where a tree has no position. Compiler-internal and Java
    * annotations are left out; an occurrence that two sites share is kept once.
    */
  private def sourceOrdered(sites: List[Symbol]): List[Term] = sourceOrderedWithSite(sites).map(_._1)

  /** As [[sourceOrdered]], each occurrence with the index of the site it was taken from; an occurrence that two sites
    * share counts for the first of them.
    */
  private def sourceOrderedWithSite(sites: List[Symbol]): List[(Term, Int)] =
    val all = sites.zipWithIndex.flatMap { (s, si) =>
      val as = s.annotations
      as.zipWithIndex.map((t, i) => (t, si, as.size - 1 - i))
    }.filter((t, _, _) => !isInternalAnnotation(t.tpe.typeSymbol) && !t.tpe.typeSymbol.flags.is(Flags.JavaDefined))
    def start(t: Term): Int =
      try
        val p = t.pos
        if p.sourceFile.path.isEmpty then -1 else p.start
      catch case _: Throwable => -1
    val keyed = all.map((t, si, rev) => (t, start(t), si, rev))
    val sorted =
      if keyed.forall(_._2 >= 0) then keyed.sortBy(k => (k._2, k._3, k._4))
      else keyed.sortBy(k => (k._3, k._4))
    val seen = mutable.HashSet.empty[(Int, String)]
    sorted.collect { case (t, st, si, _) if st < 0 || seen.add((st, t.tpe.typeSymbol.fullName)) => (t, si) }

  /** The declared annotations of an element (`sites` as for [[sourceOrdered]]) of one site; Java annotations are
    * reported (R103) and listed for the report (ADR-022, phase 2 milestone 4).
    */
  private def annotationsOf(sites: List[Symbol], tasty: String, site: AnnotationSite): List[AnnotationSpec] =
    annotationsOf(sites, tasty, (_, _) => site)

  /** As above; `siteOf` gives the site of an occurrence from the index of the symbol it was taken from (in `sites`) and
    * its declared targets (8.4; phase 2).
    */
  private def annotationsOf(sites: List[Symbol], tasty: String, siteOf: (Int, List[String]) => AnnotationSite): List[AnnotationSpec] =
    val owner = sites.head
    sites.foreach(s => reportJavaAnnotations(s, tasty))
    sourceOrderedWithSite(sites).map { (term, si) =>
      val cls = term.tpe.typeSymbol
      if isNotInherited(cls) then out.notInherited += id(cls)
      val targets = targetsOf(term)
      annotation(term, cls, owner, tasty).copy(site = siteOf(si, targets), targets = targets)
    }

  /** R103 and the report's list of Java annotations (ADR-022; phase 2 milestone 4): every Java annotation on `s`. The
    * compiler's class-file reader adds Scala annotations for some Java attributes (`scala.deprecated` next to
    * `java.lang.Deprecated`, `scala.transient` for the flag of a Java varargs method; seen in this work); on a
    * Java-defined element those are not listed, and no annotation of it is modelled.
    */
  private def reportJavaAnnotations(s: Symbol, tasty: String): Unit =
    s.annotations.foreach { term =>
      val cls = term.tpe.typeSymbol
      if !isInternalAnnotation(cls) && cls.flags.is(Flags.JavaDefined) then
        report(Diagnostic.JavaAnnotation, "info", s, tasty, "Java annotation @" + cls.fullName + " on " + s.fullName + " is not modelled (ADR-022)")
        out.javaAnnotations += JavaAnnotationUse(elementId(s), id(cls), position(s, tasty))
    }

  /** The `SymbolId` of an annotated element for the report; a parameter as `<executable>(<name>)`. */
  private def elementId(s: Symbol): String =
    if s.flags.is(Flags.Param) && s.isTerm then id(s.owner) + "(" + s.name + ")" else id(s)

  // ---- Arguments (8.5, 8.6; phase 2 milestone 2) ----

  /** Annotation classes used by the class being described, collected while it is extracted (for the meta-annotation
    * closure of 8.5); committed to [[usedAnnotations]] only when the class is described completely.
    */
  private val currentUses = mutable.LinkedHashSet.empty[Symbol]

  /** Annotation class to the described classes whose annotations use it, in order of extraction. */
  private val usedAnnotations = mutable.LinkedHashMap.empty[Symbol, mutable.TreeSet[String]]

  /** Names of the repeated parameters of the annotation classes the class being described uses (top level or nested),
    * by `SymbolId`, for the emitter's typed instances (`name = Seq(...)*`).
    */
  private val currentVarargs = mutable.TreeMap.empty[String, Set[String]]

  /** Why the typed instance of the annotation being extracted cannot be generated, beyond unevaluated arguments: a
    * referenced object or enum, or a nested annotation class, that generated code cannot name or instantiate.
    */
  private val blockers = mutable.ArrayBuffer.empty[String]

  private val ReflectClass = "com.anjunar.scalaee.reflection.annotation.reflect"

  /** The annotation class carries `@reflect` (8.2, ADR-022). */
  private def isReflect(cls: Symbol): Boolean = cls.annotations.exists(_.tpe.typeSymbol.fullName == ReflectClass)

  private def isAnnotationClass(cls: Symbol): Boolean =
    cls.isClassDef && cls.typeRef.baseClasses.exists(_.fullName == "scala.annotation.Annotation")

  private def constructorParameters(cls: Symbol): List[Symbol] =
    cls.primaryConstructor.paramSymss.flatten.filterNot(_.isTypeParam)

  private def noteVarargs(cls: Symbol): Unit =
    val repeated = constructorParameters(cls).filter(p => p.tree match
      case v: ValDef => toType(v.tpt.tpe).isInstanceOf[Type.Repeated]
      case _         => false
    ).map(_.name).toSet
    if repeated.nonEmpty then currentVarargs(id(cls)) = repeated

  /** A typed instance of `cls` can be written in generated code: a public, concrete, non-generic class with a public
    * constructor that generated code may reference.
    */
  private def instantiableClass(cls: Symbol): Boolean =
    cls.declaredTypes.forall(!_.isTypeParam) && isPublic(cls) && !cls.flags.is(Flags.Abstract) && !cls.flags.is(Flags.Trait) &&
      isPublic(cls.primaryConstructor) && !isExperimental(cls) && staticallyNested(cls)

  private def annotation(term: Term, cls: Symbol, owner: Symbol, tasty: String): AnnotationSpec =
    currentUses += cls
    noteVarargs(cls)
    blockers.clear()
    val (typeArgs, args, bindings) = callParts(term)
    val ctor        = calledConstructor(term)
    val named       = explicitArguments(cls, ctor, args, bindings)
    val values      = named.map(_._2)
    val unevaluated = values.flatMap(unevaluatedIn)
    // Generated code writes `new A(name = value, ...)` (Renderer.instance); where that would not call the constructor
    // the use site called, or would not compile, the occurrence gets no typed instance (reported, not emitted).
    val obstacle = if instantiableClass(cls) then renderingObstacle(cls, ctor, named) else None
    val instantiable =
      typeArgs.isEmpty && instantiableClass(cls) && unevaluated.isEmpty && blockers.isEmpty && obstacle.isEmpty &&
        Renderer.instance(id(cls), named.map(_._1), values, currentVarargs).isDefined
    if !instantiable && !silent then
      // 8.6, R102: an argument outside the subset is a warning, an error for an annotation class marked @reflect (8.2).
      // Not while phase 3 hashes an ancestor's annotations (silent).
      val severity = if unevaluated.nonEmpty && isReflect(cls) then "error" else "warning"
      val why =
        if unevaluated.nonEmpty then "argument outside the supported subset: " + unevaluated.mkString(", ")
        else if blockers.nonEmpty then blockers.mkString("; ")
        else if obstacle.isDefined then obstacle.get
        else "annotation class cannot be instantiated from generated code"
      val where = termPosition(term).getOrElse(position(owner, tasty))
      // A method's type parameter has the full name `p.C._$T`; name it by its method, `p.C.m.T`.
      val ownerName = if owner.isTypeParam && !owner.owner.isClassDef then owner.owner.fullName + "." + owner.name else owner.fullName
      out.diagnostics += Diagnostic(Diagnostic.AnnotationNotEvaluable, severity, where,
        "@" + cls.fullName + " on " + ownerName + ": no typed instance, " + why + (if severity == "error" then " (the annotation class is marked @reflect, 8.6)" else ""))
    // The instance index is provisional (0: an instance can be generated); validation numbers the instances (10.1).
    // Phase 6 (P8 of phase 2): a call of a constructor other than the primary one names it, so that the runtime merges
    // that constructor's defaults into `values`.
    val called = ctor.filter(c => c != cls.primaryConstructor).fold("")(id)
    AnnotationSpec(id(cls), named.map(_._1), values, if instantiable then 0 else -1, constructor = called)

  /** The arguments written at the use site, by parameter name in constructor order (8.1). The typer fills omitted
    * arguments with calls of the default getters (`Entity.$lessinit$greater$default$2`), also inside the block that
    * binds out-of-order named arguments of a nested annotation (docs/ap0r/prestudy.md 8, item 4); they were not
    * written, so they are not part of the occurrence, and the typed instance gets the default from the compiler again.
    */
  private def explicitArguments(cls: Symbol, ctor: Option[Symbol], args: List[Term], bindings: Map[Symbol, Term]): List[(String, AnnotationValue)] =
    // The names are the parameters of the constructor the use site called: `@specialized(Int, Long)` calls the
    // secondary `this(types: Specializable*)`, not the primary `(group: SpecializedGroup)` (addendum of the report).
    val paramNames = ctor.fold(constructorParameters(cls))(c => termParamss(c).flatten).map(_.name)
    args.zipWithIndex.flatMap { (a, i) =>
      a match
        case NamedArg(n, v) => if isDefault(v, bindings) then None else Some(n -> value(v, bindings))
        case v              => if isDefault(v, bindings) then None else Some(paramNames.lift(i).getOrElse("arg" + i) -> value(v, bindings))
    }

  private def isDefault(arg: Term, bindings: Map[Symbol, Term]): Boolean = arg match
    case NamedArg(_, v)                               => isDefault(v, bindings)
    case Typed(e, _)                                  => isDefault(e, bindings)
    case i: Ident if bindings.contains(i.symbol)      => isDefault(bindings(i.symbol), bindings)
    case _                                            => arg.symbol.exists && arg.symbol.name.contains("$default$")

  private def unevaluatedIn(v: AnnotationValue): List[String] = v match
    case AnnotationValue.Unevaluated(src) => List(src)
    case AnnotationValue.Arr(es)          => es.toList.flatMap(unevaluatedIn)
    case AnnotationValue.Nested(d)        => d.values.toList.flatMap(unevaluatedIn)
    case _                                => Nil

  /** `Symbol -> right-hand side` of the `val`s of a block (the out-of-order named arguments of a nested annotation). */
  private def valBindings(stats: List[Statement]): Map[Symbol, Term] =
    stats.collect { case v: ValDef if v.rhs.isDefined => v.symbol -> v.rhs.get }.toMap

  /** Type arguments, value arguments in order, and the bindings of an enclosing block, of an annotation construction. */
  private def callParts(t: Term): (List[TypeTree], List[Term], Map[Symbol, Term]) = t match
    case Block(stats, expr) =>
      val (ts, as, b) = callParts(expr)
      (ts, as, valBindings(stats) ++ b)
    case Inlined(_, Nil, e) => callParts(e)
    case Apply(fn, args) =>
      val (ts, as, b) = callParts(fn)
      (ts, as ++ args, b)
    case TypeApply(fn, targs) =>
      val (ts, as, b) = callParts(fn)
      (ts ++ targs, as, b)
    case _ => (Nil, Nil, Map.empty)

  /** The `new C` of an annotation construction: the type tree `C`, with any target meta-annotations (`C @field`). */
  private def newTypeTree(t: Term): Option[TypeTree] = t match
    case Block(_, e)        => newTypeTree(e)
    case Inlined(_, Nil, e) => newTypeTree(e)
    case Typed(e, _)        => newTypeTree(e)
    case Apply(fn, _)       => newTypeTree(fn)
    case TypeApply(fn, _)   => newTypeTree(fn)
    case Select(q, _)       => newTypeTree(q)
    case New(tpt)           => Some(tpt)
    case _                  => None

  /** The constructor an annotation construction calls: the symbol of the `<init>` selected on `new C`. */
  private def calledConstructor(t: Term): Option[Symbol] = t match
    case Block(_, e)                => calledConstructor(e)
    case Inlined(_, Nil, e)         => calledConstructor(e)
    case Typed(e, _)                => calledConstructor(e)
    case Apply(fn, _)               => calledConstructor(fn)
    case TypeApply(fn, _)           => calledConstructor(fn)
    case s @ Select(New(_), _)      => Some(s.symbol).filter(c => c.exists && c.isClassConstructor)
    case _                          => None

  /** Why the typed instance `new C(name = value, ...)` that generated code would write (Renderer.instance: one list of
    * named arguments, the explicit ones) would not call `ctor`, the constructor the use site called, or would not
    * compile; `None` if it selects `ctor`. Overload resolution is the compiler's: the generator decides by parameter
    * names and, for literal values, by the types a literal can take, and gives up otherwise. A call without arguments is
    * generated through any public constructor; a call with arguments through one that no other constructor accepts, or,
    * since 1.1.0, through one without default parameters whose every rival has them and more parameters (below). A
    * secondary constructor with a repeated parameter is not used: the varargs of the typed instance are the primary
    * constructor's ([[noteVarargs]]).
    */
  private def renderingObstacle(cls: Symbol, ctor: Option[Symbol], named: List[(String, AnnotationValue)]): Option[String] =
    val primary = cls.primaryConstructor
    def which(c: Symbol) = (if c == primary then "the primary constructor " else "the secondary constructor ") + constructorShape(c)
    ctor match
      case None => Some("the constructor the annotation calls is not known")
      case Some(c) if termParamss(c).size != 1 => Some(which(c) + " has more than one parameter list")
      // Without explicit arguments `new A()` is what the use site wrote, so it selects the same constructor
      // (`@specialized`, `@unused`: their `this()` is secondary).
      case Some(c) if named.isEmpty => if isPublic(c) then None else Some(which(c) + " cannot be called from generated code")
      case Some(c) if !isPublic(c) => Some(which(c) + " cannot be called from generated code")
      case Some(c) if c != primary && hasRepeated(cls, c) =>
        Some("written through a secondary constructor " + constructorShape(c) +
          " with a repeated parameter (typed instances are generated for calls of a secondary constructor without one)")
      case Some(c) =>
        val rivals = cls.declarations.filter(o => o.isClassConstructor && o != c && accepts(cls, o, named))
        // 1.1.0 (the ORM's finding): `@Column("x")` with a primary `(name: String, length: Int = 255)` kept beside the
        // 1.0 shape `this(name: String)` calls the secondary constructor. Scala keeps, among the applicable alternatives,
        // the one without default parameters when the others have them (Scala 3's `resolveOverloaded`, as SLS 6.26.3);
        // a rival with more parameters is not applicable to `c`'s parameter types, so it is never more specific than
        // `c`. Then `new C(name = "x")` selects `c` as the use site did, and only then.
        def preferred = !hasDefaults(c) && !hasRepeated(cls, c) &&
          rivals.forall(o => hasDefaults(o) && termParamss(o).flatten.size > termParamss(c).flatten.size)
        if rivals.isEmpty || preferred then None
        else
          Some("another constructor " + constructorShape(rivals.head) + " accepts the same named arguments, so generated code could not select " +
            constructorShape(c) + " unambiguously")

  /** A parameter of constructor `c` of `cls` has a default. */
  private def hasDefaults(c: Symbol): Boolean = termParamss(c).flatten.exists(_.flags.is(Flags.HasDefault))

  /** A parameter of constructor `c` of `cls` is repeated (`parts: Int*`). */
  private def hasRepeated(cls: Symbol, c: Symbol): Boolean =
    val tpe = cls.typeRef.memberType(c) match
      case pt: PolyType => pt.resType
      case t            => t
    tpe match
      case mt: MethodType => mt.paramTypes.exists(_.typeSymbol == defn.RepeatedParamClass)
      case _              => false

  /** `(a)(b, c)`: the parameter names of a constructor by clause, for a diagnostic. */
  private def constructorShape(c: Symbol): String =
    val clauses = termParamss(c)
    if clauses.isEmpty then "()" else clauses.map(_.map(_.name).mkString("(", ", ", ")")).mkString

  /** Constructor `o` of `cls` could be selected by `new C(name = value, ...)`: its first parameter list has every name,
    * each value may conform to its parameter, and its other parameters have defaults or are repeated.
    */
  private def accepts(cls: Symbol, o: Symbol, named: List[(String, AnnotationValue)]): Boolean =
    val tpe = cls.typeRef.memberType(o) match
      case pt: PolyType => pt.resType
      case t            => t
    tpe match
      case mt: MethodType =>
        val params = mt.paramNames.zip(mt.paramTypes)
        val syms   = termParamss(o).headOption.getOrElse(Nil)
        def hasDefault(n: String) = syms.exists(s => s.name == n && s.flags.is(Flags.HasDefault))
        named.forall((n, v) => params.exists((pn, pt) => pn == n && mayConform(v, pt))) &&
          params.forall((pn, pt) => named.exists(_._1 == pn) || hasDefault(pn) || pt.typeSymbol == defn.RepeatedParamClass)
      case _ => named.isEmpty

  /** A value written as a literal in generated code may be typed as `p`: `false` only where `p` is a type a literal of
    * another kind can never take (String, Boolean, the numeric types with their widening and constant narrowing,
    * `Class`, `scala.Symbol`); any other parameter type may take it through a conversion, so it counts as a candidate.
    */
  private def mayConform(v: AnnotationValue, p: TypeRepr): Boolean =
    val s       = p.dealias.typeSymbol
    val numeric = Set(defn.ByteClass, defn.ShortClass, defn.CharClass, defn.IntClass, defn.LongClass, defn.FloatClass, defn.DoubleClass)
    val closed  = numeric ++ Set(defn.StringClass, defn.BooleanClass, defn.ClassClass, Symbol.requiredClass("scala.Symbol"))
    if !closed(s) then true
    else
      v match
        case AnnotationValue.Str(_)  => s == defn.StringClass
        case AnnotationValue.Bool(_) => s == defn.BooleanClass
        case AnnotationValue.Integral(_, w) =>
          w match
            case IntegralWidth.Long => s == defn.LongClass || s == defn.FloatClass || s == defn.DoubleClass
            case IntegralWidth.Char => numeric(s) && s != defn.ByteClass && s != defn.ShortClass
            case _                  => numeric(s) // rendered as an Int literal: narrowed to Byte, Short, Char where it fits
        case AnnotationValue.Floating(_, isFloat) => s == defn.DoubleClass || (isFloat && s == defn.FloatClass)
        case AnnotationValue.ClassRef(_)          => s == defn.ClassClass
        case _                                    => false

  /** Scala's target meta-annotations on the annotation type of an occurrence, in source order (8.4, A-8): the tree is
    * `new (C @field @getter)(...)`, its type `AnnotatedType(AnnotatedType(C, field), getter)` (seen in this work).
    */
  private def targetsOf(term: Term): List[String] =
    def collect(t: TypeRepr): List[String] = t match
      case at: AnnotatedType =>
        val a = try Some(at.annotation) catch case _: MatchError => None
        collect(at.underlying) ++ a.map(_.tpe.typeSymbol).filter(s => s.maybeOwner.fullName == "scala.annotation.meta").map(id).toList
      case _ => Nil
    newTypeTree(term).fold(Nil)(tpt => collect(tpt.tpe))

  /** `Array(1, 2)`, `Array[T](a, b)` (with its `ClassTag`), `Array.empty[T]`: the element expressions. */
  private object ArrayLiteral:
    private def isArray(s: Term): Boolean = s.symbol.exists && s.symbol.owner.fullName == "scala.Array$"
    private def expand(args: List[Term]): List[Term] = args.flatMap {
      case Typed(Repeated(es, _), _) => es
      case Repeated(es, _)           => es
      case a                         => List(a)
    }
    def unapply(t: Term): Option[List[Term]] = t match
      case Apply(Apply(TypeApply(sel @ Select(_, "apply"), _), args), _) if isArray(sel) => Some(expand(args))
      case Apply(sel @ Select(_, "apply"), args) if isArray(sel)                         => Some(expand(args))
      case Apply(TypeApply(sel @ Select(_, "empty"), _), _) if isArray(sel)              => Some(Nil)
      case TypeApply(sel @ Select(_, "empty"), _) if isArray(sel)                        => Some(Nil)
      case _                                                                            => None

  /** An argument expression as a structural value (8.6): literals and constants, `classOf`, enum cases (Scala and
    * Java) and stable objects, arrays and varargs of these, nested annotations; anything else is `Unevaluated`.
    */
  private def value(t: Term, bindings: Map[Symbol, Term]): AnnotationValue = t match
    case Literal(c)                                => constant(c, t)
    case Typed(Repeated(es, _), _)                 => AnnotationValue.Arr(es.map(value(_, bindings)))
    case Repeated(es, _)                           => AnnotationValue.Arr(es.map(value(_, bindings)))
    case Typed(e, _)                               => value(e, bindings)
    case NamedArg(_, e)                            => value(e, bindings)
    case Inlined(_, Nil, e)                        => value(e, bindings)
    case Block(stats, e)                           => value(e, valBindings(stats) ++ bindings)
    case i: Ident if bindings.contains(i.symbol)   => value(bindings(i.symbol), bindings)
    case TypeApply(fn, List(tpt)) if fn.symbol.name == "classOf" && fn.symbol.owner.fullName == "scala.Predef$" =>
      AnnotationValue.ClassRef(toType(tpt.tpe))
    case ArrayLiteral(es)                          => AnnotationValue.Arr(es.map(value(_, bindings)))
    case _ if newTypeTree(t).exists(tpt => isAnnotationClass(tpt.tpe.typeSymbol)) => nested(t, bindings)
    case _ =>
      enumOrObject(t).getOrElse {
        // A reference to a constant (`final val Max = 10`) has a constant type even where the tree was not folded.
        t.tpe.widenTermRefByName match
          case ConstantType(c) => constant(c, t)
          case _               => AnnotationValue.Unevaluated(t.show)
      }

  /** A nested annotation construction (`new Entity(level = Level.High)`, `Entity(...)`): its class and the arguments
    * written for it, as `AnnotationValue.Nested`.
    */
  private def nested(t: Term, bindings: Map[Symbol, Term]): AnnotationValue =
    val cls = newTypeTree(t).get.tpe.typeSymbol
    noteVarargs(cls)
    if !instantiableClass(cls) then blockers += "nested @" + cls.fullName + " cannot be instantiated from generated code"
    val (targs, args, b) = callParts(t)
    if targs.nonEmpty then blockers += "nested @" + cls.fullName + " has type arguments"
    val ctor  = calledConstructor(t)
    val named = explicitArguments(cls, ctor, args, b ++ bindings)
    if instantiableClass(cls) then renderingObstacle(cls, ctor, named).foreach(why => blockers += "nested @" + cls.fullName + ": " + why)
    AnnotationValue.Nested(com.anjunar.scalaee.reflection.AnnotationData(com.anjunar.scalaee.reflection.SymbolId(id(cls)), named.map(_._1), named.map(_._2)))

  /** A reference to an enum case or a stable object (8.6): `EnumCase(enum class, case)` for a case of a Scala 3 enum or
    * a constant of a Java enum; `EnumCase(object, its name)` for an object, whose `SymbolId` ends in `.`
    * (docs/phase2/report.md). An object or enum that generated code cannot name blocks the typed instance.
    */
  private def enumOrObject(t: Term): Option[AnnotationValue] = t match
    case _: Ident | _: Select =>
      val s = t.symbol
      if s.isNoSymbol || !s.isTerm then None
      else if s.flags.is(Flags.Module) then
        val cls = s.moduleClass
        if !(isPublic(cls) && staticallyNested(cls)) then blockers += "object " + s.fullName + " cannot be referenced from generated code"
        Some(AnnotationValue.EnumCase(com.anjunar.scalaee.reflection.SymbolId(id(s)), s.name))
      else if s.flags.is(Flags.Enum) && !s.isDefDef && !s.isClassDef then
        val companion = s.owner
        val enumClass = if companion.flags.is(Flags.Module) && !companion.companionClass.isNoSymbol then companion.companionClass else t.tpe.widen.typeSymbol
        if !(isPublic(enumClass) && (enumClass.flags.is(Flags.JavaDefined) || staticallyNested(enumClass))) then
          blockers += "enum " + enumClass.fullName + " cannot be referenced from generated code"
        Some(AnnotationValue.EnumCase(com.anjunar.scalaee.reflection.SymbolId(id(enumClass)), s.name))
      else None
    case _ => None

  private def constant(c: Constant, t: Term): AnnotationValue = c match
    case ClassOfConstant(tpe) => AnnotationValue.ClassRef(toType(tpe))
    case _ =>
      c.value match
        case v: Boolean => AnnotationValue.Bool(v)
        case v: Byte    => AnnotationValue.Integral(v.toLong, IntegralWidth.Byte)
        case v: Short   => AnnotationValue.Integral(v.toLong, IntegralWidth.Short)
        case v: Char    => AnnotationValue.Integral(v.toLong, IntegralWidth.Char)
        case v: Int     => AnnotationValue.Integral(v.toLong, IntegralWidth.Int)
        case v: Long    => AnnotationValue.Integral(v, IntegralWidth.Long)
        case v: Float   => AnnotationValue.Floating(v.toDouble, true)
        case v: Double  => AnnotationValue.Floating(v, false)
        case v: String  => AnnotationValue.Str(v)
        case _          => AnnotationValue.Unevaluated(t.show)

  /** `path:line:column` of an annotation tree, where it has a position in a source file. */
  private def termPosition(t: Term): Option[String] =
    try
      val p = t.pos
      if p.sourceFile.path.isEmpty then None else Some(p.sourceFile.path.replace('\\', '/') + ":" + (p.startLine + 1) + ":" + (p.startColumn + 1))
    catch case _: Throwable => None

  // ---- Defaults of annotation classes (8.1, 8.3; phase 2 milestone 2) ----

  /** A constructor's clauses of annotation class `cls` with each default as a value, where the default getter's
    * body is available (a class of this run) and in the supported subset (8.6).
    */
  private def withDefaultValues(cls: Symbol, clauses: List[ParameterClause]): List[ParameterClause] =
    val module = cls.companionModule
    if module.isNoSymbol then clauses
    else
      var flat = 0
      clauses.map { c =>
        c.copy(parameters = c.parameters.map { p =>
          flat += 1
          if !p.hasDefault then p
          else
            val getter = module.moduleClass.declaredMethod("$lessinit$greater$default$" + flat).headOption
            val body = getter.flatMap(g => try g.tree match
              case d: DefDef => d.rhs
              case _         => None
            catch case _: Throwable => None)
            val saved = blockers.toList
            val v     = body.map(value(_, Map.empty))
            blockers.clear(); blockers ++= saved
            v match
              case Some(x) if unevaluatedIn(x).isEmpty => p.copy(defaultValue = Some(x))
              case _                                   => p
        })
      }

  // ---- @reflect annotation classes (8.2; phase 2 milestone 3) ----

  /** R115: an annotation class marked `@reflect` must extend `StaticAnnotation` and declare every parameter of its
    * primary constructor as a public `val`. Since the merge with phase 3 the rule applies to annotation classes only
    * (classes that extend `scala.annotation.Annotation`): on any other class `@reflect` is a discovery root of
    * `reflectionScope := Annotated` (9.1), not a mistake.
    */
  private def checkReflect(cd: ClassDef, tasty: String): Unit =
    val cls = cd.symbol
    if isReflect(cls) && isAnnotationClass(cls) then
      if !cls.typeRef.baseClasses.exists(_.fullName == "scala.annotation.StaticAnnotation") then
        report(Diagnostic.ReflectAnnotationClass, "error", cls, tasty,
          "annotation class " + cls.fullName + " is marked @reflect but does not extend scala.annotation.StaticAnnotation (8.2)")
      cd.constructor.termParamss.flatMap(_.params).foreach { p =>
        val accessor = cls.fieldMember(p.name)
        val isVal    = !accessor.isNoSymbol && accessor.flags.is(Flags.ParamAccessor) && isPublic(accessor) && !accessor.flags.is(Flags.Mutable)
        if !isVal then
          report(Diagnostic.ReflectAnnotationClass, "error", p.symbol, tasty,
            "parameter " + p.name + " of annotation class " + cls.fullName + ", which is marked @reflect, is not a public val (8.2)")
      }

  // ---------------------------------------------------------------------------------------------------------------
  // Diagnostics

  private def position(s: Symbol, tasty: String): String =
    s.pos match
      case Some(p) => p.sourceFile.path.replace('\\', '/') + ":" + (p.startLine + 1) + ":" + (p.startColumn + 1)
      case None    => tasty

  private def report(code: String, severity: String, s: Symbol, tasty: String, message: String): Unit =
    if !silent then out.diagnostics += Diagnostic(code, severity, position(s, tasty), message)

  // ---------------------------------------------------------------------------------------------------------------
  // Discovery scope (phase 3; 9.1, 12.2: reflectionScope, reflectionInclude, reflectionExclude; @reflect, @unreflected)
  // ReflectClass is defined with the annotation arguments above (phase 2).

  private val UnreflectedClass = "com.anjunar.scalaee.reflection.annotation.unreflected"

  private def carries(s: Symbol, annotationClass: String): Boolean =
    s.annotations.exists(_.tpe.typeSymbol.fullName == annotationClass)

  /** The classes the selection describes, in the order found. Include and exclude globs and `@unreflected` admit
    * classes. With the `Annotated` scope (9.1; CDI RR-5, a root-driven discovery that follows CDI's) the roots are the
    * admitted classes
    *
    *  1. that carry an annotation whose class reaches `@reflect` ([[reachesReflect]]: it carries `@reflect`, or an
    *     annotation whose class does, through a chain of meta-annotations of any length), written on them or inherited
    *     from a base class or trait (8.7, without `@notInherited` ones);
    *  1. that carry `@reflect`, or inherit it from a base class or trait of any module (`@reflect` is not
    *     `@notInherited`: the subtypes of a framework's `@reflect trait Extension` are roots);
    *  1. that are annotation classes (they extend `scala.annotation.Annotation`) and carry a meta-annotation: a Scala
    *     annotation that is not the compiler's own ([[Selection.ignoredMetaAnnotation]]), such as a framework's
    *     `@Qualifier` or `@Stereotype` that carries no `@reflect`.
    *
    * Since 1.1.0 (rule 5, [[memberRoot]]; rule 4 is the shapes below) the roots also include the admitted classes that
    * have a member (a constructor parameter, a `val`, `var` or `def`, a method parameter, or a type within their
    * declared types) carrying an annotation whose class reaches `@reflect`, as Bean Validation's property constraints
    * do.
    *
    * To them come, transitively, the admitted classes of the module that the public members' signatures of a selected
    * class name ([[signatureClasses]]), and the admitted classes and traits that make up the proxy shapes a selected
    * class requests ([[shapeClasses]]), so that the shape logic of [[proxies]], which runs after the selection, finds
    * them described. An enum brings its cases with parameters. The module's Java classes (phase 2) are admitted by the
    * globs; they carry no Scala annotations (ADR-022), so in the `Annotated` scope they come in only when a signature
    * or a shape reaches them. The classes left out are reported once, as R122.
    */
  private def select(found: List[Found], java: List[FoundJava]): (List[Found], List[FoundJava]) =
    val sel = out.selection
    if sel.isDefault && !found.exists(f => carries(f.cd.symbol, UnreflectedClass)) then (found, java)
    else
      val admitted     = found.filter(f => sel.admits(fullNameOf(f.cd.symbol)) && !carries(f.cd.symbol, UnreflectedClass))
      val admittedJava = java.filter(j => sel.admits(fullNameOf(j.cls)))
      val (chosen, chosenJava) =
        if !sel.annotated then (admitted, admittedJava)
        else
          val allowed  = admitted.map(_.cd.symbol).toSet ++ admittedJava.map(_.cls)
          val selected = mutable.LinkedHashSet.empty[Symbol]
          val queue    = mutable.Queue.empty[Symbol]
          def add(s: Symbol): Unit =
            if allowed(s) && !selected(s) then
              selected += s
              queue += s
          admitted.map(_.cd.symbol).filter(s => try isRoot(s) catch { case e: VirtualMachineError => throw e; case _: Throwable => false }).foreach(add)
          while queue.nonEmpty do
            val s = queue.dequeue()
            signatureClasses(s).foreach(add)
            shapeClasses(s).foreach(add)
          val scala = admitted.filter { f =>
            val s = f.cd.symbol
            selected(s) || (isEnumCaseClass(s) && selected(s.owner.companionClass))
          }
          (scala, admittedJava.filter(j => selected(j.cls)))
      val left = found.filterNot(chosen.contains).map(f => (fullNameOf(f.cd.symbol), f.tasty)) ++
        java.filterNot(chosenJava.contains).map(j => (fullNameOf(j.cls), j.classFile))
      if left.nonEmpty then
        val names = left.map(_._1)
        out.diagnostics += Diagnostic(
          Diagnostic.OutOfScope, "info", left.head._2,
          left.size.toString + " classes are outside the selection and not described (" +
            (if sel.annotated then "reflectionScope Annotated, " else "") + "reflectionInclude, reflectionExclude, @unreflected): " +
            names.take(20).mkString(", ") + (if names.size > 20 then ", ..." else "")
        )
      (chosen, chosenJava)

  /** Whether class `s` is a root of the `Annotated` scope (rules 1 to 3 and 5 of [[select]]). */
  private def isRoot(s: Symbol): Boolean =
    carries(s, ReflectClass) ||
      This(s).tpe.baseClasses.exists { b =>
        b.annotations.exists { a =>
          val ac = a.tpe.typeSymbol
          (b == s || !isNotInherited(ac)) && (ac.fullName == ReflectClass || reachesReflect(ac))
        }
      } ||
      (isAnnotationClass(s) && s.annotations.exists { a =>
        val ac = a.tpe.typeSymbol
        !ac.flags.is(Flags.JavaDefined) && !Selection.ignoredMetaAnnotation(ac.fullName)
      }) ||
      memberRoot(s)

  /** Rule 5 of [[select]] (1.1.0, Scala EE Validation's RR-V1; docs/v1-1/report.md): whether a member of class `s`
    * carries an annotation whose class reaches `@reflect` ([[reachesReflect]]), as Bean Validation's property constraints
    * do (`case class Person(@NotBlank name: String)`). Counted are
    *
    *  - the parameters of the class's constructors;
    *  - its `val`, `var` and `def` members, of any visibility, and the parameters of its methods;
    *  - annotations on a type within the declared type of either, at any depth: a parameter or result type, a type
    *    argument (`List[String @NotBlank]`, Jakarta's container element constraints);
    *
    * and, as for the annotations of the class (rule 1, 8.7), the non-private members of its base classes and traits and
    * the `val` and `var` parameters of their primary constructors, where an annotation class that carries `@notInherited`
    * counts only on the class's own members. A member that carries `@unreflected` does not count, nor do synthetic
    * members (`copy`, `apply`), Java-defined classes (their Scala annotations are the class-file reader's, ADR-022) and
    * the base classes of the standard library, whose annotation classes cannot reach `@reflect`. A member whose
    * annotations or type cannot be read is skipped.
    */
  private def memberRoot(s: Symbol): Boolean =
    val self = This(s).tpe
    !s.flags.is(Flags.JavaDefined) &&
      self.baseClasses.exists { b =>
        val own = b == s
        def counts(ac: Symbol): Boolean =
          (own || !isNotInherited(ac)) && (ac.fullName == ReflectClass || reachesReflect(ac))
        def annotated(m: Symbol): Boolean = m.annotations.exists(a => counts(a.tpe.typeSymbol))
        // `typed`: the member whose type, as seen from `s`, is read (a base class's `val` parameter is read through its field).
        def member(m: Symbol, parameters: List[Symbol], typed: Symbol): Boolean =
          try
            !carries(m, UnreflectedClass) &&
              (annotated(m) || parameters.exists(annotated) || typeCarries(self.memberType(typed), counts, 0))
          catch
            case e: VirtualMachineError => throw e
            case _: Throwable           => false
        val name = b.fullName
        if b.flags.is(Flags.JavaDefined) || name == "scala.Any" || name == "scala.AnyRef" || name == "scala.Matchable" ||
          name.startsWith("scala.") && !own
        then false
        else
          val declarations =
            try b.declarations
            catch
              case e: VirtualMachineError => throw e
              case _: Throwable           => Nil
          declarations.exists { m =>
            if !m.isTerm || m.flags.is(Flags.Module) || m.flags.is(Flags.Synthetic) || m.flags.is(Flags.Artifact) then false
            else if m.isClassConstructor then
              // Constructors are not inherited; a base class's `val` and `var` parameters are, as its properties.
              val params = m.paramSymss.flatten.filter(_.isTerm)
              if own then member(m, params, m)
              else if m != b.primaryConstructor then false
              else
                params.exists { p =>
                  val field = b.fieldMember(p.name)
                  !field.isNoSymbol && field.flags.is(Flags.ParamAccessor) && !field.flags.is(Flags.Private) &&
                    member(p, Nil, field)
                }
            else if !own && m.flags.is(Flags.Private) then false
            else if m.flags.is(Flags.ParamAccessor) then member(m, Nil, m)
            else member(m, if m.isDefDef then m.paramSymss.flatten.filter(_.isTerm) else Nil, m)
          }
      }

  /** Whether an annotation on a type within `t` ([[memberRoot]]) counts: method and poly types (parameters and result),
    * by-name types, type arguments, unions, intersections, wildcard bounds; at most 40 levels deep. Compiler-internal and
    * capture-checking annotations (whose `annotation` accessor fails) are looked through.
    */
  private def typeCarries(t: TypeRepr, counts: Symbol => Boolean, depth: Int): Boolean =
    depth < 40 && (t match
      case at: AnnotatedType =>
        val viaAnnotation =
          try counts(at.annotation.tpe.typeSymbol)
          catch
            case e: VirtualMachineError => throw e
            case _: Throwable           => false
        viaAnnotation || typeCarries(at.underlying, counts, depth + 1)
      case MethodType(_, params, res) => params.exists(typeCarries(_, counts, depth + 1)) || typeCarries(res, counts, depth + 1)
      case PolyType(_, _, res)        => typeCarries(res, counts, depth + 1)
      case ByNameType(u)              => typeCarries(u, counts, depth + 1)
      case AppliedType(_, args)       => args.exists(typeCarries(_, counts, depth + 1))
      case AndType(a, b)              => typeCarries(a, counts, depth + 1) || typeCarries(b, counts, depth + 1)
      case OrType(a, b)               => typeCarries(a, counts, depth + 1) || typeCarries(b, counts, depth + 1)
      case TypeBounds(lo, hi)         => typeCarries(lo, counts, depth + 1) || typeCarries(hi, counts, depth + 1)
      case _                          => false)

  /** The longest chain of meta-annotations [[reachesReflect]] follows: `@reflect` on the annotation class itself is a
    * chain of one.
    */
  private val MetaAnnotationDepth = 16

  /** Whether annotation class `a` reaches `@reflect` (rule 1 of [[select]]): `a` carries `@reflect`, or an annotation
    * whose class carries `@reflect`, or one whose class carries such an annotation, and so on: annotation class A1
    * carries A2, whose class carries A3, ..., whose class carries `@reflect`. Breadth first, each class visited once (a
    * cycle of meta-annotations ends), chains of at most [[MetaAnnotationDepth]] links; the compiler's internal
    * annotations and Java annotations, which carry no Scala annotation of a framework, are not followed. Cached per
    * annotation class.
    */
  private val reachesReflectCache = mutable.HashMap.empty[Symbol, Boolean]
  private def reachesReflect(a: Symbol): Boolean =
    def metaClasses(c: Symbol): List[Symbol] =
      try c.annotations.map(_.tpe.typeSymbol).filter(m => !isInternalAnnotation(m) && !m.flags.is(Flags.JavaDefined))
      catch
        case e: VirtualMachineError => throw e
        case _: Throwable           => Nil
    reachesReflectCache.getOrElseUpdate(a, {
      val visited = mutable.HashSet(a)
      var level   = List(a)
      var links   = 0
      var found   = false
      while !found && level.nonEmpty do
        found = level.exists(c => metaClasses(c).exists(_.fullName == ReflectClass))
        links += 1
        level = if found || links >= MetaAnnotationDepth then Nil else level.flatMap(metaClasses).filter(visited.add)
      found
    })

  /** The classes and traits that make up the proxy shapes class `c` requests (rule 4 of [[select]]), with the logic of
    * [[proxies]]: for a request of the class ([[requestsOf]]: `@proxied` or an annotation that carries it, on the class or
    * its members, written or inherited) the class itself, and for a request of a member's result type (`@proxiedResult`)
    * or a parameter's type (`@proxiedParameter`) the classes and traits of that type (both parts of an intersection);
    * each with all its base classes and traits, of which [[select]] keeps the module's admitted ones. The minimal set of
    * proxyable traits that [[minimalSet]] takes the shape from depends on which traits are described, so all of them
    * are; a class proxy's members come from the class and its ancestors. Annotation and Java classes request nothing.
    */
  private def shapeClasses(c: Symbol): List[Symbol] =
    def safely(f: => List[Symbol]): List[Symbol] =
      try f
      catch
        case e: VirtualMachineError => throw e
        case _: Throwable           => Nil
    if c.flags.is(Flags.JavaDefined) || isAnnotationClass(c) then Nil
    else
      val own   = safely(if requestsOf(c).nonEmpty then List(c) else Nil)
      val typed = safely(requestedTypes(c).flatMap(classesOfType))
      (own ++ typed).distinct.flatMap(s => safely(This(s).tpe.baseClasses))

  /** Aconcrete type argument supplied for a type parameter that carries `@proxied` or `@proxiedResult` (or an annotation
    * reaching either): `(argumentType, typeParameterSymbol, optional)`. Abstract type parameters of generic library
    * helpers (`def scoped[A]: ScopedBean[A]`) are skipped until instantiated at a concrete definition site.
    */
  private def concreteTypeTarget(t: TypeRepr): Boolean = t.dealias match
    case AndType(a, b) => concreteTypeTarget(a) && concreteTypeTarget(b)
    case _: ParamRef   => false
    case other =>
      val s = other.typeSymbol
      s.isClassDef && !s.isTypeParam && !s.isAbstractType

  private def typeArgumentRequests(t: TypeRepr, depth: Int = 0): List[(TypeRepr, Symbol, Boolean)] =
    if depth >= 40 then Nil
    else
      t.dealias match
        case AppliedType(tycon, args) =>
          val owner = tycon.typeSymbol
          val own =
            if owner.isClassDef && !owner.flags.is(Flags.JavaDefined) then
              val declaredTps = owner.declaredTypes.filter(_.isTypeParam)
              val ctorTps =
                if owner.primaryConstructor.exists then
                  owner.primaryConstructor.paramSymss.headOption.toList.flatten.filter(_.isTypeParam)
                else Nil
              declaredTps.zip(args).zipWithIndex.flatMap { case ((tp, arg), idx) =>
                if !concreteTypeTarget(arg) then Nil
                else
                  val anns = tp.annotations ++ ctorTps.lift(idx).toList.flatMap(_.annotations)
                  val routes = anns.flatMap { term =>
                    val a = term.tpe.typeSymbol
                    if a.fullName == ProxiedClass || a.fullName == ProxiedResultClass then
                      List(requestArguments(term).getOrElse("optional", false))
                    else if requesting(a) then List(optionalRequest(a))
                    else if requestingResult(a) then List(optionalVia(ProxiedResultClass, a))
                    else Nil
                  }
                  if routes.nonEmpty then List((arg, tp, routes.forall(identity))) else Nil
              }
            else Nil
          own ++ args.flatMap(typeArgumentRequests(_, depth + 1))
        case AndType(a, b)       => typeArgumentRequests(a, depth + 1) ++ typeArgumentRequests(b, depth + 1)
        case OrType(a, b)        => typeArgumentRequests(a, depth + 1) ++ typeArgumentRequests(b, depth + 1)
        case AnnotatedType(u, _) => typeArgumentRequests(u, depth + 1)
        case ByNameType(u)       => typeArgumentRequests(u, depth + 1)
        case MethodType(_, ps, r) => ps.flatMap(typeArgumentRequests(_, depth + 1)) ++ typeArgumentRequests(r, depth + 1)
        case PolyType(_, _, r)   => typeArgumentRequests(r, depth + 1)
        case _                   => Nil

  /** Type-parameter proxy requests from `c`'s applied base types and its own members' signatures. */
  private def classTypeArgumentRequests(c: Symbol): List[(TypeRepr, Symbol, Symbol, Boolean)] =
    val self = This(c).tpe
    val fromBases = self.baseClasses.drop(1).flatMap { base =>
      try typeArgumentRequests(self.baseType(base)).map { case (arg, tp, opt) => (arg, tp, c, opt) }
      catch
        case e: VirtualMachineError => throw e
        case _: Throwable           => Nil
    }
    val fromMembers = c.declarations.flatMap { m =>
      if !m.isTerm || m.flags.is(Flags.Module) || m.isClassConstructor then Nil
      else
        try
          val (params, res) = signatureTypes(m)
          val all = (if m.isDefDef then params else Nil) :+ res
          all.flatMap(typeArgumentRequests(_)).map { case (arg, tp, opt) => (arg, tp, m, opt) }
        catch
          case e: VirtualMachineError => throw e
          case _: Throwable           => Nil
    }
    (fromBases ++ fromMembers).distinctBy { case (arg, tp, on, _) => (arg.dealias.show, tp, on) }

  /** The result types and parameter types that the members of class `c` request the proxy shapes of, as [[typeRequests]]
    * reads them, together with type arguments supplied for `@proxied` type parameters.
    */
  private def requestedTypes(c: Symbol): List[TypeRepr] =
    val direct = c.declarations.flatMap { m =>
      if !m.isTerm || m.flags.is(Flags.Module) then Nil
      else
        val result =
          if !m.isClassConstructor && m.annotations.exists(t => requestingResult(t.tpe.typeSymbol)) then List(signatureTypes(m)._2)
          else Nil
        val parameters =
          if !m.isDefDef then Nil
          else
            val params   = m.paramSymss.flatten.filter(_.isTerm)
            val requests = params.map(_.annotations.exists(t => requestingParameter(t.tpe.typeSymbol)))
            if !requests.contains(true) then Nil
            else
              val types = signatureTypes(m)._1
              if params.size != types.size then Nil else types.zip(requests).collect { case (t, true) => t }
        result ++ parameters
    }
    direct ++ classTypeArgumentRequests(c).map(_._1)

  /** The classes and traits a requested type stands for, as [[shapeOfType]] reads it: its class, or those of the parts
    * of an intersection; none for a type parameter or abstract type.
    */
  private def classesOfType(t: TypeRepr): List[Symbol] =
    t.dealias match
      case AndType(a, b) => classesOfType(a) ++ classesOfType(b)
      case _: ParamRef   => Nil
      case other =>
        val s = other.typeSymbol
        if s.isClassDef then List(s) else Nil

  /** The classes named in the signatures of the public constructors, properties and methods `cls` declares, and
    * the type arguments of its applied base types. Definitions such as `object TaskRules extends Rules[Task]`
    * name their model in a parent type without declaring any member that mentions it.
    */
  private def signatureClasses(cls: Symbol): Set[Symbol] =
    val acc  = mutable.LinkedHashSet.empty[Symbol]
    val self = This(cls).tpe
    def visit(t: TypeRepr, depth: Int): Unit =
      if depth < 40 then
        t match
          case MethodType(_, params, res) => params.foreach(visit(_, depth + 1)); visit(res, depth + 1)
          case PolyType(_, bounds, res)   => bounds.foreach(visit(_, depth + 1)); visit(res, depth + 1)
          case ByNameType(u)              => visit(u, depth + 1)
          case AppliedType(c, args)       => visit(c, depth + 1); args.foreach(visit(_, depth + 1))
          case AnnotatedType(u, _)        => visit(u, depth + 1)
          case AndType(l, r)              => visit(l, depth + 1); visit(r, depth + 1)
          case OrType(l, r)               => visit(l, depth + 1); visit(r, depth + 1)
          case TypeBounds(lo, hi)         => visit(lo, depth + 1); visit(hi, depth + 1)
          case Refinement(parent, _, info) => visit(parent, depth + 1); visit(info, depth + 1)
          case tr: TypeRef =>
            val s = tr.typeSymbol
            if s.isClassDef then acc += s
            else if s.isAliasType then visit(tr.dealias, depth + 1)
          case tr: TermRef =>
            val m = tr.termSymbol
            if !m.isNoSymbol && m.flags.is(Flags.Module) then acc += m.moduleClass
          case _ => ()
    val members = (cls.declaredMethods ++ cls.declaredFields).filter(isPublic)
    members.foreach { m =>
      try visit(self.memberType(m), 0)
      catch
        case e: VirtualMachineError => throw e
        case _: Throwable           => ()
    }
    self.baseClasses.drop(1).foreach { base =>
      try
        self.baseType(base) match
          case AppliedType(_, args) => args.foreach(visit(_, 0))
          case _                    => ()
      catch
        case e: VirtualMachineError => throw e
        case _: Throwable           => ()
    }
    acc.toSet

  // ---------------------------------------------------------------------------------------------------------------
  // Build manifest: hashes of copied annotations (phase 3; Q-24, R23, 8.7)

  /** While hashing an ancestor's annotations nothing is reported: the hash reads them, it describes nothing. */
  private var silent = false

  /** The ancestors without descriptor whose annotations [[copiesOf]] copied into a class of this module. */
  private val copiedFrom = mutable.LinkedHashSet.empty[Symbol]

  /** The class that declares `s`: `s` itself for a class, the owner for a member, the owner's owner for a parameter. */
  private def enclosingClass(s: Symbol): Symbol =
    var c = s
    while !c.isNoSymbol && !c.isClassDef do c = c.owner
    c

  /** A canonical text of every inheritable annotation of `cls` (8.7): those of the class, of its declared members and of
    * their parameters by position, as [[copiesOf]] would copy them, without `@notInherited` ones. It depends on the class
    * alone, not on the classes that inherit from it, so that a downstream generator computes the same text from the same
    * TASTy and a different one from another version of the class.
    */
  private def inheritableAnnotationText(cls: Symbol): String =
    // Hashing describes nothing: `annotation()` records what the class being described uses (phase 2: currentUses,
    // currentVarargs, blockers) and may report; all of it is put back as it was afterwards.
    val previous    = silent
    val uses        = currentUses.toList
    val varargs     = currentVarargs.toList
    val block       = blockers.toList
    val diagnostics = out.diagnostics.size
    silent = true
    try
      def render(a: AnnotationSpec): String =
        a.annotationType + a.names.zip(a.values).map((n, v) => n + "=" + v).mkString("(", ",", ")")
      def of(s: Symbol): List[String] =
        sourceOrdered(List(s)).collect { case t if !isNotInherited(t.tpe.typeSymbol) => render(annotation(t, t.tpe.typeSymbol, cls, "")) }
      val members = (cls.declaredMethods ++ cls.declaredFields).filter(m => isPublic(m) || m.flags.is(Flags.Protected)).sortBy(id)
      val lines = of(cls).map("c " + _) ++ members.flatMap { m =>
        of(m).map(a => "m " + id(m) + " " + a) ++
          termParamss(m).zipWithIndex.flatMap((clause, ci) => clause.zipWithIndex.flatMap((p, pi) => of(p).map(a => "p " + id(m) + " " + ci + " " + pi + " " + a)))
      }
      lines.mkString("", "\n", "\n")
    finally
      silent = previous
      currentUses.clear(); currentUses ++= uses
      currentVarargs.clear(); currentVarargs ++= varargs
      blockers.clear(); blockers ++= block
      if out.diagnostics.size > diagnostics then out.diagnostics.remove(diagnostics, out.diagnostics.size - diagnostics)

  private def annotationHash(cls: Symbol): String =
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(inheritableAnnotationText(cls).getBytes(java.nio.charset.StandardCharsets.UTF_8))
    digest.take(8).map(b => f"${b & 0xff}%02x").mkString

  /** Records the hash of every ancestor this module copied annotations from (Q-24). */
  def recordAncestorHashes(): Unit =
    copiedFrom.foreach { c =>
      try out.ancestorHashes(c.fullName) = annotationHash(c)
      catch
        case e: VirtualMachineError => throw e
        case e: Throwable           => out.diagnostics += Diagnostic(Diagnostic.ManifestHash, "warning", c.fullName, "the hash of the annotations of " + c.fullName + " could not be computed: " + describeError(e))
    }

  /** Q-24, R23: an upstream module copied the annotations of an ancestor without descriptor; if the ancestor on this
    * module's classpath has other inheritable annotations than the version the upstream module was generated against
    * (dependency eviction, or a build that skipped that module's generator), its copies are stale: warn, naming both.
    */
  def compareManifestHashes(): Unit =
    lookup.read.problems.foreach(p => out.diagnostics += p.diagnostic)
    for
      found      <- lookup.read.manifests
      (name, up) <- found.manifest.annotationHashes
    do
      val cls =
        try Some(Symbol.requiredClass(name)).filter(s => !s.isNoSymbol)
        catch
          case e: VirtualMachineError => throw e
          case _: Throwable           => None
      cls.foreach { c =>
        val here =
          try Some(annotationHash(c))
          catch
            case e: VirtualMachineError => throw e
            case _: Throwable           => None
        here.filter(_ != up).foreach { h =>
          out.diagnostics += Diagnostic(
            Diagnostic.ManifestHash, "warning", found.source,
            "module " + found.manifest.moduleId + " copied the annotations of " + name + " (8.7) from another version of it than the one on this classpath " +
              "(annotation hash " + up + " there, " + h + " here): its descriptors carry the annotations of that version. " +
              "Rebuild " + found.manifest.moduleId + " against this version of " + name + ", or align the versions (R23)."
          )
        }
      }

  // ---------------------------------------------------------------------------------------------------------------
  // Proxies (phase 5 and generated proxies; architecture document 11.3, 11.4, 11.5; docs/proxies/generated-proxies.md)

  private val ProxiedClass          = "com.anjunar.scalaee.reflection.annotation.proxied"
  private val ProxiedResultClass    = "com.anjunar.scalaee.reflection.annotation.proxiedResult"
  private val ProxiedParameterClass = "com.anjunar.scalaee.reflection.annotation.proxiedParameter"
  private val ProxiedConstructorClass = "com.anjunar.scalaee.reflection.annotation.proxiedConstructor"

  /** The symbols of the classes this run describes, by `SymbolId` (set by [[describeAll]]). */
  private val symbolsById = mutable.HashMap.empty[String, Symbol]

  /** An erased JVM type: its descriptor and, for a class type, the class. */
  private final case class Erased(descriptor: String, cls: Option[Symbol])

  /** The JVM method of a member: its key of 11.3 (name and parameter descriptors), by which the members of a proxy class
    * that the JVM cannot tell apart are grouped into one override, the full descriptor (with the return type), and the
    * erased return type.
    */
  private final case class KeyOf(key: String, descriptor: String, ret: Erased)

  private val ObjectErased = Erased("Ljava/lang/Object;", None)

  private val SigPrimitives = Map(
    "scala.Boolean" -> "Z", "scala.Byte" -> "B", "scala.Char" -> "C", "scala.Short" -> "S", "scala.Int" -> "I",
    "scala.Long" -> "J", "scala.Float" -> "F", "scala.Double" -> "D", "scala.Unit" -> "V"
  )

  private def primitiveDescriptor(s: Symbol): Option[String] =
    if s == defn.BooleanClass then Some("Z")
    else if s == defn.ByteClass then Some("B")
    else if s == defn.CharClass then Some("C")
    else if s == defn.ShortClass then Some("S")
    else if s == defn.IntClass then Some("I")
    else if s == defn.LongClass then Some("J")
    else if s == defn.FloatClass then Some("F")
    else if s == defn.DoubleClass then Some("D")
    else if s == defn.UnitClass then Some("V")
    else None

  /** The internal JVM name of a class (`com/acme/Outer$Inner`), from the owner chain (11.3: neither splitting a
    * signature name nor `Symbol.classSymbol` gives it for a class nested in an object).
    */
  private def internalName(s: Symbol): String =
    val o = s.owner
    if o.isPackageDef then
      val pkg = o.fullName
      (if pkg == "<empty>" || pkg == "<root>" then "" else pkg.replace('.', '/') + "/") + s.name
    else
      val outer = internalName(o)
      outer + (if outer.endsWith("$") then "" else "$") + s.name

  /** Resolves a class name of `Symbol.signature` (`com.acme.Outer$.Inner`): the longest package prefix whose remainder
    * resolves through type members, a segment `X$` being the class of module `X` (AP0-P, docs/ap0/proxy-poc.md 4.2).
    */
  private def resolveSignatureClass(name: String): Symbol =
    val segs = name.split('.').toList
    def classes(owner: Symbol, rest: List[String]): Option[Symbol] = rest match
      case Nil => Some(owner)
      case s :: tail =>
        val m =
          if s.endsWith("$") then
            val module = owner.fieldMember(s.dropRight(1))
            if module.exists then module.moduleClass else Symbol.noSymbol
          else owner.typeMember(s)
        if m.exists && m.isClassDef then classes(m, tail) else None
    def pkg(k: Int): Symbol =
      if k == 0 then defn.RootPackage
      else
        try Symbol.requiredPackage(segs.take(k).mkString("."))
        catch
          case e: VirtualMachineError => throw e
          case _: Throwable           => Symbol.noSymbol
    (segs.length - 1 to 0 by -1).iterator
      .flatMap(k => if pkg(k).exists then classes(pkg(k), segs.drop(k)) else None)
      .nextOption()
      .getOrElse(throw new IllegalStateException("the signature class " + name + " cannot be resolved"))

  private def classErased(s: Symbol): Erased = Erased("L" + internalName(s) + ";", Some(s))

  /** The erasure of a class name of `Symbol.signature` (`scala.Int`, `java.lang.String`, `scala.Double[]`). */
  private def erasedOfSignature(name: String): Erased =
    if name.endsWith("[]") then Erased("[" + erasedOfSignature(name.dropRight(2)).descriptor, None)
    else
      SigPrimitives.get(name) match
        case Some(d) => Erased(d, None)
        case None =>
          if name == "scala.Nothing" then Erased("Lscala/runtime/Nothing$;", None)
          else if name == "scala.Null" then Erased("Lscala/runtime/Null$;", None)
          else classErased(resolveSignatureClass(name))

  private def isValueClassSymbol(s: Symbol): Boolean =
    s.isClassDef && primitiveDescriptor(s).isEmpty && s != defn.AnyValClass && s.typeRef.baseClasses.contains(defn.AnyValClass)

  /** The type of the underlying value of a value class: its primary constructor's parameter. */
  private def underlyingOf(v: Symbol): TypeRepr =
    def first(t: TypeRepr): TypeRepr = t match
      case pt: PolyType                             => first(pt.resType)
      case mt: MethodType if mt.paramTypes.nonEmpty => mt.paramTypes.head
      case _                                        => defn.AnyClass.typeRef
    first(This(v).tpe.memberType(v.primaryConstructor))

  /** An array whose (nested) element type is a value class: `Symbol.signature` reports the underlying type there, the
    * back end the value class (docs/ap0r/prestudy.md 8, item 1; 11.3), so the key comes from this generator's erasure.
    */
  private def arrayOfValueClass(t: TypeRepr): Boolean = t.dealias match
    case AppliedType(tc, List(e)) if tc.typeSymbol == defn.ArrayClass => isValueClassSymbol(e.dealias.typeSymbol) || arrayOfValueClass(e)
    case _                                                            => false

  /** The upper bound of an abstract type or type parameter, `Any` where it is not known. */
  private def upperBound(t: TypeRepr): TypeRepr = t match
    case pr: ParamRef =>
      pr.binder match
        case pt: PolyType => pt.paramBounds(pr.paramNum).hi
        case _            => defn.AnyClass.typeRef
    case _ =>
      t.typeSymbol.tree match
        case td: TypeDef =>
          td.rhs match
            case b: TypeBoundsTree =>
              b.tpe.hi
            case _ => defn.AnyClass.typeRef
        case _ => defn.AnyClass.typeRef

  private def isObjectLike(t: TypeRepr): Boolean =
    val s = t.dealias.typeSymbol
    s == defn.AnyClass || s == defn.AnyValClass || s == defn.MatchableClass

  /** This generator's erasure of a type (11.3): used for parameters whose type is an array of a value class and for
    * results that `Symbol.signature` does not report (parameterless members, docs/ap0r/prestudy.md 8, item 5). Unions
    * erase to `Object`, intersections to their first part: an approximation that only the return-type check of 11.4
    * would see; the JVM test against `Class.getMethods()` covers the fixture corpus.
    */
  private def erasedOf(t0: TypeRepr, depth: Int = 0): Erased =
    if depth > 20 then ObjectErased
    else
      val t = t0.dealias
      t match
        case ByNameType(_) => classErased(defn.FunctionClass(0))
        case AppliedType(tc, List(e)) if tc.typeSymbol == defn.ArrayClass =>
          val elem = e.dealias
          if elem.typeSymbol.isClassDef then Erased("[" + arrayElement(elem, depth + 1).descriptor, None)
          else
            // An array of a type parameter: `Object` if the bound admits primitives, else an array of the erased bound.
            val bound = upperBound(elem)
            if isObjectLike(bound) then ObjectErased else Erased("[" + erasedOf(bound, depth + 1).descriptor, None)
        case AndType(a, _) => erasedOf(a, depth + 1)
        case OrType(_, _)  => ObjectErased
        case _ =>
          val s = t.typeSymbol
          primitiveDescriptor(s) match
            case Some(d) => Erased(d, None)
            case None =>
              if s == defn.NothingClass then Erased("Lscala/runtime/Nothing$;", None)
              else if s == defn.NullClass then Erased("Lscala/runtime/Null$;", None)
              else if isObjectLike(t) then ObjectErased
              else if s.isClassDef then (if isValueClassSymbol(s) then erasedOf(underlyingOf(s), depth + 1) else classErased(s))
              else if s.flags.is(Flags.Opaque) then
                s.tree match
                  case td: TypeDef =>
                    td.rhs match
                      case tt: TypeTree => erasedOf(tt.tpe, depth + 1)
                      case _            => ObjectErased
                  case _ => ObjectErased
              else erasedOf(upperBound(t), depth + 1)

  /** The erasure of an array's element: as [[erasedOf]], but a value class stays the value class. */
  private def arrayElement(e: TypeRepr, depth: Int): Erased =
    val s = e.dealias.typeSymbol
    if isValueClassSymbol(s) then classErased(s) else erasedOf(e, depth)

  /** The parameter types (term parameters of every clause) and the result type of a member, as declared in its owner. */
  private def signatureTypes(m: Symbol): (List[TypeRepr], TypeRepr) =
    def walk(t: TypeRepr, acc: List[TypeRepr]): (List[TypeRepr], TypeRepr) = t match
      case pt: PolyType   => walk(pt.resType, acc)
      case mt: MethodType => walk(mt.resType, acc ++ mt.paramTypes)
      case ByNameType(u)  => (acc, u)
      case other          => (acc, other)
    walk(This(m.owner).tpe.memberType(m), Nil)

  /** The JVM name of a member: the argument of `@targetName`, else the name; encoded (`++` is `$plus$plus`, `note_=` is
    * `note_$eq`).
    */
  private def jvmName(m: Symbol): String =
    val target = m.annotations.collectFirst {
      case Apply(fn, List(Literal(StringConstant(n)))) if fn.tpe.typeSymbol.fullName == "scala.annotation.targetName" || fn.symbol.owner.fullName == "scala.annotation.targetName" => n
    }
    scala.reflect.NameTransformer.encode(target.getOrElse(m.name))

  /** The key of 11.3 of a member: from `Symbol.signature` (type-parameter counts skipped, class names resolved to
    * symbols), with this generator's erasure for arrays of value classes and for results the signature lacks.
    */
  private def keyOf(m: Symbol): KeyOf =
    val sig             = m.signature
    val params          = sig.paramSigs.collect { case s: String => s }
    val (types, result) = signatureTypes(m)
    val descriptors =
      if types.size == params.size then params.zip(types).map((p, t) => if arrayOfValueClass(t) then erasedOf(t).descriptor else erasedOfSignature(p).descriptor)
      else params.map(p => erasedOfSignature(p).descriptor)
    val ret =
      if sig.resultSig != null && sig.resultSig.nonEmpty && !arrayOfValueClass(result) then erasedOfSignature(sig.resultSig)
      else erasedOf(result)
    val head = jvmName(m) + descriptors.mkString("(", "", ")")
    KeyOf(head, head + ret.descriptor, ret)

  private def traitLike(s: Symbol): Boolean = s.isClassDef && s.flags.is(Flags.Trait)

  /** One member a generated proxy class overrides (generated proxies): the described trait whose specification lists
    * it (for a member of an ancestor without descriptor, the trait it is flattened into), the kind (`ProxyMemberSpec`),
    * the id of the method or property there, and the symbol the override overrides (for a write, the setter).
    */
  private final case class ProxyEntry(owner: String, kind: Int, member: String, sym: Symbol)

  /** A member of a proxy class as seen from one of the class's traits (`view`). */
  private final case class Viewed(view: Symbol, e: ProxyEntry)

  /** The source of one override, without its body: `head` from `override def` to the parameter clauses, the
    * expressions that put the arguments into the handle's array, and the result type (`resultType` for the check of
    * results across traits; `resultUsesParameters` when it names a type parameter of the proxy class or member).
    *
    * For an intercepted subclass (S4, milestone 3): `superDirect`, the call of the overridden member through `super`
    * with the override's own parameters (`super.find[M0](p0, p1*)(using p2)`), and `superArray`, the same call from an
    * `Array[Any]` named `a` in descriptor representation, method type parameters given as their upper bounds; `None`
    * where such a bound names a type parameter of the member, or a type cannot be written.
    */
  private final case class OverrideSource(
      head: String,
      arguments: List[String],
      result: String,
      resultType: TypeRepr,
      resultUsesParameters: Boolean,
      unit: Boolean,
      superDirect: String = "",
      superArray: Option[String] = None
  )

  /** The proxyability verdicts of this run's traits and Java interfaces: the members of each proxyable one's own
    * shape, or why it is not proxyable.
    */
  private val verdicts = mutable.HashMap.empty[String, Either[String, List[ProxyEntry]]]

  /** The proxyability of a trait or Java interface (11.4): this run's verdict, or the one its module's manifest records. */
  private def verdictOf(t: Symbol): Either[String, Unit] = membersOf(t).map(_ => ())

  /** The members of the shape of one trait or Java interface: this run's verdict, or what its module's build manifest
    * records (`p`, `q` and `r` records), resolved to symbols.
    */
  private def membersOf(t: Symbol): Either[String, List[ProxyEntry]] =
    val tid = id(t)
    if symbolsById.contains(tid) then analysed(tid)
    else
      lookup.proxyability(binaryNameOf(t)) match
        case Some(None)    => recordedMembers(t)
        case Some(Some(r)) => Left(r)
        case None =>
          if hasDescriptor(t) then Left("its module records no proxyability (generated before phase 5)")
          else Left("it has no descriptor: no module on the classpath describes it, so no generated proxy can dispatch its members (11.3)")

  /** The members another module's manifest records for one of its proxyable traits, each resolved to the symbol its
    * override overrides: a declaration of the trait or of one of its base classes.
    */
  private def recordedMembers(t: Symbol): Either[String, List[ProxyEntry]] =
    val candidates = (t :: This(t).tpe.baseClasses).flatMap(b => b.declarations.filter(_.isTerm))
    val out        = List.newBuilder[ProxyEntry]
    var missing    = Option.empty[String]
    lookup.proxyMembers(binaryNameOf(t)).foreach { r =>
      candidates.find(m => id(m) == r.symbol) match
        case Some(sym) => out += ProxyEntry(r.owner, r.kind, r.member, sym)
        case None      => if missing.isEmpty then missing = Some(r.symbol)
    }
    missing match
      case Some(m) => Left("its module records the proxy member " + m + ", which its TASTy does not declare: rebuild that module")
      case None    => Right(out.result())

  private def analysed(tid: String): Either[String, List[ProxyEntry]] =
    verdicts.get(tid) match
      case Some(v) => v
      case None =>
        verdicts(tid) = Left("its proxyability depends on itself") // a guard; base traits form no cycle
        val v =
          try analyse(tid)
          catch
            case e: VirtualMachineError => throw e
            case e: Throwable           => Left("its proxy class cannot be derived: " + describeError(e))
        verdicts(tid) = v
        v

  /** Thrown inside [[analyse]] and the rendering to end them with a reason. */
  private final class NotProxyable(val reason: String) extends RuntimeException(reason, null, false, false)

  /** The verdict of 11.4 for a trait or Java interface this run describes, and the members of its own shape. */
  private def analyse(tid: String): Either[String, List[ProxyEntry]] =
    try Right(analyseOrThrow(tid))
    catch case e: NotProxyable => Left(e.reason)

  /** `equals`, `hashCode` and `toString`: the proxy class answers them by the `ObjectMethods` policy (11.2). */
  private def isObjectMethod(m: Symbol): Boolean =
    (m.name == "equals" || m.name == "hashCode" || m.name == "toString") &&
      (m.owner == defn.AnyClass || m.owner == defn.ObjectClass || m.allOverriddenSymbols.exists(o => o.owner == defn.AnyClass || o.owner == defn.ObjectClass))

  /** The verdict of a trait or Java interface (11.4, decisions D3 and D4 of docs/proxies/generated-proxies.md): whether a
    * class written in Scala source can extend it and override every member, so that every call reaches the proxy's
    * handle and no trait code runs but an inert initialiser. The members of its own shape, or a [[NotProxyable]].
    */
  private def analyseOrThrow(tid: String): List[ProxyEntry] =
    def fail(reason: String): Nothing = throw new NotProxyable(reason)
    val s = symbolsById(tid)
    val d = out.classes.find(_.id == tid).get
    // The invocability of the members after the generator's validation (Generator.validate), without its diagnostics.
    val spec = validatedSpec(d)
    val java = s.flags.is(Flags.JavaDefined)
    javaScriptTypeProblem(s).foreach(fail)
    if s.flags.is(Flags.Sealed) then
      fail("it is " + (if java then "a Java sealed interface" else "a sealed trait") + ": the generated proxy class, in another file, cannot extend it")
    if !isPublic(s) || !staticallyNested(s) || Renderer.path(tid).isEmpty then
      fail("it is not public at a stable path, so the generated proxy class cannot extend it")
    if !java && s.primaryConstructor.exists && s.primaryConstructor.paramSymss.flatten.exists(_.isTerm) then
      fail("it has trait parameters, which a generated proxy class cannot supply")
    selfTypeProblem(s).foreach(fail)
    classTypeParameters(s).foreach { case (tp, lo, hi) =>
      if isHigherKinded(lo) || isHigherKinded(hi) then fail("its type parameter " + tp.name + " is higher-kinded, which a generated proxy class does not declare")
    }
    val traitBases = This(s).tpe.baseClasses.drop(1).filter(traitLike)
    val all        = s :: traitBases
    // The members of the trait and its trait ancestors that no other declaration overrides.
    val declared   = all.flatMap(b => b.declarations.filter(m => (m.isDefDef || m.isValDef) && !m.isClassConstructor && !m.flags.is(Flags.Module)))
    val overridden = declared.flatMap(_.allOverriddenSymbols).toSet
    val effective  = declared.filterNot(overridden)
    effective.foreach { m =>
      val where = fullNameOf(m.owner) + "." + m.name
      if !isPublic(m) then
        if m.flags.is(Flags.Deferred) then fail("its abstract member " + where + " is not public: a generated proxy class cannot implement it")
      else if m.flags.is(Flags.Final) && !m.flags.is(Flags.Inline) then
        fail("its member " + where + " is " + finalKind(m) + ": a generated proxy class cannot override it, so calls to it would not reach the proxy")
      else if m.isValDef && !isObjectMethod(m) then
        // Decision D3: a val is read once and keeps its value; a concrete var cannot be overridden by methods. An
        // abstract var is implemented by a getter and setter pair, written without `override`.
        if m.flags.is(Flags.Mutable) then
          if !m.flags.is(Flags.Deferred) then
            fail("its member " + where + " is a concrete var: a generated proxy class can override neither its getter nor its setter with methods; declare it abstract, or a def and a def " + m.name + "_= (decision D3)")
        else
          fail("its member " + where + " is a " + (if m.flags.is(Flags.Lazy) then "lazy val" else "val") +
            ": a generated proxy cannot delegate a val per call; declare it as def (decision D3)")
      else if m.flags.is(Flags.Inline) && m.flags.is(Flags.Deferred) then
        fail("its member " + where + " is an abstract inline method, which a generated proxy class cannot implement")
    }
    all.foreach { b =>
      b.declarations.filter(t => t.isTypeDef && !t.isTypeParam && t.flags.is(Flags.Deferred)).foreach { t =>
        val seen = s.typeMember(t.name)
        if !seen.exists || seen.flags.is(Flags.Deferred) then
          fail("it has the abstract type member " + fullNameOf(b) + "." + t.name + ", which a generated proxy class cannot define")
      }
    }
    // Decision D4: the initialisers of the trait and its Scala trait ancestors run when a proxy is created.
    all.foreach(b => initialiserProblem(b).foreach(fail))

    // The members of the trait's own shape: its specification's, then those of its described base traits.
    val bases = This(s).tpe.baseClasses.drop(1)
    def ownerOf(inheritedFrom: Option[String]): Symbol = inheritedFrom match
      case Some(a) => bases.find(b => id(b) == a).getOrElse(fail("the ancestor " + a + " of a flattened member is not found"))
      case None    => s
    def member(owner: Symbol, memberId: String): Symbol =
      owner.declarations.find(m => m.isTerm && id(m) == memberId).getOrElse(fail("its member " + memberId + " is not found among the declarations"))
    def named(owner: Symbol, name: String): Option[Symbol] = owner.declarations.find(m => m.isDefDef && m.name == name)
    val own = ArrayBuffer.empty[ProxyEntry]
    spec.properties.foreach { p =>
      p.notReadable.foreach(r => fail("its property " + p.name + " is not readable through generated code: " + r))
      val owner  = ownerOf(p.inheritedFrom)
      val getter = member(owner, p.id)
      if !isObjectMethod(getter) then
        own += ProxyEntry(tid, ProxyMemberSpec.Get, p.id, getter)
        val javaSetter = d.javaMembers.get(p.id).flatMap(_.set).filter(_.endsWith("(")).map(_.stripSuffix("("))
        // A setter that does not accept the getter's type is a method of its own (RR-S1, 1.1.0), proxied as one.
        val setter     = if java then javaSetter.flatMap(javaSetterOf(s, owner, _, getter)) else named(owner, p.name + "_=").filterNot(st => spec.methods.exists(_.id == id(st)))
        if p.setter >= 0 && setter.isEmpty then fail("its property " + p.name + " is writable, but its setter is not found")
        setter.foreach { st =>
          if p.setter < 0 then fail("its property " + p.name + " has a setter that generated code cannot call")
          own += ProxyEntry(tid, ProxyMemberSpec.Set, p.id, st)
        }
    }
    spec.methods.foreach { m =>
      if m.index < 0 then
        // An inline method is never called through the proxy: it is inlined at its call sites.
        if !m.notInvocable.contains("inline method") then
          fail("its method " + m.name + " is not invocable through generated code: " + m.notInvocable.getOrElse("no reason recorded"))
      else
        val sym = member(ownerOf(m.inheritedFrom), m.id)
        if !isObjectMethod(sym) then own += ProxyEntry(tid, ProxyMemberSpec.Invoke, m.id, sym)
    }
    // Described base traits are dispatched through their own metadata: they must be proxyable.
    val inherited = bases.filter(b => traitLike(b) && hasDescriptor(b)).flatMap { b =>
      membersOf(b) match
        case Left(r)   => fail("its base trait " + fullNameOf(b) + " is not proxyable: " + r)
        case Right(es) => es
    }
    val entries = withoutOverridden((own.toList ++ inherited).map(Viewed(s, _)))
    // Every abstract member must be one the proxy class overrides.
    effective.filter(m => m.flags.is(Flags.Deferred) && isPublic(m) && !isObjectMethod(m)).foreach { m =>
      if !entries.exists(_.e.sym == m) then
        fail("its abstract member " + fullNameOf(m.owner) + "." + m.name + " is not a member of its descriptor, so a generated proxy class cannot implement it")
    }
    merged(entries, Map(tid -> 0)) match
      case Left(r)  => fail(r)
      case Right(_) => entries.map(_.e)

  /** Whether `sym` is the getter or the setter of an abstract `var`: a generated proxy class implements those without
    * `override`, which the compiler refuses on them (E164, "cannot override a mutable variable").
    */
  private def abstractVarAccessor(sym: Symbol): Boolean =
    def abstractVar(v: Symbol): Boolean = v.isValDef && v.flags.is(Flags.Mutable) && v.flags.is(Flags.Deferred)
    abstractVar(sym) || (sym.name.endsWith("_=") && sym.owner.declarations.exists(v => abstractVar(v) && v.name + "_=" == sym.name))

  /** The type parameters of a trait with their bounds. */
  private def classTypeParameters(t: Symbol): List[(Symbol, TypeRepr, TypeRepr)] =
    t.declaredTypes.filter(_.isTypeParam).map { tp =>
      This(t).tpe.memberType(tp) match
        case TypeBounds(lo, hi) => (tp, lo, hi)
        case _                  => (tp, defn.NothingClass.typeRef, defn.AnyClass.typeRef)
    }

  private def isHigherKinded(t: TypeRepr): Boolean = t match
    case _: TypeLambda => true
    case _             => false

  /** An explicit self type the trait's parents do not satisfy: a proxy class that extends the trait would have to. The
    * self type is the type of `this` inside the trait (its own type and the declared self type), so it is read without
    * the trait's tree; a part of it that is no base class of the trait, or a refinement, is not satisfied.
    */
  private def selfTypeProblem(s: Symbol): Option[String] =
    if s.flags.is(Flags.JavaDefined) then None
    else
      def parts(t: TypeRepr): List[TypeRepr] = t.dealias match
        case AndType(a, b) => parts(a) ++ parts(b)
        case other         => List(other)
      val bases = s.typeRef.baseClasses.toSet
      val unsatisfied = parts(This(s).tpe.widen).filter {
        case _: Refinement => true
        case p             => !bases.contains(p.typeSymbol)
      }
      if unsatisfied.isEmpty then None
      else Some("it declares the self type " + unsatisfied.map(_.show).mkString(" & ") + ", which a generated proxy class need not satisfy")

  // Decision D4: inert initialisers. A statement of a trait body is inert if it defines something (a method, type,
  // class, object, import or export), declares an abstract or lazy value, or initialises a value with a literal or an
  // allocation of the fixed allowlist below: an empty standard collection, an atomic, a lock.

  private val InertClasses = Set(
    "java.lang.Object",
    "java.util.ArrayList", "java.util.LinkedList", "java.util.HashMap", "java.util.LinkedHashMap", "java.util.TreeMap",
    "java.util.HashSet", "java.util.LinkedHashSet", "java.util.TreeSet", "java.util.ArrayDeque",
    "java.util.concurrent.ConcurrentHashMap", "java.util.concurrent.ConcurrentLinkedQueue", "java.util.concurrent.ConcurrentLinkedDeque",
    "java.util.concurrent.ConcurrentSkipListMap", "java.util.concurrent.ConcurrentSkipListSet",
    "java.util.concurrent.CopyOnWriteArrayList", "java.util.concurrent.CopyOnWriteArraySet",
    "java.util.concurrent.atomic.AtomicBoolean", "java.util.concurrent.atomic.AtomicInteger", "java.util.concurrent.atomic.AtomicLong",
    "java.util.concurrent.atomic.AtomicReference", "java.util.concurrent.atomic.AtomicIntegerArray",
    "java.util.concurrent.atomic.AtomicLongArray", "java.util.concurrent.atomic.AtomicReferenceArray",
    "java.util.concurrent.locks.ReentrantLock", "java.util.concurrent.locks.ReentrantReadWriteLock",
    "scala.collection.mutable.ArrayBuffer", "scala.collection.mutable.ListBuffer", "scala.collection.mutable.HashMap",
    "scala.collection.mutable.HashSet", "scala.collection.mutable.LinkedHashMap", "scala.collection.mutable.LinkedHashSet",
    "scala.collection.mutable.ArrayDeque", "scala.collection.mutable.Queue", "scala.collection.mutable.Stack",
    "scala.collection.mutable.StringBuilder", "scala.collection.concurrent.TrieMap"
  )

  /** Companions whose `empty`, or `apply()` without elements, is an empty collection. */
  private val InertFactories = Set(
    "scala.collection.immutable.Map", "scala.collection.immutable.Set", "scala.collection.immutable.List",
    "scala.collection.immutable.Vector", "scala.collection.immutable.Seq", "scala.collection.immutable.IndexedSeq",
    "scala.collection.immutable.Queue", "scala.collection.mutable.Map", "scala.collection.mutable.Set",
    "scala.collection.mutable.ArrayBuffer", "scala.collection.mutable.ListBuffer", "scala.collection.mutable.HashMap",
    "scala.collection.mutable.HashSet", "scala.collection.mutable.LinkedHashMap", "scala.collection.mutable.LinkedHashSet",
    "scala.collection.mutable.ArrayDeque", "scala.collection.mutable.Queue", "scala.collection.concurrent.TrieMap"
  )

  /** Values that are themselves inert: `Nil`, `None`. */
  private val InertModules = Set("scala.collection.immutable.Nil", "scala.None")

  private def moduleName(t: TypeRepr): String = t.widen.typeSymbol.fullName.stripSuffix("$")

  private def emptyArgument(t: Term): Boolean = t match
    case Typed(Repeated(Nil, _), _) => true
    case Repeated(Nil, _)           => true
    case _                          => false

  private def literalArgument(t: Term): Boolean = t match
    case Literal(_)                 => true
    case Typed(e, _)                => literalArgument(e)
    case Inlined(_, Nil, e)         => literalArgument(e)
    case _                          => emptyArgument(t)

  /** The class a `new C(...)` expression allocates, if `fn` is its constructor selection. */
  private def constructed(fn: Term): Option[Symbol] = fn match
    case Select(New(tpt), _)        => Some(tpt.tpe.typeSymbol)
    case TypeApply(Select(New(tpt), _), _) => Some(tpt.tpe.typeSymbol)
    case _                          => None

  private def inertValue(t: Term): Boolean = t match
    case Literal(_)                 => true
    case Typed(e, _)                => inertValue(e)
    case Inlined(_, Nil, e)         => inertValue(e)
    case Block(Nil, e)              => inertValue(e)
    case Apply(fn, args) if constructed(fn).isDefined =>
      InertClasses(constructed(fn).get.fullName) && args.forall(literalArgument)
    case Apply(TypeApply(Select(q, "apply"), _), args) => InertFactories(moduleName(q.tpe)) && args.forall(emptyArgument)
    case Apply(Select(q, "apply"), args)               => InertFactories(moduleName(q.tpe)) && args.forall(emptyArgument)
    case TypeApply(Select(q, "empty"), _)              => InertFactories(moduleName(q.tpe))
    case Select(q, "empty")                            => InertFactories(moduleName(q.tpe))
    case Ident(_) | Select(_, _)                       => InertModules(moduleName(t.tpe))
    case _                                             => false

  private def lineOf(t: Tree): String = " (line " + (t.pos.startLine + 1) + ")"

  /** Why the initialiser of trait `b` is not inert (decision D4), if it is not. */
  private def initialiserProblem(b: Symbol): Option[String] =
    if b.flags.is(Flags.JavaDefined) || b.flags.is(Flags.NoInits) then None
    else
      val body =
        try b.tree match
          case cd: ClassDef => Some(cd.body)
          case _            => None
        catch
          case e: VirtualMachineError => throw e
          case _: Throwable           => None
      body match
        case None => Some("the initialiser of " + fullNameOf(b) + " cannot be read, so it is not known to be inert; a generated proxy would run it (decision D4)")
        case Some(stats) =>
          stats.iterator.flatMap(st => statementProblem(st).iterator).nextOption()
            .map(p => "the initialiser of " + fullNameOf(b) + " " + p + ", and a generated proxy runs it (decision D4: only literals and empty collections, atomics and locks of a fixed list are inert)")

  private def statementProblem(st: Statement): Option[String] = st match
    case _: DefDef | _: TypeDef | _: ClassDef | _: Import | _: Export => None
    case v: ValDef =>
      val f = v.symbol.flags
      if f.is(Flags.Deferred) || f.is(Flags.Lazy) || f.is(Flags.Module) then None
      else
        v.rhs match
          case None      => None
          case Some(rhs) => if inertValue(rhs) then None else Some("initialises " + v.name + " with code" + lineOf(v))
    case other => Some("runs a statement" + lineOf(other))

  /** The entries without those another entry overrides, and without repeats of one symbol seen through two traits. */
  private def withoutOverridden(entries: List[Viewed]): List[Viewed] =
    val overriddenBy = entries.flatMap(_.e.sym.allOverriddenSymbols).toSet
    entries.filterNot(v => overriddenBy(v.e.sym))

  /** The overrides of one proxy class: the entries grouped by JVM name and erased parameters (the key of 11.3: Scala
    * source overrides by name and parameters), one override per group. A group of
    * several declarations (traits that declare one member independently, or one member inherited through two traits)
    * needs equal parameters and a result type that conforms to all of theirs; its representative is the first
    * declaration with the most specific result. `offsets` gives the first class type parameter of each trait.
    */
  private def merged(entries: List[Viewed], offsets: Map[String, Int]): Either[String, List[(Viewed, OverrideSource)]] =
    def names(owner: String, index: Int): Option[String] = offsets.get(owner).map(o => "X" + (o + index))
    try
      val rendered = entries.map(v => (v, renderOverride(v.view, v.e.sym, names)))
      val groups   = mutable.LinkedHashMap.empty[String, List[(Viewed, OverrideSource)]]
      rendered.foreach { (v, src) =>
        val key = keyOf(v.e.sym).key
        groups(key) = groups.getOrElse(key, Nil) :+ ((v, src))
      }
      Right(groups.toList.map { (key, group) =>
        val heads = group.map(_._2.head).distinct
        if heads.size > 1 then
          throw new NotProxyable(
            "its members " + group.map(g => fullNameOf(g._1.e.sym.owner) + "." + g._1.e.sym.name).distinct.mkString(" and ") +
              " share the JVM method " + key + " with different parameters, which one proxy class cannot override")
        val results = group.map(_._2.result).distinct
        if results.size == 1 then group.head
        else
          val best = group.find { (_, a) =>
            !a.resultUsesParameters && group.forall((_, b) => !b.resultUsesParameters && a.resultType <:< b.resultType)
          }
          best.getOrElse(throw new NotProxyable(
            "its members " + group.map(g => fullNameOf(g._1.e.sym.owner) + "." + g._1.e.sym.name).distinct.mkString(" and ") +
              " share the JVM method " + key + " with the result types " + group.map(_._2.resultType.show).distinct.mkString(" and ") +
              ", none of which conforms to the others"))
      })
    catch case e: NotProxyable => Left(e.reason)

  /** The type parameters of a proxy method: `M0`, `M1`, … */
  private val MethodPoly = "$proxy-method"

  /** The override of `sym` in a generated proxy class, seen from trait `view`. Raises [[NotProxyable]] where a type
    * cannot be written in Scala source.
    */
  private def renderOverride(view: Symbol, sym: Symbol, names: (String, Int) => Option[String]): OverrideSource =
    var usesParameters = false
    def param(o: String, i: Int): Option[String] =
      if o == MethodPoly then Some("M" + i)
      else names(o, i)
    def where: String = fullNameOf(sym.owner) + "." + sym.name
    def src(t: Type): String =
      Renderer.sourceWith(t, (o, i) => { val n = param(o, i); if n.isDefined then usesParameters = true; n })
        .getOrElse(throw new NotProxyable("the signature of its member " + where + " has a type a generated proxy class cannot write: " + t))
    def srcOf(t: TypeRepr): String = src(toType(t))
    try
      var t  = This(view).tpe.memberType(sym)
      val sb = new StringBuilder
      targetNameOf(sym).foreach(n => sb ++= "@_root_.scala.annotation.targetName(" ++= Renderer.quote(n) ++= ") ")
      // An abstract var's accessors are implemented, not overridden: `override` on them is E164 (milestone 2).
      val defWord = (if abstractVarAccessor(sym) then "def " else "override def ") + Renderer.name(sym.name)
      // Phase 6a: an extension method is overridden by an extension method only (E164), so its type parameters and its
      // receiver clause go before `override def`; `tpsText` and `clauses` are assembled after the loop.
      var tpsText = ""
      val clauses = ArrayBuffer.empty[(String, Int, Boolean)]
      // Milestone 3: the super calls of an intercepted subclass. `superTargs` are the method's type arguments in the
      // terminal switch, where its type parameters are not in scope: their upper bounds, if those name none of them.
      val superBase         = "super." + Renderer.name(sym.name)
      val direct            = new StringBuilder(superBase)
      var superTargs        = Option(List.empty[String])
      def superSource(x: Type): Option[String] =
        Renderer.sourceWith(x, (o, i) => if o == MethodPoly then superTargs.flatMap(_.lift(i)) else names(o, i))
      t match
        case pt: PolyType =>
          conversion.polyOwner = Some((pt, MethodPoly))
          val tps = pt.paramNames.indices.map { i =>
            pt.paramBounds(i) match
              case TypeBounds(lo, hi) =>
                if isHigherKinded(lo) || isHigherKinded(hi) then throw new NotProxyable("its member " + where + " has a higher-kinded type parameter")
                "M" + i + (if lo.typeSymbol == defn.NothingClass then "" else " >: " + srcOf(lo)) +
                  (if hi.typeSymbol == defn.AnyClass then "" else " <: " + srcOf(hi))
          }
          tpsText = tps.mkString("[", ", ", "]")
          direct ++= pt.paramNames.indices.map("M" + _).mkString("[", ", ", "]")
          val bounds = pt.paramBounds.map(b => Renderer.sourceWith(toType(b.hi), (o, i) => if o == MethodPoly then None else names(o, i)))
          superTargs = if bounds.forall(_.isDefined) then Some(bounds.map(_.get)) else None
          t = pt.resType
        case _ => ()
      val array     = new StringBuilder(superBase)
      superTargs.foreach(ts => if ts.nonEmpty then array ++= ts.mkString("[", ", ", "]"))
      var arrayOk   = superTargs.isDefined
      val arguments = List.newBuilder[String]
      val byNames   = Vector.newBuilder[(String, String)] // ADR-006: by-name arguments through ByNameCall, no closure
      var b         = 0
      var k         = 0
      var more      = true
      while more do
        t match
          case mt: MethodType =>
            val prefix = if mt.isContextual then "using " else if mt.isImplicit then "implicit " else ""
            val pass   = if mt.isContextual || mt.isImplicit then "using " else ""
            val fromArray = ArrayBuffer.empty[String]
            val ps = mt.paramTypes.map { pt =>
              val name = "p" + k
              val slot = "a(" + k + ")"
              k += 1
              def cast(x: Type, f: String => String): Unit = superSource(x) match
                case Some(s) => fromArray += f(s)
                case None    => arrayOk = false
              toType(pt) match
                case Type.Repeated(e) =>
                  arguments += name
                  cast(e, s => slot + ".asInstanceOf[_root_.scala.collection.immutable.Seq[" + s + "]]*")
                  name + ": " + src(e) + "*"
                case Type.ByName(u) =>
                  val us = src(u)
                  arguments += "new _root_.scala.Function0[" + us + "] { def apply(): " + us + " = " + name + " }"
                  superSource(u) match
                    case Some(s) => fromArray += "byName" + b; byNames += ((slot, s)); b += 1
                    case None    => arrayOk = false
                  name + ": => " + us
                case other =>
                  arguments += name
                  // 1.1.0 (RR-V2): `Array[T] @A` as `Array[T]`.
                  Renderer.unannotated(other) match
                    // 10.5: an array of a type parameter erases to Object and may be a primitive array.
                    case Type.Applied(Type.Class(a), Seq(e @ Type.Param(_, _))) if a.value == "scala/Array#" =>
                      cast(e, s => "`$reflectionArray`[" + s + "](" + slot + ")")
                    case _ => cast(other, s => slot + ".asInstanceOf[" + s + "]")
                  name + ": " + src(other)
            }
            clauses += (("(" + prefix + ps.mkString(", ") + ")", ps.size, prefix.nonEmpty))
            val names0 = mt.paramTypes.indices.map(j => "p" + (k - mt.paramTypes.size + j))
            val passed = names0.zip(mt.paramTypes).map((n, pt) => toType(pt) match
              case Type.Repeated(_) => n + "*"
              case _                => n
            )
            direct ++= "(" ++= pass ++= passed.mkString(", ") ++= ")"
            array ++= "(" ++= pass ++= fromArray.mkString(", ") ++= ")"
            t = mt.resType
          case _ => more = false
      if sym.flags.is(Flags.ExtensionMethod) then
        clauses.headOption match
          case Some((receiver, 1, false)) =>
            sb ++= "extension " ++= tpsText ++= receiver ++= " " ++= defWord
            clauses.tail.foreach(c => sb ++= c._1)
          case _ =>
            throw new NotProxyable("its member " + where + " is an extension method whose receiver is not one parameter in its first clause, which a generated proxy class cannot override")
      else
        sb ++= defWord ++= tpsText
        clauses.foreach(c => sb ++= c._1)
      val result = t match
        case ByNameType(u) => u
        case other         => other
      usesParameters = false
      val resultSource = srcOf(result)
      // With by-name arguments the call is made from inside a ByNameCall, so `super` names the intercepted class.
      val viaArray = byNames.result() match
        case none if none.isEmpty => array.toString
        case some => Emitter.byNameCalls(Emitter.InterceptedSelf + "." + array.toString, some, "_root_.scala.Any")
      OverrideSource(sb.toString, arguments.result(), resultSource, result, usesParameters, result.dealias.typeSymbol == defn.UnitClass,
        direct.toString, if arrayOk then Some(viaArray) else None)
    finally conversion.polyOwner = None

  /** Why a trait or class of Scala.js's JavaScript types (`scala.scalajs.js.Any` and its subtypes: facades, `js.Object`
    * subclasses) has no generated proxy, if it is one (phase 6a, 11.7): a generated proxy is a Scala class, which
    * cannot extend a JavaScript trait, and a subclass of a JavaScript class would be a JavaScript class, whose members
    * no handle dispatches.
    */
  private def javaScriptTypeProblem(s: Symbol): Option[String] =
    if This(s).tpe.baseClasses.exists(_.fullName == "scala.scalajs.js.Any") then
      Some("it is a JavaScript type (it extends scala.scalajs.js.Any): a generated proxy is a Scala class, which cannot extend a JavaScript trait or override the members of a JavaScript class")
    else None

  /** Whether `s` names `java.io.Serializable` among the parents written in its source: not a case class, enum or object,
    * to which Scala adds it (phase 6a). A Java type, whose source is not read, does not count.
    */
  private def declaresSerializable(s: Symbol): Boolean =
    !s.flags.is(Flags.Case) && !s.flags.is(Flags.Enum) && !s.flags.is(Flags.Module) &&
      classTree(s).exists(_.parents.exists { p =>
        val t = p match
          case tt: TypeTree => Some(tt.tpe)
          case tm: Term     => Some(tm.tpe)
          case _            => None
        t.exists(_.dealias.typeSymbol.fullName == "java.io.Serializable")
      })

  /** R151, an info: the types `proxied` of the generated proxies of `c` that declare `java.io.Serializable` (phase 6a,
    * 11.7). A generated proxy is not serializable: its handle, which holds the interceptors and the target source, is
    * not, so `ObjectOutputStream` throws `NotSerializableException`.
    */
  private def serializableInfo(c: Symbol, proxied: List[Symbol], names: String, tasty: String): Unit =
    val serializable = proxied.distinct.filter(declaresSerializable)
    if serializable.nonEmpty then
      report(Diagnostic.ProxyNotSerializable, "info", c, tasty,
        fullNameOf(c) + " carries " + names + ", which requests a proxy, and " + serializable.map(fullNameOf).mkString(", ") +
          " declare" + (if serializable.size == 1 then "s" else "") + " java.io.Serializable, but generated proxies are not serializable: serialising one throws " +
          "java.io.NotSerializableException, because its handle, which holds the interceptors and the target source, is not; serialise the target instead (phase 6a)")

  /** "final", or for a given alias "a given alias, which Scala makes final" (phase 6a). */
  private def finalKind(m: Symbol): String =
    if m.flags.is(Flags.Given) then "a given alias, which Scala makes final" else "final"

  /** The argument of `@targetName` on a member, if it has one. */
  private def targetNameOf(m: Symbol): Option[String] =
    m.annotations.collectFirst {
      case Apply(fn, List(Literal(StringConstant(n)))) if fn.tpe.typeSymbol.fullName == "scala.annotation.targetName" || fn.symbol.owner.fullName == "scala.annotation.targetName" => n
    }

  /** Whether an annotation class requests a proxy shape: it carries `@proxied`, or an annotation whose class does,
    * transitively through meta-annotations (11.4; CDI requirement RR-2); cycles end the search.
    */
  private def requesting(a: Symbol): Boolean = carriesMarker(ProxiedClass, a)

  /** Whether an annotation class requests the shape of a member's result type (`@proxiedResult`) or of a parameter's
    * type (`@proxiedParameter`), as [[requesting]] (phase-5 follow-up, CDI RR-3 and RR-22).
    */
  private def requestingResult(a: Symbol): Boolean    = carriesMarker(ProxiedResultClass, a)
  private def requestingParameter(a: Symbol): Boolean = carriesMarker(ProxiedParameterClass, a)

  /** Whether a requesting annotation class requests optionally (phase-5 follow-up, decision 4): every route from it to
    * `@proxied`, through meta-annotations, says `optional = true`. Cycles add no route.
    */
  private def optionalRequest(a: Symbol): Boolean = optionalVia(ProxiedClass, a)

  /** As [[optionalRequest]] for `@proxiedResult` and `@proxiedParameter` (phase 6a, Q-45; CDI requirement RR-21). */
  private def optionalVia(marker: String, a: Symbol): Boolean =
    optionalCache.get((marker, a)) match
      case Some(r) => r
      case None =>
        optionalCache((marker, a)) = true
        val r =
          try
            val routes = a.annotations.flatMap { t =>
              val c = t.tpe.typeSymbol
              if c.fullName == marker then List(requestArguments(t).getOrElse("optional", false))
              else if carriesMarker(marker, c) then List(optionalVia(marker, c))
              else Nil
            }
            routes.nonEmpty && routes.forall(identity)
          catch
            case e: VirtualMachineError => throw e
            case _: Throwable           => false
        optionalCache((marker, a)) = r
        r
  private val optionalCache = mutable.HashMap.empty[(String, Symbol), Boolean]

  /** The parameters of the request annotations in constructor order: `@proxied(optional, delegating, intercepted)`;
    * `@proxiedResult(optional)` and `@proxiedParameter(optional)` take the first only.
    */
  private val RequestParameters = List("optional", "delegating", "intercepted")

  /** The Boolean arguments written on a request annotation, by parameter name: positional ones by
    * [[RequestParameters]], named ones by their name, out-of-order named ones through the block the typer binds them in.
    * Omitted arguments (the typer's calls of default getters) and arguments that are no Boolean literal are left out:
    * an annotation class of a module compiled against the one-parameter `@proxied` of phase 5 reads as before.
    */
  private def requestArguments(t: Term): Map[String, Boolean] =
    def literal(arg: Term, bindings: Map[Symbol, Term]): Option[Boolean] = arg match
      case Literal(BooleanConstant(v))                  => Some(v)
      case Typed(e, _)                                  => literal(e, bindings)
      case NamedArg(_, e)                               => literal(e, bindings)
      case Inlined(_, Nil, e)                           => literal(e, bindings)
      case i: Ident if bindings.contains(i.symbol)      => literal(bindings(i.symbol), bindings)
      case _                                            => None
    def call(t: Term, bindings: Map[Symbol, Term]): Map[String, Boolean] = t match
      case Block(stats, e)    => call(e, bindings ++ valBindings(stats))
      case Inlined(_, Nil, e) => call(e, bindings)
      case Typed(e, _)        => call(e, bindings)
      case Apply(_, args) =>
        args.zipWithIndex.flatMap { (a, i) =>
          val name = a match
            case NamedArg(n, _) => Some(n)
            case _              => RequestParameters.lift(i)
          if isDefault(a, bindings) then None else name.flatMap(n => literal(a, bindings).map(n -> _))
        }.toMap
      case _ => Map.empty
    try call(t, Map.empty)
    catch
      case e: VirtualMachineError => throw e
      case _: Throwable           => Map.empty

  /** The proxy forms a request needs (phase 6a, CDI requirement RR-30): a delegating proxy (the trait shape; for a class
    * also S5) and the intercepted subclass (S4). Both unless the request says otherwise.
    */
  private final case class Forms(delegating: Boolean, intercepted: Boolean):
    def |(o: Forms): Forms = Forms(delegating || o.delegating, intercepted || o.intercepted)
    def isEmpty: Boolean   = !delegating && !intercepted
  private val BothForms = Forms(true, true)
  private val NoForms   = Forms(false, false)

  /** The forms a requesting annotation class asks for: the union over every route from it to `@proxied`, through
    * meta-annotations, each route the forms its `@proxied` names. Cycles add nothing.
    */
  private val formsCache = mutable.HashMap.empty[Symbol, Forms]
  private def formsOf(a: Symbol): Forms =
    formsCache.get(a) match
      case Some(f) => f
      case None =>
        formsCache(a) = NoForms
        val f =
          try
            a.annotations.foldLeft(NoForms) { (acc, t) =>
              val c = t.tpe.typeSymbol
              if c.fullName == ProxiedClass then
                val args = requestArguments(t)
                acc | Forms(args.getOrElse("delegating", true), args.getOrElse("intercepted", true))
              else if requesting(c) then acc | formsOf(c)
              else acc
            }
          catch
            case e: VirtualMachineError => throw e
            case _: Throwable           => BothForms
        formsCache(a) = f
        f

  /** Whether annotation class `a` carries the marker `marker`, directly or through annotation classes that do. */
  private val carriesCache = mutable.HashMap.empty[(String, Symbol), Boolean]
  private def carriesMarker(marker: String, a: Symbol): Boolean =
    carriesCache.get((marker, a)) match
      case Some(r) => r
      case None =>
        carriesCache((marker, a)) = false
        val r =
          try a.annotations.exists { t => val c = t.tpe.typeSymbol; c.fullName == marker || carriesMarker(marker, c) }
          catch
            case e: VirtualMachineError => throw e
            case _: Throwable           => false
        carriesCache((marker, a)) = r
        r

  /** One request: the annotation class, and the class or member it sits on. */
  private final case class Request(annotation: Symbol, on: Symbol)

  /** The requests of a class (11.4): annotations whose class requests a proxy, on the class or its members, written there
    * or inherited from base classes and traits (8.7, without `@notInherited` ones).
    */
  private def requestsOf(c: Symbol): List[Request] =
    This(c).tpe.baseClasses.flatMap(b => requestsOn(b).filter(r => b == c || !isNotInherited(r.annotation))).distinct

  /** The requesting annotations written on a class or trait and on its members. Cached per symbol: the base classes of
    * a module's classes repeat (`Object`, `Product`, a module's own traits), and reading the annotations of every
    * member of every base class again for every class cost about a second for the synthetic module's 1,112 classes.
    */
  private val requestsOnCache = mutable.HashMap.empty[Symbol, List[Request]]
  private def requestsOn(b: Symbol): List[Request] =
    requestsOnCache.get(b) match
      case Some(r) => r
      case None =>
        val found = ArrayBuffer.empty[Request]
        // On a member, `@proxiedResult` takes precedence: such an annotation requests the result type's shape there
        // ([[typeRequests]]), not the class's (phase-5 follow-up).
        def visit(on: Symbol, member: Boolean): Unit =
          on.annotations.foreach { t =>
            val a = t.tpe.typeSymbol
            if requesting(a) && !(member && requestingResult(a)) then found += Request(a, on)
          }
        visit(b, member = false)
        b.declarations.filter(m => m.isTerm && !m.isClassConstructor && !m.flags.is(Flags.Module)).foreach(visit(_, member = true))
        val r = found.toList
        requestsOnCache(b) = r
        r

  private def describeRequest(r: Request, c: Symbol): String =
    "@" + fullNameOf(r.annotation) +
      (if r.on == c then "" else if r.on.isClassDef then " (on " + fullNameOf(r.on) + ")" else " (on " + fullNameOf(r.on.owner) + "." + r.on.name + ")")

  /** The minimal set of proxyable traits and Java interfaces a class implements (11.4), and the described ones it
    * implements that are not proxyable, with the reason.
    */
  private def minimalSet(c: Symbol): (List[Symbol], List[(Symbol, String)]) =
    val traits      = This(c).tpe.baseClasses.drop(1).filter(b => traitLike(b) && hasDescriptor(b))
    val verdictsOf  = traits.map(t => (t, verdictOf(t)))
    val candidates  = verdictsOf.collect { case (t, Right(_)) => t }
    val minimal     = candidates.filterNot(t => candidates.exists(o => (o != t) && o.typeRef.baseClasses.contains(t)))
    val left        = verdictsOf.collect { case (t, Left(r)) if !minimal.exists(_.typeRef.baseClasses.contains(t)) => (t, r) }
    (minimal, left)

  private def shapeInterface(t: Symbol): ShapeInterface =
    val tid = id(t)
    ShapeInterface(tid, binaryNameOf(t), Renderer.describedClass(tid, false, t.declaredTypes.count(_.isTypeParam)))

  /** The generated proxy class of a shape (generated proxies): its type parameters, one per type parameter of each trait
    * (`X0`, `X1`, … in canonical order), its parents, its overrides in index order and their members; or why the shape
    * cannot have one (R132).
    */
  private def proxyClass(sorted: List[Symbol]): Either[String, ProxyShapeOut] =
    val offsets = mutable.LinkedHashMap.empty[String, Int]
    var offset  = 0
    sorted.foreach { t =>
      offsets(id(t)) = offset
      offset += t.declaredTypes.count(_.isTypeParam)
    }
    def names(o: String, i: Int): Option[String] = offsets.get(o).map(off => "X" + (off + i))
    try
      val typeParameters = sorted.flatMap { t =>
        val off = offsets(id(t))
        classTypeParameters(t).zipWithIndex.map { case ((tp, lo, hi), j) =>
          if isHigherKinded(lo) || isHigherKinded(hi) then throw new NotProxyable("type parameter " + tp.name + " of " + fullNameOf(t) + " is higher-kinded")
          def bound(x: TypeRepr): String =
            Renderer.sourceWith(toType(x), names).getOrElse(throw new NotProxyable("a bound of type parameter " + tp.name + " of " + fullNameOf(t) + " cannot be written in Scala source"))
          "X" + (off + j) + (if lo.typeSymbol == defn.NothingClass then "" else " >: " + bound(lo)) +
            (if hi.typeSymbol == defn.AnyClass then "" else " <: " + bound(hi))
        }
      }
      val parents = sorted.map { t =>
        val n   = t.declaredTypes.count(_.isTypeParam)
        val off = offsets(id(t))
        Renderer.path(id(t)).getOrElse(throw new NotProxyable(fullNameOf(t) + " has no stable path")) +
          (if n == 0 then "" else (0 until n).map(j => "X" + (off + j)).mkString("[", ", ", "]"))
      }
      val viewed = sorted.flatMap { t =>
        membersOf(t) match
          case Right(es) => es.map(Viewed(t, _))
          case Left(r)   => throw new NotProxyable(fullNameOf(t) + " is not proxyable: " + r)
      }
      merged(withoutOverridden(viewed), offsets.toMap) match
        case Left(r) => Left(r)
        case Right(list) =>
          val overrides = list.zipWithIndex.map { case ((_, src), k) => overrideText(src, k) }
          val members   = list.map((v, _) => ProxyMemberOut(v.e.owner, v.e.kind, v.e.member))
          Right(ProxyShapeOut(sorted.map(shapeInterface).toVector, members.toVector, typeParameters.toVector, parents.toVector, overrides.toVector))
    catch case e: NotProxyable => Left(e.reason)

  /** The source of override `k` of a proxy class: the arguments into a new array (13.1 rule 3: `new Array[Any](n)`, no
    * `ClassTag`), the call of the handle, the result cast to the member's result type.
    */
  private def overrideText(src: OverrideSource, k: Int): String =
    val sb   = new StringBuilder
    val args = if src.arguments.isEmpty then "_root_.com.anjunar.scalaee.reflection.spi.ProxyHandle.NoArguments" else "a"
    val call = "`$h`.invoke(this, " + k + ", " + args + ")"
    sb ++= "  " ++= src.head ++= ": " ++= src.result ++= " =\n"
    if src.arguments.nonEmpty then
      sb ++= "    val a = new _root_.scala.Array[_root_.scala.Any](" ++= src.arguments.size.toString ++= ")\n"
      src.arguments.zipWithIndex.foreach((e, i) => sb ++= "    a(" ++= i.toString ++= ") = " ++= e ++= "\n")
    if src.unit then sb ++= "    " ++= call ++= "\n    ()\n"
    else sb ++= "    " ++= call ++= ".asInstanceOf[" ++= src.result ++= "]\n"
    sb.toString

  /** Registers a shape unless no proxy class can implement it (R132): `position` and `what` name the request in a
    * diagnostic.
    */
  private def register(traits: List[Symbol], position: String, what: String): Boolean =
    val sorted = traits.distinct.sortBy(binaryNameOf)
    val key    = sorted.map(binaryNameOf).mkString(",")
    if out.proxyShapes.contains(key) then true
    else
      proxyClass(sorted) match
        case Left(r) =>
          if !silent then
            out.diagnostics += Diagnostic(Diagnostic.ShapeRejected, "warning", position,
              "proxy shape [" + sorted.map(fullNameOf).mkString(", ") + "] " + what + " is not registered: " + r + " (11.4)")
          false
        case Right(shape) =>
          out.proxyShapes(shape.key) = shape
          true

  private def tastyOf(c: Symbol): String = out.classes.find(_.id == id(c)).map(_.tasty).getOrElse("")

  /** Phase 5 and generated proxies: the verdicts of the module's traits and the members of their own shapes, its shape
    * requests and the diagnostics of 11.4 and 11.5.
    */
  def proxies(requested: List[List[String]]): Unit =
    // 1. Verdicts of every trait and Java interface the run describes, with the members of each proxyable one's shape
    // for the module's manifest (downstream modules build shapes of these traits).
    val ids = symbolsById.keys.toList.sorted
    ids.foreach { tid =>
      if traitLike(symbolsById(tid)) then
        analysed(tid) match
          case Right(members) =>
            out.proxyability(tid) = None
            out.proxyMembers(tid) = members.map(e => ProxyMemberRecord(e.owner, e.kind, e.member, id(e.sym))).toVector
          case Left(reason) => out.proxyability(tid) = Some(reason)
    }
    // 1b. Phase 6a (RR-29): the members of the classes a generated class of another module can extend.
    recordClassMembers()
    // 2. The requests of the module's classes and traits (11.4).
    ids.foreach { cid =>
      val c = symbolsById(cid)
      // An annotation class that carries a requesting annotation is a meta-annotation, not a request (RR-2).
      if !c.flags.is(Flags.JavaDefined) && !isAnnotationClass(c) then
        val requests =
          try requestsOf(c)
          catch
            case e: VirtualMachineError => throw e
            case _: Throwable           => Nil
        if requests.nonEmpty then requested1(c, requests)
    }
    // 2b. Result types (`@proxiedResult`) and parameter types (`@proxiedParameter`) of the module's classes and objects
    // (phase-5 follow-up, CDI requirements RR-3 and RR-22).
    ids.foreach { cid =>
      val c = symbolsById(cid)
      if !c.flags.is(Flags.JavaDefined) && !isAnnotationClass(c) then
        try typeRequests(c)
        catch
          case e: VirtualMachineError => throw e
          case _: Throwable           => ()
    }
    // 3. reflectionProxyShapes: combinations known only at assembly (12.2).
    requested.foreach(fromSetting)

  /** The request of one class or trait of the module. */
  private def requested1(c: Symbol, requests: List[Request]): Unit =
    val tasty = tastyOf(c)
    val where = position(c, tasty)
    val names = requests.map(describeRequest(_, c)).distinct.mkString(", ")
    // Phase 6a (RR-30): the forms the requests need, the union of each request's.
    val wanted = requests.foldLeft(NoForms)((acc, r) => acc | formsOf(r.annotation))
    if traitLike(c) then
      // A trait's own shape is a delegating proxy: a request of the intercepted form only registers nothing for it.
      if wanted.delegating then
        verdictOf(c) match
          case Right(_) =>
            if register(List(c), where, "requested by " + names) then serializableInfo(c, List(c), names, tasty)
          case Left(r) =>
            report(Diagnostic.NotProxyable, "warning", c, tasty, "trait " + fullNameOf(c) + " carries " + names + ", which requests a proxy, but it is not proxyable: " + r + " (11.4)")
    else if !wanted.isEmpty then
      val (minimal, left) = if wanted.delegating then minimalSet(c) else (Nil, Nil)
      left.foreach { (t, r) =>
        report(Diagnostic.NotProxyable, "warning", c, tasty, "trait " + fullNameOf(t) + " of " + fullNameOf(c) + " is left out of its proxy shape: it is not proxyable: " + r + " (11.4)")
      }
      // Milestone 3: the class's own forms, a delegating class proxy (S5) and an intercepted subclass (S4); since phase
      // 6a only those its requests need.
      val forms = classForms(c, wanted, names)
      if minimal.isEmpty && forms.delegating.isLeft && forms.intercepted.isLeft then
        // Phase-5 follow-up (decision 4): only optional requests (`@proxied(optional = true)` on every route) leave the
        // judgement to the downstream framework: an info. Any other request, an interceptor binding among them, warns.
        val optional = requests.forall(r => optionalRequest(r.annotation))
        val missing  = List(
          if wanted.delegating then Some("no delegating class proxy (S5): " + forms.delegating.left.toOption.get) else None,
          if wanted.intercepted then Some("no intercepted subclass (S4): " + forms.intercepted.left.toOption.get) else None
        ).flatten
        report(Diagnostic.ProxyNotPossible, if optional then "info" else "warning", c, tasty,
          fullNameOf(c) + " carries " + names + ", which requests a proxy, but " +
            (if wanted.delegating then "it implements no proxyable trait or Java interface: a generated trait proxy needs one (11.5)." + undescribedTraits(c) + " It has "
             else "it requests the intercepted subclass only, and it has ") +
            missing.mkString("; and ") + "." +
            (if optional then " The request is optional (@proxied(optional = true)): no shape is registered, and the framework that requested it decides."
             else " Let it expose a trait for its contextual or intercepted members, or do without the proxy."))
      else
        val traitShape = minimal.nonEmpty && register(minimal, where, "of " + fullNameOf(c) + ", requested by " + names)
        serializableInfo(c, (if traitShape then minimal else Nil) ++ (if forms.delegating.isRight || forms.intercepted.isRight then List(c) else Nil), names, tasty)
        // A class with a trait shape is served by it; the index still records why it lacks a class form (`x u`, `x v`),
        // and `classShape` and `interceptable` say so at run time. Only without one is a missing form worth an info.
        // Phase 6a: and only for a form the requests need.
        if !traitShape then
          if wanted.delegating then forms.delegating.left.foreach { r =>
            report(Diagnostic.NoClassShape, "info", c, tasty,
              fullNameOf(c) + " carries " + names + ", which requests a proxy, but it has no delegating class proxy (S5): " + r + " (decision D2)")
          }
          if wanted.intercepted then forms.intercepted.left.foreach { r =>
            report(Diagnostic.NotInterceptable, "info", c, tasty,
              fullNameOf(c) + " carries " + names + ", which requests a proxy, but it has no intercepted subclass (S4): " + r + " (decision D1)")
          }
        val proxied    = if traitShape then minimal.flatMap(t => t :: This(t).tpe.baseClasses.filter(traitLike)).toSet else Set.empty[Symbol]
        val overridden = forms.delegating.toOption.getOrElse(Set.empty) ++ forms.intercepted.toOption.getOrElse(Set.empty)
        // Phase 6a, CDI requirement RR-19: interception requested, but only a delegating proxy can serve it (a trait shape
        // or S5, no S4): a call through `this` in the class's own code runs on the target and is not intercepted.
        if wanted.intercepted && forms.intercepted.isLeft && (traitShape || forms.delegating.isRight) then
          val delegated = forms.delegating.toOption.getOrElse(Set.empty[Symbol])
          val calls = selfInvocations(c, m => delegated(m) || proxied(m.owner) || m.allOverriddenSymbols.exists(o => proxied(o.owner)))
          if calls.nonEmpty then
            report(Diagnostic.SelfInvocation, "info", c, tasty,
              fullNameOf(c) + " carries " + names + ", which requests interception, but only a delegating proxy serves it (" +
                (if traitShape then "its trait shape" else "its delegating class proxy, S5") + "; no intercepted subclass: " +
                forms.intercepted.left.toOption.get + "), and its own code calls proxied members through this, which run on the target and are not intercepted: " +
                calls.mkString(", ") + " (RR-19)")
        // 11.5: a requesting annotation on a method that no proxied trait declares and no class proxy overrides is not
        // intercepted (R133).
        if traitShape || forms.delegating.isRight || forms.intercepted.isRight then
          requests.filter(r => r.on.maybeOwner == c && r.on.isDefDef).foreach { r =>
            if !r.on.allOverriddenSymbols.exists(o => proxied(o.owner)) && !overridden(r.on) then
              val why =
                if traitShape then
                  "no trait of its proxy shape [" + minimal.map(fullNameOf).sorted.mkString(", ") + "] declares it" +
                    (if overridden.nonEmpty then ", and its class proxies do not override it" else "")
                else "its class proxies do not override it"
              report(Diagnostic.NotIntercepted, "warning", r.on, tasty,
                fullNameOf(c) + "." + r.on.name + " carries @" + fullNameOf(r.annotation) + ", but " + why + ": calls to it do not go through the proxy and are not intercepted (11.5)")
          }

  // ---- Class proxies (generated proxies, milestone 3; decisions D1 to D4) --------------------------------------------

  /** The class forms of a class: for each, the members its generated class overrides, or why it has none. */
  private final case class ClassForms(delegating: Either[String, Set[Symbol]], intercepted: Either[String, Set[Symbol]])

  /** Each form [[classForms]] derived for a class, once, when first requested: a class can be requested by its own
    * annotations and by a producer's result type (phase 6a, RR-3).
    */
  private val formResults = mutable.HashMap.empty[Symbol, (Option[Either[String, Set[Symbol]]], Option[Either[String, Set[Symbol]]])]

  /** Why a form that no request needs was not generated (phase 6a, RR-30). */
  private val notRequestedForm = mutable.HashMap.empty[Symbol, (String, String)]

  /** Registers the delegating class proxy (S5, decision D2) and the intercepted subclass (S4, decision D1) of class `c`
    * where it can have them, of the forms `wanted` names (phase 6a), and records why not for each it has not (`x U`,
    * `x V`): the reason it cannot, or that no request needs it. `requestedBy` names the requests.
    */
  private def classForms(c: Symbol, wanted: Forms, requestedBy: String): ClassForms =
    val (s5Done, s4Done) = formResults.getOrElse(c, (None, None))
    var members: Either[String, List[(ProxyEntry, Option[String])]] = null
    def listed(): Either[String, List[(ProxyEntry, Option[String])]] =
      if members == null then
        members = extensionProblem(c) match
          case Some(r) => Left(r)
          case None    => classMembers(c)
      members
    val s5 = s5Done.orElse(
      if !wanted.delegating then None
      else Some(listed().flatMap(ms => delegatingClass(c, ms)).map { (shape, overridden) => out.proxyShapes(shape.key) = shape; overridden })
    )
    val s4 = s4Done.orElse(
      if !wanted.intercepted then None
      else if !symbolsById.contains(id(c)) then Some(Left("it is a class of another module, whose own module generates its intercepted subclass"))
      else Some(listed().flatMap(ms => interceptedClass(c, ms)).map { (i, overridden) => out.intercepted(binaryNameOf(c)) = i; overridden })
    )
    formResults(c) = (s5, s4)
    if !notRequestedForm.contains(c) then
      notRequestedForm(c) = (
        "it requests no delegating proxy: its requests (" + requestedBy + ") ask for the intercepted subclass only (@proxied(delegating = false))",
        "it requests no intercepted subclass: its requests (" + requestedBy + ") ask for a delegating proxy only"
      )
    val (noS5, noS4) = notRequestedForm(c)
    val delegating   = s5.getOrElse(Left(noS5))
    val intercepted  = s4.getOrElse(Left(noS4))
    if symbolsById.contains(id(c)) then out.classReasons(id(c)) = (delegating.left.toOption, intercepted.left.toOption)
    ClassForms(delegating, intercepted)

  /** Why no generated class can extend class `c`, if none can: neither form. */
  private def extensionProblem(c: Symbol): Option[String] =
    val f = c.flags
    def ctorProblem: Option[String] = chosenConstructor(c) match
      case Left(r) => Some(r)
      case Right(k) =>
        // Phase 6a (RR-28): the constructor @proxiedConstructor chose, else the primary one.
        val primary = k == c.primaryConstructor
        val which   = if primary then "its primary constructor" else "its constructor " + id(k) + ", which @proxiedConstructor chose,"
        if !k.exists then Some("it has no primary constructor")
        else if k.flags.is(Flags.Private) || k.flags.is(Flags.PrivateLocal) then Some(which + " is private, so no generated class can call it")
        else if !isPublic(k) then Some(which + " is not public: a generated class is constructed through a constructor its descriptor lists" +
          (if primary then "; a public constructor that carries @proxiedConstructor can be chosen instead (phase 6a)" else ""))
        else if constructorSpec(c).isEmpty && symbolsById.contains(id(c)) then
          Some(if primary then "its descriptor lists no primary constructor" else "its descriptor does not list its constructor " + id(k) + ", which @proxiedConstructor chose")
        else None
    if f.is(Flags.Module) then Some("it is an object")
    else if f.is(Flags.Final) then Some("it is final: no generated class can extend it")
    else if javaScriptTypeProblem(c).isDefined then javaScriptTypeProblem(c)
    else if f.is(Flags.Sealed) then Some("it is sealed: a generated class, in another file, cannot extend it")
    else if c.typeRef.baseClasses.contains(defn.AnyValClass) then Some("it is a value class")
    else if !isPublic(c) || !staticallyNested(c) || Renderer.path(id(c)).isEmpty then Some("it is not public at a stable path, so no generated class can extend it")
    else
      selfTypeProblem(c)
        .orElse(classTypeParameters(c).collectFirst { case (tp, lo, hi) if isHigherKinded(lo) || isHigherKinded(hi) =>
          "its type parameter " + tp.name + " is higher-kinded, which a generated class does not declare" })
        .orElse(ctorProblem)

  /** The primary constructor as the class's descriptor lists it. */
  private def primarySpec(c: Symbol): Option[com.anjunar.scalaee.reflection.internal.ConstructorSpec] =
    out.classes.find(_.id == id(c)).flatMap(_.spec.constructors.find(_.primary))

  /** The constructor the class proxies of class `c` call (phase 6a, CDI requirement RR-28): the one that carries
    * `@proxiedConstructor`, directly or through an annotation class (such as a container's `@Inject`), else the primary
    * constructor; or why there is none.
    */
  private def chosenConstructor(c: Symbol): Either[String, Symbol] =
    val marked = c.declarations.filter(k => k.isClassConstructor && k.annotations.exists { a =>
      val s = a.tpe.typeSymbol
      s.fullName == ProxiedConstructorClass || carriesMarker(ProxiedConstructorClass, s)
    })
    def shown(k: Symbol): String = "this(" + k.paramSymss.flatten.filter(_.isTerm).map(_.name).mkString(", ") + ")"
    marked match
      case Nil      => Right(c.primaryConstructor)
      case k :: Nil => Right(k)
      case ks       => Left("its constructors " + ks.map(shown).mkString(", ") + " all carry @proxiedConstructor: a generated class calls one constructor")

  /** The specification of the constructor [[chosenConstructor]] chose, from the descriptor of class `c` in this run. */
  private def constructorSpec(c: Symbol): Option[com.anjunar.scalaee.reflection.internal.ConstructorSpec] =
    chosenConstructor(c).toOption.flatMap(k => out.classes.find(_.id == id(c)).flatMap(_.spec.constructors.find(_.id == id(k))))

  /** The public members of class `c` that its descriptor and those of its described ancestors list, each with the
    * declaration a class proxy's override overrides and, where generated code cannot call it, why; members another
    * entry overrides left out. Or why they cannot be listed: a described ancestor class of another module (its module
    * records no members), or a trait of another module that is not proxyable.
    */
  private def classMembers(c: Symbol): Either[String, List[(ProxyEntry, Option[String])]] =
    try
      val found = This(c).tpe.baseClasses.filter(hasDescriptor).flatMap { b =>
        if symbolsById.contains(id(b)) then specEntries(b)
        else if traitLike(b) then
          membersOf(b) match
            case Right(es) => es.map(e => (e, None))
            case Left(r)   => throw new NotProxyable("its base trait " + fullNameOf(b) + " of another module records no members: it is not proxyable: " + r)
        else
          // Phase 6a (CDI requirement RR-29): the members another module's manifest records for its class.
          lookup.classMembers(binaryNameOf(b)) match
            case Some(records) => recordedClassMembers(b, records)
            case None =>
              throw new NotProxyable("its base class " + fullNameOf(b) + " is described by another module, which records no members for class proxies" +
                " (a module generated before phase 6a: rebuild it)")
      }
      val overriddenBy = found.flatMap(_._1.sym.allOverriddenSymbols).toSet
      Right(found.filterNot(e => overriddenBy(e._1.sym)).distinctBy(e => (e._1.sym, e._1.kind)))
    catch case e: NotProxyable => Left(e.reason)

  /** The members another module's manifest records for one of its classes (phase 6a, RR-29), each resolved to its
    * declaration in the class or one of its ancestors.
    */
  private def recordedClassMembers(b: Symbol, records: Vector[ClassMemberRecord]): List[(ProxyEntry, Option[String])] =
    val candidates = (b :: This(b).tpe.baseClasses).flatMap(x => x.declarations.filter(_.isTerm))
    records.toList.map { r =>
      candidates.find(m => id(m) == r.symbol) match
        case Some(sym) => (ProxyEntry(r.owner, r.kind, r.member, sym), r.problem)
        case None =>
          throw new NotProxyable("the module of its base class " + fullNameOf(b) + " records the member " + r.symbol + ", which its TASTy does not declare: rebuild that module")
    }

  /** Phase 6a (RR-29): the members of every described class of this run that a generated class of another module can
    * extend, for the build manifest (`c` records): public, not final, sealed, an object or an annotation class.
    */
  private def recordClassMembers(): Unit =
    symbolsById.keys.toList.sorted.foreach { cid =>
      val c = symbolsById(cid)
      val f = c.flags
      if !traitLike(c) && !f.is(Flags.Module) && !f.is(Flags.Final) && !f.is(Flags.Sealed) && isPublic(c) && !isAnnotationClass(c) &&
          !c.typeRef.baseClasses.contains(defn.AnyValClass) then
        try out.classMembers(cid) = specEntries(c).map((e, why) => ClassMemberRecord(e.owner, e.kind, e.member, id(e.sym), why)).toVector
        catch
          case e: VirtualMachineError => throw e
          case _: Throwable           => () // no records: a subclass in another module gets the reason "records no members"
    }

  /** The specification of a described class after the generator's validation (Generator.validate), without its
    * diagnostics; once per class (phase 6a: the class member records of RR-29 read it for every extendable class).
    */
  private val validatedSpecs = mutable.HashMap.empty[String, com.anjunar.scalaee.reflection.internal.ClassSpec]
  private def validatedSpec(d: Described): com.anjunar.scalaee.reflection.internal.ClassSpec =
    validatedSpecs.getOrElseUpdate(d.id, Generator.validate(d, mutable.ArrayBuffer.empty[Diagnostic]).spec)

  /** The members a class or trait of this run lists in its specification, resolved to their declarations. */
  private def specEntries(b: Symbol): List[(ProxyEntry, Option[String])] =
    val bid   = id(b)
    val d     = out.classes.find(_.id == bid).get
    val spec  = validatedSpec(d)
    val java  = b.flags.is(Flags.JavaDefined)
    val bases = This(b).tpe.baseClasses.drop(1)
    def ownerOf(inheritedFrom: Option[String]): Option[Symbol] = inheritedFrom match
      case Some(a) => bases.find(x => id(x) == a)
      case None    => Some(b)
    def member(owner: Symbol, memberId: String): Option[Symbol] = owner.declarations.find(m => m.isTerm && id(m) == memberId)
    def named(owner: Symbol, name: String): Option[Symbol]       = owner.declarations.find(m => m.isDefDef && m.name == name)
    val entries = List.newBuilder[(ProxyEntry, Option[String])]
    spec.properties.foreach { p =>
      ownerOf(p.inheritedFrom).foreach { owner =>
        member(owner, p.id).filterNot(isObjectMethod).foreach { getter =>
          entries += ((ProxyEntry(bid, ProxyMemberSpec.Get, p.id, getter), p.notReadable))
          val javaSetter = d.javaMembers.get(p.id).flatMap(_.set).filter(_.endsWith("(")).map(_.stripSuffix("("))
          // A setter that does not accept the getter's type is a method of its own (RR-S1, 1.1.0), proxied as one.
          val setter     = if java then javaSetter.flatMap(javaSetterOf(b, owner, _, getter)) else named(owner, p.name + "_=").filterNot(st => spec.methods.exists(_.id == id(st)))
          setter.foreach { st =>
            entries += ((ProxyEntry(bid, ProxyMemberSpec.Set, p.id, st), if p.setter < 0 then Some("its setter cannot be called by generated code") else None))
          }
        }
      }
    }
    spec.methods.foreach { m =>
      ownerOf(m.inheritedFrom).flatMap(member(_, m.id)).filterNot(isObjectMethod).foreach { sym =>
        entries += ((ProxyEntry(bid, ProxyMemberSpec.Invoke, m.id, sym), if m.index < 0 then Some(m.notInvocable.getOrElse("no reason recorded")) else None))
      }
    }
    entries.result()

  /** Ancestors whose construction is inert and whose members a class proxy leaves to the platform. */
  private val PlatformClasses = Set(
    "scala.Any", "scala.AnyRef", "java.lang.Object", "scala.Matchable", "scala.Product", "scala.Equals", "java.io.Serializable", "scala.Serializable"
  )

  /** The type parameters of the generated class of `c` (`X0`, … with bounds), and the names of `c`'s type parameters
    * there. Raises [[NotProxyable]] where a bound cannot be written.
    */
  private def classTypeParameterSources(c: Symbol): (Vector[String], (String, Int) => Option[String]) =
    val cid                                    = id(c)
    val names: (String, Int) => Option[String] = (o, i) => if o == cid then Some("X" + i) else None
    val tps = classTypeParameters(c).zipWithIndex.map { case ((tp, lo, hi), j) =>
      def bound(x: TypeRepr): String =
        Renderer.sourceWith(toType(x), names).getOrElse(throw new NotProxyable("a bound of its type parameter " + tp.name + " cannot be written in Scala source"))
      "X" + j + (if lo.typeSymbol == defn.NothingClass then "" else " >: " + bound(lo)) + (if hi.typeSymbol == defn.AnyClass then "" else " <: " + bound(hi))
    }
    (tps.toVector, names)

  /** `C[X0, X1]` for class `c`. */
  private def classParent(c: Symbol): String =
    val n = c.declaredTypes.count(_.isTypeParam)
    Renderer.path(id(c)).get + (if n == 0 then "" else (0 until n).map("X" + _).mkString("[", ", ", "]"))

  /** The delegating class proxy of class `c` (S5, decisions D2 to D4): a subclass constructed with placeholder arguments
    * (`null.asInstanceOf[T]`; a repeated parameter left out) that overrides every member a caller can reach and passes
    * it to its handle, like a trait proxy. Only when constructing the class cannot have an effect and every reachable
    * member is delegable. With the members it overrides; or why not.
    */
  private def delegatingClass(c: Symbol, entries: List[(ProxyEntry, Option[String])]): Either[String, (ProxyShapeOut, Set[Symbol])] =
    def fail(reason: String): Nothing = throw new NotProxyable(reason)
    try
      constructionProblem(c).foreach(fail)
      foreignStateProblem(c).foreach(fail)
      val problems = entries.map((e, why) => e.sym -> why).toMap
      This(c).tpe.baseClasses.foreach { b =>
        b.declarations.filter(t => t.isTypeDef && !t.isTypeParam && t.flags.is(Flags.Deferred)).foreach { t =>
          val seen = c.typeMember(t.name)
          if !seen.exists || seen.flags.is(Flags.Deferred) then
            fail("it has the abstract type member " + fullNameOf(b) + "." + t.name + ", which a delegating proxy cannot define")
        }
      }
      reachableMembers(c).foreach { m =>
        val where = fullNameOf(m.owner) + "." + m.name
        val f     = m.flags
        val packagePrivate = m.privateWithin.exists(q => q.typeSymbol.isPackageDef || q.typeSymbol.flags.is(Flags.Package))
        if packagePrivate && !f.is(Flags.Protected) then
          fail("its member " + where + " is package-private: a delegating proxy, generated in another package, cannot override it, and a call to it would run on the proxy, whose state is placeholders")
        else if !isPublic(m) then
          // Private and protected members are reachable from the class's own code only (an open issue); an abstract one
          // is one the proxy would have to implement.
          if f.is(Flags.Deferred) then fail("its abstract member " + where + " is not public: a delegating proxy cannot implement it")
        else if isObjectMethod(m) then
          if f.is(Flags.Final) then fail("its member " + where + " is final: a delegating proxy answers it by its ObjectMethods policy and must override it")
        else if m.name.contains("$default$") then
          if !defaultIsInert(m) then
            fail("the default argument " + m.name + " of " + fullNameOf(m.owner) + " runs code: it would be computed on the proxy, whose state is placeholders (decision D4)")
        else if m.name.contains("$") then () // compiler artefacts
        else if f.is(Flags.Final) && !f.is(Flags.Inline) then
          fail("its member " + where + " is " + finalKind(m) + ": a delegating proxy cannot override it, and a call to it would run on the proxy, whose state is placeholders")
        else if f.is(Flags.Inline) then
          fail("its member " + where + " is an inline method: its body is inlined at the call site and would run on the proxy, whose state is placeholders")
        else if m.isValDef && !f.is(Flags.Mutable) then
          fail("its member " + where + " is a " + (if f.is(Flags.Lazy) then "lazy val" else "val") + ": a delegating proxy cannot delegate a val per call; declare it as def (decision D3)")
        else if m.isValDef && !f.is(Flags.Deferred) then
          fail("its member " + where + " is a concrete var: a delegating proxy can override neither its getter nor its setter with methods; declare it a def and a def " + m.name + "_= (decision D3)")
        else if m.name.endsWith("_=") && m.owner.declarations.exists(v => v.isValDef && v.flags.is(Flags.Mutable) && !v.flags.is(Flags.Deferred) && v.name + "_=" == m.name) then
          () // the setter of a concrete var, reported with the var
        else
          problems.get(m) match
            case None      => fail("its member " + where + " is not described, so a delegating proxy cannot override it, and a call to it would run on the proxy")
            case Some(Some(why)) => fail("its member " + where + " cannot be called by generated code: " + why)
            case Some(None)      => ()
      }
      val (typeParameters, names) = classTypeParameterSources(c)
      val byNames = scala.collection.mutable.ArrayBuffer.empty[String]
      val placeholders = if constructorSpec(c).isEmpty then symbolPlaceholders(c, names, byNames) else constructorSpec(c).get.clauses.map { cl =>
        val args = cl.parameters.collect {
          case p if !p.tpe.isInstanceOf[Type.Repeated] => placeholder(p.name, p.tpe, names, byNames)
        }
        (if cl.kind != ClauseKind.Plain then "(using " else "(") + args.mkString(", ") + ")"
      }.mkString match
        case "" => "()"
        case s  => s
      // 1.0.2 (F-AS22): only what a caller can reach. The private and protected members `PrivateAccess` describes are
      // called by the class's own code, which runs on the instance the proxy delegates to; a generated override of
      // one would override nothing and fail to compile.
      val viewed = entries.filter((e, _) => isPublic(e.sym)).map((e, _) => Viewed(c, e))
      merged(viewed, Map(id(c) -> 0)) match
        case Left(r) => Left(r)
        case Right(list) =>
          val overrides = list.zipWithIndex.map { case ((_, src), k) => overrideText(src, k) }
          val members   = list.map((v, _) => ProxyMemberOut(v.e.owner, v.e.kind, v.e.member))
          Right((ProxyShapeOut(Vector(shapeInterface(c)), members.toVector, typeParameters, Vector(classParent(c) + placeholders), overrides.toVector, extendsClass = true,
            byNames = byNames.toVector), list.map(_._1.e.sym).toSet))
    catch case e: NotProxyable => Left(e.reason)

  /** The placeholder argument of an S5 for the constructor parameter `name` of type `t`: `null.asInstanceOf[T]`; for a
    * by-name parameter (phase 6a, ADR-006) the next by-name parameter `byName<k>` of the proxy class, its value type
    * added to `byNames`, because a placeholder expression passed to a by-name parameter would compile to a closure.
    */
  private def placeholder(name: String, t: Type, names: (String, Int) => Option[String], byNames: scala.collection.mutable.ArrayBuffer[String]): String =
    def source(u: Type): String =
      Renderer.sourceWith(u, names).getOrElse(throw new NotProxyable("the type of its constructor parameter " + name + " cannot be written in Scala source"))
    t match
      case Type.ByName(u) =>
        val s = source(u)
        // The proxy's creation names the value type outside the class, where the class's type parameters are unknown.
        if ClassTypeParameterName.findFirstIn(s).isDefined then
          throw new NotProxyable("the type of its by-name constructor parameter " + name + " names a type parameter of the class, which the creation of a delegating proxy cannot name")
        byNames += s
        "byName" + (byNames.size - 1)
      case other => "null.asInstanceOf[" + source(other) + "]"

  /** A type parameter of a proxy class as [[classTypeParameterSources]] names it (`X0`, `X1`, …) inside rendered source. */
  private val ClassTypeParameterName = """(?<![\w.$`])X\d+(?![\w$`])""".r

  /** The placeholder arguments of the primary constructor of a class of another module, whose descriptor this run does
    * not hold (phase 6a, RR-3), read from the constructor's signature: `(null.asInstanceOf[T], ...)(using ...)`, a
    * repeated parameter left out, as [[delegatingClass]] writes them from the descriptor.
    */
  private def symbolPlaceholders(c: Symbol, names: (String, Int) => Option[String], byNames: scala.collection.mutable.ArrayBuffer[String]): String =
    def fail(reason: String): Nothing = throw new NotProxyable(reason)
    val k       = chosenConstructor(c).fold(r => fail(r), identity)
    val clauses = k.paramSymss.filter(cl => cl.isEmpty || cl.head.isTerm)
    def types(t: TypeRepr): List[List[TypeRepr]] = t match
      case pt: PolyType   => types(pt.resType)
      case mt: MethodType => mt.paramTypes :: types(mt.resType)
      case _              => Nil
    val clauseTypes = types(This(c).tpe.memberType(k))
    if clauseTypes.size != clauses.size then fail("the clauses of its primary constructor cannot be read")
    clauses.zip(clauseTypes).map { (syms, tpes) =>
      val using = syms.headOption.exists(p => p.flags.is(Flags.Given) || p.flags.is(Flags.Implicit))
      val args = syms.zip(tpes).flatMap { (p, tr) =>
        toType(tr) match
          case _: Type.Repeated => None
          case t                => Some(placeholder(p.name, t, names, byNames))
      }
      (if using then "(using " else "(") + args.mkString(", ") + ")"
    }.mkString match
      case "" => "()"
      case s  => s

  /** The intercepted subclass of class `c` (S4, decision D1): constructed with the class's own constructor arguments,
    * so that the proxy is the instance; it overrides the public, non-final methods and parameterless `def`s the
    * descriptors list (not `val`s and `var`s, decision D3) and passes each call to its handle, or straight to `super`
    * while the handle, a body `val`, is still `null` during the class's constructor. With the members it overrides; or
    * why not.
    */
  private def interceptedClass(c: Symbol, entries: List[(ProxyEntry, Option[String])]): Either[String, (InterceptedOut, Set[Symbol])] =
    def fail(reason: String): Nothing = throw new NotProxyable(reason)
    try
      if c.flags.is(Flags.Abstract) then fail("it is abstract: the intercepted subclass is an instance of the class itself")
      val chosen = entries.collect {
        case (e, None) if e.kind != ProxyMemberSpec.Set && isPublic(e.sym) && !e.sym.isValDef && !e.sym.flags.is(Flags.Final) &&
            !e.sym.flags.is(Flags.Inline) && !e.sym.flags.is(Flags.Deferred) && !e.sym.name.endsWith("_=") => e
      }
      val (typeParameters, names) = classTypeParameterSources(c)
      val ctor = constructorSpec(c).get
      // The bounds of the class's type parameters: its type arguments where `newIntercepted` creates it.
      val bounds = classTypeParameters(c).map { case (tp, _, hi) =>
        if hi.typeSymbol == defn.AnyClass then "_root_.scala.Any"
        else Renderer.sourceWith(toType(hi), (_, _) => None).getOrElse(fail("the bound of its type parameter " + tp.name + " names a type parameter or cannot be written in Scala source"))
      }
      def outside(t: Type): String =
        Renderer.sourceWith(t, (o, i) => if o == id(c) then bounds.lift(i) else None).getOrElse(fail("the type " + t + " of a constructor parameter cannot be written in Scala source"))
      def inside(t: Type): String =
        Renderer.sourceWith(t, names).getOrElse(fail("the type " + t + " of a constructor parameter cannot be written in Scala source"))
      var j = 0
      val declared = StringBuilder()
      val passed   = StringBuilder()
      val created  = StringBuilder("(h)")
      val byNames  = Vector.newBuilder[(String, String)] // ADR-006: by-name arguments through ByNameCall, no closure
      var b = 0
      ctor.clauses.foreach { cl =>
        val prefix = if cl.kind != ClauseKind.Plain then "using " else ""
        val ds = ArrayBuffer.empty[String]
        val ps = ArrayBuffer.empty[String]
        val cs = ArrayBuffer.empty[String]
        cl.parameters.foreach { p =>
          val n   = "c" + j
          val arg = "args(" + j + ")"
          // 10.5: an array of a type parameter erases to Object and may be a primitive array; since 1.1.0 (RR-V2) also
          // where the array type is annotated (`Array[T] @A`).
          val arrayElement = Renderer.unannotated(p.tpe) match
            case Type.Applied(Type.Class(a), Seq(e @ Type.Param(_, _))) if a.value == "scala/Array#" => Some(e)
            case _                                                                                   => None
          p.tpe match
            case Type.ByName(u) =>
              ds += n + ": => " + inside(u); ps += n; cs += "byName" + b; byNames += ((arg, outside(u))); b += 1
            case Type.Repeated(e) =>
              ds += n + ": " + inside(e) + "*"; ps += n + "*"; cs += arg + ".asInstanceOf[_root_.scala.collection.immutable.Seq[" + outside(e) + "]]*"
            case t if arrayElement.isDefined =>
              ds += n + ": " + inside(t); ps += n; cs += "`$reflectionArray`[" + outside(arrayElement.get) + "](" + arg + ")"
            case t =>
              ds += n + ": " + inside(t); ps += n; cs += arg + ".asInstanceOf[" + outside(t) + "]"
          j += 1
        }
        declared ++= "(" ++= prefix ++= ds.mkString(", ") ++= ")"
        passed ++= "(" ++= prefix ++= ps.mkString(", ") ++= ")"
        created ++= "(" ++= prefix ++= cs.mkString(", ") ++= ")"
      }
      merged(chosen.map(Viewed(c, _)), Map(id(c) -> 0)) match
        case Left(r) => Left(r)
        case Right(list) =>
          // A member whose terminal call cannot be written (a bound that names a type parameter) is not intercepted.
          val usable    = list.filter(_._2.superArray.isDefined)
          val overrides = usable.zipWithIndex.map { case ((_, src), k) => interceptedOverrideText(src, k) }
          val cases     = usable.map(_._2.superArray.get)
          val members   = usable.map((v, _) => ProxyMemberOut(v.e.owner, v.e.kind, v.e.member))
          Right((
            InterceptedOut(shapeInterface(c), members.toVector, typeParameters, declared.toString, classParent(c) + passed.toString,
              overrides.toVector, cases.toVector, if bounds.isEmpty then "" else bounds.mkString("[", ", ", "]"), created.toString,
              byNames.result(), Some(ctor.id).filterNot(_ => ctor.primary)),
            usable.map(_._1.e.sym).toSet
          ))
    catch case e: NotProxyable => Left(e.reason)

  /** The override of member `k` of an intercepted subclass: straight to `super` while the handle is `null` (calls of the
    * class's own constructor), else as a proxy's override.
    */
  private def interceptedOverrideText(src: OverrideSource, k: Int): String =
    val sb   = new StringBuilder
    val args = if src.arguments.isEmpty then "_root_.com.anjunar.scalaee.reflection.spi.ProxyHandle.NoArguments" else "a"
    val call = "`$h`.invoke(this, " + k + ", " + args + ")"
    sb ++= "  " ++= src.head ++= ": " ++= src.result ++= " =\n"
    sb ++= "    if `$h` eq null then " ++= src.superDirect ++= "\n"
    sb ++= "    else\n"
    if src.arguments.nonEmpty then
      sb ++= "      val a = new _root_.scala.Array[_root_.scala.Any](" ++= src.arguments.size.toString ++= ")\n"
      src.arguments.zipWithIndex.foreach((e, i) => sb ++= "      a(" ++= i.toString ++= ") = " ++= e ++= "\n")
    if src.unit then sb ++= "      " ++= call ++= "\n      ()\n"
    else sb ++= "      " ++= call ++= ".asInstanceOf[" ++= src.result ++= "]\n"
    sb.toString

  /** The members of class `c` and its ancestors that no other declaration overrides, but those of `Any`, `AnyRef` and
    * `Matchable`: what a caller can reach on an instance.
    */
  private def reachableMembers(c: Symbol): List[Symbol] =
    val all = This(c).tpe.baseClasses.filterNot(b => b == defn.AnyClass || b == defn.ObjectClass || b.fullName == "scala.Matchable")
    val declared   = all.flatMap(b => b.declarations.filter(m => m.isTerm && !m.isClassConstructor && !m.flags.is(Flags.Module)))
    val overridden = declared.flatMap(_.allOverriddenSymbols).toSet
    declared.filterNot(overridden)

  /** The class definition of `b` from its TASTy, if it can be read. */
  private def classTree(b: Symbol): Option[ClassDef] =
    try b.tree match
      case cd: ClassDef => Some(cd)
      case _            => None
    catch
      case e: VirtualMachineError => throw e
      case _: Throwable           => None

  /** Whether `qual` is the instance itself: `this`, a self alias of the class (`selves`), or with `orSuper` `super`. */
  private def isThis(qual: Term, selves: Set[Symbol], orSuper: Boolean): Boolean = qual match
    case This(_)            => true
    case Super(_, _)        => orSuper
    case Typed(e, _)        => isThis(e, selves, orSuper)
    case Inlined(_, Nil, e) => isThis(e, selves, orSuper)
    case i: Ident           => selves(i.symbol)
    case _                  => false

  /** The trees of class `b` and of its companion object whose code an instance of `b` can run or be handed to. */
  private def bodiesOf(b: Symbol): List[(ClassDef, Symbol)] =
    val companion = b.companionModule
    val objectClass = if companion.exists && !companion.isNoSymbol then Some(companion.moduleClass) else None
    (classTree(b).map(_ -> b) ++ objectClass.flatMap(o => classTree(o).map(_ -> o))).toList

  /** Why a delegating proxy of class `c` would be observed through another instance's state (phase 6a, 11.7 of
    * docs/proxies/generated-proxies.md), if it would: the code of `c`, of one of its ancestor classes or of their
    * companion objects reads, writes or calls a member that is not public, which no proxy overrides, on an instance
    * other than `this`. When that instance is the proxy (an argument, `equals` with the proxy), the member runs on the
    * proxy, whose state is placeholders. Code that cannot be read counts as clean: the construction check refuses an
    * ancestor class it cannot read, and a companion object holds no instance state.
    */
  private def foreignStateProblem(c: Symbol): Option[String] =
    val classes = This(c).tpe.baseClasses.filterNot(b => PlatformClasses(b.fullName) || b.flags.is(Flags.JavaDefined))
    val owners  = classes.toSet
    classes.iterator.flatMap(bodiesOf).flatMap { (cd, b) =>
      val selves = cd.self.map(_.symbol).toSet
      var found  = Option.empty[String]
      val walk = new TreeTraverser:
        override def traverseTree(tree: Tree)(owner: Symbol): Unit =
          if found.isEmpty then
            tree match
              case s @ Select(qual, _)
                  if s.symbol.isTerm && owners(s.symbol.owner) && !isPublic(s.symbol) && !s.symbol.isClassConstructor &&
                    !s.symbol.flags.is(Flags.Module) && !isThis(qual, selves, orSuper = true) =>
                val what = if s.symbol.flags.is(Flags.Protected) then "protected" else if s.symbol.privateWithin.nonEmpty then "qualified private" else "private"
                found = Some("the code of " + fullNameOf(b) + " reaches the " + what + " member " + fullNameOf(s.symbol.owner) + "." + s.symbol.name +
                  " of an instance other than this" + lineOf(s) + ": no proxy overrides it, so when that instance is a delegating proxy it runs on the proxy, whose state is placeholders (phase 6a)")
              case _ => ()
            super.traverseTree(tree)(owner)
      cd.body.foreach(st => walk.traverseTree(st)(b))
      found
    }.nextOption()

  /** The calls in the own method bodies of class `c` through `this` (written or implicit, not `super`) of members that
    * `proxied` accepts, as "caller calls callee (line n)", each once (phase 6a, CDI requirement RR-19).
    */
  private def selfInvocations(c: Symbol, proxied: Symbol => Boolean): List[String] =
    classTree(c).toList.flatMap { cd =>
      val selves = cd.self.map(_.symbol).toSet
      val found  = mutable.LinkedHashSet.empty[String]
      cd.body.foreach {
        case d: DefDef if !d.symbol.isClassConstructor && !d.symbol.flags.is(Flags.Synthetic) =>
          val walk = new TreeTraverser:
            override def traverseTree(tree: Tree)(owner: Symbol): Unit =
              tree match
                case s @ Select(qual, _) if s.symbol.isDefDef && isThis(qual, selves, orSuper = false) && proxied(s.symbol) =>
                  found += d.name + " calls " + s.symbol.name + lineOf(s)
                case i: Ident if i.symbol.isDefDef && i.symbol.owner.isClassDef && !i.symbol.owner.flags.is(Flags.Module) && proxied(i.symbol) =>
                  found += d.name + " calls " + i.symbol.name + lineOf(i)
                case _ => ()
              super.traverseTree(tree)(owner)
          d.rhs.foreach(r => walk.traverseTree(r)(d.symbol))
        case _ => ()
      }
      found.toList
    }

  /** `scala.compiletime.uninitialized`, however its package object is named in the symbol's full name. */
  private def isUninitialized(s: Symbol): Boolean =
    s.name == "uninitialized" && s.maybeOwner.fullName.startsWith("scala.compiletime")

  /** Whether the default getter `m` returns an inert value (decision D4). */
  private def defaultIsInert(m: Symbol): Boolean =
    try m.tree match
      case d: DefDef => d.rhs.forall(inertValue)
      case _         => false
    catch
      case e: VirtualMachineError => throw e
      case _: Throwable           => false

  /** Why constructing class `c` with placeholder arguments may have an effect (decision D4), if it may: the body and the
    * superclass constructor arguments of `c` and of every ancestor class, the initialisers of its traits. A Java
    * superclass other than `Object` cannot be read, so it counts as not inert.
    */
  private def constructionProblem(c: Symbol): Option[String] =
    chosenConstructorProblem(c).orElse(This(c).tpe.baseClasses.iterator.flatMap { b =>
      if PlatformClasses(b.fullName) then None
      else if traitLike(b) then initialiserProblem(b)
      else if b.flags.is(Flags.JavaDefined) then
        Some("its superclass " + fullNameOf(b) + " is a Java class, whose constructor cannot be read, so it is not known to be inert (decision D4)")
      else classBodyProblem(b)
    }.nextOption())

  /** Why the constructor [[chosenConstructor]] chose, if it is a secondary one, may have an effect (phase 6a, RR-28): its
    * body must be the call of another constructor of the class with inert arguments (its own parameters, literals, the
    * allowlist of decision D4), nothing else.
    */
  private def chosenConstructorProblem(c: Symbol): Option[String] =
    chosenConstructor(c).toOption.filter(k => k.exists && k != c.primaryConstructor).flatMap { k =>
      val which = "its constructor " + id(k) + ", which @proxiedConstructor chose,"
      val tree =
        try Some(k.tree)
        catch
          case e: VirtualMachineError => throw e
          case _: Throwable           => None
      def inert(t: Term): Boolean = t match
        case Typed(e, _)        => inert(e)
        case Inlined(_, Nil, e) => inert(e)
        case i: Ident if i.symbol.flags.is(Flags.Param) && i.symbol.owner == k => true
        case other => inertValue(other)
      def selfCall(t: Term): Option[List[Term]] = t match
        case Apply(fn, as) if fn.symbol.isClassConstructor => Some(selfArgs(fn) ++ as)
        case _                                             => None
      def selfArgs(t: Term): List[Term] = t match
        case Apply(fn, as)    => selfArgs(fn) ++ as
        case TypeApply(fn, _) => selfArgs(fn)
        case _                => Nil
      tree match
        case Some(d: DefDef) =>
          val stats = d.rhs match
            case Some(Block(ss, Literal(UnitConstant()))) => ss
            case Some(Block(ss, e))                     => ss :+ e
            case Some(e)                                => List(e)
            case None                                   => Nil
          stats match
            case List(call: Term) if selfCall(call).exists(_.forall(inert)) => None
            case _ =>
              Some(which + " runs code" + stats.headOption.fold("")(lineOf) + ", and a delegating proxy runs it with placeholder arguments (decision D4: only the call of another constructor with its parameters, literals and empty collections, atomics and locks of a fixed list is inert)")
        case _ => Some(which + " cannot be read, so it is not known to be inert (decision D4)")
    }

  /** Why the construction of class `b` itself (its body and the arguments it passes to its superclass) may have an
    * effect. A reference to one of its constructor parameters is inert: placeholders are only stored.
    */
  private def classBodyProblem(b: Symbol): Option[String] =
    val tree =
      try b.tree match
        case cd: ClassDef => Some(cd)
        case _            => None
      catch
        case e: VirtualMachineError => throw e
        case _: Throwable           => None
    tree match
      case None => Some("the initialiser of " + fullNameOf(b) + " cannot be read, so it is not known to be inert (decision D4)")
      case Some(cd) =>
        def inert(t: Term): Boolean = t match
          case Typed(e, _)        => inert(e)
          case Inlined(_, Nil, e) => inert(e)
          case This(_)            => true
          case Ident(_) | Select(_, _) =>
            val s = t.symbol
            inertValue(t) || (s.flags.is(Flags.ParamAccessor) && s.owner == b) ||
              (s.flags.is(Flags.Param) && s.owner == b.primaryConstructor) || isUninitialized(s)
          case other => inertValue(other)
        def arguments(t: Tree): List[Term] = t match
          case Apply(fn, args)    => arguments(fn) ++ args
          case TypeApply(fn, _)   => arguments(fn)
          case Block(Nil, e)      => arguments(e)
          case _                  => Nil
        val superArgument = cd.parents.flatMap(arguments).find(a => !inert(a))
        val statement = cd.body.iterator.flatMap {
          case _: DefDef | _: TypeDef | _: ClassDef | _: Import | _: Export => None
          case v: ValDef =>
            val f = v.symbol.flags
            if f.is(Flags.Deferred) || f.is(Flags.Lazy) || f.is(Flags.Module) then None
            else v.rhs.filterNot(inert).map(_ => "initialises " + v.name + " with code" + lineOf(v))
          case other => Some("runs a statement" + lineOf(other))
        }.nextOption()
        superArgument.map(a => "the constructor of " + fullNameOf(b) + " passes code to its superclass" + lineOf(a) + ", and a delegating proxy runs it with placeholder arguments (decision D4)")
          .orElse(statement.map(p => "the initialiser of " + fullNameOf(b) + " " + p + ", and a delegating proxy runs it with placeholder arguments (decision D4: only literals, constructor parameters and empty collections, atomics and locks of a fixed list are inert)"))

  /** The requests of a class's or object's own members for the shapes of their result types (`@proxiedResult`) and of
    * their parameters' types, constructors included (`@proxiedParameter`); phase-5 follow-up.
    */
  private def typeRequests(c: Symbol): Unit =
    val tasty = tastyOf(c)
    def names(as: List[Symbol]): String = as.map(a => "@" + fullNameOf(a)).mkString(", ")
    c.declarations.foreach { m =>
      if m.isTerm && !m.flags.is(Flags.Module) then
        if !m.isClassConstructor then
          val results = m.annotations.map(_.tpe.typeSymbol).filter(requestingResult).distinct
          if results.nonEmpty then
            val result = signatureTypes(m)._2
            requestType(result, m, tasty, Diagnostic.ResultNotProxyable,
              fullNameOf(c) + "." + m.name + " carries " + names(results) + ", which requests the proxy shape of its result type " + result.show,
              "requested by the result type of " + fullNameOf(c) + "." + m.name, results.forall(optionalVia(ProxiedResultClass, _)), classProxy = true)
        if m.isDefDef then
          val params   = m.paramSymss.flatten.filter(_.isTerm)
          val requests = params.map(p => p.annotations.map(_.tpe.typeSymbol).filter(requestingParameter).distinct)
          // The signature only where a parameter requests: computing it for every method of the module cost about 3 % of
          // the generator's time on the synthetic module.
          val types = if requests.exists(_.nonEmpty) then signatureTypes(m)._1 else Nil
          if requests.exists(_.nonEmpty) && params.size == types.size then
            params.zip(types).zip(requests).foreach { case ((p, tpe), own) =>
              if own.nonEmpty then
                val owner = if m.isClassConstructor then fullNameOf(c) else fullNameOf(c) + "." + m.name
                requestType(tpe, p, tasty, Diagnostic.ParameterNotProxyable,
                  "parameter " + p.name + " of " + owner + " carries " + names(own) + ", which requests the proxy shape of its type " + tpe.show,
                  "requested by parameter " + p.name + " of " + owner, own.forall(optionalVia(ProxiedParameterClass, _)), classProxy = false)
            }
    }
    classTypeArgumentRequests(c).foreach { case (arg, tp, on, optional) =>
      val whereName = if on == c then fullNameOf(c) else fullNameOf(c) + "." + on.name
      val ownerName = fullNameOf(tp.owner) + "[" + tp.name + "]"
      requestType(arg, on, tasty, Diagnostic.ResultNotProxyable,
        whereName + " instantiates " + ownerName + " with " + arg.show + ", which requests its proxy shape",
        "requested by type argument " + ownerName + " in " + whereName, optional, classProxy = true)
    }

  /** Registers the shape of a requested type (R132 if no proxy class can implement it), or reports why it has none: a
    * warning, an info if the request is optional (phase 6a, Q-45). With `classProxy` (a result type, phase 6a, RR-3) a
    * class without proxyable trait gets its delegating class proxy (S5) where it can have one.
    */
  private def requestType(t: TypeRepr, on: Symbol, tasty: String, code: String, what: String, requestedBy: String, optional: Boolean,
      classProxy: Boolean): Unit =
    shapeOfType(t) match
      case Right(traits) => register(traits, position(on, tasty), requestedBy)
      case Left(reason) =>
        val s5 = if classProxy then delegatingOfType(t, requestedBy) else None
        if !s5.exists(_.isRight) then
          report(code, if optional then "info" else "warning", on, tasty, what + ", but " + reason +
            s5.flatMap(_.left.toOption).fold("")(r => "; and it has no delegating class proxy (S5): " + r) +
            (if optional then ". The request is optional: no proxy is registered, and the framework that requested it decides" else "") + " (11.4)")

  /** The delegating class proxy (S5) of a requested class type, registered where it can be (phase 6a, RR-3), or why
    * not; `None` for a type that is no class (a trait, a type parameter, an intersection).
    */
  private def delegatingOfType(t: TypeRepr, requestedBy: String): Option[Either[String, Set[Symbol]]] =
    t.dealias match
      case _: AndType | _: ParamRef => None
      case other =>
        val s = other.typeSymbol
        if !s.isClassDef || s.isTypeParam || s.isAbstractType || traitLike(s) || !hasDescriptor(s) then None
        else Some(classForms(s, Forms(delegating = true, intercepted = false), requestedBy).delegating)

  /** The traits a requested type stands for: a proxyable trait or Java interface itself; for a class, the minimal set of
    * proxyable traits it implements; for an intersection, those of its parts. Or why there are none.
    */
  private def shapeOfType(t: TypeRepr): Either[String, List[Symbol]] =
    t.dealias match
      case AndType(a, b) =>
        for
          x <- shapeOfType(a)
          y <- shapeOfType(b)
        yield (x ++ y).distinct
      case _: ParamRef => Left("it is a type parameter, not a class or trait type")
      case other =>
        val s = other.typeSymbol
        if s.isTypeParam || s.isAbstractType then Left("it is a type parameter or abstract type, not a class or trait type")
        else if !s.isClassDef then Left("it is not a class or trait type")
        else if traitLike(s) then verdictOf(s).left.map(r => fullNameOf(s) + " is not proxyable: " + r).map(_ => List(s))
        else
          val (minimal, left) = minimalSet(s)
          if minimal.nonEmpty then Right(minimal)
          else
            Left(fullNameOf(s) + " implements no proxyable trait or Java interface" +
              left.map((x, r) => "; " + fullNameOf(x) + " is not proxyable: " + r).mkString + undescribedTraits(s))

  /** One entry of `reflectionProxyShapes`: trait names, or the name of one class whose shape is meant. */
  private def fromSetting(names: List[String]): Unit =
    val label   = names.mkString("[", ", ", "]")
    val where   = "reflectionProxyShapes"
    def warn(code: String, message: String): Unit = out.diagnostics += Diagnostic(code, "warning", where, "entry " + label + ": " + message)
    val symbols = names.map(n => (n, resolveSettingName(n)))
    symbols.collect { case (n, None) => n }.foreach(n => warn(Diagnostic.ProxyShapeSetting, n + " is no class, trait or Java interface on the classpath"))
    val found = symbols.flatMap(_._2)
    if found.size == names.size && found.nonEmpty then
      val traits =
        if found.size == 1 && !traitLike(found.head) then
          val (minimal, left) = minimalSet(found.head)
          left.foreach((t, r) => warn(Diagnostic.NotProxyable, "trait " + fullNameOf(t) + " is left out of the shape: it is not proxyable: " + r + " (11.4)"))
          if minimal.isEmpty then warn(Diagnostic.ProxyNotPossible, fullNameOf(found.head) + " implements no proxyable trait or Java interface (11.5)")
          minimal
        else
          val problems = found.flatMap { t =>
            if !traitLike(t) then Some(fullNameOf(t) + " is not a trait or Java interface")
            else verdictOf(t).left.toOption.map(r => fullNameOf(t) + " is not proxyable: " + r)
          }
          problems.foreach(p => warn(Diagnostic.NotProxyable, "not registered: " + p + " (11.4)"))
          if problems.isEmpty then found else Nil
      if traits.nonEmpty then register(traits, where, "declared with reflectionProxyShapes")

  /** A name of `reflectionProxyShapes`: a Scala full name (`com.acme.Outer.Inner`) or a JVM binary name
    * (`com.acme.Outer$Inner`). Resolved by walking packages, objects and classes from the root: `Symbol.requiredClass`
    * of a name that does not exist enters a stub that fails the whole inspector run ("Bad symbolic reference").
    */
  private def resolveSettingName(n: String): Option[Symbol] =
    def safe(f: => Symbol): Option[Symbol] =
      try Option(f).filter(s => !s.isNoSymbol && s.exists)
      catch
        case e: VirtualMachineError => throw e
        case _: Throwable           => None
    def term(owner: Symbol, name: String): Option[Symbol] =
      safe(owner.fieldMember(name)).orElse(if owner.isPackageDef then safe(owner.declarations.find(d => d.isTerm && d.name == name).getOrElse(Symbol.noSymbol)) else None)
    def tpe(owner: Symbol, name: String): Option[Symbol] =
      safe(owner.typeMember(name)).filter(_.isClassDef)
        .orElse(if owner.isPackageDef then safe(owner.declarations.find(d => d.isClassDef && d.name == name).getOrElse(Symbol.noSymbol)) else None)
    def walk(owner: Symbol, segs: List[String]): Option[Symbol] = segs match
      case Nil          => None
      case last :: Nil  => tpe(owner, last)
      case s :: rest =>
        term(owner, s).flatMap { t =>
          if t.isPackageDef then walk(t, rest)
          else if t.flags.is(Flags.Module) then walk(t.moduleClass, rest)
          else None
        }.orElse(tpe(owner, s).flatMap(c => walk(c, rest)))
    val segments = n.replace('$', '.').split('.').toList.filter(_.nonEmpty)
    walk(defn.RootPackage, segments)

  /** The traits a class implements that have no descriptor, outside the Scala and Java platforms, for R130. */
  private def undescribedTraits(c: Symbol): String =
    val platform = Seq("scala.", "java.", "javax.", "jdk.")
    val names = This(c).tpe.baseClasses.drop(1)
      .filter(b => traitLike(b) && !hasDescriptor(b) && !platform.exists(p => b.fullName.startsWith(p)))
      .map(fullNameOf)
    if names.isEmpty then "" else " Traits without descriptor, which no proxy class can dispatch (11.3): " + names.mkString(", ") + "."
