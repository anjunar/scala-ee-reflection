package com.anjunar.scalaee.reflection

/** Description of a class, trait or object declaration (architecture document 7.2), phase-1 subset.
  *
  * Members are those declared by the class itself, with those of ancestors without descriptor flattened into it, then
  * those inherited from described base classes, resolved at run time through the stored base types and cached (7.4,
  * ADR-012). Not yet part of the API: proxy shapes (phase 5).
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

  /** Modifiers of the declaration (7.2): abstract (also every trait), final, sealed, case, open, value class. */
  def modifiers: Modifiers

  /** The companion object of a class, trait or enum, if it is described (7.4 "Companion objects"). Compiler-synthesised
    * companions are not described.
    */
  def companion: Option[ObjectDescriptor[?]]

  /** The described object this class, trait or object is nested in: `Registry` for `com.acme.Registry.Nested` (7.2,
    * 7.4 "Nested classes"); none for a top-level declaration.
    */
  def enclosing: Option[ClassDescriptor[?]]

  /** The described classes, traits and objects nested in this object, in `SymbolId` order. Classes nested in a class or
    * trait are inner classes of its instances and are not described (7.4), so for them this is empty.
    */
  def nested: Seq[ClassDescriptor[?]]

  /** The described direct children of a sealed class or trait (7.2; phase 1b), in the compiler's order: the classes,
    * traits and objects that name it as a parent. Singleton enum cases are values, not classes, and are reached through
    * [[EnumDescriptor.cases]]; children that are not described (private, local, inner classes) are left out. Empty for
    * a class that is not sealed.
    */
  def sealedChildren: Seq[ClassDescriptor[?]]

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

  /** The base type for `base`'s class as seen from this class (7.2, 6.10 "Inheritance hierarchies"): `Source[String]`
    * for `Names extends Store[String]` and `Source`. `None` if `base` is not a base class.
    */
  def baseType(base: ClassDescriptor[?]): Option[Type]

  def isSubclassOf(other: ClassDescriptor[?]): Boolean

  def constructors: Seq[Constructor[T]]

  def primaryConstructor: Option[Constructor[T]]

  /** Properties declared by the class (including those of ancestors without descriptor, flattened into it), then those
    * inherited from described base classes in linearisation order, with types as seen from this class; members that
    * are overridden are left out (7.4, ADR-012). Members of `Any`, `AnyRef`, `Object` and `Product` are excluded.
    */
  def properties: Seq[Property[T, ?]]

  def property(name: String): Option[Property[T, ?]]

  /** Methods, as [[properties]]: declared (with the flattened ones), then inherited, overridden ones left out. */
  def methods: Seq[Method[T]]

  def methodsNamed(name: String): Seq[Method[T]]

  /** The declared storage of the class (7.3 `Field`; phase 1b): its own `val`, `var` and `lazy val` members with storage
    * (constructor `val` and `var` included; abstract and `inline` ones excluded) and those flattened into it from
    * ancestors without descriptor, then the non-private fields of described base classes in linearisation order, each
    * field once, with types as seen from this class. An overriding `val` does not hide the field of the `val` it
    * overrides: both are storage. A public Java field is a field too; static ones are
    * on the companion that holds the Java class's statics (7.4; phase 2).
    */
  def fields: Seq[Field[T, ?]]

  /** The same queries restricted to members declared by this class: its own and those flattened into it from
    * ancestors without descriptor (7.2 `declared`).
    */
  def declared: DeclaredMembers[T]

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

  /** The registered proxy shape of the class (7.2, 11.4; phase 5): `registry.proxies.shapeOf(this)`. For a class the
    * minimal set of proxyable traits and Java interfaces it implements, for a trait itself; `None` without a registered
    * shape (`registry.proxies.proxyability` says why).
    */
  def proxyShape: Option[com.anjunar.scalaee.reflection.intercept.ProxyShape]

/** Description of a trait (7.2; phase 1b): the descriptor of every class of kind `Trait`. */
trait TraitDescriptor[T] extends ClassDescriptor[T]

/** Description of a Scala object. */
trait ObjectDescriptor[T] extends ClassDescriptor[T]:

  /** The singleton; initialised on first call, never during registry assembly (13.1 rule 6). */
  def instance: T

  /** The class, trait or enum this object is the companion of, if it is described. */
  def companionClass: Option[ClassDescriptor[?]]

/** Description of a Scala 3 enum (7.2, 7.4 "Nested classes, enum cases"; milestone 3d). Its cases are those the module
  * that declares it described; a case with parameters is a class of kind `EnumCase`, nested in the enum's companion.
  */
trait EnumDescriptor[T] extends ClassDescriptor[T]:

  /** The cases in declaration order: `cases(i).ordinal == i`. Empty for an enum whose module was generated before
    * milestone 3d.
    */
  def cases: Seq[EnumCase[T]]

  /** The value of the singleton case `name`; `None` for an unknown name and for a case with parameters, which has no
    * single value.
    */
  def valueOf(name: String): Option[T]

/** One case of an enum. */
trait EnumCase[T]:
  def name: String
  def ordinal: Int

  /** The value of a singleton case (`case Red`), read through generated code; accessing it initialises the enum's
    * companion. `None` for a case with parameters.
    */
  def value: Option[T]

  /** The class of a case with parameters (`case Rgb(r: Int, g: Int, b: Int)`), if it is described; `None` for a
    * singleton case.
    */
  def caseClass: Option[ClassDescriptor[?]]

