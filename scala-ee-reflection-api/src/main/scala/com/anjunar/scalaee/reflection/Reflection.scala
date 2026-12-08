package com.anjunar.scalaee.reflection

import com.anjunar.scalaee.reflection.internal.{Discovery, ImageBuild}
import com.anjunar.scalaee.reflection.spi.ReflectionProvider

/** Entry point (architecture document 7.1). A thin facade over the [[ReflectionProvider]] that `scala-ee-reflection-runtime`
  * registers through `ServiceLoader` (ADR-020), found through the platform's `Discovery`.
  *
  * {{{
  *   val user = Reflection.of[User]
  *   user.properties.map(_.name)
  * }}}
  *
  * The queries over all described classes are on the [[ClassRegistry]] (`Reflection.registry.annotatedWith[Entity]`);
  * framework code takes the registry as a value, so that its tests can hand it another one (docs/guide/
  * framework-authors.md).
  */
object Reflection:

  /** The registry; assembled once, on first use, through JVM class initialisation.
    * @throws ReflectionException if no runtime is on the class path, a module was generated for another ABI
    *         ([[MetadataAbiException]]) or two modules conflict ([[RegistryConflictException]]); the same exception on
    *         every call
    */
  def registry: ClassRegistry = ProviderHolder.registry

  /** The descriptor of `T`'s class: `Reflection.of[User]`.
    * @throws UnknownTypeException if the class of `T` is not registered
    */
  def of[T](using token: TypeToken[T]): ClassDescriptor[T] = registry.resolve[T]

  /** The descriptor of `T`'s class, or `None` if it is not described (or `T` is no class type). */
  def find[T](using token: TypeToken[T]): Option[ClassDescriptor[T]] =
    token.tpe.classSymbol.flatMap(registry.bySymbol).map(_.asInstanceOf[ClassDescriptor[T]])

  /** The descriptor of `value.getClass`; for a singleton case of an enum, which is an instance of a compiler-generated
    * subclass of the enum, the enum's (milestone 3d).
    *
    * A generated proxy (11.6; phase 6a) is an instance of a class the generator wrote, which no descriptor describes:
    *  - an intercepted instance (S4, `ProxyFactory.newIntercepted`) and a delegating class proxy (S5, a shape of
    *    `ProxyFactory.classShape`) give the descriptor of the class their generated class extends, the bean class:
    *    the class they are an instance of, as `isInstance` says. Nothing is called on the proxy, so this also holds
    *    while an intercepted instance's constructor runs, and for a target-less proxy;
    *  - a trait proxy gives `None`: its class extends `Object` only. Its shape is `ProxyFactory.proxyShapeOf`.
    */
  def ofInstance(value: AnyRef): Option[ClassDescriptor[?]] =
    val cls   = value.getClass
    val found = registry.forClass(cls)
    // No `orElse` or `filter`: their closures are call sites a cold JVM links on the first call (1.1.0, RR-V8).
    if found.isDefined then found
    else
      val parent = cls.getSuperclass
      if parent == null then None
      else
        value match
          case _: spi.GeneratedProxy => if parent eq classOf[Object] then None else registry.forClass(parent)
          case _ =>
            val p = registry.forClass(parent)
            if p.isDefined && (p.get.kind == ClassKind.Enum || p.get.kind == ClassKind.JavaEnum) then p else None

  /** The canonical [[Type]] of `T`, as the compiler wrote it at the call site (6.3): `Reflection.typeOf[List[User]]`. */
  def typeOf[T](using token: TypeToken[T]): Type = token.tpe

/** Holds the provider. A top-level object is initialised by its class initialiser, so the provider is looked up exactly
  * once, thread-safely, and only when the registry is first needed (no `lazy val`, 13.1 rule 2).
  */
