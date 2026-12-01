//> using scala 3.9.0

package poc

import java.lang.reflect.{InvocationHandler, Method, Proxy, UndeclaredThrowableException}
import java.util.concurrent.ConcurrentHashMap
import scala.annotation.switch
import scala.concurrent.{ExecutionContext, Future}

// ---- what the generator would emit for the proxy shape [UserRepo, Auditable] ----
object UserRepoShape:
  /** key = method name + JVM parameter descriptor; several keys may map to one dispatcher index (bridges). */
  val keys: Array[String] = Array(
    "save(Ljava/lang/String;)", "save(Ljava/lang/Object;)", "describe()", "kind()",
    "find(I)", "find(Ljava/lang/String;)", "find(JZ)", "label()", "version()", "origin()",
    "risky()", "declared()", "async()", "audit()")
  val indices: Array[Int] = Array(0, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)

  def dispatch(index: Int, target: AnyRef, a: Array[AnyRef]): Any =
    val t = target.asInstanceOf[UserRepo & Auditable]
    (index: @switch) match
      case 0  => t.save(a(0).asInstanceOf[String])
      case 1  => t.describe()
      case 2  => t.kind()
      case 3  => t.find(a(0).asInstanceOf[Int])
      case 4  => t.find(a(0).asInstanceOf[String])
      case 5  => t.find(a(0).asInstanceOf[Long], a(1).asInstanceOf[Boolean])
      case 6  => t.label
      case 7  => t.version
      case 8  => t.origin
      case 9  => t.risky()
      case 10 => t.declared()
      case 11 => t.async()
      case 12 => t.audit()
      case _  => throw new IllegalArgumentException("no member " + index)

// ---- reflection runtime: domain-neutral handler ----
trait Interceptor:
  def around(name: String, proceed: () => Any): Any

final class AnjunarHandler(
    keys: Array[String],
    idx: Array[Int],
    target: () => AnyRef,                         // returns null for target-less proxies
    dispatch: (Int, AnyRef, Array[AnyRef]) => Any,
    interceptors: List[Interceptor]
) extends InvocationHandler:
  private val byKey = new java.util.HashMap[String, Integer]()
  for i <- keys.indices do byKey.put(keys(i), Integer.valueOf(idx(i)))
  private val cache = new ConcurrentHashMap[Method, Integer]()
  @volatile var misses: Int = 0

  private def key(m: Method): String =
    val sb = new java.lang.StringBuilder(m.getName).append('(')
    for p <- m.getParameterTypes do sb.append(p.descriptorString)
    sb.append(')').toString

  def indexOf(m: Method): Int =
    val hit = cache.get(m)
    if hit != null then hit.intValue
    else
      misses += 1
      val k = key(m)
      val i: Int = k match
        case "equals(Ljava/lang/Object;)" => -1
        case "hashCode()"                 => -2
        case "toString()"                 => -3
        case _ =>
          val v = byKey.get(k)
          if v == null then throw new IllegalStateException("unmapped proxy method " + k + " declared in " + m.getDeclaringClass.getName)
          v.intValue
      cache.put(m, Integer.valueOf(i))
      i

  def invoke(proxy: AnyRef, m: Method, args: Array[AnyRef]): AnyRef =
    val i = indexOf(m)
    (i: @switch) match
      case -1 => java.lang.Boolean.valueOf(proxy eq args(0))
      case -2 => Integer.valueOf(System.identityHashCode(proxy))
      case -3 => "Proxy@" + Integer.toHexString(System.identityHashCode(proxy))
      case _ =>
        val t = target()
        if t == null then
          if m.isDefault then InvocationHandler.invokeDefault(proxy, m, (if args == null then new Array[AnyRef](0) else args)*)
          else "remote:" + m.getName
        else
          def run(is: List[Interceptor]): Any = is match
            case Nil       => dispatch(i, t, args)
            case h :: rest => h.around(m.getName, () => run(rest))
          run(interceptors).asInstanceOf[AnyRef]

object AsyncAware extends Interceptor:
  def around(name: String, proceed: () => Any): Any =
    proceed() match
      case f: Future[?] => f.transform { r => println("  [interceptor] " + name + ": async completion seen"); r }(ExecutionContext.parasitic)
      case other        => other