/** Modifiers of a described class (7.2). A trait is abstract. */
final case class Modifiers(isAbstract: Boolean, isFinal: Boolean, isSealed: Boolean, isCase: Boolean, isOpen: Boolean, isValueClass: Boolean)

object Modifiers:
  val Empty: Modifiers = Modifiers(false, false, false, false, false, false)

/** Modifiers of a described method (7.3): `isAbstract` for a method without body (`deferred`). */
final case class MethodModifiers(isAbstract: Boolean, isFinal: Boolean, isOverride: Boolean, isInline: Boolean, isExtension: Boolean, isInfix: Boolean)

object MethodModifiers:
  val Empty: MethodModifiers = MethodModifiers(false, false, false, false, false, false)

/** Kind of a parameter list (7.3, 7.4 "Contextual parameters"). */
enum ParameterListKind:
  case Regular, Using, Implicit

/** One parameter list of a constructor or method, in declaration order (7.4 "Multiple parameter lists"). Invocation takes
  * the flattened parameters ([[Executable.parameters]]); `using` and implicit lists are passed explicitly.
  */
final case class ParameterList(kind: ParameterListKind, parameters: Seq[Parameter])

/** Whether a constructor or method can be called through its descriptor (7.3, 10.3). */
enum Invocability:
  case Invocable
  /** The reason the build recorded; calls raise `NotInvocableException` with it. */
  case NotInvocable(reason: String)

/** Type parameter of a described class or method. Higher-kinded parameters are not part of AP0. Its annotations are
  * those written on it (site `TypeParameter`); type parameters have no override relation, so `annotations` equals
  * `declaredAnnotations` (8.7; phase 2).
  */
trait TypeParameter extends AnnotatedElement:
  def name: String
  def index: Int
  def variance: Variance
  def lowerBound: Type
  def upperBound: Type
  def ref: Type.Param

trait Member extends AnnotatedElement:
  def id: SymbolId
  def name: String
  /** The described class that declares the member: for an inherited one the base class, for one flattened from an
    * ancestor without descriptor the first described subclass (the ancestor has no descriptor to name).
    */
  def declaringClass: ClassDescriptor[?]

  /** `true` for members inherited from a base class: from a described one, or flattened from one without descriptor (7.4). */
  def isInherited: Boolean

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

  /** The parameter of the primary constructor this property is the `val` or `var` of (7.3, 8.4; phase 1b): `x` of
    * `case class Point(x: Int)`. `None` for any other property, and where the primary constructor is not described (a
    * private constructor without `derives PrivateAccess`, a trait's parameters). For an inherited property the parameter
    * of its declaring class's constructor.
    */
  def constructorParameter: Option[Parameter]

  /** This property with its value type `W`, after a run-time check that `W` is its [[tpe]] (7.3, 7.6; phase 1b):
    * `descriptor.property("name").flatMap(_.typed[String])`. The check is equality of the canonical types, with `tpe` as
    * seen from the descriptor the property was taken from; there is no conformance test before phase 4, so `typed[Any]`
    * of a `String` property is `None`. The result is the same member, not a copy.
    */
  def typed[W](using TypeToken[W]): Option[Property[T, W]]

/** The declared storage of a Scala `val`, `var` or `lazy val` (7.3; phase 1b). A field has no operations of its own: its
  * value is read and written through the property of the same name, through the class's own accessors. Its annotations
  * are those written on the field itself (8.4): an annotation written on a constructor `val` stays on the constructor
  * parameter unless a target meta-annotation says otherwise (phase 2). Fields have no override relation, so
  * `annotations` equals `declaredAnnotations` (8.7).
  */
trait Field[T, V] extends Member:

  /** Type as seen from the descriptor the field was taken from. */
  def tpe: Type

  /** A `var`. */
  def isMutable: Boolean

  /** A `lazy val`. */
  def isLazy: Boolean

  /** A JVM static field: a member of an object annotated `@scala.annotation.static`. */
  def isStatic: Boolean

trait Executable extends Member:
  /** Parameters, flattened over parameter lists. */
  def parameters: Seq[Parameter]

  /** The parameter lists in declaration order, with their kinds (7.3). */
  def parameterLists: Seq[ParameterList]

  /** The executable's own type parameters (a method's; none for a constructor, which uses the class's). */
  def typeParameters: Seq[TypeParameter]

  /** Whether the build generated a dispatch case (7.3, 10.3). */
  def invocability: Invocability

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

  /** Modifiers of the method (7.3): abstract, final, override, inline, extension, infix. */
  def modifiers: MethodModifiers

  /** The described methods this one overrides, nearest first (the compiler's override chain, 8.7). */
  def overridden: Seq[Method[?]]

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

/** The members a class declares itself, including those flattened into it from ancestors without descriptor (7.2). */
trait DeclaredMembers[T]:
  def constructors: Seq[Constructor[T]]
  def properties: Seq[Property[T, ?]]
  def property(name: String): Option[Property[T, ?]]
  def methods: Seq[Method[T]]
  def methodsNamed(name: String): Seq[Method[T]]
  /** The fields of the class itself and those flattened into it (phase 1b). */
  def fields: Seq[Field[T, ?]]
