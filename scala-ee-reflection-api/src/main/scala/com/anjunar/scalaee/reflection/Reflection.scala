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
  */
trait ClassRegistry:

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

  /** Described classes that have the class of `T` among their base classes, excluding that class itself. If `T` has
    * type arguments other than unbounded wildcards, the base type must be equal to `T` (no conformance in AP0).
    */
  def subtypesOf[T](using TypeToken[T]): Seq[ClassDescriptor[?]]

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
