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
    if failed > 0 then System.exit(1)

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
  // Milestone 5: Java classes as described types (7.4)

  private def javaClasses(): Unit =
    import p2j.*
    val r = Reflection.registry
    def names(ds: Seq[ClassDescriptor[?]]) = ds.map(d => d.name + ":" + d.kind).mkString(",")
    def props(d: ClassDescriptor[?]) = d.declared.properties.map(p => p.name + ":" + p.kind + (if p.isWritable then "/rw" else "/r")).mkString(",")
    def meths(d: ClassDescriptor[?]) = d.declared.methods.map(m => m.name + "(" + m.parameters.map(_.name).mkString(",") + ")" +
      (m.invocability match { case Invocability.Invocable => ""; case _ => "!" })).mkString(",")
    check(16, "discovery: Java classes, interfaces, enums, records, statics companions and nested static classes; not package-private ones, annotation interfaces or inner classes") {
      val got = names(r.packageOf("p2j"))
      same(got,
        "Bean:JavaClass,Bean:Object,Nested:JavaClass,Box:JavaClass,Color:JavaEnum,Color:Object,Point:JavaRecord,Point:Object,ScalaBean:Class,Shape:JavaInterface,Shape:Object," +
          "Shapes:Object,SpecialBean:JavaClass,Square:JavaClass")
      same(Reflection.of[Bean].nested.map(_.name).mkString(",") + "|" + r.find("p2j.Bean.Nested").map(_.fullName).mkString + "|" + r.find("p2j.Others").isDefined + "|" + r.find("p2j.Marker").isDefined,
        "|p2j.Bean.Nested|false|false")
      got
    }
    check(17, "a Java class: public constructors, bean properties (get/set, is, read-only, URL naming), public fields, overloads, varargs, a generic and an F-bounded method") {
      val d    = Reflection.of[Bean]
      val bean = d.constructors.find(_.parameters.size == 2).get.newInstance("ann", true).asInstanceOf[Bean]
      val name = d.property("name").get
      name.setAny(bean, "bob")
      d.property("active").get.setAny(bean, false)
      d.property("label").get.setAny(bean, "L")
      val greet  = d.method("greet", Reflection.typeOf[String], Reflection.typeOf[Int]).get
      val joined = d.methodsNamed("join").head.invoke(bean, Seq("a", "b"))
      val twice  = d.methodsNamed("twice").head.invoke(bean, "t").asInstanceOf[java.util.List[?]]
      val failed = fails[IllegalStateException](d.methodsNamed("fail").head.invoke(bean, "boom"))
      val max    = d.methodsNamed("max").head.invocability
      val got = Seq(
        "constructors " + d.constructors.map(_.parameters.map(_.name).mkString("(", ",", ")")).mkString(","),
        "properties " + props(d),
        "fields " + d.declared.fields.map(f => f.name + (if f.isMutable then "/mutable" else "") + (if f.isStatic then "/static" else "")).mkString(","),
        "values " + name.get(bean) + "," + d.property("active").get.get(bean) + "," + d.property("length").get.get(bean) + "," + d.property("URL").get.get(bean) + "," + bean.label + "," + d.property("fixed").get.get(bean),
        "methods " + meths(d),
        "greet " + greet.invoke(bean, "hi ", 2) + " join " + joined + " twice " + twice.size,
        "fail " + failed,
        "max " + max
      ).mkString("; ")
      same(got,
        "constructors (),(name),(name,active); properties name:JavaBean/rw,active:JavaBean/rw,length:JavaBean/r,URL:JavaBean/r,label:JavaField/rw,fixed:JavaField/r; " +
          "fields label/mutable,fixed; values bob,false,3,http://bob,L,1; methods greet(prefix,times),greet(prefix),join(parts),max(x$0,x$1)!,twice(x$0),fail(message); " +
          "greet hi bob2 join bob:a,b twice 2; fail IllegalStateException: boom; " +
          "max NotInvocable(type parameter bound Comparable[<unsupported: type form not handled: <<Internal compiler type LazyRef(...) does not have a corresponding reflect extractor> does not have a source representation>>] is outside the renderable subset)")
      got
    }
    check(18, "static members on the synthetic companion: constants read-only, mutable static fields, static methods; the target is ignored") {
      val c = Reflection.of[Bean].companion.get.asInstanceOf[ObjectDescriptor[Any]]
      val i = c.instance
      val counter = c.property("counter").get
      counter.setAny(i, 40)
      val next = c.methodsNamed("next").head.invoke(i)
      val util = c.methodsNamed("util").head.invoke(i, java.util.List.of("a", "b"))
      val got = "kind " + c.kind + " companionClass " + c.companionClass.map(_.name).mkString + " runtimeClass " + c.runtimeClass.getName +
        "; properties " + props(c) + "; fields " + c.declared.fields.map(f => f.name + (if f.isStatic then "/static" else "")).mkString(",") +
        "; CONSTANT " + c.property("CONSTANT").get.get(i) + " counter " + counter.get(i) + " next " + next + " util " + util + " static " + Bean.counter +
        "; set CONSTANT " + fails[ReadOnlyPropertyException](c.property("CONSTANT").get.setAny(i, "x")).takeWhile(_ != ':')
      same(got,
        "kind Object companionClass Bean runtimeClass p2j.Bean; properties CONSTANT:JavaField/r,counter:JavaField/rw; fields CONSTANT/static,counter/static; " +
          "CONSTANT c counter 41 next 41 util a+b static 41; set CONSTANT ReadOnlyPropertyException")
      got
    }
    check(19, "generic signatures: a generic Java class, its type parameter in properties and parameters, a generic method with wildcards") {
      val d   = Reflection.of[Box[?]]
      val box = d.constructors.head.newInstance("v").asInstanceOf[Box[String]]
      val f: java.util.function.Function[String, Integer] = s => Integer.valueOf(s.length)
      val mapped = d.methodsNamed("map").head.invoke(box, f)
      val value  = d.property("value").get
      val got = "T " + d.typeParameters.map(tp => tp.name + "<:" + tp.upperBound.show).mkString + "; value: " + value.tpe.show + " get " + value.get(box) +
        "; map " + d.methodsNamed("map").head.parameters.head.tpe.show + " -> " + d.methodsNamed("map").head.returnType.show + " = " + mapped
      same(got, "T T<:Object; value: Box#0 get v; map Function[? >: Box#0 <: Object, ? <: map()#0] -> Box[map()#0] = Box(1)")
      got
    }
    check(20, "a Java interface: abstract and default methods dispatched to an implementation; static methods and constants on its companion") {
      val shape  = Reflection.of[Shape]
      val square = Shape.square(3.0)
      val area   = shape.methodsNamed("area").head.invoke(square).asInstanceOf[Double]
      expect(area == 9.0, "area")
      val statics = shape.companion.get.asInstanceOf[ObjectDescriptor[Any]]
      val made    = statics.methodsNamed("square").head.invoke(statics.instance, 2.0).asInstanceOf[Shape]
      val got = "kind " + shape.kind + " abstract " + shape.modifiers.isAbstract + " constructors " + shape.constructors.size + "; methods " + meths(shape) +
        "; describe " + shape.methodsNamed("describe").head.invoke(square) + "; KIND " + statics.property("KIND").get.get(statics.instance) + " square(2) " + made.describe() +
        "; Square side " + Reflection.of[Square].property("side").get.get(square.asInstanceOf[Square]).asInstanceOf[Double].toInt
      same(got, "kind JavaInterface abstract true constructors 0; methods area(),describe(); describe shape of area 9; KIND shape square(2) shape of area 4; Square side 3")
      got
    }
    check(21, "a Java enum: cases and valueOf, a getter, static methods on the companion, ofInstance") {
      val e = Reflection.of[Color].asInstanceOf[EnumDescriptor[Color]]
      val c = e.companion.get.asInstanceOf[ObjectDescriptor[Any]]
      val got = "cases " + e.cases.map(k => k.name + k.ordinal + k.value.contains(Color.valueOf(k.name))).mkString(",") + "; valueOf(BLUE) " + e.valueOf("BLUE").map(_.getCode) +
        "; code " + e.property("code").get.get(Color.GREEN) + "; parse " + c.methodsNamed("parse").head.invoke(c.instance, "r") +
        "; values " + c.methodsNamed("values").head.invoke(c.instance).asInstanceOf[Array[Color]].length + "; ofInstance " + Reflection.ofInstance(Color.RED).map(_.name)
      same(got, "cases RED0true,GREEN1true,BLUE2true; valueOf(BLUE) Some(b); code g; parse RED; values 3; ofInstance Some(Color)")
      got
    }
    check(22, "a Java record: components as properties with their constructor parameters, the canonical constructor as primary, compact-constructor checks, statics") {
      val d     = Reflection.of[Point]
      val p     = d.primaryConstructor.get.newInstance(1, 2).asInstanceOf[Point]
      val other = d.constructors.find(!_.isPrimary).get.newInstance(5).asInstanceOf[Point]
      val bad   = fails[IllegalArgumentException](d.primaryConstructor.get.newInstance(-1, 0))
      val c     = d.companion.get.asInstanceOf[ObjectDescriptor[Any]]
      val got = "kind " + d.kind + "; properties " + props(d) + "; parameters " + d.declared.properties.map(_.constructorParameter.map(_.name).mkString).mkString(",") +
        "; x " + d.property("x").get.get(p) + " sum " + d.methodsNamed("sum").head.invoke(p) + " other " + other.sum() + "; methods " + meths(d) +
        "; origin " + c.methodsNamed("origin").head.invoke(c.instance) + "; bad " + bad
      same(got, "kind JavaRecord; properties x:JavaRecordComponent/r,y:JavaRecordComponent/r; parameters x,y; x 1 sum 3 other 10; methods sum(); origin Point[x=0, y=0]; bad IllegalArgumentException: negative x")
      got
    }
    check(23, "inheritance: a Java class extending a described Java class, a Scala class extending one, Scala members with Java types") {
      val special = Reflection.of[SpecialBean]
      val sb      = special.constructors.head.newInstance("sp").asInstanceOf[SpecialBean]
      val scala   = Reflection.of[ScalaBean]
      val b       = scala.constructors.head.newInstance("sc").asInstanceOf[ScalaBean]
      val shapes  = Reflection.of[Shapes.type]
      val got = "SpecialBean " + special.properties.map(_.name).mkString(",") + " greet " + special.methodsNamed("greet").size + " " + special.method("greet", Reflection.typeOf[String]).get.invoke(sb, "x ") +
        " subclass " + special.isSubclassOf(Reflection.of[Bean]) + "; ScalaBean " + scala.properties.map(_.name).mkString(",") + " shout " + scala.property("shout").get.get(b) +
        " name " + scala.property("name").get.get(b) + "; Shapes total " + shapes.methodsNamed("total").head.invoke(Shapes, Seq(Shape.square(1.0), Shape.square(2.0))).asInstanceOf[Double].toInt +
        " favourite " + shapes.property("favourite").get.get(Shapes)
      same(got,
        "SpecialBean name,active,length,URL,label,fixed greet 2 special x sp subclass true; ScalaBean shout,name,active,length,URL,label,fixed shout SC name sc; Shapes total 5 favourite GREEN")
      got
    }
    check(24, "Java annotations on Java classes are not modelled (ADR-022); the generator lists them in its report") {
      val got = "Bean " + Reflection.of[Bean].declaredAnnotations.size + " greet " + Reflection.of[Bean].methodsNamed("greet").map(_.declaredAnnotations.size).mkString(",") +
        " SpecialBean " + Reflection.of[SpecialBean].annotations.size
      same(got, "Bean 0 greet 0,0 SpecialBean 0")
      got
    }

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
          case Some(_: scala.specialized) => " instance"
          case Some(i)        => " instance " + i
          case None           => " none")
      def props = (1 to 9).map(i => "o" + i).map(m => m + " " + o.property(m).getOrElse(throw new AssertionError("no " + m)).declaredAnnotations.map(described).mkString(", "))
      val classTp  = o.typeParameters.head.declaredAnnotations.map(described).mkString(", ")
      val methodTp = o.methodsNamed("m").head.typeParameters.head.declaredAnnotations.map(described).mkString(", ")
      val noArgs   = o.methodsNamed("n").head.typeParameters.head.declaredAnnotations.map(described).mkString(", ")
      val got = props.mkString("; ") + "; A " + classTp + "; T " + methodTp + "; U " + noArgs
      same(got,
        "o1 Over#(group=\"g\") instance g; o2 Over#(parts=Arr(1:Int,2:Int)) none; o3 Over#() instance none; o4 Twin#(n=3:Int) instance 3; " +
          "o5 Twin#(n=\"abc\") none; o6 Wide#(x=\"w\") none; o7 Curried#(a=1:Int,b=2:Int) none; " +
          "o8 Holds#(inner=@Over#(parts=Arr(1:Int,2:Int))) none; o9 Holds#(inner=@Over#(group=\"h\")) instance h; " +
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