private[reflection] object ProviderHolder:

  // A registry error (no provider, a module of another ABI, a conflict of 9.6) is kept and thrown on every access as it
  // is, instead of failing this object's initialisation, which would wrap it in ExceptionInInitializerError and turn the
  // next access into NoClassDefFoundError (phase 3 follow-up). In the native-image builder, where this object is
  // initialised when the registry is initialised at image build time (13.4), the error fails the image build instead,
  // which names it, rather than being stored in the image heap and thrown when the program runs (review finding F9).
  private val loaded: AnyRef =
    try load()
    catch
      case e: ReflectionException =>
        if ImageBuild.inProgress then throw e
        e

  def registry: ClassRegistry = loaded match
    case r: ClassRegistry       => r
    case e: ReflectionException => throw e
    case other                  => throw new IllegalStateException(String.valueOf(other))

  private def load(): ClassRegistry =
    val providers: Vector[ReflectionProvider] =
      try Discovery.reflectionProviders()
      catch
        // The runtime's provider assembles the registry when it is instantiated; on the JVM ServiceLoader wraps what it
        // throws in a ServiceConfigurationError (an Error), whose cause is the registry's own exception.
        case e: Error if e.getCause.isInstanceOf[ReflectionException] => throw e.getCause
    if providers.isEmpty then
      throw new ReflectionException(
        "No com.anjunar.scalaee.reflection.spi.ReflectionProvider found: scala-ee-reflection-runtime must be on the run-time classpath"
      )
    if providers.size > 1 then
      throw new RegistryConflictException(
        s"More than one com.anjunar.scalaee.reflection.spi.ReflectionProvider on the classpath (${providers(0).getClass.getName} and ${providers(1).getClass.getName})"
      )
    providers(0).registry

/** The closed set of described classes (architecture document 9.4). All sequence results are ordered by [[SymbolId]].
  *
  * Since phase 4 the registry is also the [[TypeLookup]] of the conformance algebra (6.8): `t.conformsTo(u)(using
  * Reflection.registry)` decides with what the descriptors and the modules' type information know.
  *
  * Applications and frameworks use the registry the runtime assembles ([[Reflection.registry]]); the trait may gain
  * members in a minor release (docs/guide/compatibility.md).
  */
trait ClassRegistry extends TypeLookup:

  /** All described classes, objects and traits. Returns descriptors whose members are loaded on first use. */
  def classes: Seq[ClassDescriptor[?]]

  /** By Scala full name. Prefers the class, trait or enum of that name; returns the object if only an object has it. */
  def find(name: String): Option[ClassDescriptor[?]]

  /** The object of that Scala full name, also where a class of the same name is described (a companion). */
  def findObject(name: String): Option[ObjectDescriptor[?]]

  /** By symbol: `SymbolId("com/acme/User#")` for the class, `SymbolId("com/acme/User.")` for its companion. */
  def bySymbol(id: SymbolId): Option[ClassDescriptor[?]]

  /** @throws UnknownTypeException if the class of `T` is not registered */
  def resolve[T](using TypeToken[T]): ClassDescriptor[T]

  /** By run-time class: the descriptor whose [[ClassDescriptor.runtimeClass]] is `cls`. Exact: a subclass that is not
    * described gives `None` (for an instance, [[Reflection.ofInstance]] handles enum cases and proxies).
    */
  def forClass[T](cls: Class[T]): Option[ClassDescriptor[T]]

  /** Classes whose effective class annotations (8.7) contain `A`: written on the class, or inherited from a base class
    * or trait (unless `A`'s class carries `@notInherited`). Computed from the module indexes; no class specification is
    * decoded.
    */
  def annotatedWith[A](using TypeToken[A]): Seq[ClassDescriptor[?]]

  /** Classes on which `A` is written directly (9.4). */
  def declaredAnnotatedWith[A](using TypeToken[A]): Seq[ClassDescriptor[?]]

  /** Stereotypes (8.5, 9.4; phase 2): the classes of [[annotatedWith]], plus the classes whose effective class
    * annotations contain an annotation whose class is annotated with `A`, transitively through annotation classes
    * annotated with such annotations; cycles end the search. Computed from the module indexes; no class specification
    * is decoded.
    */
  def metaAnnotatedWith[A](using TypeToken[A]): Seq[ClassDescriptor[?]]

  /** Classes that have a constructor, property, method or parameter of one of them that carries `A` (phase 6a, CDI
    * requirement RR-24): the members the class's descriptor lists, inherited ones included, in their effective annotations
    * ([[AnnotatedElement.annotations]], 8.7). Computed from the module indexes (`x M` records); a class from a module
    * generated before them has its specification decoded on the first call. In `SymbolId` order.
    */
  def memberAnnotatedWith[A](using TypeToken[A]): Seq[ClassDescriptor[?]]

  /** [[memberAnnotatedWith]] for `A` and every annotation class annotated with `A`, transitively, as in
    * [[metaAnnotatedWith]] (phase 6a, RR-24).
    */
  def memberMetaAnnotatedWith[A](using TypeToken[A]): Seq[ClassDescriptor[?]]

  /** Described classes that have the class of `T` among their base classes, excluding that class itself (9.4). If `T`
    * has type arguments, only the classes whose type conforms to `T` (6.8; phase 4): `subtypesOf[Repository[User]]`
    * gives `UserRepository extends Repository[User]`, and a class for which the algebra answers `Unknown` is left out;
    * [[subtypeCandidates]] reports those with the reason. A generic class conforms with its type parameters as they
    * are (`GenericRepository[T]` does not conform to `Repository[User]`); [[unify]] finds the arguments under which
    * it would. With type arguments the answer is computed on every call, not cached: call it at bootstrap and keep the
    * result (docs/guide/framework-authors.md, section 3).
    */
  def subtypesOf[T](using TypeToken[T]): Seq[ClassDescriptor[?]]

  /** Every described class that has the class of `tpe` among its base classes, excluding that class itself, with the
    * answer of the conformance algebra (6.8, ADR-009) for the class's own type ([[ClassDescriptor.tpe]]) against `tpe`:
    * `Yes`, or `Unknown` with its reason; classes that answer `No` are left out (9.4; phase 4). Decodes the
    * specifications of the candidates.
    */
  def subtypeCandidates(tpe: Type): Seq[SubtypeCandidate]

  /** What the registry knows about a type declaration (6.5, 9.4; phase 4): a described class (`TypeInfoLevel.Full`,
    * from its descriptor), a skeleton of an ancestor without descriptor, an opaque type, a transparent alias or a stable
    * value from a module's type information; `None` for what no module recorded.
    */
  def typeInfo(symbol: SymbolId): Option[TypeInfo]

  /** Matches a bean type against a required type (CDI RR-7; phase 4): the bindings of the type parameters that occur
    * in `beanType` (the variables) under which `beanType` is `requiredType`, each checked against its bounds by
    * conformance; `requiredType` is first lifted to the class of `beanType` through its base type where the classes
    * differ. `Mismatched` with the reason where no bindings exist, `Undecided` where the algebra cannot tell
    * ([[TypeAlgebra.matchType]]).
    */
  def unify(beanType: Type, requiredType: Type): TypeMatch =
    TypeAlgebra.matchType(beanType, requiredType, Type.mentions(beanType, _), this)

  /** Classes declared directly in the package. */
  def packageOf(name: String): Seq[ClassDescriptor[?]]

  /** The metadata modules the platform's discovery found (on the JVM through `ServiceLoader`), ordered by id. */
  def modules: Seq[ModuleInfo]

  /** The warnings of registry assembly, in the order they arose (Q-42; 9.6): each `"<kind>: <message>"`, in 1.0 only of
    * kind `RegistryConflict` (a class adopted by several modules in different versions, outside strict mode). The
    * runtime also writes each to standard error; a framework can pass them to its own logger. Empty when assembly had
    * nothing to report.
    */
  def warnings: Seq[String] = Nil

  /** The proxy factory of 11.6 over the proxy shapes and intercepted classes the modules registered (phase 5; generated
    * proxies). Created on first use. The proxies are classes the generator wrote, so it creates them on every platform:
    * the JVM, a native image, Scala.js and Scala Native (generated proxies, milestone 5).
    */
  def proxies: com.anjunar.scalaee.reflection.intercept.ProxyFactory

