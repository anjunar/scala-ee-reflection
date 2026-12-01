package anjunar.reflection.spi

import anjunar.reflection.{AnnotationValue, ClassKind, PropertyKind, Type, Variance}

/** The specification model of one described class (architecture document 4.2 item 3, 10.9, ADR-024).
  *
  * Pure data: strings, numbers, [[anjunar.reflection.Type]] values and positions. It holds no `Class` value; a run-time
  * class is a position in the class-token array of the generated class ([[ClassMetadata.classes]]), so the generator
  * builds the model without loading application classes, and the runtime resolves positions against the array of the
  * metadata class it loaded. The generator builds this model, writes it with [[SpecCodec]] into string constants, and
  * the runtime reads it back with the same codec; nothing else creates it.
  *
  * The classes are immutable case classes with structural equality, so that "decoding an encoded model gives an equal
  * model" is a plain `==`. Sequences are immutable; their implementation is not part of the model.
  *
  * Members are listed in declaration order. Only members declared by the class itself are listed (ADR-012); only
  * public members are described (ADR-008).
  *
  * @param id             `SymbolId` of the class or object; equal to the module index entry
  * @param fullName       Scala full name (`com.acme.domain.User`)
  * @param binaryName     JVM binary name (`com.acme.app.Conformance$` for an object)
  * @param kind           kind of the declaration
  * @param runtimeClass   position of the described class in [[ClassMetadata.classes]]: `classOf[C]`, `classOf[C[?]]`
  *                       for a generic class, `classOf[O.type]` for an object
  * @param typeParameters type parameters of the class, in order; `Type.Param(id, i)` refers to element `i`
  * @param parents        declared parents as the compiler reports them, in order (including the implicit
  *                       `java/lang/Object#` or superclass the compiler inserts)
  * @param baseTypes      every base type in linearisation order as seen from this class, starting with the class
  *                       applied to its own type parameters (or `Type.Singleton(id)` for an object)
  * @param annotations    class-level annotations in declaration order
  * @param constructors   public constructors; the primary constructor first
  * @param properties     public properties: `val`, `var`, parameterless `def` (7.4)
  * @param methods        public methods other than property accessors, including overloads, in declaration order
  */
final case class ClassSpec(
    id: String,
    fullName: String,
    binaryName: String,
    kind: ClassKind,
    runtimeClass: Int,
    typeParameters: Seq[TypeParameterSpec],
    parents: Seq[Type],
    baseTypes: Seq[Type],
    annotations: Seq[AnnotationSpec],
    constructors: Seq[ConstructorSpec],
    properties: Seq[PropertySpec],
    methods: Seq[MethodSpec]
)

/** A type parameter of a class or of a method. Method type parameters are always `Invariant`.
  *
  * @param lowerBound `scala/Nothing#` if not declared
  * @param upperBound `scala/Any#` if not declared
  */
final case class TypeParameterSpec(name: String, variance: Variance, lowerBound: Type, upperBound: Type)

/** A public constructor.
  *
  * @param id         `SymbolId` of the constructor: ``com/acme/domain/User#`<init>`().``, overloads disambiguated as
  *                   methods are
  * @param index      dispatch index for [[ClassMetadata.construct]]: the position in `ClassSpec.constructors`, or `-1`
  *                   if the constructor is not invocable (abstract class, signature outside the renderable subset)
  * @param primary    `true` for the primary constructor
  * @param clauses      parameter clauses in order
  * @param notInvocable why no dispatch case exists; defined exactly when `index` is `-1` (10.3)
  */
final case class ConstructorSpec(
    id: String,
    index: Int,
    primary: Boolean,
    clauses: Seq[ParameterClause],
    annotations: Seq[AnnotationSpec],
    notInvocable: Option[String] = None
):
  /** Parameters of all clauses, flattened: the order in which dispatch arguments are passed. */
  def parameters: Seq[ParameterSpec] = ParameterClause.flatten(clauses)

/** A public method.
  *
  * @param id             `SymbolId`, overloads disambiguated in declaration order: `greet().`, `greet(+1).`
  * @param index          dispatch index for [[ClassMetadata.invoke]]: the position in `ClassSpec.methods`, or `-1` if
  *                       the method is not invocable (inline method, signature outside the renderable subset)
  * @param typeParameters the method's own type parameters; `Type.Param(id, i)` refers to element `i`
  * @param clauses        parameter clauses in order; a method declared with `()` has one clause without parameters
  * @param returnType     declared result type, normalised
  * @param notInvocable   why no dispatch case exists; defined exactly when `index` is `-1` (10.3)
  */
