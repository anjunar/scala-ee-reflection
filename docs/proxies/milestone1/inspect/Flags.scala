//> using scala 3.9.0
//> using dep org.scala-lang::scala3-tasty-inspector:3.9.0
package m1inspect
import scala.quoted.*
import scala.tasty.inspector.*
class FlagsInspector extends Inspector:
  def inspect(using Quotes)(tastys: List[Tasty[quotes.type]]): Unit =
    import quotes.reflect.*
    def classDefs(t: Tree): List[ClassDef] = t match
      case PackageClause(_, stats) => stats.flatMap(classDefs)
      case c: ClassDef             => List(c)
      case _                       => Nil
    tastys.flatMap(t => classDefs(t.ast)).foreach { c =>
      c.symbol.typeRef.baseClasses.filter(_.fullName.startsWith("x")).foreach { b =>
        val treeAvailable = try { b.tree; true } catch case _: Throwable => false
        println(c.name + " base " + b.fullName + ": NoInits=" + b.flags.is(Flags.NoInits) + ", tree " + (if treeAvailable && b.tree.isInstanceOf[ClassDef] && b.tree.asInstanceOf[ClassDef].body.nonEmpty then "available" else "not available"))
      }
    }
@main def flagsOf(appDir: String, libDir: String): Unit =
  val files = java.nio.file.Files.walk(java.nio.file.Paths.get(appDir)).toArray.map(_.toString).filter(_.endsWith(".tasty")).toList
  TastyInspector.inspectAllTastyFiles(files, Nil, List(libDir))(new FlagsInspector)
