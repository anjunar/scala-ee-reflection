package p5.jmh

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import com.anjunar.scalaee.reflection.Member
import com.anjunar.scalaee.reflection.intercept.*
import com.acme.proxy.*

/** Phase 6b (decision 8(b) of phase 5; 11.8): which form of the invocation context C2 can scalar-replace in a chain of
  * interceptors. A replica of the runtime's chain (`ProxyRuntime.scala`: `FrameworkHandle.run`, `Invocation`) outside the
  * runtime, so that several forms can be compared in one build; the terminal call unboxes the argument and calls
  * `ExoticImpl.++` as the generated dispatcher does, and every call starts from a fresh one-element argument array as the
  * generated override builds it. Forms:
  *
  *  - `A` (the runtime's form before 6b): one context per position with seven fields, the later ones linked to the first
  *    (which holds the attributes);
  *  - `B`: one context per position without the link; the attributes in a cell allocated once per call and shared;
  *  - `C`: the call's state (member, target, chain, terminal, attributes) in one object, a context per position with
  *    the state, its position and its arguments only.
  *
  * Chains: 0, 1 and 3 pass-through interceptors of one class (`same`), and 3 of three different classes (`distinct`).
  * C2 inlines a method at most twice into one compilation (`MaxRecursiveInlineLevel` = 1), so a third interceptor of the
  * same class is called, not inlined, and the context handed to it escapes. Run with `-prof gc`, on C2 with
  * `-jvmArgsAppend -XX:-UseJVMCICompiler`.
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
class ContextFormBenchmark:

  @Param(Array("0", "1", "3same", "3distinct"))
  var chain: String = ""

  var target: ExoticImpl      = null
  var interceptors: Array[Interceptor] = null
  var argument: Int           = 0

  @Setup
  def setup(): Unit =
    target = new ExoticImpl
    interceptors = chain match
      case "0"         => Array.empty[Interceptor]
      case "1"         => Array[Interceptor](new PassThrough)
      case "3same"     => Array[Interceptor](new PassThrough, new PassThrough, new PassThrough)
      case "3distinct" => Array[Interceptor](new PassA, new PassB, new PassC)

  @Benchmark def formA(): Int = { argument += 1; ContextForms.runA(target, interceptors, argument) }
  @Benchmark def formB(): Int = { argument += 1; ContextForms.runB(target, interceptors, argument) }
  @Benchmark def formC(): Int = { argument += 1; ContextForms.runC(target, interceptors, argument) }

final class PassA extends Interceptor:
  def aroundInvoke(c: InvocationContext): Any = c.proceed()
final class PassB extends Interceptor:
  def aroundInvoke(c: InvocationContext): Any = c.proceed()
final class PassC extends Interceptor:
  def aroundInvoke(c: InvocationContext): Any = c.proceed()

object ContextForms:

  /** The dispatcher's work: unbox, call, box. */
  def terminal(target: AnyRef, args: Array[Any]): Any = Integer.valueOf(target.asInstanceOf[Exotic] ++ args(0).asInstanceOf[Int])

  // ---- form A
  def runA(target: AnyRef, chain: Array[Interceptor], x: Int): Int =
    val args = new Array[Any](1)
    args(0) = Integer.valueOf(x)
    (if chain.length == 0 then terminal(target, args) else chain(0).aroundInvoke(new CtxA(target, args, chain, 0, null))).asInstanceOf[Int]

  final class CtxA(val target: AnyRef, args: Array[Any], chain: Array[Interceptor], position: Int, first: CtxA) extends InvocationContext:
    @volatile private var attrs: AnyRef = null
    def member: Member                  = null
    def parameters: Seq[Any]            = args.toSeq
    def proceed(): Any                  = next(args)
    def proceedWith(p: Seq[Any]): Any   = next(p.toArray)
    def proceedToTarget(): Any          = terminal(target, args)
    private def next(a: Array[Any]): Any =
      val n = position + 1
      if n < chain.length then chain(n).aroundInvoke(new CtxA(target, a, chain, n, if first eq null then this else first))
      else terminal(target, a)
    def attributes: scala.collection.concurrent.Map[String, Any] = throw new UnsupportedOperationException

  // ---- form B
  final class Cell:
    @volatile var attrs: AnyRef = null

  def runB(target: AnyRef, chain: Array[Interceptor], x: Int): Int =
    val args = new Array[Any](1)
    args(0) = Integer.valueOf(x)
    (if chain.length == 0 then terminal(target, args) else chain(0).aroundInvoke(new CtxB(target, args, chain, 0, new Cell))).asInstanceOf[Int]

  final class CtxB(val target: AnyRef, args: Array[Any], chain: Array[Interceptor], position: Int, cell: Cell) extends InvocationContext:
    def member: Member                  = null
    def parameters: Seq[Any]            = args.toSeq
    def proceed(): Any                  = next(args)
    def proceedWith(p: Seq[Any]): Any   = next(p.toArray)
    def proceedToTarget(): Any          = terminal(target, args)
    private def next(a: Array[Any]): Any =
      val n = position + 1
      if n < chain.length then chain(n).aroundInvoke(new CtxB(target, a, chain, n, cell))
      else terminal(target, a)
    def attributes: scala.collection.concurrent.Map[String, Any] = throw new UnsupportedOperationException

  // ---- form C
  final class State(val target: AnyRef, val chain: Array[Interceptor]):
    @volatile var attrs: AnyRef = null

  def runC(target: AnyRef, chain: Array[Interceptor], x: Int): Int =
    val args = new Array[Any](1)
    args(0) = Integer.valueOf(x)
    (if chain.length == 0 then terminal(target, args) else chain(0).aroundInvoke(new CtxC(new State(target, chain), 0, args))).asInstanceOf[Int]

  final class CtxC(state: State, position: Int, args: Array[Any]) extends InvocationContext:
    def target: AnyRef                  = state.target
    def member: Member                  = null
    def parameters: Seq[Any]            = args.toSeq
    def proceed(): Any                  = next(args)
    def proceedWith(p: Seq[Any]): Any   = next(p.toArray)
    def proceedToTarget(): Any          = terminal(state.target, args)
    private def next(a: Array[Any]): Any =
      val n = position + 1
      if n < state.chain.length then state.chain(n).aroundInvoke(new CtxC(state, n, a))
      else terminal(state.target, a)
    def attributes: scala.collection.concurrent.Map[String, Any] = throw new UnsupportedOperationException
