package p2.checks

import com.anjunar.scalaee.reflection.*
import p2.*

/** Conformance checks of phase 2 (docs/phase2/report.md; architecture document 8.1 to 8.6, 9.4, 7.4). No test framework
  * (14.1): one result line per check on standard output, identical on the JVM and in a native image; the exit code is 1
  * if a check fails. Numbers are printed through their own formatting only where it is platform-independent (integers,
  * booleans, characters); floating-point values are compared, not printed (13.7).
  */
object Phase2Checks:

  private var passed = 0
  private var failed = 0

  def main(args: Array[String]): Unit =
    // Equivalence oracle (docs/phase1/abi2.md): `--dump <file>` writes the full registry dump of the phase-2 fixtures.
    if args.length == 2 && args(0) == "--dump" then
      System.err.println("# " + ap0.dump.RegistryDump.write(Reflection.registry, args(1)))
      return
    println("Phase 2: annotation sites, structural data, arguments, defaults, meta-annotations")
    sites()
    arguments()
    instances()
    metaAnnotations()
    javaClasses()
    overloads()

    println(s"Summary: $passed passed, $failed failed")
    // A failed check ends the main with an exception: exit code 1 on the JVM, in a native image and on Node.js
    // (System.exit does not exist on Scala.js; docs/platforms/scalajs-core.md, milestone 3).
    if failed > 0 then throw new IllegalStateException(s"$failed checks failed")

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 1: sites, targets, structural data (8.1, 8.4)

  private def tagValue(a: Annotation): String = a.values.get("value").fold("?") { case AnnotationValue.Str(s) => s; case v => v.toString }

  private def short(id: SymbolId): String = id.value.substring(id.value.lastIndexOf('/') + 1)

  private def sited(as: Seq[Annotation]): String =
    as.map(a => tagValue(a) + ":" + a.site + (if a.targets.isEmpty then "" else a.targets.map(short).mkString("[", ",", "]"))).mkString("[", ", ", "]")

  private def sites(): Unit =
    val holder = Reflection.of[Holder[?]]
    def prop(n: String) = holder.property(n).getOrElse(throw new AssertionError("no property " + n))
    check(1, "property sites: constructor val (parameter), @field, @getter, @param, @field @getter, @setter on a var") {
      val got = Seq("a", "b", "c", "d", "e", "f").map(n => n + " " + sited(prop(n).declaredAnnotations)).mkString("; ")
      same(got,
        "a [ctor-plain:ConstructorParameter]; b [ctor-field:Field[field#]]; c [ctor-getter:Getter[getter#]]; " +
          "d [ctor-param:ConstructorParameter[param#]]; e [ctor-field-getter:Field[field#,getter#]]; f [ctor-setter:Setter[setter#]]")
      got
    }
    check(2, "property sites: body val (field), @getter, @setter, var, lazy val, def with a paired setter, abstract val") {
      val shape = Reflection.of[Shape]
      val got = Seq("i", "k", "l", "m", "o", "n").map(n => n + " " + sited(prop(n).declaredAnnotations)).mkString("; ") +
        "; area " + sited(shape.property("area").get.declaredAnnotations)
      same(got,
        "i [body-plain:Field]; k [body-getter:Getter[getter#]]; l [body-setter:Setter[setter#]]; m [body-var:Field]; o [lazy:Field]; " +
          "n [def:Getter, setter-def:Setter]; area [abstract-val:Getter]")
      got
    }
    check(3, "fields carry exactly the occurrences whose site is the field") {
      val fields = holder.declared.fields.map(f => f.name + " " + sited(f.declaredAnnotations)).mkString("; ")
      same(fields,
        "a []; b [ctor-field:Field[field#]]; c []; d []; e [ctor-field-getter:Field[field#,getter#]]; f []; i [body-plain:Field]; " +
          "k []; l []; m [body-var:Field]; o [lazy:Field]")
      fields
    }
    check(4, "constructor, constructor parameters, method, method parameter, type parameters of class and method") {
      val primary   = holder.primaryConstructor.get
      val secondary = holder.constructors.find(!_.isPrimary).get
      val m         = holder.methodsNamed("method").head
      val got = "primary(" + primary.parameters.map(p => p.name + sited(p.declaredAnnotations)).mkString(",") + "); " +
        "secondary " + sited(secondary.declaredAnnotations) + "; method " + sited(m.declaredAnnotations) +
        " x" + sited(m.parameters.head.declaredAnnotations) + " T" + sited(m.typeParameters.head.declaredAnnotations) +
        "; class A" + sited(holder.typeParameters.head.declaredAnnotations) + " effective=declared " +
        (holder.typeParameters.head.annotations == holder.typeParameters.head.declaredAnnotations)
      same(got,
        "primary(a[ctor-plain:ConstructorParameter],b[],c[],d[ctor-param:ConstructorParameter[param#]],e[],f[],h[plain-param:ConstructorParameter]); " +
          "secondary [ctor2:Constructor]; method [method:Method] x[mparam:Parameter] T[method-tparam:TypeParameter]; " +
          "class A[class-tparam:TypeParameter] effective=declared true")
      got
    }
    check(5, "structural data: annotationType, names in constructor order, values; equal occurrences have equal data") {
      val args = Reflection.of[Args]
      val a1b  = args.property("a1b").get.findAnnotation[Column].get
      val d    = a1b.data
      expect(d.annotationType == a1b.annotationType, "type")
      expect(d == AnnotationData(SymbolId("p2/Column#"), Seq("name", "nullable"), Seq(AnnotationValue.Str("nm"), AnnotationValue.Bool(false))), "data " + d)
      val r = args.property("repeated").get
      val tags = r.annotationsOf[Tag].map(_.value).mkString(",")
      same(tags, "r1,r2,r3")
      same(r.declaredAnnotations.map(a => short(a.annotationType)).mkString(","), "Tag#,Tag#,Lvl#,Tag#")
      d.names.mkString(",") + " " + tags
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 2: argument forms, defaults, nested, Unevaluated (8.5, 8.6)

  private def show(v: AnnotationValue): String = v match
    case AnnotationValue.Str(s)            => "\"" + s + "\""
    case AnnotationValue.Bool(b)           => b.toString
    case AnnotationValue.Integral(n, w)    => n.toString + ":" + w
    case AnnotationValue.Floating(_, f)    => "floating:" + (if f then "Float" else "Double")
    case AnnotationValue.ClassRef(t)       => "classOf[" + t.show + "]"
    case AnnotationValue.EnumCase(t, n)    => "enum(" + t.value + "," + n + ")"
    case AnnotationValue.Arr(es)           => es.map(show).mkString("Arr(", ",", ")")
    case AnnotationValue.Nested(d)         => "@" + short(d.annotationType) + d.names.zip(d.values).map((n, v) => n + "=" + show(v)).mkString("(", ",", ")")
    case AnnotationValue.Unevaluated(s)    => "Unevaluated(" + s + ")"

  private def structural(a: Annotation): String =
    a.values.toSeq.sortBy(_._1).map((n, v) => (if a.isExplicit(n) then "" else "~") + n + "=" + show(v)).mkString("(", ",", ")")

  private def on(member: String): Annotation =
    Reflection.of[Args].property(member).getOrElse(throw new AssertionError("no " + member)).declaredAnnotations.head

  private def arguments(): Unit =
    check(6, "defaults: values name every parameter, explicit ones and the defaults the build read; isExplicit tells them apart") {
      val got = Seq("a0", "a1", "a1b", "a4b", "a8b").map(m => m + structural(on(m))).mkString("; ")
      same(got,
        "a0(~length=255:Int,~name=\"col\",~nullable=true); a1(length=10:Int,~name=\"col\",~nullable=true); " +
          "a1b(~length=255:Int,name=\"nm\",nullable=false); a4b(~level=enum(p2/Level#,Low)); a8b(~c=classOf[String])")
      got
    }
    check(7, "a default outside the subset is not known: the value is absent, the instance gets the compiler's default") {
      val a = on("a9")
      val got = structural(a) + " instance n=" + on("a9").instance.get.asInstanceOf[Calc].n
      same(got, "(n=10:Int) instance n=10")
      got
    }
    check(8, "literals and constants of every width, classOf, varargs, arrays (also empty), Java and Scala enum cases, objects") {
      val got = Seq("a2", "a2b", "a3", "a3b", "a4", "a5", "a5b", "a8", "a12", "a13").map(m => m + structural(on(m))).mkString("; ")
      same(got,
        "a2(values=Arr(\"x\",\"y\")); a2b(values=Arr()); a3(ints=Arr(1:Int,2:Int,3:Int),names=Arr(\"p\",\"q\")); a3b(ints=Arr(),~names=Arr()); " +
          "a4(level=enum(p2/Level#,High)); a5(mode=enum(p2/Mode.Strict.,Strict)); a5b(mode=enum(p2/Lax.,Lax)); " +
          "a8(c=classOf[List[Int]]); a12(unit=enum(java/util/concurrent/TimeUnit#,SECONDS)); " +
          "a13(b=1:Byte,c=99:Char,d=floating:Double,f=floating:Float,l=3:Long,s=2:Short,z=true)")
      got
    }
    check(9, "nested annotations: positional, named out of order (a block in TASTy), through apply, in arrays; explicit arguments only") {
      val got = Seq("a6", "a6b", "a7").map(m => m + structural(on(m))).mkString("; ")
      same(got,
        "a6(entity=@Entity#(weight=3:Int,level=enum(p2/Level#,High)),text=\"n\"); a6b(entity=@Entity#(name=\"z\"),text=\"n2\"); " +
          "a7(entities=Arr(@Entity#(weight=1:Int),@Entity#(weight=2:Int,level=enum(p2/Level#,High))))")
      got
    }
    check(10, "Unevaluated: kept as source, no typed instance (AnnotationInstanceUnavailable); findAnnotation still works") {
      val a10 = on("a10")
      val a11 = on("a11")
      val unavailable = fails[AnnotationInstanceUnavailable](Reflection.of[Args].property("a10").get.annotation[Calc])
      expect(a10.instance.isEmpty && a11.instance.isEmpty, "instance")
      expect(Reflection.of[Args].property("a11").get.isAnnotated[Dyn], "isAnnotated")
      structural(a10) + " " + structural(a11) + " " + unavailable
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Typed instances for every supported form (8.2)

  private def instances(): Unit =
    val args = Reflection.of[Args]
    def inst[A](m: String)(using TypeToken[A]): A = args.property(m).get.annotation[A].getOrElse(throw new AssertionError("no instance on " + m))
    check(11, "typed instances: defaults applied by the compiler, varargs, arrays, enum cases, objects, nested, classOf, Java enum, widths") {
      val c0  = inst[Column]("a0")
      val c1  = inst[Column]("a1b")
      val m   = inst[Many]("a2")
      val arr = inst[Arrays]("a3")
      val n   = inst[Note]("a6")
      val ns  = inst[Notes]("a7")
      val p   = inst[Prims]("a13")
      expect(p.f == 1.5f && p.d == 2.5, "floating values")
      val got = Seq(
        "a0 " + c0.name + "," + c0.length + "," + c0.nullable,
        "a1b " + c1.name + "," + c1.length + "," + c1.nullable,
        "a2 " + m.values.mkString("|"),
        "a2b " + inst[Many]("a2b").values.size,
        "a3 " + arr.ints.mkString("|") + "/" + arr.names.mkString("|"),
        "a3b " + inst[Arrays]("a3b").ints.length + "/" + inst[Arrays]("a3b").names.length,
        "a4 " + inst[Lvl]("a4").level + " a4b " + inst[Lvl]("a4b").level,
        "a5 " + inst[Obj]("a5").mode + " a5b " + inst[Obj]("a5b").mode,
        "a6 " + n.text + ":" + n.entity.weight + "," + n.entity.level + "," + n.entity.name,
        "a6b " + inst[Note]("a6b").entity.name + "," + inst[Note]("a6b").entity.weight,
        "a7 " + ns.entities.map(e => e.weight.toString + e.level).mkString("|"),
        "a8 " + inst[Cls]("a8").c.getName + " a8b " + inst[Cls]("a8b").c.getName,
        "a12 " + inst[Timed]("a12").unit,
        "a13 " + p.c + "," + p.b + "," + p.s + "," + p.l + "," + p.z
      ).mkString("; ")
      same(got,
        "a0 col,255,true; a1b nm,255,false; a2 x|y; a2b 0; a3 1|2|3/p|q; a3b 0/0; a4 High a4b Low; a5 Strict a5b Lax; " +
          "a6 n:3,High,e; a6b z,1; a7 1Low|2High; a8 scala.collection.immutable.List a8b java.lang.String; a12 SECONDS; a13 c,1,2,3,true")
      got
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Meta-annotations and stereotypes (8.5, 9.4)

  private def metaAnnotations(): Unit =
    def metas(a: Annotation): String = a.metaAnnotations.map(m => short(m.annotationType) + structural(m) + ":" + m.site + "<" + short(m.source)).mkString("[", ", ", "]")
    check(12, "meta-annotations of described annotation classes: their class annotations, with instances; transitively by query") {
      val service = Reflection.of[OrderService].declaredAnnotations.head
      val repo    = Reflection.of[OrderRepository].declaredAnnotations.head
      val inst    = repo.metaAnnotations.head.instance.get.asInstanceOf[Service].name
      val got = "Service " + metas(service) + "; Repository " + metas(repo) + " instance " + inst + "; Stereotype " + metas(service.metaAnnotations.head)
      same(got, "Service [Stereotype#():Class<Service#]; Repository [Service#(name=\"repositories\"):Class<Repository#] instance repositories; Stereotype []")
      got
    }
    check(13, "meta-annotations of an annotation class without descriptor (stored once per module), and of a Scala standard annotation") {
      val lib  = Reflection.of[UsesLib].declaredAnnotations.head
      val dep  = Reflection.of[Args].property("a14").get.declaredAnnotations.head
      val role = lib.metaAnnotations.head
      expect(role.instance.get.asInstanceOf[p2lib.LibRole].tier == "library", "instance")
      val got = "LibMarker " + metas(lib) + "; deprecated " + dep.metaAnnotations.map(m => short(m.annotationType)).mkString(",")
      same(got,
        "LibMarker [LibRole#(tier=\"library\"):Class<LibMarker#]; deprecated getter#,setter#,beanGetter#,beanSetter#,field#,deprecatedInheritance#")
      got
    }
    check(14, "metaAnnotatedWith: direct and transitive stereotypes, a cycle, a library annotation class; annotatedWith unchanged") {
      def ids(ds: Seq[ClassDescriptor[?]]) = ds.map(_.name).mkString(",")
      val r = Reflection.registry
      val got = Seq(
        "Stereotype " + ids(r.metaAnnotatedWith[Stereotype]),
        "Service " + ids(r.metaAnnotatedWith[Service]),
        "CycleA " + ids(r.metaAnnotatedWith[CycleA]),
        "CycleB " + ids(r.metaAnnotatedWith[CycleB]),
        "LibRole " + ids(r.metaAnnotatedWith[p2lib.LibRole]),
        "annotatedWith[Stereotype] " + ids(r.annotatedWith[Stereotype]),
        "Unmarked " + ids(r.metaAnnotatedWith[Unmarked])
      ).mkString("; ")
      same(got,
        "Stereotype Direct,OrderRepository,OrderService,Repository,Service; Service OrderRepository,OrderService,Repository; " +
          "CycleA CycleA,CycleB,Cyclic; CycleB CycleA,CycleB,Cyclic; LibRole UsesLib; annotatedWith[Stereotype] Direct,Service; Unmarked ")
      got
    }
    check(15, "Java annotations on described elements are not in the model (ADR-022)") {
      val args = Reflection.of[Args]
      val a15  = args.property("a15").get.declaredAnnotations
      val a16  = args.methodsNamed("a16").head.parameters.head.declaredAnnotations
      same(a15.size.toString + " " + a16.map(a => short(a.annotationType)).mkString(","), "0 Tag#")
      "a15 " + a15.size + ", a16(x) " + a16.map(tagValue).mkString(",")
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 5: Java classes as described types (7.4), checks 16 to 24: JavaClassChecks.scala

  private def javaClasses(): Unit = JavaClassChecks.run()

  // ---------------------------------------------------------------------------------------------------------------
  // Overloaded annotation constructors (report addendum: the corpus run's `@specialized` on type parameters)

  private def overloads(): Unit =
    check(25, "overloaded annotation constructors: a typed instance only where generated code selects the constructor written; data by its parameter names") {
      val o = Reflection.of[Overloads[?]]
      def described(a: Annotation): String =
        short(a.annotationType) + structural(a) + (a.instance match
          case Some(i: Over)  => " instance " + i.group
          case Some(i: Twin)  => " instance " + i.n
          case Some(i: Holds) => " instance " + i.inner.group
          case Some(i: Widened)  => " instance " + i.name + "/" + i.length
          case Some(i: Measured) => " instance " + i.label + "/" + i.size
          case Some(_: scala.specialized) => " instance"
          case Some(i)        => " instance " + i
          case None           => " none")
      def props = (1 to 13).map(i => "o" + i).map(m => m + " " + o.property(m).getOrElse(throw new AssertionError("no " + m)).declaredAnnotations.map(described).mkString(", "))
      val classTp  = o.typeParameters.head.declaredAnnotations.map(described).mkString(", ")
      val methodTp = o.methodsNamed("m").head.typeParameters.head.declaredAnnotations.map(described).mkString(", ")
      val noArgs   = o.methodsNamed("n").head.typeParameters.head.declaredAnnotations.map(described).mkString(", ")
      val got = props.mkString("; ") + "; A " + classTp + "; T " + methodTp + "; U " + noArgs
      same(got,
        "o1 Over#(group=\"g\") instance g; o2 Over#(parts=Arr(1:Int,2:Int)) none; o3 Over#() instance none; o4 Twin#(n=3:Int) instance 3; " +
          "o5 Twin#(n=\"abc\") instance 3; o6 Wide#(x=\"w\") none; o7 Curried#(a=1:Int,b=2:Int) none; " +
          "o8 Holds#(inner=@Over#(parts=Arr(1:Int,2:Int))) none; o9 Holds#(inner=@Over#(group=\"h\")) instance h; " +
          "o10 Widened#(name=\"x\") instance x/-1; o11 Widened#(length=10:Int,name=\"y\") instance y/10; " +
          "o12 Measured#(size=5:Int) instance measured/5; o13 Measured#(label=\"l\",~size=0:Int) instance l/0; " +
          "A specialized#(types=Arr(enum(scala/Int.,Int),enum(scala/Long.,Long))) none, Over#(parts=Arr(1:Int,2:Int)) none; " +
          "T specialized#(types=Arr(enum(scala/Int.,Int))) none; U specialized#() instance")
      got + "; " + fails[AnnotationInstanceUnavailable](o.property("o2").get.annotation[Over])
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Harness

  private[checks] def same(actual: String, expected: String): Unit =
    if actual != expected then throw new AssertionError("expected <" + expected + "> but got <" + actual + ">")

  private[checks] def expect(condition: Boolean, what: => String): Unit = if !condition then throw new AssertionError(what)

  private[checks] def fails[E <: Throwable](body: => Any)(using ct: scala.reflect.ClassTag[E]): String =
    val outcome =
      try
        val r = body
        Left("returned " + r)
      catch case e: Throwable => Right(e)
    outcome match
      case Right(e) if ct.runtimeClass.isInstance(e) => e.getClass.getSimpleName + ": " + e.getMessage
      case Right(e)                                  => throw new AssertionError("expected " + ct.runtimeClass.getSimpleName + ", got " + e)
      case Left(r)                                   => throw new AssertionError("expected " + ct.runtimeClass.getSimpleName + ", " + r)

  private[checks] def check(number: Int, title: String)(body: => String): Unit =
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
