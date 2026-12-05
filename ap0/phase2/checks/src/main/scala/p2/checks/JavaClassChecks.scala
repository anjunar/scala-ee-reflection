package p2.checks

import com.anjunar.scalaee.reflection.*

import Phase2Checks.{check, expect, fails, same}

/** Milestone 5 of phase 2: Java classes as described types (7.4), checks 16 to 24 of [[Phase2Checks]], and 26 (1.0.1,
  * RR-V4: the order of a Java class's properties). A file of its
  * own since the Scala.js conformance (docs/platforms/scalajs-core.md, milestone 3): Scala.js compiles no Java sources,
  * so its build of the phase-2 checks replaces this file with one that reports these checks as not run there.
  */
private[checks] object JavaClassChecks:

  def run(): Unit =
    import p2j.*
    val r = Reflection.registry
    def names(ds: Seq[ClassDescriptor[?]]) = ds.map(d => d.name + ":" + d.kind).mkString(",")
    def props(d: ClassDescriptor[?]) = d.declared.properties.map(p => p.name + ":" + p.kind + (if p.isWritable then "/rw" else "/r")).mkString(",")
    def meths(d: ClassDescriptor[?]) = d.declared.methods.map(m => m.name + "(" + m.parameters.map(_.name).mkString(",") + ")" +
      (m.invocability match { case Invocability.Invocable => ""; case _ => "!" })).mkString(",")
    check(16, "discovery: Java classes, interfaces, enums, records, statics companions and nested static classes; not package-private ones, annotation interfaces or inner classes") {
      val got = names(r.packageOf("p2j"))
      same(got,
        "Bean:JavaClass,Bean:Object,Nested:JavaClass,Box:JavaClass,Color:JavaEnum,Color:Object,Point:JavaRecord,Point:Object,Reading:JavaRecord,ScalaBean:Class,Shape:JavaInterface,Shape:Object," +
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
      val maxM   = d.methodsNamed("max").head
      val max    = maxM.invocability.toString + " " + maxM.invoke(bean, "a", "b")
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
          "fields label/mutable,fixed; values bob,false,3,http://bob,L,1; methods greet(prefix,times),greet(prefix),join(parts),max(x$0,x$1),twice(x$0),fail(message); " +
          "greet hi bob2 join bob:a,b twice 2; fail IllegalStateException: boom; " +
          // Phase 6 (milestone 6 of phase 4): the F-bounded method is dispatched through a generic helper.
          "max Invocable b")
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
    // 1.0.1, RR-V4 (docs/guide/user-guide.md, section 3, "The order of properties"); 25 is the last check of Phase2Checks.
    check(26, "order of properties (1.0.1, RR-V4): record components in canonical order, bean properties in method order, then public fields; inherited after own") {
      def order(d: ClassDescriptor[?]) = d.name + ": " + d.properties.map(p => p.name + (if p.isInherited then "<" + p.declaringClass.name else "")).mkString(" ")
      val got = Seq(
        order(Reflection.of[Reading]), order(Reflection.of[Bean]), order(Reflection.of[SpecialBean]), order(Reflection.of[ScalaBean]),
        "Bean statics: " + Reflection.of[Bean].companion.get.properties.map(_.name).mkString(" ")
      ).mkString("; ")
      same(got,
        "Reading: unit value label; Bean: name active length URL label fixed; SpecialBean: name<Bean active<Bean length<Bean URL<Bean label<Bean fixed<Bean; " +
          "ScalaBean: shout name<Bean active<Bean length<Bean URL<Bean label<Bean fixed<Bean; Bean statics: CONSTANT counter")
      got
    }
