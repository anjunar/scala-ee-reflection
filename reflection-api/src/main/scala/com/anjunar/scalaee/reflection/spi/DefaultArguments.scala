package com.anjunar.scalaee.reflection.spi

import com.anjunar.scalaee.reflection.internal.quoted.DefaultArgumentsMacro

/** Default arguments for generated code (10.1, 10.3): the `…WithDefaults` cases of a generated metadata class fill an
  * omitted argument with `DefaultArguments.get(prefix, "<getter>", <earlier arguments>*)`.
  *
  * The compiler's default getters (`greet$default$1`, `$lessinit$greater$default$2` in the companion for constructors)
  * cannot be named in Scala 3 source: their names are derived names that no identifier denotes. This macro selects the
  * getter by its name in TASTy, applies it to the upper bounds of its type parameters and to the arguments of the clauses
  * before the parameter's, split by the getter's own clauses; the expansion is the plain getter call, so generated code
  * still contains no lambda and no reflection (13.1). A name that does not denote a default getter of `prefix`'s class
  * fails the compilation of the generated file with a message naming both.
  */
object DefaultArguments:

  /** The value of the default getter `getter` of `prefix` (an instance for a method's default, the companion object for
    * a constructor's), applied to `earlier`.
    */
  transparent inline def get(inline prefix: Any, inline getter: String, inline earlier: Any*): Any =
    ${ DefaultArgumentsMacro.get('prefix, 'getter, 'earlier) }