object Main:
  def constProxy(h: InvocationHandler): AnyRef =
    Proxy.newProxyInstance(classOf[UserRepo].getClassLoader, Array[Class[?]](classOf[UserRepo], classOf[Auditable]), h)

  def dynamicInterfaces(names: String*): Array[Class[?]] =
    val l = new java.util.ArrayList[Class[?]]()
    for n <- names do l.add(if n == "UserRepo" then classOf[UserRepo] else classOf[Auditable])
    l.toArray(new Array[Class[?]](0))

  def dynProxy(h: InvocationHandler, names: String*): AnyRef =
    Proxy.newProxyInstance(classOf[UserRepo].getClassLoader, dynamicInterfaces(names*), h)

  def handler(target: () => AnyRef): AnjunarHandler =
    new AnjunarHandler(UserRepoShape.keys, UserRepoShape.indices, target, UserRepoShape.dispatch, List(AsyncAware))

  def line(label: String, v: => Any): Unit =
    val s =
      try String.valueOf(v)
      catch
        case e: UndeclaredThrowableException => "UndeclaredThrowableException(cause=" + e.getCause + ")"
        case e: Throwable                    => e.getClass.getName + ": " + e.getMessage
    println(f"  $label%-24s $s")

  def exercise(p: AnyRef): Unit =
    val r = p.asInstanceOf[UserRepo]
    val a = p.asInstanceOf[Auditable]
    line("save", r.save("x"))
    line("save via Base[T]", (r: Base[String]).save("y"))
    line("describe (default)", r.describe())
    line("find(Int)", r.find(1))
    line("find(String)", r.find("bob"))
    line("find(Long,Boolean)", r.find(3L, true))
    line("find(Int) via Auditable", a.find(2))
    line("label", r.label)
    line("version (val)", r.version)
    line("origin (concrete val)", r.origin)
    line("audit", a.audit())
    line("risky (undeclared IOE)", r.risky())
    line("declared (@throws IOE)", r.declared())
    line("async", r.async().value)
    line("equals self", p == p)
    line("hashCode = identity", p.hashCode == System.identityHashCode(p))
    line("toString", p.toString)

  def main(args: Array[String]): Unit =
    val mode = if args.isEmpty then "const" else args(0)
    println("== mode " + mode)
    val target = new UserRepoImpl("alice")
    mode match
      case "const" =>
        val h = handler(() => target); exercise(constProxy(h)); println("  mapping cache misses: " + h.misses)
      case "dyn" =>
        val h = handler(() => target); exercise(dynProxy(h, "Auditable", "UserRepo")); println("  mapping cache misses: " + h.misses)
      case "dyn-single" =>
        line("proxy [UserRepo] only", dynProxy(handler(() => target), "UserRepo").getClass.getName)
      case "targetless" =>
        val r = constProxy(handler(() => null)).asInstanceOf[UserRepo]
        line("abstract method", r.label)
        line("default method", r.describe())
      case "inspect" =>
        println("-- JVM methods of UserRepo (what a proxy implements):")
        classOf[UserRepo].getMethods.map(m =>
          m.getName + m.getParameterTypes.map(_.descriptorString).mkString("(", "", ")") + m.getReturnType.descriptorString +
            (if m.isBridge then " BRIDGE" else "") + (if m.isDefault then " DEFAULT" else "") + (if m.isSynthetic then " SYNTHETIC" else "") +
            "  declared in " + m.getDeclaringClass.getSimpleName).sorted.foreach(s => println("  " + s))
        println("-- TASTy view through Quotes (what the generator sees):")
        Sigs.of[UserRepo].foreach(s => println("  " + s))
        val h = handler(() => target)
        val p1 = dynProxy(h, "UserRepo", "Auditable"); val p2 = dynProxy(h, "Auditable", "UserRepo"); val p3 = dynProxy(h, "UserRepo", "Auditable")
        println("-- proxy class identity: [R,A]=" + p1.getClass.getName + " [A,R]=" + p2.getClass.getName + " same-order-reused=" + (p1.getClass eq p3.getClass))
      case "bench" =>
        val h = handler(() => target)
        val p = constProxy(new AnjunarHandler(UserRepoShape.keys, UserRepoShape.indices, () => target, UserRepoShape.dispatch, Nil)).asInstanceOf[UserRepo]
        val direct: UserRepo = target
        def time(label: String, r: UserRepo): Unit =
          var sink = 0
          for _ <- 1 to 3 do
            val t0 = System.nanoTime
            var i = 0
            while i < 5000000 do { sink += r.find(i & 7).length; i += 1 }
            val ns = (System.nanoTime - t0).toDouble / 5000000
            if true then println(f"  $label%-8s $ns%.1f ns/call")
          if sink == 42 then println("")
        time("direct", direct); time("proxy", p)
      case other => println("unknown mode " + other)
