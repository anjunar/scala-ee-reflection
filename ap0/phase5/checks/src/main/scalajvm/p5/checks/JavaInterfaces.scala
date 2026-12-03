package p5.checks

import scala.collection.mutable.ArrayBuffer

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.acme.proxy.{Counter, NamedCounter}
import p5.lib.JNamed

/** Check 12 of the phase-5 suite: a Java interface of another module as a member of a shape (A-19). JVM only (and the
  * native image): Java sources compile for neither Scala.js nor Scala Native (generated proxies, milestone 5).
  */
object JavaInterfaces:
  import Checks.{descriptor, same}

  def check(factory: ProxyFactory): String =
    val shape = factory.shapeOf(descriptor("com.acme.proxy.NamedCounter")).getOrElse(throw new AssertionError("no shape for NamedCounter"))
    same(shape.interfaces.map(_.binaryName), Seq("com.acme.proxy.Counter", "p5.lib.JNamed"), "[Counter, JNamed]")
    val target = new NamedCounter("alpha")
    val seen   = ArrayBuffer.empty[String]
    val record = new Interceptor:
      def aroundInvoke(c: InvocationContext): Any =
        seen += c.member.declaringClass.name + "." + c.member.name + (c.member match { case _: Property[?, ?] => ":Property"; case _ => ":Method" })
        c.proceed()
    val p = factory.newProxy(shape, TargetSource.fixed(target), _ => Seq(record))
    val n = p.asInstanceOf[JNamed]
    same(n.getName(), "alpha", "bean getter")
    n.setName("beta")
    same(target.getName(), "beta", "bean setter reached the target")
    same(n.count("be"), 4, "method of the Java interface")
    same(n.greet(), "hi beta", "default method of the Java interface, dispatched to the target")
    same(p.asInstanceOf[Counter].increment(5), 5, "Scala trait of the same shape")
    same(seen.mkString(" "), "JNamed.name:Property JNamed.name:Property JNamed.count:Method JNamed.greet:Method Counter.increment:Method", "members as interceptors see them")
    "a Java interface of another module in the shape [Counter, JNamed]: bean property read and written, method, default method; interceptors see JNamed's descriptors (A-19)"
