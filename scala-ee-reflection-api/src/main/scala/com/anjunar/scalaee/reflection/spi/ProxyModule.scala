package com.anjunar.scalaee.reflection.spi

/** What a generated proxy calls (architecture document 11.1, 11.2; generated proxies, docs/proxies/generated-proxies.md).
  * Platform-neutral: the same on the JVM, in a native image, on Scala.js and on Scala Native.
  *
  * A generated proxy class overrides every member of its shape and passes each call here with the member's position in
  * the shape's member list ([[com.anjunar.scalaee.reflection.internal.ProxyShapeSpec.members]]) and the arguments in descriptor representation (10.3): a
  * value-class argument as its boxed instance, a by-name argument as a `Function0`, a repeated argument as one `Seq`.
  * The proxy casts the result back to the member's result type. `equals`, `hashCode` and `toString` come here too; the
  * runtime's [[com.anjunar.scalaee.reflection.intercept.ObjectMethods]] policy answers them.
  *
  * Implemented by the runtime only. Generated code calls it and never implements it.
  */
abstract class ProxyHandle:

  /** Runs member `member` of the shape for `proxy`: the interceptor chain and the target, or the target-less handler. */
  def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any

  /** `proxy.equals(other)`, as the proxy's `ObjectMethods` policy answers it. */
  def proxyEquals(proxy: AnyRef, other: Any): Boolean

  /** `proxy.hashCode()`, as the proxy's `ObjectMethods` policy answers it. */
  def proxyHashCode(proxy: AnyRef): Int

  /** `proxy.toString()`, as the proxy's `ObjectMethods` policy answers it. */
  def proxyToString(proxy: AnyRef): String

/** Constants shared by generated proxies. */
object ProxyHandle:

  /** The arguments of a call without arguments, shared by every generated proxy. Nothing writes to it: the runtime
    * passes it on as is, and replaced arguments (`proceedWith`) are a new array.
    */
  final val NoArguments: Array[Any] = new Array[Any](0)

/** Implemented by every generated proxy class, and by nothing else: how the runtime recognises its proxies
  * (`ProxyFactory.isProxy`) and finds the handle of one.
  */
trait GeneratedProxy:

  /** The handle the runtime gave the proxy when it created it. */
  def `$reflectionProxyHandle`: ProxyHandle

/** Implemented by every generated intercepted subclass (S4; generated proxies, milestone 3, decision D1): a subclass of
  * a module's class, constructed with the class's own constructor arguments, so that the proxy is the instance. Its
  * handle is a body `val`, `null` while the class's constructor runs: an override then calls `super` directly, so calls
  * the constructor makes are not intercepted. Afterwards every override passes its call to the handle, which runs the
  * interceptors and ends in [[`$reflectionSuper`]].
  *
  * {{{
  * final class `Intercepted$0`(`$h0`: ProxyHandle, c0: _root_.com.acme.Repo, c1: _root_.java.lang.String)
  *     extends _root_.com.acme.Billing(c0, c1), _root_.com.anjunar.scalaee.reflection.spi.InterceptedProxy:
  *   private val `$h`: ProxyHandle = `$h0`
  *   override def `$reflectionProxyHandle`: ProxyHandle = `$h`
  *   override def charge(p0: _root_.scala.Int): _root_.java.lang.String =
  *     if `$h` eq null then super.charge(p0)
  *     else
  *       val a = new _root_.scala.Array[_root_.scala.Any](1)
  *       a(0) = p0
  *       `$h`.invoke(this, 0, a).asInstanceOf[_root_.java.lang.String]
  *   override def `$reflectionSuper`(member: _root_.scala.Int, a: _root_.scala.Array[_root_.scala.Any]): _root_.scala.Any =
  *     (member: @_root_.scala.annotation.switch) match
  *       case 0 => super.charge(a(0).asInstanceOf[_root_.scala.Int])
  *       case _ => noSuchMember(member)
  * }}}
  */
trait InterceptedProxy extends GeneratedProxy:

  /** The class's own implementation of member `member` of the subclass's member list, with `args` in descriptor
    * representation (10.3): the terminal call of the interceptor chain. Method type parameters are given as their upper
    * bounds, which erasure makes exact.
    */
  def `$reflectionSuper`(member: Int, args: Array[Any]): Any

  /** Default case of [[`$reflectionSuper`]]. */
  protected final def noSuchMember(member: Int): Nothing =
    throw new IndexOutOfBoundsException("Intercepted subclass " + getClass.getName + " has no member " + member)

  /** An argument whose type is an array of a type parameter, as the dispatcher's helper (10.5): the array erases to
    * `Object` and may be a primitive array, which a cast to `Array[Any]` would reject; this compiles to no cast.
    */
  protected final def `$reflectionArray`[A](x: Any): Array[A] = x.asInstanceOf[Array[A]]