final case class MethodSpec(
    id: String,
    name: String,
    index: Int,
    typeParameters: Seq[TypeParameterSpec],
    clauses: Seq[ParameterClause],
    returnType: Type,
    annotations: Seq[AnnotationSpec],
    notInvocable: Option[String] = None
):
  /** Parameters of all clauses, flattened: the order in which dispatch arguments are passed. */
  def parameters: Seq[ParameterSpec] = ParameterClause.flatten(clauses)

/** One parameter clause of a constructor or method. Generated dispatch code passes `using` clauses explicitly with
  * `using` and `implicit` clauses in plain parentheses.
  */
final case class ParameterClause(kind: ClauseKind, parameters: Seq[ParameterSpec])

object ParameterClause:
  def flatten(clauses: Seq[ParameterClause]): Seq[ParameterSpec] =
    if clauses.size == 1 then clauses.head.parameters
    else
      val b = Vector.newBuilder[ParameterSpec]
      clauses.foreach(c => b ++= c.parameters)
      b.result()

/** Modifier of a parameter clause. */
enum ClauseKind:
  case Plain, Using, Implicit

/** A parameter of a constructor or method.
  *
  * @param tpe          declared type, normalised (6.6)
  * @param runtimeClass position in [[ClassMetadata.classes]] of the erased class used for argument validation (10.3):
  *                     `classOf[Int]` (the primitive `int`) for `Int`, `classOf[Map[?, ?]]` for `Map[String, Int]`
  */
final case class ParameterSpec(name: String, tpe: Type, runtimeClass: Int, annotations: Seq[AnnotationSpec])

/** A public property.
  *
  * @param id           `SymbolId` of the getter (`com/acme/domain/User#name.`)
  * @param tpe          type as seen from the declaring class
  * @param runtimeClass position in [[ClassMetadata.classes]] of the erased class of the value
  * @param getter       dispatch index for [[ClassMetadata.get]]: the position in `ClassSpec.properties`
  * @param setter       dispatch index for [[ClassMetadata.set]]: the same position if writable, `-1` otherwise
  * @param annotations  annotations on the getter, the setter, the field and the primary-constructor parameter of the
  *                     same name (8.4)
  */
final case class PropertySpec(
    id: String,
    name: String,
    kind: PropertyKind,
    tpe: Type,
    runtimeClass: Int,
    getter: Int,
    setter: Int,
    annotations: Seq[AnnotationSpec]
)

/** One annotation occurrence.
  *
  * @param annotationType `SymbolId` of the annotation class
  * @param names          names of the explicitly written arguments, in parameter order (8.1, F4 of the AP0 report)
  * @param values         values of those arguments, parallel to `names`
  * @param instance       index for [[ClassMetadata.annotationInstance]], or `-1` if no instance can be generated.
  *                       Numbered from 0 across the class in this order: class annotations; for each constructor its
  *                       annotations, then those of its parameters; for each property its annotations; for each method
  *                       its annotations, then those of its parameters.
  */
final case class AnnotationSpec(annotationType: String, names: Seq[String], values: Seq[AnnotationValue], instance: Int)

/** What the registry needs to know about a class without loading its metadata class: one entry of the module index
  * (9.2, 9.3).
  *
  * @param id          `SymbolId` of the class or object, for example `com/acme/domain/User#`
  * @param fullName    Scala full name, `com.acme.domain.User`; for an object the name without `$`
  * @param binaryName  JVM binary name as returned by `Class.getName`: `com.acme.domain.User`, `com.acme.app.Conformance$`
  * @param kind        kind of the declaration
  * @param annotations `SymbolId`s of the class-level annotations in declaration order, one per occurrence
  * @param baseClasses `SymbolId`s of all base classes in linearisation order, excluding the class itself and
  *                    including `java/lang/Object#`, `scala/Matchable#` and `scala/Any#` where the compiler reports them
  */
final case class IndexEntry(
    id: String,
    fullName: String,
    binaryName: String,
    kind: ClassKind,
    annotations: Seq[String],
    baseClasses: Seq[String]
)
