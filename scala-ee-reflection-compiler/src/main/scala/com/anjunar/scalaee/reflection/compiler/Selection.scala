package com.anjunar.scalaee.reflection.compiler

import java.util.regex.Pattern

/** Which classes of a module the generator describes (architecture document 9.1, 12.2; phase 3).
  *
  * @param annotated `reflectionScope := Annotated`: only the roots and the classes of the module that their public
  *                  signatures reach, transitively. A root is a class that carries `@reflect`, or an annotation whose
  *                  class reaches `@reflect` through a chain of meta-annotations (written on it or inherited, 8.7; CDI
  *                  RR-5), or that inherits `@reflect` from a base class or trait; or an annotation class that carries a
  *                  meta-annotation (one not [[Selection.ignoredMetaAnnotation]]). The classes and traits of the proxy
  *                  shapes a selected class requests are selected too. Otherwise every public class (scope `All`, the
  *                  default). The rules in full are with `ExtractionRun.select`.
  * @param include   `reflectionInclude`: globs over full class names; empty means every class
  * @param exclude   `reflectionExclude`: globs over full class names
  *
  * A glob matches a full Scala class name (`com.acme.domain.User`, `com.acme.Outer.Inner`): `*` stands for any run of
  * characters other than `.`, `**` for any run of characters, everything else for itself. Include and exclude decide
  * which classes may be described at all, before the scope; `@unreflected` on a class leaves it out in every scope.
  */
final case class Selection(annotated: Boolean = false, include: List[String] = Nil, exclude: List[String] = Nil):
  private val includes = include.map(Selection.glob)
  private val excludes = exclude.map(Selection.glob)

  /** Whether include and exclude admit the class of this full name. */
  def admits(fullName: String): Boolean =
    (includes.isEmpty || includes.exists(_.matcher(fullName).matches)) && !excludes.exists(_.matcher(fullName).matches)

  def isDefault: Boolean = !annotated && include.isEmpty && exclude.isEmpty

object Selection:
  val All: Selection = Selection()

  def glob(g: String): Pattern =
    val sb = new StringBuilder
    var i  = 0
    while i < g.length do
      if g.startsWith("**", i) then { sb ++= ".*"; i += 2 }
      else if g(i) == '*' then { sb ++= "[^.]*"; i += 1 }
      else { sb ++= Pattern.quote(g(i).toString); i += 1 }
    Pattern.compile(sb.toString)

  /** A comma-separated list of globs, as the command line takes it. */
  def globs(s: String): List[String] = s.split(',').map(_.trim).filter(_.nonEmpty).toList

  /** Packages whose annotations are the compiler's own: they say nothing a framework discovers by. */
  private val IgnoredMetaPrefixes = List("scala.annotation.internal.", "scala.annotation.meta.", "scala.annotation.unchecked.")

  /** Annotations of the standard library that document, silence or steer the compiler, and this library's directives
    * `@notInherited` (how the annotation is inherited, 8.7) and `@arrays` (how a described class is generated, 7.2).
    */
  private val IgnoredMetaNames = Set(
    "scala.deprecated", "scala.deprecatedName", "scala.deprecatedInheritance", "scala.deprecatedOverriding",
    "scala.annotation.nowarn", "scala.annotation.unused", "scala.annotation.experimental", "scala.annotation.since",
    "scala.annotation.implicitNotFound", "scala.annotation.implicitAmbiguous", "scala.annotation.showAsInfix",
    "scala.annotation.transparentTrait", "scala.annotation.targetName", "scala.SerialVersionUID",
    "com.anjunar.scalaee.reflection.annotation.notInherited", "com.anjunar.scalaee.reflection.annotation.arrays"
  )

  /** Whether an annotation, by the full name of its class, does not make the annotation class it is written on a root of
    * the `Annotated` scope (CDI RR-5, rule 3: an annotation class that carries a meta-annotation is a root): the
    * annotations of `scala.annotation.internal`, `scala.annotation.meta` and `scala.annotation.unchecked`, the
    * `deprecated` family, `nowarn`, `unused`, `experimental`, `since`, `implicitNotFound`, `implicitAmbiguous`,
    * `showAsInfix`, `transparentTrait`, `targetName`, `SerialVersionUID`, and the directives `@notInherited` and
    * `@arrays`. `@reflect`, `@proxied`, `@proxiedResult` and `@proxiedParameter` count. Java annotations are not listed
    * here: they are never meta-annotations of a Scala annotation class (ADR-022), the generator skips them.
    */
  def ignoredMetaAnnotation(fullName: String): Boolean =
    IgnoredMetaNames(fullName) || IgnoredMetaPrefixes.exists(fullName.startsWith)
