package com.anjunar.scalaee.reflection.compiler

import com.anjunar.scalaee.reflection.ClassKind
import com.anjunar.scalaee.reflection.internal.{ClassSpec, IndexEntry}

/** One described class as the generator holds it (architecture document 4.1, 4.2 item 3): the shared specification
  * model of `com.anjunar.scalaee.reflection.spi` (the index entry and the class specification, exactly what is encoded) plus what
  * only the build needs and what is source text rather than data. There is no second model of the class.
  *
  * @param entry       the module index entry
  * @param spec        the class specification
  * @param classTokens source text of the class literal at each class-token position the specification refers to
  *                    (`spec.runtimeClass`, `ParameterSpec.runtimeClass`, `PropertySpec.runtimeClass`); position 0 is
  *                    the described class. Rendered as the generated `classes` array.
  * @param tasty       path of the `.tasty` file relative to the class directory, with `/`
  * @param fileStem    name of the `.tasty` file without extension; the generated file is `<fileStem>$$Reflection.scala`
  * @param positions   source position (`path:line:column`) of each constructor, property and method, by `SymbolId`,
  *                    for diagnostics
  * @param accessor    source text of the class author's private accessor in the companion (ADR-027), for example
  *                    `_root_.ext.OrderRecord.`derived$PrivateAccess``; defined exactly when `spec.accessorLayout` is
  * @param privateIndex the accessor's index of every private or protected member, by `SymbolId` (`PrivateLayout`)
  * @param defaultGetters for every public constructor and method that declares defaults, by `SymbolId`: the source names
  *                     of its default getters by flattened parameter position, or why they cannot be called (10.3)
  * @param companion    source path of the companion object, which holds the constructors' default getters
  * @param annotationVarargs the repeated parameters, by name, of the annotation classes whose typed instances this
  *                     class's metadata creates (top level or nested), by `SymbolId`: the emitter passes their
  *                     arguments as `name = Seq(...)*` (phase 2)
  * @param javaMembers  for a Java class or its statics companion (7.4; phase 2): the source of each operation the
  *                     emitter writes, by property or method id, where it is not `t.<name>`: a Java bean property's getter
  *                     and setter call, a static member's path
  * @param opaques      the underlying type of every opaque type the module's described signatures use, by `SymbolId`,
  *                     its own type parameters as `Param(<opaque type>, i)` (phase 6): validation erases a parameter of
  *                     an opaque type to the erasure of its underlying type (6.9, CDI RR-20)
  * @param generic      the constructors, properties and methods, by `SymbolId`, that the emitter dispatches through a
  *                     generic helper ([[Generic]]; phase 6): set by the generator's validation
  * @param metadataIn   the package of the metadata class where it is not the class's own: the module's generated
  *                     package for a Java class adopted from a class file (phase 6a, RR-15)
  */
final case class Described(
    entry: IndexEntry,
    spec: ClassSpec,
    classTokens: Vector[String],
    tasty: String,
    fileStem: String,
    positions: Map[String, String],
    accessor: Option[String] = None,
    privateIndex: Map[String, Int] = Map.empty,
    defaultGetters: Map[String, Either[String, Map[Int, String]]] = Map.empty,
    companion: Option[String] = None,
    annotationVarargs: Map[String, Set[String]] = Map.empty,
    javaMembers: Map[String, JavaMember] = Map.empty,
    opaques: Map[String, com.anjunar.scalaee.reflection.Type] = Map.empty,
    generic: Set[String] = Set.empty,
    metadataIn: Option[String] = None
):
  def id: String         = spec.id
  def isObject: Boolean  = spec.kind == ClassKind.Object
  def packageName: String =
    val dot = spec.binaryName.lastIndexOf('.')
    if dot < 0 then "" else spec.binaryName.substring(0, dot)

  /** Last segment of the binary name; the metadata class is `<simpleBinaryName>$$Reflection`. */
  def simpleBinaryName: String = spec.binaryName.substring(spec.binaryName.lastIndexOf('.') + 1)

  /** The package of the metadata class: the class's own, or for a Java class adopted from its class file (phase 6a,
    * RR-15) the module's generated package, because `java.*` and the packages of named JDK modules cannot hold it.
    */
  def metadataPackage: String = metadataIn.getOrElse(packageName)

  /** The metadata class is `<metadataName>$$Reflection`: the simple binary name, or the whole binary name with `_` for
    * `.` where the class is relocated ([[metadataIn]]).
    */
  def metadataName: String = if metadataIn.isDefined then spec.binaryName.replace('.', '_') else simpleBinaryName

  def position(memberId: String): String = positions.getOrElse(memberId, tasty)

