package anjunar.reflection.intercept

import anjunar.reflection.{ClassDescriptor, Member, ReflectionException}

/** Run-time API of section 11.6, as implemented by AP0-P. Deviations from 11.6 are marked and listed in
  * `docs/ap0/proxy-poc.md`.
  */

/** Supplies the target of a contextual proxy. Called once per invocation, before the chain (11.2). */
trait TargetSource[+T]:
  def target(): T

object TargetSource:
  /** A source that always returns `value`. */
  def fixed[T](value: T): TargetSource[T] = new FixedTargetSource(value)

private final class FixedTargetSource[T](value: T) extends TargetSource[T]:
  def target(): T = value

/** One invocation as an interceptor sees it. A plain value: not bound to a thread, `proceed` may be called from any
  * thread, any number of times (11.6, A-15).
  *
  * Deviation from 11.6: `member` instead of `method: Method[?]`. A trait's `val`, `var` and parameterless `def` are
  * properties in the descriptor model (7.4, ADR-012), not methods, and they reach the proxy like any method.
  */
trait InvocationContext:
  def target: Any

  /** The Anjunar descriptor of the called member: a `Method[?]` or a `Property[?, ?]` of the trait that declares it. */
  def member: Member

  /** The arguments in descriptor representation (10.3): a value-class argument is its boxed instance, a by-name
    * argument its `Function0`, a repeated argument one `Seq`.
    */
  def parameters: Seq[Any]

  /** Continues with the next interceptor, or calls the application method through the generated dispatcher. */
  def proceed(): Any

  /** Like [[proceed]], with replaced arguments, validated like any invocation (10.3). */
  def proceedWith(parameters: Seq[Any]): Any

  /** Attributes shared by all interceptors of this invocation. Thread-safe. */
  def attributes: scala.collection.mutable.Map[String, Any]

trait Interceptor:
  def aroundInvoke(context: InvocationContext): Any

/** Answers every call of a target-less proxy (11.1). Deviation from 11.6: `member` instead of `method`, see
  * [[InvocationContext]].
  */
trait ProxyHandler:
  def invoke(proxy: AnyRef, member: Member, arguments: Seq[Any]): Any

/** A registered proxy shape: interfaces in canonical order (11.4). */
final class ProxyShape(val id: Int, val interfaces: Seq[ClassDescriptor[?]]):
  override def toString: String =
    val b = new java.lang.StringBuilder("ProxyShape(").append(id).append(", [")
    var i = 0
    while i < interfaces.size do
      if i > 0 then b.append(", ")
      b.append(interfaces(i).binaryName)
      i += 1
    b.append("])").toString

/** What `equals`, `hashCode` and `toString` do on a proxy (11.2). Addition to 11.6. */
enum ObjectMethods:
  /** Identity semantics and a descriptive `toString`; the target is not resolved. The default. */
  case Identity

  /** Resolve the target and call the method on it. */
  case Target

trait ProxyFactory:
  def shapes: Seq[ProxyShape]

  /** The registered shape of a class (all proxyable traits it implements, minimal, canonical order), or of a trait. */
  def shapeOf(cls: ClassDescriptor[?]): Option[ProxyShape]

  /** @throws UnregisteredProxyShapeException if `shape` is not registered (on the JVM as in a native image) */
  def newProxy(
      shape: ProxyShape,
      source: TargetSource[AnyRef],
      interceptors: Member => Seq[Interceptor],
      objectMethods: ObjectMethods = ObjectMethods.Identity
  ): AnyRef

  /** @throws UnregisteredProxyShapeException if `shape` is not registered */
  def newTargetless(shape: ProxyShape, handler: ProxyHandler): AnyRef

  /** `true` for proxies created by this framework. */
  def isProxy(value: Any): Boolean

/** A proxy was requested for a shape that no module registered (11.4). Belongs to `anjunar.reflection` (7.5). */
final class UnregisteredProxyShapeException(message: String) extends ReflectionException(message)

/** A proxy passed a method that no key table maps (11.3). Belongs to `anjunar.reflection` (7.5). */
final class UnmappedProxyMethodException(message: String) extends ReflectionException(message)
