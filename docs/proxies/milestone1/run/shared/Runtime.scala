package m1

// A minimal stand-in for the framework runtime: an interceptor chain over member indices. Framework code may use
// lambdas; the "generated" proxies below do not.

trait TargetSource[+T]:
  def target(): T

final class Fixed[T](value: T) extends TargetSource[T]:
  def target(): T = value

final class Switching[T](var current: T) extends TargetSource[T]:
  var resolutions = 0
  def target(): T =
    resolutions += 1
    current

trait Interceptor:
  def around(ctx: Ctx): Any

/** What a generated proxy implements: the terminal call of member `index`, on a target or on `super`. */
trait ProxyInstance:
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any

final class Ctx(val proxy: ProxyInstance, val target: AnyRef, val index: Int, val member: String, var args: Array[Any], chain: Array[Interceptor], pos: Int):
  def proceed(): Any =
    if pos + 1 < chain.length then chain(pos + 1).around(new Ctx(proxy, target, index, member, args, chain, pos + 1))
    else proxy.`$terminal`(target, index, args)

/** The handler a generated proxy calls with the member's index. `names` stands in for the member descriptors. */
final class Handler(source: TargetSource[AnyRef], names: Array[String], chain: Array[Interceptor]):
  def invoke(proxy: ProxyInstance, index: Int, args: Array[Any]): Any =
    val target = if source == null then proxy.asInstanceOf[AnyRef] else source.target()
    if chain.length == 0 then proxy.`$terminal`(target, index, args)
    else chain(0).around(new Ctx(proxy, target, index, names(index), args, chain, 0))

final class Recording(tag: String) extends Interceptor:
  val seen = scala.collection.mutable.ArrayBuffer.empty[String]
  def around(ctx: Ctx): Any =
    seen += ctx.member
    World.record(tag + " " + ctx.member)
    ctx.proceed()

object Args:
  val None: Array[Any] = new Array[Any](0)
  def one(a: Any): Array[Any] =
    val r = new Array[Any](1)
    r(0) = a
    r
  def two(a: Any, b: Any): Array[Any] =
    val r = new Array[Any](2)
    r(0) = a
    r(1) = b
    r