/** How generated code reaches a member of a Java class (7.4; phase 2): `get` and `set` are the receiver-relative calls of
  * a property (`getName()`, `setName(`), `static` the path that replaces the receiver for a static member
  * (`_root_.jx.Bean`).
  */
final case class JavaMember(get: Option[String] = None, set: Option[String] = None, static: Option[String] = None)

/** A Java annotation on a described element (ADR-022; phase 2 milestone 4): not part of the model, listed in the
  * generator's report so that nothing is dropped unnoticed (8, R103).
  *
  * @param element        `SymbolId` of the element; a parameter as `<executable>(<name>)`
  * @param annotationType `SymbolId` of the Java annotation interface
  * @param position       source position, or the `.tasty` or `.class` path where the element has none
  */
final case class JavaAnnotationUse(element: String, annotationType: String, position: String)

/** A build diagnostic (12.5). `position` is `path:line:column` with the path as recorded in TASTy (relative to the
  * source root), or the `.tasty` path when the symbol has no position.
  */
final case class Diagnostic(code: String, severity: String, position: String, message: String):
  def render: String = severity + " " + code + " " + position + ": " + message.split('\n').map(_.trim).mkString(" ")

object Diagnostic:
  /** A member is described but cannot be invoked: its signature is outside the renderable subset. */
  val NotInvocable = "R101"

  /** An annotation argument is outside the supported subset (8.6): structural value kept, no typed instance. */
  val AnnotationNotEvaluable = "R102"

  /** A Java annotation was skipped (ADR-022). */
  val JavaAnnotation = "R103"

  /** An inner class of class instances (nested in a class or trait) was found; it is not described (7.4). Classes nested
    * in objects are described (milestone 3c).
    */
  val NestedClass = "R104"

  /** A property type cannot be rendered for its setter; the property is described as read-only. */
  val NotWritable = "R105"

  /** The companion holds a `PrivateAccess` the generator cannot use (ADR-027): a polymorphic given from `derives` on a
    * generic class, an accessor for another type, or more than one accessor. Private members stay undescribed. (R106
    * and R107 were the dynamic backend's, removed by ADR-026; their meaning in docs/ap0r stays.)
    */
  val PrivateAccessUnusable = "R108"

  /** An executable declares defaults, but generated code cannot fill them (10.3): more than 64 parameters, a default
    * getter that is not public or has an unexpected signature, or a default that depends on a by-name parameter. The
    * executable stays invocable with every argument given.
    */
  val DefaultsNotFillable = "R109"

  /** A case-class property is a parameter of `copy`, but its type is outside the renderable subset: not updatable. */
  val NotUpdatable = "R110"

  /** A class or a `.tasty` file the generator cannot read (R4): the inspector reports errors for the file, or the
    * extraction of the class fails. It is not described; the rest of the module is (docs/phase1/completion.md,
    * milestone 7).
    */
  val Unreadable = "R111"

  /** A property is described but the generated class has no getter for it (its class has a higher-kinded type parameter,
    * or its type is a context function type; milestone 8): `get` raises `NotInvocableException`.
    */
  val NotReadable = "R112"

  /** A class whose class literal cannot be written (a higher-kinded type parameter with a bound that refers to the
    * class's type parameters, milestone 8): not described. Since phase 6 only where the lambda to `Nothing` of
    * `Renderer.literalArgument` cannot be written either (the parameter's own parameters are higher-kinded, or it has a
    * lower bound).
    */
  val NoClassLiteral = "R113"

  /** An experimental class (`@experimental` on it or an owner), which generated code cannot reference: not described
    * (milestone 8). Experimental members, and members whose signature mentions an experimental definition, are described
    * and not invocable (R101) or not readable (R112).
    */
  val Experimental = "R114"

  /** An annotation class marked `@reflect` does not extend `StaticAnnotation`, or has a constructor parameter that is
    * not a public `val` (8.2; phase 2 milestone 3). An error: the build fails.
    */
  val ReflectAnnotationClass = "R115"

  /** A member of a Java class outside what the phase-2 Java support describes or renders (7.4; phase 2 milestone 5):
    * reported, not emitted, or described and not invocable, with the reason.
    */
  val JavaMemberSkipped = "R116"

  /** A private or protected member carries a framework annotation (one whose class reaches `@reflect`, 8.2), but its
    * class has no `PrivateAccess` (ADR-027), so the member is not described and no framework sees the annotation: a
    * container leaves a private `@Inject var` unset. A warning that names the fix (1.0.2; the stack audit's F-AS23).
    */
  val HiddenAnnotatedMember = "R117"

  /** A class that is not public (private, protected or qualified private, top-level or nested in an object) carries
    * `@reflect`, or is otherwise a root of the `Annotated` scope (9.1): it is not described (7.4), so a framework that
    * looks it up finds no descriptor. A warning that names the fix, making it public (1.1.0; Scala EE UI's F-UI18-2).
    */
  val HiddenReflectedClass = "R118"

  // Phase 3 (build integration) uses R120 to R129.

  /** An upstream module copied the annotations of an ancestor without descriptor from another version of it than the
    * one on this module's classpath (Q-24, R23), or the hash could not be computed.
    */
  val ManifestHash = "R120"

  /** A build manifest on the dependency classpath cannot be read; the classes it would list count as undescribed. */
  val ManifestUnreadable = "R121"

  /** Classes outside the selection (reflectionScope Annotated, reflectionInclude, reflectionExclude, `@unreflected`),
    * not described; one info for all of them. Since phase 6 also each member left out by `@unreflected`, one info per
    * member.
    */
  val OutOfScope = "R122"

  /** A class that `reflectionAdopt` names is not adopted: a build manifest on the classpath lists it (9.6). */
  val NotAdopted = "R123"

  // Phase 5 (proxies, 11.4, 11.5) uses R130 to R139.

  /** A class requests a proxy (an annotation whose class carries `@proxied`, on the class or a member), but implements
    * no proxyable trait or Java interface (11.5): the message names the class, the annotation and the traits left out.
    */
  val ProxyNotPossible = "R130"

  /** A trait or Java interface that a proxy request reaches is not proxyable (11.4): a Scala sealed trait, a Java sealed
    * interface, a member that is not invocable or whose JVM key cannot be derived, a value class that is not described,
    * return types the JDK refuses, a base trait that is not proxyable, or a trait without descriptor. The trait is left
    * out of the shape, or the shape is not registered.
    */
  val NotProxyable = "R131"

  /** A requested shape combines traits that declare the same JVM key with return types the JDK refuses (11.4): the
    * shape is not registered.
    */
  val ShapeRejected = "R132"

  /** An annotation that requests a proxy sits on a method that no trait of the class's shape declares: calls to it do
    * not go through the proxy and are not intercepted (11.5, R15).
    */
  val NotIntercepted = "R133"

  /** A method of a proxied class declares a checked exception with `@throws` that the trait method it implements lacks:
    * through the proxy it arrives as `UndeclaredThrowableException` (11.5, R16).
    */
  val UndeclaredThrows = "R134"

  /** An entry of `reflectionProxyShapes` names no class, trait or Java interface on the classpath (12.2). */
  val ProxyShapeSetting = "R135"

  /** A member carries an annotation whose class carries `@proxiedResult`, but its result type has no proxyable trait or
    * Java interface: it is not a class or trait, a class without proxyable trait, or a trait that is not proxyable (with
    * the reason of 11.4). No shape is registered (phase-5 follow-up, CDI RR-3).
    */
  val ResultNotProxyable = "R136"

  /** A parameter carries an annotation whose class carries `@proxiedParameter`, but its type has no proxyable trait or
    * Java interface, as for R136 (phase-5 follow-up, CDI RR-22).
    */
  val ParameterNotProxyable = "R137"

  /** A class of the module without trait shape requests a proxy, but gets no delegating class proxy (S5; generated
    * proxies, milestone 3, decision D2): it cannot be extended, its construction is not proven inert, or a member a
    * caller can reach cannot be delegated. An info: its intercepted subclass serves; R130 says when nothing does. A
    * class with a trait shape gets no R138; its index entry records the reason all the same.
    */
  val NoClassShape = "R138"

  /** A class of the module without trait shape requests a proxy, but gets no intercepted subclass (S4; milestone 3,
    * decision D1): it is abstract, it cannot be extended, or its primary constructor is not public. An info, as R138.
    */
  val NotInterceptable = "R139"

  // Phase 6a, part P (proxies and the index, docs/phase6/proxies-index.md) uses R150 to R159, apart from the R14x that
  // the parallel part T may take.

  /** A class served by a delegating proxy and no intercepted subclass (a trait shape or S5, no S4) calls members of that
    * proxy through `this` in its own method bodies (CDI requirement RR-19): such calls run on the target and are not
    * intercepted. An info, one per class, naming each caller and callee with its line.
    */
  val SelfInvocation = "R150"

  /** A type with generated proxies declares `java.io.Serializable`, but the proxies are not serializable (phase 6a): an
    * info, one per requesting class.
    */
  val ProxyNotSerializable = "R151"

  /** A Java interface that a class `reflectionAdopt` names extends, which declares members and has no descriptor, is
    * adopted with it (phase 6a, CDI requirement RR-15): an info.
    */
  val AdoptedBase = "R152"

  /** `reflectionAdopt` names a class literally that is neither a class with TASTy on the classpath nor a Java class
    * (phase 6a): a warning.
    */
  val AdoptNotFound = "R153"

