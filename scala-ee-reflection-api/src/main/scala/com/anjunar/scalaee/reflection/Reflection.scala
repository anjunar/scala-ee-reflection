package com.anjunar.scalaee.reflection

import com.anjunar.scalaee.reflection.internal.Discovery
import com.anjunar.scalaee.reflection.spi.ReflectionProvider

/** Entry point (architecture document 7.1). A thin facade over the [[ReflectionProvider]] that `scala-ee-reflection-runtime`
  * registers through `ServiceLoader` (ADR-020), found through the platform's `Discovery`.
  */
object Reflection:

  /** The registry; assembled once, on first use, through JVM class initialisation. */
  def registry: ClassRegistry = ProviderHolder.registry

  /** @throws UnknownTypeException if the class of `T` is not registered */
  def of[T](using token: TypeToken[T]): ClassDescriptor[T] = registry.resolve[T]

  def find[T](using token: TypeToken[T]): Option[ClassDescriptor[T]] =
    token.tpe.classSymbol.flatMap(registry.bySymbol).map(_.asInstanceOf[ClassDescriptor[T]])

  /** The descriptor of `value.getClass`; for a singleton case of an enum, which is an instance of a compiler-generated
    * subclass of the enum, the enum's (milestone 3d).
    */
  def ofInstance(value: AnyRef): Option[ClassDescriptor[?]] =
    val cls = value.getClass
    registry.forClass(cls).orElse {
      val parent = cls.getSuperclass
      if parent == null then None else registry.forClass(parent).filter(d => d.kind == ClassKind.Enum || d.kind == ClassKind.JavaEnum)
    }

  def typeOf[T](using token: TypeToken[T]): Type = token.tpe

/** Holds the provider. A top-level object is initialised by its class initialiser, so the provider is looked up exactly
  * once, thread-safely, and only when the registry is first needed (no `lazy val`, 13.1 rule 2).
  */
private[reflection] object ProviderHolder:

  // A registry error (no provider, a module of another ABI, a conflict of 9.6) is kept and thrown on every access as it
  // is, instead of failing this object's initialisation, which would wrap it in ExceptionInInitializerError and turn the
  // next access into NoClassDefFoundError (phase 3 follow-up).
  private val loaded: AnyRef =
    try load()
    catch case e: ReflectionException => e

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

/** The closed set of described classes (architecture document 9.4), AP0 subset. All sequence results are ordered by
  * [[SymbolId]].
  *
  * Since phase 4 the registry is also the [[TypeLookup]] of the conformance algebra (6.8): `t.conformsTo(u)(using
  * Reflection.registry)` decides with what the descriptors and the modules' type information know.
  */
trait ClassRegistry extends TypeLookup:

  /** All described classes, objects and traits. Returns descriptors whose members are loaded on first use. */
  def classes: Seq[ClassDescriptor[?]]

  /** By Scala full name. Prefers the class, trait or enum of that name; returns the object if only an object has it. */
  def find(name: String): Option[ClassDescriptor[?]]

  def findObject(name: String): Option[ObjectDescriptor[?]]

  def bySymbol(id: SymbolId): Option[ClassDescriptor[?]]

  /** @throws UnknownTypeException if the class of `T` is not registered */
  def resolve[T](using TypeToken[T]): ClassDescriptor[T]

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

  /** Described classes that have the class of `T` among their base classes, excluding that class itself (9.4). If `T`
    * has type arguments, only the classes whose type conforms to `T` (6.8; phase 4): `subtypesOf[Repository[User]]`
    * gives `UserRepository extends Repository[User]`, and a class for which the algebra answers `Unknown` is left out;
    * [[subtypeCandidates]] reports those with the reason. A generic class conforms with its type parameters as they
    * are (`GenericRepository[T]` does not conform to `Repository[User]`); [[unify]] finds the arguments under which
    * it would.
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

  /** The proxy factory of 11.6 over the proxy shapes the modules registered (phase 5). Created on first use; on the
    * JVM it then finds each module's proxy creation call sites. On Scala.js and Scala Native it lists and looks up
    * shapes but creates no proxies (11.1, 13.7).
    */
  def proxies: com.anjunar.scalaee.reflection.intercept.ProxyFactory

/** A metadata module as seen by the registry. */
final case class ModuleInfo(id: String, abiVersion: Int, classes: Seq[SymbolId])

/** A described class that has the class of a type among its base classes, with whether it conforms to that type
  * (`Yes` or `Unknown`; [[ClassRegistry.subtypeCandidates]], phase 4).
  */
final case class SubtypeCandidate(descriptor: ClassDescriptor[?], conformance: Conformance)
