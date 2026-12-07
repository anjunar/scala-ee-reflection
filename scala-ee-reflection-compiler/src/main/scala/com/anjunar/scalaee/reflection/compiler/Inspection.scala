package com.anjunar.scalaee.reflection.compiler

import java.io.File.pathSeparator

import scala.quoted.runtime.impl.QuotesImpl
import scala.tasty.inspector.{Inspector, Tasty, TastyInspector}

import dotty.tools.dotc.{CompilationUnit, Compiler, Driver, Run}
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.core.Mode
import dotty.tools.dotc.core.Phases.Phase
import dotty.tools.dotc.fromtasty.{ReadTasty, TASTYCompiler, TASTYRun}
import dotty.tools.dotc.quoted.QuotesCache
import dotty.tools.dotc.util.ClasspathFromClassloader

/** How the generator reads a module's TASTy files (ADR-002, ADR-030; docs/platforms/scalajs-tasty.md).
  *
  * A module is read as its compiler wrote it. On the JVM and on Scala Native that needs no compiler option, and the
  * public `TastyInspector` reads it. A Scala.js module's compiler ran with `-scalajs`, under which Scala 3 reads Scala 2's
  * pseudo-union `js.|[A, B]` as the union `A | B` and erases it as Scala 2 does; a reference to a Scala 2 member with
  * such a parameter, `js.JSON.stringify` for one, carries that signature. Read without the option, the reference does
  * not resolve and the file is unreadable (R111). `TastyInspector` takes no compiler options, so for Scala.js the
  * generator runs the inspector's own driver, the same phases and options, with the platform's options added.
  */
private[compiler] object Inspection:

  /** The compiler options under which a module of `platform` (jvm, js or native) is read. */
  def options(platform: String): List[String] = if platform == "js" then List("-scalajs") else Nil

  /** Reads `tastyFiles` with `classpath` and the compiler `options`, and hands them to `inspector`, as
    * `TastyInspector.inspectAllTastyFiles` does. Whether the files were read without errors.
    */
  def inspect(tastyFiles: List[String], classpath: List[String], options: List[String])(inspector: Inspector): Boolean =
    if options.isEmpty then TastyInspector.inspectAllTastyFiles(tastyFiles, Nil, classpath)(inspector)
    else if tastyFiles.isEmpty then true
    else
      val fullClasspath = (classpath :+ ClasspathFromClassloader(TastyInspector.getClass.getClassLoader)).mkString(pathSeparator)
      val args          = List("-from-tasty", "-Yretain-trees") ++ options ++ ("-classpath" :: fullClasspath :: tastyFiles)
      !new WithOptions(inspector).process(args.toArray).hasErrors

  /** `TastyInspector`'s driver of Scala 3.9.0 (`scala.tasty.inspector.TastyInspector.inspectorDriver`, the same in
    * 3.10.1): `-from-tasty` reading, then one phase that hands the compilation units to the inspector. Only its
    * arguments differ, which the caller passes.
    */
  private final class WithOptions(inspector: Inspector) extends Driver:
    override protected def newCompiler(implicit ctx: Context): Compiler = new FromTasty

    private final class InspectorPhase extends Phase:
      override def phaseName: String = "tastyInspector"

      override def runOn(units: List[CompilationUnit])(using ctx0: Context): List[CompilationUnit] =
        runWith(units)(using QuotesCache.init(ctx0.fresh))

      private def runWith(units: List[CompilationUnit])(using Context): List[CompilationUnit] =
        val quotesImpl = QuotesImpl()
        final class TastyImpl(val path: String, val ast: quotesImpl.reflect.Tree) extends Tasty[quotesImpl.type]:
          val quotes = quotesImpl
        val tastys = units.map(unit => new TastyImpl(unit.source.path, unit.tpdTree.asInstanceOf[quotesImpl.reflect.Tree]))
        inspector.inspect(using quotesImpl)(tastys)
        units

      override def run(implicit ctx: Context): Unit = throw new UnsupportedOperationException("run")

    private final class FromTasty extends TASTYCompiler:
      override protected def frontendPhases: List[List[Phase]]  = List(new ReadTasty) :: Nil
      override protected def picklerPhases: List[List[Phase]]   = Nil
      override protected def transformPhases: List[List[Phase]] = Nil
      override protected def backendPhases: List[List[Phase]]   = List(new InspectorPhase) :: Nil

      override def newRun(implicit ctx: Context): Run =
        reset()
        val ctx2 = ctx.fresh.addMode(Mode.ReadPositions).setSetting(ctx.settings.XreadComments, true)
        new TASTYRun(this, ctx2)
