package anjunar.reflection.runtime.proxy

import java.lang.reflect.{InvocationHandler, Method as JvmMethod}
import java.util.concurrent.atomic.AtomicReferenceArray

import scala.collection.concurrent.TrieMap
import scala.collection.immutable.ArraySeq
import scala.collection.mutable

import anjunar.reflection.Member
import anjunar.reflection.intercept.*

/** The domain-neutral handler of 11.2. Per call: map the `java.lang.reflect.Method` to a [[ProxyMember]] (identity
  * cache per shape), resolve the target once, run the interceptor chain, call the generated dispatcher. Never calls
  * `Method.invoke` or `InvocationHandler.invokeDefault`.
  *
  * Exactly one of `source` (contextual proxy) and `targetless` (target-less proxy) is non-null.
  */
final class ProxyInvocationHandler private[proxy] (
    val shape: RegisteredShape,
    source: TargetSource[AnyRef],
    interceptorsOf: Member => Seq[Interceptor],
    targetless: ProxyHandler,
    objectMethods: ObjectMethods
) extends InvocationHandler:

  /** Interceptors per member, evaluated once per member and proxy (11.6). */
  private val chains = new AtomicReferenceArray[Array[Interceptor]](shape.memberCount)

  def invoke(proxy: AnyRef, method: JvmMethod, args: Array[AnyRef]): AnyRef =
    val pm = shape.member(method)
    if pm.kind >= ProxyMember.Equals then objectMethod(proxy, pm, args)
    else
      val arguments = pm.fromProxy(args)
      val result =
        if targetless ne null then targetless.invoke(proxy, pm.member, Arguments.seq(arguments))
        else
          val target = source.target()
          pm.checkTarget(target)
          val chain = chainOf(pm)
          if chain.length == 0 then pm.call(target, arguments)
          else chain(0).aroundInvoke(new Invocation(pm, target, arguments, chain, 0, new Attributes))
      pm.toProxy(result).asInstanceOf[AnyRef]

  private def chainOf(pm: ProxyMember): Array[Interceptor] =
    val existing = chains.get(pm.slot)
    if existing ne null then existing
    else
      this.synchronized {
        val again = chains.get(pm.slot)
        if again ne null then again
        else
          val seq   = if interceptorsOf == null then Nil else interceptorsOf(pm.member)
          val chain = new Array[Interceptor](seq.size)
          var i     = 0
          val it    = seq.iterator
          while it.hasNext do
            chain(i) = it.next()
            i += 1
          chains.set(pm.slot, chain)
          chain
      }

  private def objectMethod(proxy: AnyRef, pm: ProxyMember, args: Array[AnyRef]): AnyRef =
    if objectMethods == ObjectMethods.Target && (source ne null) then
      val target = source.target()
      if target == null then throw new anjunar.reflection.ArgumentTypeException(pm.where + ": the target source returned null")
      pm.kind match
        case ProxyMember.Equals   => java.lang.Boolean.valueOf(target.equals(args(0)))
        case ProxyMember.HashCode => java.lang.Integer.valueOf(target.hashCode)
        case _                    => target.toString
    else
      pm.kind match
        case ProxyMember.Equals   => java.lang.Boolean.valueOf(proxy eq args(0))
        case ProxyMember.HashCode => java.lang.Integer.valueOf(System.identityHashCode(proxy))
        case _                    => shape.label + "@" + Integer.toHexString(System.identityHashCode(proxy))

/** An [[InvocationContext]]: an immutable value. `proceed` creates the context of the next interceptor; nothing is
  * bound to a thread, so `proceed` works from any thread (A-15).
  */
private[proxy] final class Invocation(
    pm: ProxyMember,
    val target: AnyRef,
    args: Array[AnyRef],
    chain: Array[Interceptor],
    position: Int,
    attrs: Attributes
) extends InvocationContext:

  def member: Member = pm.member

  def parameters: Seq[Any] = Arguments.seq(args)

  def proceed(): Any =
    val next = position + 1
    if next < chain.length then chain(next).aroundInvoke(new Invocation(pm, target, args, chain, next, attrs))
    else pm.call(target, args)

  def proceedWith(parameters: Seq[Any]): Any =
    new Invocation(pm, target, pm.validate(parameters), chain, position, attrs).proceed()

  def attributes: mutable.Map[String, Any] = attrs.map

  override def toString: String = "InvocationContext(" + pm.where + ")"

/** Attributes of one invocation, created on first use and shared by all its contexts. */
private[proxy] final class Attributes:
  @volatile private var underlying: TrieMap[String, Any] = null
  def map: mutable.Map[String, Any] =
    val m = underlying
    if m ne null then m
    else
      this.synchronized {
        if underlying eq null then underlying = TrieMap.empty[String, Any]
        underlying
      }

private[proxy] object Arguments:
  private val Empty: Seq[Any] = Vector.empty

  /** An immutable view of the argument array; the JDK passes `null` for methods without parameters. */
  def seq(args: Array[AnyRef]): Seq[Any] = if args == null then Empty else ArraySeq.unsafeWrapArray(args)
