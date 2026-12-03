//> using scala 3.9.0
//> using dep org.scala-lang::scala3-tasty-inspector:3.9.0
package m1inspect

import scala.quoted.*
import scala.tasty.inspector.*

/** Prototype of the build-time check that would make placeholder construction safe (strategy S5): a class's
  * construction is inert when its own body, the bodies of its described superclasses and traits, and the arguments it
  * passes to their constructors only store values. Also lists which public members a delegating proxy can override.
  */
class InertInspector extends Inspector:
  def inspect(using Quotes)(tastys: List[Tasty[quotes.type]]): Unit =
    import quotes.reflect.*

    def classDefs(t: Tree): List[ClassDef] = t match
      case PackageClause(_, stats) => stats.flatMap(classDefs)
      case c: ClassDef             => c :: c.body.flatMap(classDefs)
      case _                       => Nil

    val all = tastys.flatMap(t => classDefs(t.ast)).filterNot(_.symbol.flags.is(Flags.Module))

    def isParam(s: Symbol): Boolean = s.flags.is(Flags.ParamAccessor) || s.flags.is(Flags.Param)

    /** An expression that only yields a value: a literal, a constructor parameter, `this`, `uninitialized`. */
    def inertExpr(t: Term): Boolean = t match
      case Literal(_)                                  => true
      case This(_)                                     => true
      case Typed(e, _)                                 => inertExpr(e)
      case Inlined(_, Nil, e)                          => inertExpr(e)
      case Ident(_) if isParam(t.symbol)               => true
      case Select(This(_), _) if isParam(t.symbol)     => true
      case _ if t.symbol.name == "uninitialized" && t.symbol.owner.fullName.startsWith("scala.compiletime") => true
      case _                                           => false

    def show(t: Tree): String =
      val s = try t.show(using Printer.TreeShortCode) catch case _: Throwable => t.toString
      val one = s.replace('\n', ' ').replaceAll(" +", " ")
      if one.length > 70 then one.take(67) + "..." else one

    /** Why a template's own statements are not inert; empty if they are. */
    def bodyIssues(c: ClassDef): List[String] =
      c.body.flatMap {
        case d: DefDef                                                   => Nil
        case t: TypeDef                                                  => Nil
        case v: ValDef if v.symbol.flags.is(Flags.Lazy)                  => Nil
        case v: ValDef if v.symbol.flags.is(Flags.Module)                => Nil
        case v: ValDef if v.symbol.flags.is(Flags.Deferred)              => Nil
        case v: ValDef => v.rhs match
            case Some(r) if inertExpr(r) => Nil
            case Some(r)                 => List("val " + v.name + " = " + show(r))
            case None                    => Nil
        case i: Import                                                   => Nil
        case other                                                       => List("statement " + show(other))
      }

    def parentArgIssues(c: ClassDef): List[String] =
      c.parents.flatMap {
        case t: Term =>
          def args(x: Term): List[Term] = x match
            case Apply(f, as)     => args(f) ++ as
            case TypeApply(f, _)  => args(f)
            case _                => Nil
          args(t).filterNot(inertExpr).map(a => "argument " + show(a) + " to " + t.tpe.typeSymbol.name)
        case _ => Nil
      }

    val byName = all.map(c => c.symbol -> c).toMap
    def isPlatform(s: Symbol): Boolean =
      Set("java.lang.Object", "scala.Any", "scala.AnyRef", "scala.Matchable", "scala.Product", "scala.Equals", "java.io.Serializable").contains(s.fullName)

    def constructionIssues(c: ClassDef): List[String] =
      val own = (bodyIssues(c) ++ parentArgIssues(c)).map(c.name + ": " + _)
      val ancestors = c.symbol.typeRef.baseClasses.drop(1).filterNot(isPlatform).flatMap { b =>
        byName.get(b) match
          case Some(bd) => (bodyIssues(bd) ++ parentArgIssues(bd)).map(b.name + ": " + _)
          case None if b.flags.is(Flags.Trait) && b.flags.is(Flags.NoInits) => Nil
          case None     => List(b.fullName + ": no tree, cannot be checked")
      }
      own ++ ancestors

    def members(c: ClassDef): (List[String], List[String]) =
      val ms = c.symbol.typeRef.baseClasses.filterNot(isPlatform).flatMap(_.declarations)
        .filter(m => !m.isClassConstructor && !m.flags.is(Flags.Private) && !m.flags.is(Flags.Protected) && !m.flags.is(Flags.Synthetic) && !m.isType)
        .filterNot(m => m.flags.is(Flags.Module))
        .groupBy(_.name).values.map(_.head).toList.sortBy(_.name)
      val ok  = List.newBuilder[String]
      val not = List.newBuilder[String]
      ms.foreach { m =>
        val f = m.flags
        if f.is(Flags.Final) then not += (m.name + " (final)")
        else if f.is(Flags.Lazy) then not += (m.name + " (lazy val)")
        else if f.is(Flags.Mutable) && !f.is(Flags.Deferred) then not += (m.name + " (var)")
        else if m.isValDef && !f.is(Flags.Method) && !f.is(Flags.Mutable) then not += (m.name + " (val)")
        else if f.is(Flags.ParamAccessor) || f.is(Flags.CaseAccessor) || (f.is(Flags.StableRealizable) && !f.is(Flags.Method)) then not += (m.name + " (val)")
        else if m.name.endsWith("_=") then ()
        else ok += m.name
      }
      (ok.result(), not.result())

    all.sortBy(_.name).foreach { c =>
      val f = c.symbol.flags
      val kind =
        if f.is(Flags.Trait) then "trait"
        else if f.is(Flags.Final) then "final class"
        else if f.is(Flags.Sealed) then "sealed class"
        else if f.is(Flags.Case) then "case class"
        else "class"
      val issues = constructionIssues(c)
      val (ok, not) = members(c)
      println(c.name + " [" + kind + (if f.is(Flags.NoInits) then ", NoInits" else "") + "]")
      println("  construction: " + (if issues.isEmpty then "inert" else "NOT inert"))
      issues.foreach(i => println("    - " + i))
      println("  delegable: " + ok.mkString(", "))
      if not.nonEmpty then println("  not delegable: " + not.mkString(", "))
    }

@main def inspectInert(dir: String): Unit =
  val files = java.nio.file.Files.walk(java.nio.file.Paths.get(dir)).toArray.map(_.toString).filter(_.endsWith(".tasty")).toList
  TastyInspector.inspectTastyFiles(files)(new InertInspector)
