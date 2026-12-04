package com.anjunar.scalaee.reflection.compiler

import com.anjunar.scalaee.reflection.{SymbolId, Type, TypeParameterInfo, Variance}
import com.anjunar.scalaee.reflection.internal.TypeParameterSpec

/** Phase 6 (docs/phase6/types.md, section 2): the class-literal arguments of `Renderer.literalArgument`, which lift R113
  * for a higher-kinded parameter bounded by the class's own parameters, and keep it where a lambda to `Nothing` is not
  * enough.
  */
class RendererSuite extends munit.FunSuite:

  private val seqish  = "p4/Seqish#"
  private val owner   = SymbolId(seqish)
  private val nothing = Type.Class(Type.NothingSymbol)
  private val any     = Type.Class(Type.AnySymbol)
  private val ops     = Type.Class(SymbolId("p4/Ops#"))

  private def lambdaParameter(lower: Type = nothing, upper: Type = any) = TypeParameterInfo("x", Variance.Invariant, lower, upper)

  /** `CC[x] <: Ops[x, CC, CC[x]]`, parameter 1 of `Seqish[A, CC[x] <: ...]`. */
  private val selfBody = Type.Applied(ops, Seq(Type.Bound(0, 0), Type.Param(owner, 1), Type.Applied(Type.Param(owner, 1), Seq(Type.Bound(0, 0)))))
  private val selfBounded = Type.Lambda(Seq(lambdaParameter()), selfBody)

  private def parameter(lower: Type, upper: Type) = TypeParameterSpec("CC", Variance.Invariant, lower, upper)

  test("a proper type parameter takes a wildcard"):
    assertEquals(Renderer.literalArgument(seqish, 2, parameter(nothing, any)), Some("?"))

  test("a higher-kinded parameter whose bound does not mention the class's parameters takes a wildcard"):
    val bound = Type.Lambda(Seq(lambdaParameter()), Type.Applied(ops, Seq(Type.Bound(0, 0), any, any)))
    assertEquals(Renderer.literalArgument(seqish, 2, parameter(nothing, bound)), Some("?"))

  test("a higher-kinded parameter bounded by the class's own parameters takes a lambda to Nothing"):
    assertEquals(Renderer.literalArgument(seqish, 2, parameter(nothing, selfBounded)), Some("[L0_0] =>> _root_.scala.Nothing"))
    val lowerAsLambda = Type.Lambda(Seq(lambdaParameter()), nothing)
    assertEquals(Renderer.literalArgument(seqish, 2, parameter(lowerAsLambda, selfBounded)), Some("[L0_0] =>> _root_.scala.Nothing"))
    val two = Type.Lambda(Seq(lambdaParameter(), lambdaParameter()), selfBody)
    assertEquals(Renderer.literalArgument(seqish, 2, parameter(nothing, two)), Some("[L0_0, L0_1] =>> _root_.scala.Nothing"))

  test("a lambda to Nothing is not enough: higher-kinded parameters of the parameter, or a lower bound (R113 stays)"):
    val nested = Type.Lambda(Seq(lambdaParameter(upper = Type.Lambda(Seq(lambdaParameter()), any))), selfBody)
    assertEquals(Renderer.literalArgument(seqish, 2, parameter(nothing, nested)), None)
    val lower = Type.Lambda(Seq(lambdaParameter()), Type.Class(SymbolId("scala/collection/immutable/List#")))
    assertEquals(Renderer.literalArgument(seqish, 2, parameter(lower, selfBounded)), None)

  test("the described class's literal joins the arguments"):
    assertEquals(Renderer.describedClass(seqish, false, Seq("?", "[L0_0] =>> _root_.scala.Nothing")), "_root_.p4.Seqish[?, [L0_0] =>> _root_.scala.Nothing]")
    assertEquals(Renderer.describedClass(seqish, false, 2), "_root_.p4.Seqish[?, ?]")
    assertEquals(Renderer.describedClass("p4/Seqish.", true, 0), "_root_.p4.Seqish.type")
