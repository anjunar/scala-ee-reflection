package pshape.checks

import com.anjunar.scalaee.reflection.*
import pshape.*

/** Property-shaped members (docs/platforms/scalajs-core.md, milestone 4): the declared member type and its type
  * argument, readability and annotations of `val name: Property[String]` and its variants, on the JVM and on Node.js
  * with identical result lines (`ap0JsCore/jsConformance`, suite `property-shape`). Check 09 adds constant types of
  * every kind (A-20), which no other fixture covers beyond `Int`. One result line per check; the summary line counts
  * them. Numbers are printed only as integers, or as the texts of constant types, which come from their kind (13.7).
  */
object PropertyShapeChecks:

  private var passed = 0
  private var failed = 0

  def main(args: Array[String]): Unit =
    println("Property-shaped members: declared type, type argument, reading, writing, annotations")
    val person = Reflection.of[Person]
    def prop(n: String) = person.property(n).getOrElse(throw new AssertionError("no property " + n)).asInstanceOf[com.anjunar.scalaee.reflection.Property[Person, Any]]
    val ada = new Person(pshape.Property("Ada"))

    check(1, "the declared type of `val name: Property[String]`: the applied type, its type constructor and its type argument") {
      val p   = prop("name")
      val tpe = p.tpe
      same(tpe.show, "Property[String]")
      expect(tpe == TypeToken[pshape.Property[String]].tpe, "tpe <" + tpe + "> is not the token's <" + TypeToken[pshape.Property[String]].tpe + ">")
      val ctor = tpe.classSymbol.map(_.value).getOrElse("-")
      val args = tpe.typeArguments.map(a => a.show + " " + a.classSymbol.map(_.value).getOrElse("-"))
      expect(args == Seq(TypeToken[String].tpe.show + " " + TypeToken[String].tpe.classSymbol.get.value), "type arguments " + args)
      tpe.show + ", constructor " + ctor + ", arguments " + args.mkString("[", ", ", "]") + ", kind " + p.kind
    }

    check(2, "every shape: constructor val, body vals, var, lazy val, def, applied and nested type arguments") {
      val got = person.properties.map(p => p.name + ": " + p.tpe.show + " " + p.kind + (if p.isWritable then " writable" else "")).mkString("; ")
      same(got,
        "name: Property[String] Val; age: Property[Int] Val; tags: Property[List[String]] Val; nickname: Property[Option[String]] Var writable; " +
          "score: Property[Double] LazyVal; display: Property[String] Def; nested: Property[Property[Boolean]] Val")
      val nested = prop("nested").tpe.typeArguments.head
      same(nested.show + " -> " + nested.typeArguments.map(_.show).mkString(","), "Property[Boolean] -> Boolean")
      got
    }

    check(3, "reading: the container instance itself, its run-time class, and its value through the container") {
      val got = Seq("name", "age", "tags", "nickname", "score", "display", "nested").map { n =>
        val p = prop(n)
        expect(p.isReadable, n + " is not readable")
        val v = p.get(ada).asInstanceOf[pshape.Property[Any]]
        // 13.7: no double is printed (1.5 is "1.5" here and there, but 42 would match `case _: Double` on Scala.js).
        n + "=" + (if n == "score" then "15/10 is " + ((v.get.asInstanceOf[Double] * 10).toInt == 15) else String.valueOf(v.get))
      }.mkString(", ")
      val classes = person.properties.map(_.runtimeClass.getName).distinct
      same(classes.mkString(","), "pshape.Property")
      got + "; runtime class " + classes.mkString(",")
    }

    check(4, "writing: the var takes another container; a val holding a container is read-only") {
      val p = prop("nickname")
      p.set(ada, pshape.Property(Some("A")))
      val after   = ada.nickname.get
      val refused = fails[ReadOnlyPropertyException](prop("name").set(ada, pshape.Property("Grace")))
      val wrong   = fails[ArgumentTypeException](p.setAny(ada, "not a container"))
      "nickname=" + after + "; name: " + refused + "; setAny(String): ArgumentTypeException"
    }

    check(5, "typed: the member at Property[String], not at Property[Int] or String") {
      val p = person.property("name").get
      val got = Seq(
        "Property[String] " + p.typed[pshape.Property[String]].exists(_ eq p),
        "Property[Int] " + p.typed[pshape.Property[Int]].isDefined,
        "String " + p.typed[String].isDefined
      ).mkString(", ")
      same(got, "Property[String] true, Property[Int] false, String false")
      val name: com.anjunar.scalaee.reflection.Property[Person, pshape.Property[String]] = p.typed[pshape.Property[String]].get
      got + "; typed read " + name.get(ada).get
    }

    check(6, "annotations: on the constructor parameter, on the field of a body val, on the getter (@getter)") {
      def sited(n: String) = prop(n).annotations.map(a => short(a.annotationType) + values(a) + ":" + a.site).mkString("[", ", ", "]")
      val got = Seq("name", "age", "tags", "nickname").map(n => n + " " + sited(n)).mkString("; ")
      same(got, "name [Label(value=given name):ConstructorParameter]; age [Required():Field]; tags [Label(value=labels):Getter]; nickname []")
      val param = person.primaryConstructor.get.parameters.head
      val field = person.fields.find(_.name == "age").get
      val typed = prop("tags").annotation[Label].map(_.value)
      got + "; parameter " + param.name + " " + param.annotations.map(a => short(a.annotationType)).mkString(",") +
        "; field age " + field.annotations.map(a => short(a.annotationType)).mkString(",") + "; typed @Label on tags " + typed.getOrElse("-")
    }

    check(7, "a type parameter as the type argument: Box[A].content is Property[A]; IntBox, which fixes A, sees Property[Int]") {
      val box    = Reflection.of[Box[?]]
      val intBox = Reflection.of[IntBox]
      val generic = box.property("content").get.tpe
      expect(generic.typeArguments.head.isInstanceOf[Type.Param], "not a type parameter: " + generic)
      val fixed = intBox.property("content").get
      same(fixed.tpe.show, "Property[Int]")
      val value = fixed.asInstanceOf[com.anjunar.scalaee.reflection.Property[IntBox, pshape.Property[Int]]].get(new IntBox(7)).get
      "Box: " + generic.show + "; IntBox: " + fixed.tpe.show + " from " + fixed.declaringClass.name + ", value " + value
    }

    check(8, "the container class is described as well: its type parameter, get (a property) and set, instances through its constructor") {
      val c = Reflection.of[pshape.Property[?]]
      val tps = c.typeParameters.map(t => t.name + " " + t.variance).mkString(",")
      val properties = c.properties.map(p => p.name + ":" + p.tpe.show + " " + p.kind).mkString(" ")
      val methods = c.methods.map(m => m.name + m.parameters.map(_.tpe.show).mkString("(", ",", ")") + ":" + m.returnType.show).sorted.mkString(" ")
      same(properties + " / " + methods, "get:Property#0 Def toString:String Def / set(Property#0):Unit")
      val made = c.primaryConstructor.get.newInstance("x").asInstanceOf[pshape.Property[String]]
      "type parameters " + tps + "; properties " + properties + "; methods " + methods + "; new " + made
    }

    check(9, "constant types (6.3, A-20): the kind comes from the constant's type, not from the run-time class of its value") {
      def kind(t: Type) = t match
        case Type.Constant(_, k) => k.toString
        case _                   => "not a constant"
      val constants = Reflection.registry.findObject("pshape.Constants").getOrElse(throw new AssertionError("pshape.Constants is not described"))
      val types     = constants.properties.map(p => p.name -> p.tpe)
      val (literal, folded) = types.splitAt(7)
      val expected = Seq(
        Type.constant(true), Type.constant('a'), Type.constant(1), Type.constant(1L), Type.constant(1.0f), Type.constant(1.0), Type.constant("1")
      )
      expect(literal.map(_._2) == expected, "types " + literal.map(_._2.show) + " are not " + expected.map(_.show))
      // 1, 1.0f and 1.0 are one number on Scala.js: their constant types differ by kind alone.
      expect(literal.map(_._2).distinct.size == expected.size, "two described constant types of different kinds are equal")
      // `1.toByte` and `1.toShort` give a `final val` the type Byte or Short, not a constant type.
      same(folded.map((n, t) => n + ": " + t.show).mkString(", "), "byte: Byte, short: Short")
      val numeric = Seq(Type.constant(1.toByte), Type.constant(1.toShort), Type.constant(1), Type.constant(1L), Type.constant(1.0f), Type.constant(1.0))
      expect(numeric.distinct.size == numeric.size, "Type.constant: two numeric kinds of the number 1 are equal")
      literal.map((n, t) => n + ": " + t.show + " " + kind(t)).mkString(", ") + "; " + folded.map((n, t) => n + ": " + t.show).mkString(", ") +
        "; Type.constant of the number 1: " + numeric.map(t => t.show + " " + kind(t)).mkString(", ") + ", " + numeric.distinct.size + " distinct"
    }

    println(s"Summary: $passed passed, $failed failed")
    if failed > 0 then throw new AssertionError(s"$failed checks failed")

  private def short(id: SymbolId): String =
    val s = id.value.stripSuffix("#")
    s.substring(math.max(s.lastIndexOf('/'), s.lastIndexOf('.')) + 1)

  private def values(a: Annotation): String =
    a.values.toSeq.sortBy(_._1).map((k, v) => k + "=" + (v match { case AnnotationValue.Str(s) => s; case o => o.toString })).mkString("(", ",", ")")

  private def same(actual: String, expected: String): Unit =
    if actual != expected then throw new AssertionError("expected <" + expected + "> but got <" + actual + ">")

  private def expect(condition: Boolean, what: => String): Unit = if !condition then throw new AssertionError(what)

  private def fails[E <: Throwable](body: => Any)(using ct: scala.reflect.ClassTag[E]): String =
    val outcome =
      try
        val r = body
        Left("returned " + r)
      catch case e: Throwable => Right(e)
    outcome match
      case Right(e) if ct.runtimeClass.isInstance(e) => e.getClass.getSimpleName
      case Right(e)                                  => throw new AssertionError("expected " + ct.runtimeClass.getSimpleName + ", got " + e)
      case Left(r)                                   => throw new AssertionError("expected " + ct.runtimeClass.getSimpleName + ", " + r)

  private def check(number: Int, title: String)(body: => String): Unit =
    val label = (if number < 10 then "0" else "") + number + " " + title
    val line =
      try
        val detail = body
        passed += 1
        s"[PASS] $label: $detail"
      catch
        case e: Throwable =>
          failed += 1
          System.err.println(s"# check $number: $e")
          s"[FAIL] $label: ${e.getClass.getName}: ${e.getMessage}"
    println(line)