/** A proxy shape the module registers (11.4; phase 5): its interfaces in canonical order (JVM binary name), and its
  * generated proxy class (generated proxies): the members in index order, the class's type parameters with their bounds
  * (`X0 <: _root_.java.lang.Comparable[X0]`), its parents and the source of its overrides, one per member.
  * `extendsClass` for a class's own shape (S5; milestone 3), whose single parent is the class with placeholder
  * constructor arguments. `byNames` (phase 6a): the value types of the class's by-name constructor parameters, in
  * order; the proxy class takes them as by-name parameters `byName<k>` after its handle and forwards them to the parent,
  * and its creation passes each through a `ByNameCall` with a thunk object whose value is `null.asInstanceOf[T]`, so
  * that generated code needs no closure (ADR-006).
  */
final case class ProxyShapeOut(
    interfaces: Vector[ShapeInterface],
    members: Vector[ProxyMemberOut] = Vector.empty,
    typeParameters: Vector[String] = Vector.empty,
    parents: Vector[String] = Vector.empty,
    overrides: Vector[String] = Vector.empty,
    extendsClass: Boolean = false,
    byNames: Vector[String] = Vector.empty
):
  def key: String = interfaces.map(_.binaryName).mkString(",")

/** A class of the module with a generated intercepted subclass (S4; generated proxies, milestone 3): the class, the
  * members the subclass intercepts in index order, the subclass's type parameters (`X0`, … with bounds), its
  * constructor's parameter clauses after the handle's (`(c0: _root_.scala.Int, c1: => _root_.java.lang.String)`), its
  * parent with the constructor arguments (`_root_.com.acme.Billing[X0](c0, c1)`), the source of its overrides and of
  * the cases of its terminal switch, one per member, and the type arguments and argument clauses (the handle's `(h)`
  * first) with which `ProxyModule.newIntercepted` creates it from an `Array[Any]` named `args`.
  *
  * No closures (ADR-006): a by-name argument is passed as a by-name parameter `byName<k>` of a `ByNameCall`
  * (`Emitter.byNameCalls`). A super case names the class through `Emitter.InterceptedSelf`; the creation clauses name
  * `byName<k>`, and `creationByNames` lists, per by-name parameter, the `args` slot and the value type.
  */
