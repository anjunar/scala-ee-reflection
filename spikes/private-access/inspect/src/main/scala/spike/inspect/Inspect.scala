package spike.inspect

import scala.quoted.*
import scala.tasty.inspector.*
import spike.pa.Layout

/** The generator's side (questions 2 and 3), as the generator would do it: read the module's TASTy through the TASTy
  * Inspector (ADR-002), find the classes whose companion has a member of type `PrivateAccess[C]`, and compute their
  * layout with the same `Layout.render` the macro used. One line per opted-in class, plus what TASTy holds for the
  * accessor member (the unexpanded inline call, or the expansion) and the pickled flags of the private members.
  *
  * Arguments: substrings of the JARs on the class path to inspect (default: the fixture's).
  */
object Inspect:

  def main(args: Array[String]): Unit =
    val classpath = System.getProperty("java.class.path").split(java.io.File.pathSeparator).toList
    val wanted    = if args.isEmpty then List("fixture_3") else args.toList
    val jars      = classpath.filter(p => p.endsWith(".jar") && wanted.exists(w => new java.io.File(p).getName.contains(w)))
    println("inspecting " + jars.map(j => new java.io.File(j).getName).mkString(", "))
    TastyInspector.inspectAllTastyFiles(Nil, jars, classpath)(new Detect)

  private final class Detect extends Inspector:
    def inspect(using q: Quotes)(tastys: List[Tasty[q.type]]): Unit =
      import q.reflect.*
      val accessorClass = Symbol.requiredClass("spike.pa.PrivateAccess")
      val found         = scala.collection.mutable.ListBuffer.empty[Symbol]
      val traverser = new TreeTraverser:
        override def traverseTree(tree: Tree)(owner: Symbol): Unit =
          tree match
            case cd: ClassDef if !cd.symbol.flags.is(Flags.Module) && !cd.symbol.name.contains("$anon") =>
              found += cd.symbol
            case _ =>
          super.traverseTree(tree)(owner)
      tastys.foreach(t => traverser.traverseTree(t.ast)(Symbol.spliceOwner))

      def accessorOf(cls: Symbol): Option[Symbol] =
        val module = cls.companionModule
        if module.isNoSymbol then None
        else
          module.moduleClass.declarations.find { m =>
            m.isTerm && !m.isClassConstructor && {
              val t = module.moduleClass.typeRef.memberType(m) match
                case ByNameType(r)               => r
                case MethodType(Nil, Nil, r)     => r
                case PolyType(_, _, r)           => r
                case r                           => r
              val base = t.baseType(accessorClass)
              base match
                case AppliedType(_, List(arg)) => arg.classSymbol.contains(cls)
                case _                         => false
            }
          }

      for cls <- found.toList.distinct.sortBy(_.fullName) do
        accessorOf(cls) match
          case None => println(s"${cls.fullName}: no accessor in the companion; private members are metadata only")
          case Some(a) =>
            val rhs = a.tree match
              case ValDef(_, _, Some(r))    => r.show
              case DefDef(_, _, _, Some(r)) => r.show
              case other                    => "(no right-hand side in TASTy)"
            println(s"${cls.fullName}: accessor ${a.name} [${a.flags.show}]")
            println(s"  in TASTy: ${if rhs.length > 160 then rhs.take(160) + " ..." else rhs}")
            println(s"  layout ${cls.fullName}: ${Layout.render(cls, Layout.Rule.Strict)}")
            val pickled = cls.declarations.filter(s => s.isTerm && (s.flags.is(Flags.Private) || s.flags.is(Flags.Protected)))
            println("  pickled flags: " + pickled.map(s => s.name + " " + s.flags.show).mkString("; "))
