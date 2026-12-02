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

  /** Dynamic selection of an overload by the run-time classes of `arguments` (10.4): the methods named `name` whose arity
    * matches and whose parameters accept the arguments (10.3: `null` for reference types, primitives through their boxes,
    * no widening). One candidate is selected; of several, the one whose parameter classes are all subclasses of every
    * other candidate's, if there is exactly one. No implicit conversions, no numeric widening, no given resolution, no
    * Scala overloading rules.
    * @throws MemberNotFoundException if no method of that name accepts the arguments (the message lists the overloads)
    * @throws AmbiguousOverloadException if no candidate is most specific (the message lists the candidates)
    */
  def resolveMethod(name: String, arguments: Seq[Any]): Method[T]

  def isInstance(value: Any): Boolean

  /** A new `Array[T]` of `length` elements (`null` or the zero value), created by generated code without
    * `java.lang.reflect.Array` (7.2, 13.1 rule 3).
    * @throws NotInvocableException for an object, or a class whose module was generated without array creation
    */
  def newArray(length: Int): Array[T]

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

  /** `false` where the build could not generate a getter (the property's type or the class's type parameters are outside
    * the renderable subset); [[get]] then raises `NotInvocableException` with the reason.
    */
  def isReadable: Boolean

  def get(target: T): V

  /** @throws ReadOnlyPropertyException if the property is not writable */
  def set(target: T, value: V): Unit

  /** Dynamic variant of [[set]]: validates the value's run-time class first.
    * @throws ReadOnlyPropertyException if the property is not writable
    * @throws ArgumentTypeException if the value does not fit [[runtimeClass]]
    */
  def setAny(target: T, value: Any): Unit

  /** Whether [[updated]] works: the property is a parameter of the case class's public `copy` (7.4). */
  def isUpdatable: Boolean

  /** Immutable update (7.4): `target.copy(<name> = value)`. The target is not changed.
    * @throws NotInvocableException if the property is not updatable
    */
  def updated(target: T, value: V): T

  /** Dynamic variant of [[updated]]: validates the value's run-time class first.
    * @throws NotInvocableException if the property is not updatable
    * @throws ArgumentTypeException if the value does not fit [[runtimeClass]]
    */
  def updatedAny(target: T, value: Any): T

trait Executable extends Member:
  /** Parameters, flattened over parameter lists. */
  def parameters: Seq[Parameter]

trait Constructor[T] extends Executable:

  def isPrimary: Boolean

  /** Validates count and run-time classes of the arguments (10.3) and calls the constructor.
    * Exceptions thrown by the constructor propagate unchanged (ADR-014).
    */
  def newInstance(args: Any*): T

  /** As [[newInstance]], with positional and named arguments; omitted parameters take their defaults (7.3, 10.3). */
  def newInstanceWith(args: Arguments): T

trait Method[T] extends Executable:

  def returnType: Type

  /** Validates target, count and run-time classes of the arguments (10.3) and calls the method.
    * Exceptions thrown by the method propagate unchanged (ADR-014). `Unit` methods return `()`.
    */
  def invoke(target: T, args: Any*): Any

  /** As [[invoke]], with positional and named arguments; omitted parameters take their defaults (7.3, 10.3). */
  def invokeWith(target: T, args: Arguments): Any

trait Parameter extends AnnotatedElement:
  def name: String

  /** Position in the flattened parameter sequence. */
  def index: Int

  def tpe: Type

  /** Erased class; a primitive class such as `int` for primitive parameters, `scala.Function0` for a by-name
    * parameter (6.9, 10.3).
    */
  def runtimeClass: Class[?]

  /** The parameter declares a default value; [[Arguments]] may omit it (7.4, 10.3). */
  def hasDefault: Boolean

  /** A by-name parameter (`x: => A`): the argument is a `scala.Function0[A]`, evaluated by the callee whenever it reads
    * the parameter (10.3).
    */
  def isByName: Boolean

  /** A repeated parameter (`xs: A*`): the argument is one `Seq[A]` (10.3). */
  def isRepeated: Boolean

/** Arguments of [[Constructor.newInstanceWith]] and [[Method.invokeWith]] (7.3, 10.3): positional values for the first
  * parameters of the flattened parameter list, then values by parameter name. A parameter that receives no value, or
  * [[Arguments.Omitted]] as its positional value, takes its default, computed by the compiler's default getter in
  * parameter order, so that a default may depend on parameters of earlier clauses.
  *
  * Errors: more positional values than parameters, a parameter given twice, or a parameter without default that receives
  * no value raise [[ArgumentCountException]]; a name that no parameter has raises [[MemberNotFoundException]]; a value
  * of the wrong class raises [[ArgumentTypeException]] as for positional calls. At most 64 parameters per executable can
  * be filled from defaults (10.3); beyond that, and for members whose metadata has no entry point for defaults, an
  * omission raises [[NotInvocableException]].
  */
final class Arguments private (val positional: Vector[Any], val named: Vector[(String, Any)]):

  /** These arguments and one more named value. */
  def and(name: String, value: Any): Arguments = new Arguments(positional, named :+ (name -> value))

  override def toString: String =
    (positional.map(String.valueOf) ++ named.map((n, v) => n + " = " + String.valueOf(v))).mkString("Arguments(", ", ", ")")

object Arguments:

  /** An omitted positional value: the parameter at that position takes its default. */
  object Omitted:
    override def toString: String = "<omitted>"

  /** Positional values. */
  def apply(values: Any*): Arguments = new Arguments(values.toVector, Vector.empty)

  /** Values by parameter name. */
  def named(values: (String, Any)*): Arguments = new Arguments(Vector.empty, values.toVector)

  /** Positional values, then values by name. */
  def of(positional: Seq[Any], named: Seq[(String, Any)]): Arguments = new Arguments(positional.toVector, named.toVector)