/** A metadata module as seen by the registry: its id (9.2, `<organisation>_<module name>`), the ABI it was generated
  * for, and the classes whose descriptors the registry takes from it, adopted ones included; a class whose descriptor
  * another module's wins (9.6) is not listed. A result the registry creates, not a case class (review finding F5).
  */
final class ModuleInfo private[reflection] (val id: String, val abiVersion: Int, val classes: Seq[SymbolId]):

  override def equals(other: Any): Boolean = other match
    case m: ModuleInfo => m.id == id && m.abiVersion == abiVersion && m.classes == classes
    case _             => false

  // The sequence through Object.hashCode: no collection method on the runtime path (collectionUsageCheck, 14.4).
  override def hashCode: Int = (31 * id.hashCode + abiVersion) * 31 + (classes: AnyRef).hashCode

  override def toString: String = "ModuleInfo(" + id + "," + abiVersion + "," + classes + ")"

/** A described class that has the class of a type among its base classes, with whether it conforms to that type
  * (`Yes` or `Unknown`; [[ClassRegistry.subtypeCandidates]], phase 4). A result the registry creates, not a case class
  * (review finding F5).
  */
final class SubtypeCandidate private[reflection] (val descriptor: ClassDescriptor[?], val conformance: Conformance):

  override def equals(other: Any): Boolean = other match
    case c: SubtypeCandidate => c.descriptor == descriptor && c.conformance == conformance
    case _                   => false

  override def hashCode: Int = 31 * descriptor.hashCode + conformance.hashCode

  override def toString: String = "SubtypeCandidate(" + descriptor + "," + conformance + ")"
