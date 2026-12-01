package spike.probe

import java.util.UUID

import anjunar.reflection.*
import anjunar.reflection.spi.*
import com.acme.domain.User

/** Spike (docs/platforms/spike.md, question 4): the places where Scala.js and Scala Native are expected to differ from
  * the JVM, exercised through the public API where the API is involved. One line per probe on standard output; the
  * runs are compared line by line. Nothing here is described by metadata.
  */
object PlatformProbe:

  def main(args: Array[String]): Unit =
    val user  = Reflection.of[User]
    val bob   = new User(new UUID(0L, 1L), "Bob", Map.empty)
    val times = user.method("greet", Reflection.typeOf[Int]).get
    val name  = user.property("name").get

    // Class names and getClass
    line("P01 classOf names", Seq(classOf[User], classOf[Int], classOf[Array[String]], classOf[com.acme.app.Conformance.type], classOf[java.lang.Integer]).map(_.getName))
    val boxed: Seq[Any] = Seq(1, 1.toByte, 1000, 100000, 1.5, 0.1, 1.0, 1e300, 1L, 'c', true, (), "s")
    line("P02 getClass.getName of boxed 1, 1b, 1000, 100000, 1.5, 0.1, 1.0, 1e300, 1L, 'c', true, (), \"s\"", boxed.map(v => v.asInstanceOf[AnyRef].getClass.getName))
    line("P03 isInstance Integer(3.0) Byte(3) Short(3) Double(3) Float(1.5) Float(0.1) Long(3)", Seq(
      classOf[java.lang.Integer].isInstance(3.0), classOf[java.lang.Byte].isInstance(3), classOf[java.lang.Short].isInstance(3),
      classOf[java.lang.Double].isInstance(3), classOf[java.lang.Float].isInstance(1.5), classOf[java.lang.Float].isInstance(0.1),
      classOf[java.lang.Long].isInstance(3)
    ))
    line("P04 classOf[Int].isInstance(1), classOf[Int].isPrimitive", Seq(classOf[Int].isInstance(1), classOf[Int].isPrimitive))

    // Argument validation through the API (10.3: no numeric widening, primitives compared through their boxes)
    line("P05 greet(Int) with 3.0", attempt(times.invoke(bob, 3.0)))
    line("P06 greet(Int) with 3.toByte", attempt(times.invoke(bob, 3.toByte)))
    line("P07 greet(Int) with 3.5", attempt(times.invoke(bob, 3.5)))
    line("P08 greet(Int) with 3L", attempt(times.invoke(bob, 3L)))
    line("P09 greet(Int) with 'c'", attempt(times.invoke(bob, 'c')))
    line("P10 name.setAny(bob, 1)", attempt(name.setAny(bob, 1)))
    line("P11 name.setAny(bob, 0.1)", attempt(name.setAny(bob, 0.1)))

    // Number formatting
    line("P12 toString 1.0, 1.5f, 0.1f, 0.1f.toDouble, 1e21, 1e-7, 100.0", Seq(1.0.toString, 1.5f.toString, 0.1f.toString, 0.1f.toDouble.toString, 1e21.toString, 1e-7.toString, 100.0.toString))
    line("P13 java.lang.Double.toString 1.0, Float.toString 1.0f", Seq(java.lang.Double.toString(1.0), java.lang.Float.toString(1.0f)))

    // The type model: constant types and annotation values
    val constants: Seq[Type] = Seq(
      Type.Constant(1), Type.Constant(1.toByte), Type.Constant(1L), Type.Constant(1.0), Type.Constant(1.0f), Type.Constant('a'), Type.Constant(2.5)
    )
    line("P14 Constant show of 1, 1b, 1L, 1.0, 1.0f, 'a', 2.5", constants.map(_.show))
    line("P15 Constant(1)==Constant(1b), Constant(1)==Constant(1.0), Constant(1.0)==Constant(1.0f), Constant(1)==Constant(1L)", Seq(
      constants(0) == constants(1), constants(0) == constants(3), constants(3) == constants(4), constants(0) == constants(2)
    ))
    line("P16 TypeToken[1], [1.0], [1L], ['a']", Seq(TypeToken[1].tpe, TypeToken[1.0].tpe, TypeToken[1L].tpe, TypeToken['a'].tpe).map(_.toString))
    line("P17 AnnotationValue Floating(1.0) Floating(1.5f) Integral(1, Byte)", Seq(
      AnnotationValue.Floating(1.0, false), AnnotationValue.Floating(1.5f.toDouble, true), AnnotationValue.Integral(1L, IntegralWidth.Byte)
    ).map(_.toString))

    // The codec writes constant types by the run-time class of the boxed value
    val spec = ClassSpec(
      "p/C#", "p.C", "p.C", ClassKind.Class, 0, Nil, Nil, Nil, Nil, Nil,
      constants.zipWithIndex.map((t, i) => PropertySpec("p/C#c" + i + ".", "c" + i, PropertyKind.Val, t, 0, i, -1, Nil)),
      Nil
    )
    val text    = SpecCodec.encodeClass(spec)
    val decoded = SpecCodec.decodeClass(Array(text), new TypeFactory, 1, "probe")
    line("P18 encoded constant records", text.split('\n').filter(_.startsWith("K ")).toSeq)
    line("P18b encoded text, lines joined by |", text.replace('\n', '|'))
    line("P19 decode(encode(spec)) == spec, decoded constants", Seq(decoded == spec, decoded.properties.map(_.tpe.show)))
    // The text the JVM encodes for `spec` (P18b on the JVM), as the generator would write it.
    val jvmText = "anjunar-spec 2|c p/C# p.C p.C Class 0|K i 1|K b 1|K j 1|K d 1.0|K f 1.0|K c 97|K d 2.5|p|b|v ~c0. c0 Val 0 0 0 -|v ~c1. c1 Val 1 0 1 -|v ~c2. c2 Val 2 0 2 -|v ~c3. c3 Val 3 0 3 -|v ~c4. c4 Val 4 0 4 -|v ~c5. c5 Val 5 0 5 -|v ~c6. c6 Val 6 0 6 -|z CD0E3856|".replace('|', '\n')
    line("P20 decode of the JVM's text: == spec, decoded constants", attempt {
      val d = SpecCodec.decodeClass(Array(jvmText), new TypeFactory, 1, "probe")
      Seq(d == spec, d.properties.map(p => p.tpe.toString + "/" + p.tpe.show))
    })
    line("P20b registry-wide interning of the decoded constants (distinct instances)", attempt {
      val interning = new TypeFactory:
        private val table = new java.util.HashMap[Type, Type]()
        override def intern(t: Type): Type =
          val previous = table.putIfAbsent(t, t)
          if previous == null then t else previous
      val d = SpecCodec.decodeClass(Array(jvmText), interning, 1, "probe")
      d.properties.map(_.tpe).distinctBy(System.identityHashCode).size
    })

    // Unchecked semantics (Scala.js: fatal in fastLinkJS, unchecked in fullLinkJS by default)
    line("P21 (\"x\": Any).asInstanceOf[UUID]", attempt(("x": Any).asInstanceOf[UUID].toString))
    line("P22 Array(1)(5)", attempt(Array(1)(5)))
    line("P23 (null: String).length", attempt((null: String).length))
    line("P24 Integer.toHexString(-1), Long.MaxValue, Int.MinValue / -1", Seq(Integer.toHexString(-1), Long.MaxValue.toString, (Int.MinValue / -1).toString))

    // Array classes: the runtime validates an array argument with runtimeClass.isInstance (10.3)
    val uuids: Any = Array(new UUID(0L, 1L))
    line("P25 getName of Array[Int], Array[String], Array[UUID], Array[Array[String]]", Seq(classOf[Array[Int]], classOf[Array[String]], classOf[Array[UUID]], classOf[Array[Array[String]]]).map(_.getName))
    line("P26 classOf[Array[String]] == classOf[Array[UUID]], Array[String].isInstance(an Array[UUID]), Array[AnyRef].isInstance(an Array[UUID])", Seq(
      classOf[Array[String]] == classOf[Array[UUID]], classOf[Array[String]].isInstance(uuids), classOf[Array[AnyRef]].isInstance(uuids)
    ))

  private def line(label: String, value: Any): Unit =
    val text = value match
      case s: Seq[?] => s.mkString("[", ", ", "]")
      case other     => String.valueOf(other)
    println(label + ": " + text)

  private def attempt(body: => Any): String =
    try "ok " + body
    catch case e: Throwable => "throws " + e.getClass.getName + ": " + e.getMessage
