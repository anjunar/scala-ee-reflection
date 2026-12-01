package anjunar.reflection.spi

import anjunar.reflection.{AnnotationValue, ClassKind, PropertyKind, Type, Variance}

/** The canonical model of one described class, as produced by [[ClassMetadata.spec]] (architecture document 4.3).
  *
  * Spec classes are plain data holders. Generated code creates them with `new` and named arguments, in the parameter
  * order shown here, so that the generated text stays readable and a reordering of parameters is a compile error
  * rather than a silent change. Arrays are owned by the runtime after `spec` returns and are never mutated.
  *
  * Members are listed in declaration order. Only members declared by the class itself are listed (ADR-012); only
  * public members are described in AP0 (ADR-008).
  *
  * @param id             `SymbolId` of the class or object; equal to the module index entry
  * @param fullName       Scala full name (`com.acme.domain.User`)
  * @param binaryName     JVM binary name (`com.acme.app.Conformance$` for an object)
  * @param kind           kind of the declaration
  * @param runtimeClass   class literal of the described class: `classOf[C]`, `classOf[C[?]]` for a generic class,
  *                       `classOf[O.type]` for an object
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
final class ClassSpec(
    val id: String,
    val fullName: String,
    val binaryName: String,
    val kind: ClassKind,
    val runtimeClass: Class[?],
    val typeParameters: Array[TypeParameterSpec],
    val parents: Array[Type],
    val baseTypes: Array[Type],
    val annotations: Array[AnnotationSpec],
    val constructors: Array[ConstructorSpec],
    val properties: Array[PropertySpec],
    val methods: Array[MethodSpec]
)

/** A type parameter of a class.
  *
  * @param lowerBound `scala/Nothing#` if not declared
  * @param upperBound `scala/Any#` if not declared
  */
final class TypeParameterSpec(
    val name: String,
    val variance: Variance,
    val lowerBound: Type,
    val upperBound: Type
)

/** A public constructor.
  *
  * @param id         `SymbolId` of the constructor: ``com/acme/domain/User#`<init>`().``, overloads disambiguated as
  *                   methods are
  * @param index      dispatch index for [[ClassMetadata.construct]]: the position in `ClassSpec.constructors`, or `-1`
  *                   if the constructor is not invocable (abstract class, signature outside the renderable subset)
  * @param primary    `true` for the primary constructor
  * @param parameters parameters of all parameter lists, flattened
  */
final class ConstructorSpec(
    val id: String,
    val index: Int,
    val primary: Boolean,
    val parameters: Array[ParameterSpec],
    val annotations: Array[AnnotationSpec]
)

/** A parameter of a constructor or method.
  *
  * @param tpe          declared type, normalised (6.6)
  * @param runtimeClass erased class used for argument validation (10.3): `classOf[Int]` (the primitive `int`) for
  *                     `Int`, `classOf[Map[?, ?]]` for `Map[String, Int]`, the underlying class for an opaque type
  */
final class ParameterSpec(
    val name: String,
    val tpe: Type,
    val runtimeClass: Class[?],
    val annotations: Array[AnnotationSpec]
)

/** A public property.
  *
  * @param id           `SymbolId` of the getter (`com/acme/domain/User#name.`)
  * @param tpe          type as seen from the declaring class
  * @param runtimeClass erased class of the value, as for [[ParameterSpec.runtimeClass]]
  * @param getter       dispatch index for [[ClassMetadata.get]]: the position in `ClassSpec.properties`
  * @param setter       dispatch index for [[ClassMetadata.set]]: the same position if writable, `-1` otherwise
  * @param annotations  annotations on the getter, the setter, the field and the primary-constructor parameter of the
  *                     same name (8.4)
  */
final class PropertySpec(
    val id: String,
    val name: String,
    val kind: PropertyKind,
    val tpe: Type,
    val runtimeClass: Class[?],
    val getter: Int,
    val setter: Int,
    val annotations: Array[AnnotationSpec]
)

/** A public method.
  *
  * @param id         `SymbolId`, overloads disambiguated in declaration order: `greet().`, `greet(+1).`
  * @param index      dispatch index for [[ClassMetadata.invoke]]: the position in `ClassSpec.methods`, or `-1` if the
  *                   method is not invocable (inline method, signature outside the renderable subset)
  * @param parameters parameters of all parameter lists, flattened
  * @param returnType declared result type, normalised
  */
final class MethodSpec(
    val id: String,
    val name: String,
    val index: Int,
    val parameters: Array[ParameterSpec],
    val returnType: Type,
    val annotations: Array[AnnotationSpec]
)

/** One annotation occurrence.
  *
  * @param annotationType `SymbolId` of the annotation class
  * @param names          names of the explicitly written arguments, in source order; positional arguments are named
  *                       after their parameter
  * @param values         values of those arguments, parallel to `names`
  * @param instance       index for [[ClassMetadata.annotationInstance]], or `-1` if no instance can be generated
  */
final class AnnotationSpec(
    val annotationType: String,
    val names: Array[String],
    val values: Array[AnnotationValue],
    val instance: Int
)
