package com.anjunar.scalaee.reflection.compiler

import com.anjunar.scalaee.reflection.Type
import com.anjunar.scalaee.reflection.compiler.Renderer.Env
import com.anjunar.scalaee.reflection.internal.{ClassSpec, ParameterSpec, TypeParameterSpec}

/** Generic helpers (phase 6; milestone 6 of phase 4, docs/phase6/types.md): the dispatch of members whose type
  * parameters have no instantiation the direct cases can write.
  *
  * A direct case instantiates every type parameter at its upper bound (10.5): `t.max[Ordered[?]](...)` does not
  * type-check for `max[T <: Ordered[T]]`, a higher-kinded parameter has no proper type as its bound, and a parameter with
  * a lower and an upper bound may have none between them once the class's parameters are fixed. Such a member is
  * dispatched through a private polymorphic method of the metadata class, its helper, which declares the class's and the
  * member's type parameters with their declared bounds, casts the target and the arguments to types written in terms of
  * them, and calls the member with them as explicit type arguments:
  *
  * {{{
  *   private def `invoke$3`[M0 <: _root_.scala.math.Ordered[M0]](target: _root_.scala.Any, args: _root_.scala.Array[_root_.scala.Any]): _root_.scala.Any =
  *     target.asInstanceOf[_root_.p.Forms].max[M0](args(0).asInstanceOf[_root_.scala.collection.immutable.List[M0]])
  * }}}
  *
  * The dispatch case calls the helper without type arguments: the compiler instantiates each by its lower bound
  * (`Nothing`, or the declared lower bound), which satisfies every bound, and inside the helper the parameters are
  * abstract, so every cast erases to the erasure of its bound, as the compiler's own call would. A cast to `Nothing` or a
  * result of type `Nothing` never occurs (they throw at run time), and no `C[?]` of a class whose higher-kinded parameter
  * refers to the class's parameters is written (it does not type-check).
  *
  * Only members whose direct case does not type-check get a helper: the generated code of every other member is as
  * before. A member whose types do not render even in a helper (refinements, path-dependent types) stays not invocable
  * with its reason (R101).
  *
  * Names: a helper's name holds a `$` and is written in backticks, as the metadata class's own name is; its type
  * parameters (`C0`, `M0`, the lambda parameters `L0_0`) hold none, since Scala 3.9 warns about a type parameter whose
  * name holds a `$` even in backticks (E230). They cannot capture a name: every type in a helper is written from
  * `_root_`.
  */
private[compiler] object Generic:

  /** The name of the helper's parameter for class type parameter `i`. */
  def classParameter(i: Int): String = "C" + i

  /** The name of the helper's parameter for the member's own type parameter `i`. */
  def memberParameter(i: Int): String = "M" + i

  /** The helper's names of the type parameters of the class `classId` and of the member `memberId`. */
  def names(classId: String, memberId: String): (String, Int) => Option[String] =
    (owner, i) =>
      if owner == classId then Some(classParameter(i))
      else if owner == memberId then Some(memberParameter(i))
      else None

  /** A class one of whose type parameters is higher-kinded: no direct case can cast a target to it (its type parameters
    * have no proper type as their upper bounds; milestone 8 of phase 1), so every member that takes a target goes through
    * a helper.
    */
  def targetless(spec: ClassSpec): Boolean = spec.typeParameters.exists(tp => higherKinded(tp.upperBound) || higherKinded(tp.lowerBound))

  def higherKinded(t: Type): Boolean = t match
    case _: Type.Lambda      => true
    case Type.Unsupported(d) => d.startsWith("type lambda")
    case _                   => false

  /** The helper's type parameter clause, `[C0, C1[L0_0] <: ..., M0 <: ...]` (empty where there are none), or why it
    * cannot be written. The class's parameters are declared only for a member that takes a target or creates an instance:
    * an object has none.
    */
  def clause(spec: ClassSpec, memberId: String, memberTypeParameters: Seq[TypeParameterSpec]): Either[String, String] =
    val n  = names(spec.id, memberId)
    val cs = spec.typeParameters.indices.map(i => Renderer.typeParameterClause(classParameter(i), spec.typeParameters(i).lowerBound, spec.typeParameters(i).upperBound, n))
    val ms = memberTypeParameters.indices.map(i => Renderer.typeParameterClause(memberParameter(i), memberTypeParameters(i).lowerBound, memberTypeParameters(i).upperBound, n))
    cs.indexWhere(_.isEmpty) match
      case i if i >= 0 => Left("class type parameter " + spec.typeParameters(i).name + " has a bound outside the renderable subset")
      case _ =>
        ms.indexWhere(_.isEmpty) match
          case i if i >= 0 => Left("type parameter bound " + memberTypeParameters(i).upperBound.show + " is outside the renderable subset")
          case _ =>
            val all = cs.map(_.get) ++ ms.map(_.get)
            Right(if all.isEmpty then "" else all.mkString("[", ", ", "]"))

  /** The type the helper casts the target to: the class applied to the helper's class parameters, `O.type` for an
    * object.
    */
  def target(spec: ClassSpec, isObject: Boolean): String =
    val p = Renderer.path(spec.id).get
    if isObject then p + ".type"
    else if spec.typeParameters.isEmpty then p
    else spec.typeParameters.indices.map(classParameter).mkString(p + "[", ", ", "]")

  /** A type in the helper's terms. */
  def render(t: Type, spec: ClassSpec, memberId: String): Option[String] = Renderer.sourceWithLambdas(t, names(spec.id, memberId))

  /** Why member `memberId` cannot be dispatched through a helper either; `None` if it can. `env` holds the bounds of the
    * class's and the member's type parameters and the module's opaque types, for the parameters' run-time classes.
    */
  def problem(spec: ClassSpec, memberId: String, memberTypeParameters: Seq[TypeParameterSpec], parameters: Seq[ParameterSpec], env: Env): Option[String] =
    clause(spec, memberId, memberTypeParameters).left.toOption.orElse(
      parameters
        .find(p => render(p.tpe, spec, memberId).isEmpty || Renderer.erasure(p.tpe, env).isEmpty)
        .map(p => "parameter " + p.name + ": " + p.tpe.show + " is outside the renderable subset")
    )

  /** Why a property of the class cannot be read or written through a helper; `None` if it can. */
  def propertyProblem(spec: ClassSpec, propertyId: String, tpe: Type): Option[String] =
    clause(spec, propertyId, Nil).left.toOption.orElse(
      if render(tpe, spec, propertyId).isEmpty then Some("its type " + tpe.show + " is outside the renderable subset") else None
    )