final case class InterceptedOut(
    cls: ShapeInterface,
    members: Vector[ProxyMemberOut],
    typeParameters: Vector[String],
    constructorClauses: String,
    parent: String,
    overrides: Vector[String],
    superCases: Vector[String],
    creationTypeArguments: String,
    creationClauses: String,
    creationByNames: Vector[(String, String)] = Vector.empty,
    constructor: Option[String] = None
)

/** One member of a proxy class: the described class or trait whose specification lists it, the kind
  * (`ProxyMemberSpec`) and the member's id there.
  */
final case class ProxyMemberOut(owner: String, kind: Int, member: String)

/** One member of the own shape of a proxyable trait, as the module's build manifest records it: as [[ProxyMemberOut]],
  * and the `SymbolId` of the declaration its override overrides (the setter for a write).
  */
final case class ProxyMemberRecord(owner: String, kind: Int, member: String, symbol: String)

/** One member of a described class that a generated class can extend, as the module's build manifest records it (phase 6a,
  * CDI requirement RR-29): as [[ProxyMemberRecord]], and why generated code cannot call it, if it cannot. A downstream
  * module generates the class proxies of its own subclasses of the class with these members.
  */
final case class ClassMemberRecord(owner: String, kind: Int, member: String, symbol: String, problem: Option[String])

/** One interface of a shape: its `SymbolId`, JVM binary name and the source text of its class literal's type
  * (`_root_.com.acme.Base[?]`).
  */
final case class ShapeInterface(id: String, binaryName: String, classLiteral: String)
