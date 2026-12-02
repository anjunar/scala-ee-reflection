package com.anjunar.scalaee.reflection.compiler

import java.util.regex.Pattern

/** Which classes of a module the generator describes (architecture document 9.1, 12.2; phase 3).
  *
  * @param annotated `reflectionScope := Annotated`: only classes that carry `@reflect`, or an annotation whose class
  *                  carries `@reflect` (written on them or inherited, 8.7), and the classes of the module that their
  *                  public signatures reach, transitively. Otherwise every public class (scope `All`, the default).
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
