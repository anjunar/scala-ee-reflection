package anjunar.reflection

/** Description of a class, trait or object declaration (architecture document 7.2), AP0 subset.
  *
  * Members are those declared by the class itself (ADR-012); inherited-member resolution is not part of AP0.
  * Left out for AP0 (17.7): modifiers, visibility, fields, nested and companion links, sealed children, enums,
  * proxies, `declared`, `resolveMethod`, `newArray`.
  */
trait ClassDescriptor[T] extends AnnotatedElement:

  def id: SymbolId

  /** Simple name: `User`. */
  def name: String

  /** Scala full name: `com.acme.domain.User`. */
  def fullName: String

  /** JVM binary name: `com.acme.domain.User`, `com.acme.app.Conformance$` for an object. */
  def binaryName: String

  def packageName: String

  def kind: ClassKind

  def runtimeClass: Class[T]

  def typeParameters: Seq[TypeParameter]

  /** The class applied to its own type parameters: `Repository[T]`; `Conformance.type` for an object. */
  def tpe: Type

  /** Declared parents, as written (normalised). */
  def superTypes: Seq[Type]

  /** Linearisation as seen from this class, starting with [[tpe]] itself. */
  def baseTypes: Seq[Type]

  /** The type arguments of the base type for the class of `B`: for `UserRepository` and `Repository[?]` this is
    * `Seq(User)`. `None` if `B`'s class is not a base class.
    */
  def typeArgumentsOf[B](using TypeToken[B]): Option[Seq[Type]]

  def isSubclassOf(other: ClassDescriptor[?]): Boolean

  def constructors: Seq[Constructor[T]]

  def primaryConstructor: Option[Constructor[T]]

  def properties: Seq[Property[T, ?]]

  def property(name: String): Option[Property[T, ?]]

  def methods: Seq[Method[T]]

  def methodsNamed(name: String): Seq[Method[T]]

  /** Static selection of an overload by parameter types (10.4). */
  def method(name: String, parameterTypes: Type*): Option[Method[T]]

  def isInstance(value: Any): Boolean

/** Description of a Scala object. */
trait ObjectDescriptor[T] extends ClassDescriptor[T]:

  /** The singleton; initialised on first call, never during registry assembly (13.1 rule 6). */
  def instance: T

/** Type parameter of a described class. Higher-kinded parameters are not part of AP0. */
trait TypeParameter:
  def name: String
  def index: Int
  def variance: Variance
  def lowerBound: Type
  def upperBound: Type
  def ref: Type.Param

trait Member extends AnnotatedElement:
  def id: SymbolId
  def name: String
  def declaringClass: ClassDescriptor[?]

  /** `Public` for every member of a class without private access; `Private` or `Protected` for the members a class
    * that derives [[PrivateAccess]] lets the generated metadata reach (ADR-027). Operations on them go through the
    * class author's accessor; validation and the error model are those of public members.
    */
  def visibility: Visibility

/** Visibility of a described member (7.3). Qualified-private members (`private[pkg]`) are not described. */
enum Visibility:
  case Public, Protected, Private

/** A named member read without arguments: `val`, `var`, parameterless `def` (7.4). */
trait Property[T, V] extends Member:

  /** Type as seen from the declaring class. */
  def tpe: Type

  /** Erased class of the value; a primitive class such as `int` for primitive properties. */
  def runtimeClass: Class[?]

  def kind: PropertyKind

  def isWritable: Boolean

  def get(target: T): V

  /** @throws ReadOnlyPropertyException if the property is not writable */
  def set(target: T, value: V): Unit

  /** Dynamic variant of [[set]]: validates the value's run-time class first.
    * @throws ReadOnlyPropertyException if the property is not writable
    * @throws ArgumentTypeException if the value does not fit [[runtimeClass]]
    */
  def setAny(target: T, value: Any): Unit

trait Executable extends Member:
  /** Parameters, flattened over parameter lists. */
  def parameters: Seq[Parameter]

trait Constructor[T] extends Executable:

  def isPrimary: Boolean

  /** Validates count and run-time classes of the arguments (10.3) and calls the constructor.
    * Exceptions thrown by the constructor propagate unchanged (ADR-014).
    */
  def newInstance(args: Any*): T

trait Method[T] extends Executable:

  def returnType: Type

  /** Validates target, count and run-time classes of the arguments (10.3) and calls the method.
    * Exceptions thrown by the method propagate unchanged (ADR-014). `Unit` methods return `()`.
    */
  def invoke(target: T, args: Any*): Any

trait Parameter extends AnnotatedElement:
  def name: String

  /** Position in the flattened parameter sequence. */
  def index: Int

  def tpe: Type

  /** Erased class; a primitive class such as `int` for primitive parameters. */
  def runtimeClass: Class[?]
