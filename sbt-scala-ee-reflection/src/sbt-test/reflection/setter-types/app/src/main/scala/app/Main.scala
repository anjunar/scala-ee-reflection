package app

import com.anjunar.scalaee.reflection.{Property, Reflection}
import com.anjunar.scalaee.reflection.intercept.{Interceptor, InvocationContext, TargetSource}

object Main:
  def main(args: Array[String]): Unit =
    val d      = Reflection.of[lib.SimpleRequest]
    val target = new lib.SimpleRequest
    def property(name: String) = d.properties.find(_.name == name).getOrElse(sys.error("no property " + name))
    val encoding = property("characterEncoding")
    val name     = property("name").asInstanceOf[Property[lib.SimpleRequest, String]]
    val tags     = property("tags").asInstanceOf[Property[lib.SimpleRequest, List[String]]]
    val setter   = d.methodsNamed("characterEncoding_=")
    setter.foreach(_.invoke(target, "UTF-8"))
    name.set(target, "x")
    tags.set(target, List("a"))

    val registry = Reflection.registry
    val factory  = registry.proxies
    val shape    = factory.shapeFor(Seq(registry.find("lib.Request").get)).getOrElse(sys.error("[Request] is not registered: " + factory.shapes))
    val seen     = new StringBuilder
    val trace = new Interceptor:
      def aroundInvoke(ctx: InvocationContext): Any =
        seen.append(ctx.member.name).append(' ')
        ctx.proceed()
    val proxy = factory.newProxy(shape, TargetSource.fixed(target), _ => Seq(trace)).asInstanceOf[lib.Request]
    proxy.characterEncoding_=("ISO-8859-1")
    val readBack = proxy.characterEncoding

    println(
      "characterEncoding writable: " + encoding.isWritable + ", name writable: " + name.isWritable + ", tags writable: " +
        tags.isWritable + ", setter methods: " + setter.size + ", target: " + (target.characterEncoding, target.name, target.tags) +
        ", through the proxy: " + readBack + ", intercepted: " + seen
    )
    val ok = !encoding.isWritable && name.isWritable && tags.isWritable && setter.size == 1 &&
      target.name == "x" && target.tags == List("a") && readBack == Some("ISO-8859-1") &&
      seen.toString == "characterEncoding_= characterEncoding "
    if !ok then
      System.err.println("unexpected descriptor or proxy for a setter of another type (RR-S1)")
      System.exit(1)
