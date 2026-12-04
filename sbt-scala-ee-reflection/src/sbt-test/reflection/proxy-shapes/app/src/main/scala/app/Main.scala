package app

import java.nio.charset.StandardCharsets.UTF_8

import com.anjunar.scalaee.reflection.{Reflection, SourcePositions, SymbolId}
import com.anjunar.scalaee.reflection.intercept.{Interceptor, InvocationContext, TargetSource}

object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    val factory  = registry.proxies
    val seen     = new StringBuilder
    val trace = new Interceptor:
      def aroundInvoke(ctx: InvocationContext): Any =
        seen.append(ctx.member.name).append(' ')
        ctx.proceed()
    // reflectionProxyShapes: [Clock, Greeter], traits of lib, declared by app.
    val shape = factory.shapeFor(Seq(registry.find("lib.Clock").get, registry.find("lib.Greeter").get))
      .getOrElse(sys.error("[Clock, Greeter] is not registered: " + factory.shapes))
    val p     = factory.newProxy(shape, TargetSource.fixed(new lib.Both), _ => Seq(trace))
    val greet = p.asInstanceOf[lib.Greeter].greet("x")
    val now   = p.asInstanceOf[lib.Clock].now()
    // reflectionAdopt (RR-15): java.io.Closeable, described by app from its class file.
    val closeable = registry.find("java.io.Closeable").getOrElse(sys.error("java.io.Closeable is not described"))
    val target    = new lib.Resource
    factory.newProxy(factory.shapeFor(Seq(closeable)).get, TargetSource.fixed(target), _ => Seq(trace)).asInstanceOf[java.io.Closeable].close()
    // RR-12: the positions of lib, read from the class path as a build-time tool would.
    val in        = getClass.getClassLoader.getResourceAsStream(SourcePositions.resource("com_example_lib"))
    val positions = SourcePositions.parse(new String(in.readAllBytes(), UTF_8), "com_example_lib")
    val clock     = positions.get(SymbolId("lib/Clock#"))
    println("greet: " + greet + ", now: " + now + ", intercepted: " + seen + ", closes: " + target.closes + ", lib/Clock# at " + clock)
    val ok = greet == "hello x" && now == 42L && seen.toString == "greet now close " && target.closes == 1 &&
      clock.exists(c => c.file.endsWith("lib/Traits.scala") && c.line == 3)
    if !ok then
      System.err.println("unexpected proxies or positions")
      System.exit(1)
