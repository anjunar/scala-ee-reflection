package anjunar.reflection.spi

import anjunar.reflection.Type

/** Creates the [[Type]] values of a [[ClassSpec]] (architecture document 6.7). The runtime's implementation interns
  * them registry-wide, so equal types are usually the same instance.
  *
  * Generated code calls only these methods; it never calls the `Type` case constructors directly. Arguments are
  * `SymbolId` strings and types previously obtained from the same factory. Every result is normalised (6.6); unions and
  * intersections are flattened, deduplicated and ordered by the factory. Variadic parameters take the elements of the
  * sequence directly: `types.applied(t2, t1, t5)`.
  */
abstract class TypeFactory:

  /** `Type.Class`: class, trait, enum, primitive, or unapplied type constructor. */
  def cls(id: String): Type

  /** `Type.Applied`: `applied(cls("scala/Option#"), t)` for `Option[T]`. */
  def applied(constructor: Type, arguments: Type*): Type

  /** `Type.Param`: type parameter `index` of the class or method `owner`. */
  def param(owner: String, index: Int): Type

  /** `Type.Wildcard`: `? >: lower <: upper`, only as a type argument. */
  def wildcard(lower: Type, upper: Type): Type

  def union(members: Type*): Type

  def intersection(members: Type*): Type

  /** `Type.Singleton`: `O.type` for the object or stable value `id`. */
  def singleton(id: String): Type

  def constant(value: Boolean | Byte | Short | Char | Int | Long | Float | Double | String): Type

  /** `Type.Opaque`: reference to the opaque type alias `id`. */
  def opaque(id: String, arguments: Type*): Type

  def member(prefix: Type, name: String): Type

  def byName(underlying: Type): Type

  def repeated(element: Type): Type

  def unsupported(description: String): Type
