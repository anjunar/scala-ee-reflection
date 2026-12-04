package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.{AnnotationData, ConstantKind, SymbolId, Type, TypeParameterInfo}

/** Creates the [[Type]] values of a decoded [[ClassSpec]] (architecture document 6.7). [[SpecCodec]] builds every type
  * through a factory; the runtime's subclass overrides [[intern]] to intern types registry-wide, so equal types are
  * usually the same instance. The plain factory interns nothing.
  *
  * Arguments are `SymbolId` strings and types previously obtained from the same factory. Unions and intersections are
  * flattened, deduplicated and ordered (6.6 rule 3). Variadic parameters take the elements directly:
  * `types.applied(t2, t1, t5)`.
  */
class TypeFactory:

  /** The canonical instance of `t`; `t` itself unless overridden. */
  def intern(t: Type): Type = t

  /** `Type.Class`: class, trait, enum, primitive, or unapplied type constructor. */
  final def cls(id: String): Type = intern(Type.Class(SymbolId(id)))

  /** `Type.Applied`: `applied(cls("scala/Option#"), t)` for `Option[T]`. */
  final def applied(constructor: Type, arguments: Type*): Type = intern(Type.Applied(constructor, arguments))

  /** `Type.Param`: type parameter `index` of the class or method `owner`. */
  final def param(owner: String, index: Int): Type = intern(Type.Param(SymbolId(owner), index))

  /** `Type.Wildcard`: `? >: lower <: upper`, only as a type argument. */
  final def wildcard(lower: Type, upper: Type): Type = intern(Type.Wildcard(lower, upper))

  /** `Type.Union`, normalised ([[Type.union]]). */
  final def union(members: Type*): Type = intern(Type.union(members))

  /** `Type.Intersection`, normalised ([[Type.intersection]]). */
  final def intersection(members: Type*): Type = intern(Type.intersection(members))

  /** `Type.Singleton`: `O.type` for the object or stable value `id`. */
  final def singleton(id: String): Type = intern(Type.Singleton(SymbolId(id)))

  /** `Type.Constant`: `value` boxed as the class of `kind` (the codec reads both from the record, `K i 1`). */
  final def constant(value: Boolean | Byte | Short | Char | Int | Long | Float | Double | String, kind: ConstantKind): Type =
    intern(Type.Constant(value, kind))

  /** `Type.Opaque`: reference to the opaque type alias `id`. */
  final def opaque(id: String, arguments: Type*): Type = intern(Type.Opaque(SymbolId(id), arguments))

  /** `Type.Member`: a path-dependent type or type projection `prefix#name`. */
  final def member(prefix: Type, name: String): Type = intern(Type.Member(prefix, name))

  /** `Type.Lambda`: a type lambda whose body refers to its parameters as `Type.Bound`. */
  final def lambda(parameters: Seq[TypeParameterInfo], body: Type): Type = intern(Type.Lambda(parameters, body))

  /** `Type.Bound`: parameter `index` of the lambda `level` lambdas out (phase 4). */
  final def bound(level: Int, index: Int): Type = intern(Type.Bound(level, index))

  /** `Type.ByName`: `=> underlying`, at the top of a parameter type. */
  final def byName(underlying: Type): Type = intern(Type.ByName(underlying))

  /** `Type.Repeated`: `element*`, at the top of a parameter type. */
  final def repeated(element: Type): Type = intern(Type.Repeated(element))

  /** `Type.Annotated`: `underlying` with annotations written on it. */
  final def annotated(underlying: Type, annotations: Seq[AnnotationData]): Type = intern(Type.Annotated(underlying, annotations))

  /** `Type.Unsupported`: a form the conversion does not handle, with its description. */
  final def unsupported(description: String): Type = intern(Type.Unsupported(description))
