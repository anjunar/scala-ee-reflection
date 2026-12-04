package com.anjunar.scalaee.reflection.internal

import com.anjunar.scalaee.reflection.{ClassKind, Modifiers, SymbolId, Type, TypeInfo, TypeInfoLevel, TypeParameterInfo}

/** Factories of the API's result classes, whose constructors are `private[reflection]` (review finding F5 of
  * docs/phase6/freeze.md), for code of this repository outside the package `com.anjunar.scalaee.reflection`: the AP0
  * fixtures that rebuild results to compare them. Internal, as the whole package: no API, changed without notice
  * (docs/guide/compatibility.md).
  */
object Results:

  /** A [[TypeInfo.ClassInfo]] with these fields. */
  def classInfo(
      symbol: SymbolId,
      kind: ClassKind,
      level: TypeInfoLevel,
      typeParameters: Seq[TypeParameterInfo],
      parents: Seq[Type],
      baseTypes: Seq[Type],
      modifiers: Modifiers
  ): TypeInfo.ClassInfo = new TypeInfo.ClassInfo(symbol, kind, level, typeParameters, parents, baseTypes, modifiers)