/** The proxy classes of one build module (architecture document 10.1, 11.1; generated proxies).
  *
  * ==What a module contributes==
  *
  * A module whose encoded index lists proxy shapes ([[com.anjunar.scalaee.reflection.internal.ProxyShapeSpec]], 11.4) gets one more generated file,
  * `com/anjunar/scalaee/reflection/generated/<module id>/Proxies.scala`: one class per shape, `Proxy$<n>`, and
  * `Proxies extends ProxyModule`, whose [[newProxy]] creates them. The module class returns it from
  * [[MetadataModule.proxies]]; there is no service file and no other discovery, so the same code runs on every
  * platform.
  *
  * ==Shape of the generated classes==
  *
  * {{{
  * final class `Proxy$0`(`$h`: _root_.com.anjunar.scalaee.reflection.spi.ProxyHandle)
  *     extends _root_.com.acme.Auditable, _root_.com.acme.UserRepo, _root_.com.anjunar.scalaee.reflection.spi.GeneratedProxy:
  *   override def `$reflectionProxyHandle`: _root_.com.anjunar.scalaee.reflection.spi.ProxyHandle = `$h`
  *   override def find(p0: _root_.scala.Long): _root_.java.lang.String =
  *     val a = new _root_.scala.Array[_root_.scala.Any](1)
  *     a(0) = p0
  *     `$h`.invoke(this, 2, a).asInstanceOf[_root_.java.lang.String]
  *   ...
  *   override def equals(other: _root_.scala.Any): _root_.scala.Boolean = `$h`.proxyEquals(this, other)
  *   override def hashCode(): _root_.scala.Int = `$h`.proxyHashCode(this)
  *   override def toString(): _root_.java.lang.String = `$h`.proxyToString(this)
  *
  * final class Proxies extends _root_.com.anjunar.scalaee.reflection.spi.ProxyModule:
  *   override def id: _root_.java.lang.String = "com_acme_app"
  *   override def abiVersion: _root_.scala.Int = 4
  *   override def newProxy(shape: _root_.scala.Int, h: _root_.com.anjunar.scalaee.reflection.spi.ProxyHandle): _root_.scala.AnyRef =
  *     (shape: @_root_.scala.annotation.switch) match
  *       case 0 => new `Proxy$0`(h)
  *       case _ => noSuchShape(shape)
  * }}}
  *
  * A generic trait's proxy class has a type parameter per type parameter of the trait, with its bounds; `newProxy`
  * leaves the type arguments to inference. The proxy class is a subclass written in Scala source, so the traits'
  * initialisers run when it is created: the generator registers shapes only of traits whose initialisers are inert
  * (decision D4). Above 64 shapes the switch is split into ranges, each a private method with its own switch (10.7).
  * These call sites are the only place where proxies are created (13.1 rule 7).
  *
  * Its ABI is the module's (ADR-028): the runtime accepts exactly [[Abi.Version]].
  */
abstract class ProxyModule:

  /** The id of the [[MetadataModule]] whose index lists this module's shapes. */
  def id: String

  /** The ABI version the class was generated for, written as a literal; checked like the metadata module's. */
  def abiVersion: Int

  /** A new proxy of shape `shape` (its position among the index's shapes) that passes every call to `h`. */
  def newProxy(shape: Int, h: ProxyHandle): AnyRef

  /** A new instance of the intercepted subclass `entry` (its position among the index's intercepted classes,
    * [[com.anjunar.scalaee.reflection.internal.InterceptedSpec]]; milestone 3), constructed with `h` and the primary constructor's arguments `args` in
    * descriptor representation, already validated by the runtime. A module without intercepted classes keeps the
    * default.
    */
  def newIntercepted(entry: Int, h: ProxyHandle, args: Array[Any]): AnyRef = noSuchIntercepted(entry)

  /** Default case of [[newProxy]]. */
  protected final def noSuchShape(shape: Int): Nothing =
    throw new IndexOutOfBoundsException("Proxy module '" + id + "' has no proxy shape " + shape)

  /** Default case of [[newIntercepted]]. */
  protected final def noSuchIntercepted(entry: Int): Nothing =
    throw new IndexOutOfBoundsException("Proxy module '" + id + "' has no intercepted class " + entry)

  /** A constructor argument whose type is an array of a type parameter (as [[InterceptedProxy]]'s helper). */
  protected final def `$reflectionArray`[A](x: Any): Array[A] = x.asInstanceOf[Array[A]]
