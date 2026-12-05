package p1.checks

import com.anjunar.scalaee.reflection.*
import p1.*

/** Conformance checks of phase 1 (docs/phase1/completion.md). No test framework (14.1): one result line per check on
  * standard output, identical on the JVM and in a native image; the exit code is 1 if a check fails. Exception messages
  * are printed as they are: they name only fixture classes and JVM class names of non-numeric values.
  */
object Phase1Checks:

  private var passed = 0
  private var failed = 0

  def main(args: Array[String]): Unit =
    println("Phase 1: update, defaults, arrays, by-name parameters")
    updates()
    defaults()
    arrays()
    byName()
    overloads()
    errors()
    structure()
    inheritance()
    nestedClasses()
    enumCases()
    categories()
    phase1b()
    propertyOrder()
    println(s"Summary: $passed passed, $failed failed")
    // A failed check ends the main with an exception: exit code 1 on the JVM, in a native image and on Node.js
    // (System.exit does not exist on Scala.js; docs/platforms/scalajs-core.md, milestone 3).
    if failed > 0 then throw new IllegalStateException(s"$failed checks failed")

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 1: immutable update (7.4, 10.1)

  private def updates(): Unit =
    val point = Reflection.of[Point]
    check(1, "update: every property of a case class is updatable; the copy has the new value, the target is unchanged") {
      val p  = Point(1, 2)
      val x  = prop(point, "x")
      val q  = x.updatedAny(p, 7).asInstanceOf[Point]
      val r  = prop(point, "label").updatedAny(q, "moved").asInstanceOf[Point]
      expect(p == Point(1, 2), "target changed: " + p)
      expect(q == Point(7, 2), "wrong copy: " + q)
      expect(r == Point(7, 2, "moved"), "wrong copy: " + r)
      point.properties.map(p => p.name + "=" + p.isUpdatable).mkString(",") + " " + q + " " + r
    }
    check(2, "update: a generic case class, copy at the upper bound") {
      val pair = Reflection.of[Pair[?]]
      val q    = prop(pair, "right").updatedAny(Pair("a", "b"), 3).asInstanceOf[Pair[Any]]
      expect(q == Pair[Any]("a", 3), "wrong copy: " + q)
      q.toString
    }
    check(3, "update: not updatable where copy has two clauses, is private, or the class is no case class") {
      val tagged = prop(Reflection.of[Tagged], "name")
      val seald  = prop(Reflection.of[Sealed], "code")
      val plain  = prop(Reflection.of[Defaults], "base")
      expect(!tagged.isUpdatable && !seald.isUpdatable && !plain.isUpdatable, "updatable")
      fails[NotInvocableException](tagged.updatedAny(Tagged("t")(1), "u"))
    }
    check(4, "update: the value is validated like setAny (type, null for a primitive), the target too") {
      val x = prop(point, "x")
      Seq(
        fails[ArgumentTypeException](x.updatedAny(Point(1, 2), "seven")),
        fails[ArgumentTypeException](x.updatedAny(Point(1, 2), null)),
        fails[ArgumentTypeException](x.updatedAny(null, 1))
      ).mkString(" | ")
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 1: default arguments (7.4, 10.3)

  private def defaults(): Unit =
    val d = Reflection.of[Defaults]
    check(5, "defaults: parameters report hasDefault") {
      val greet = d.methodsNamed("greet").head
      val flags = (d.primaryConstructor.get.parameters ++ greet.parameters ++ d.methodsNamed("plain").head.parameters)
        .map(p => p.name + "=" + p.hasDefault)
      expect(flags == Seq("base=true", "label=true", "prefix=true", "times=true", "x=false"), flags.mkString(","))
      flags.mkString(",")
    }
    check(6, "defaults: a constructor with every argument omitted, one named, one positional") {
      val k = d.primaryConstructor.get
      val a = k.newInstanceWith(Arguments())
      val b = k.newInstanceWith(Arguments.named("label" -> "x"))
      val c = k.newInstanceWith(Arguments(4))
      expect(a.base == 10 && a.label == "d" && b.base == 10 && b.label == "x" && c.base == 4 && c.label == "d", "wrong values")
      s"${a.base}/${a.label} ${b.base}/${b.label} ${c.base}/${c.label}"
    }
    check(7, "defaults: methods, Omitted, a default that depends on an earlier clause, a using clause, a generic method") {
      val target = new Defaults(100, "t")
      def m(name: String) = d.methodsNamed(name).head
      val results = Seq(
        m("greet").invokeWith(target, Arguments()),
        m("greet").invokeWith(target, Arguments.named("times" -> 2)),
        m("greet").invokeWith(target, Arguments(Arguments.Omitted, 3)),
        m("scaled").invokeWith(target, Arguments(3)),                       // 3 + 6 + 100
        m("scaled").invokeWith(target, Arguments(3).and("c", 1)),            // 3 + 6 + 1
        m("scaled").invokeWith(target, Arguments(3, 10)),                    // 3 + 10 + 100
        m("contextual").invokeWith(target, Arguments(5)),                    // 5 * 3
        m("pick").invokeWith(target, Arguments(List("a", "b"))),
        m("pick").invokeWith(target, Arguments(List("a", "b"), 1)),
        m("plain").invokeWith(target, Arguments.named("x" -> 9))
      )
      expect(results == Seq("Hello t", "Hello tHello t", "Hello tHello tHello t", 109, 10, 113, 15, "a", "b", 9), results.mkString(","))
      results.mkString(",")
    }
    check(8, "defaults: each omitted argument is computed exactly once, in parameter order") {
      val counted = d.methodsNamed("counted").head
      val first   = counted.invokeWith(new Defaults(), Arguments()).asInstanceOf[Int]
      val second  = counted.invokeWith(new Defaults(), Arguments()).asInstanceOf[Int]
      expect(second == first + 1, s"$first then $second")
      "consecutive"
    }
    check(9, "defaults: an object's method and a secondary constructor") {
      val obj  = Reflection.registry.findObject("p1.Defaults").get.asInstanceOf[ObjectDescriptor[Any]]
      val made = obj.methodsNamed("make").head.invokeWith(obj.instance, Arguments.named("label" -> "m")).asInstanceOf[Defaults]
      val w    = Reflection.of[Window]
      val sq   = w.constructors.find(!_.isPrimary).get.newInstanceWith(Arguments())
      expect(made.base == 1 && made.label == "m" && sq.area == 25, s"${made.base} ${made.label} ${sq.area}")
      s"${made.base}/${made.label} ${sq.width}x${sq.height}"
    }
    check(10, "defaults: errors: missing value, unknown name, given twice, too many, wrong type of a given value") {
      val target = new Defaults()
      val greet  = d.methodsNamed("greet").head
      val plain  = d.methodsNamed("plain").head
      Seq(
        fails[ArgumentCountException](plain.invokeWith(target, Arguments())),
        fails[ArgumentCountException](plain.invokeWith(target, Arguments(Arguments.Omitted))),
        fails[MemberNotFoundException](greet.invokeWith(target, Arguments.named("tims" -> 2))),
        fails[ArgumentCountException](greet.invokeWith(target, Arguments("a").and("prefix", "b"))),
        fails[ArgumentCountException](greet.invokeWith(target, Arguments("a", 1, 2))),
        fails[ArgumentTypeException](greet.invokeWith(target, Arguments.named("times" -> "two")))
      ).mkString(" | ")
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 1: array creation (7.2, 10.1)

  private def arrays(): Unit =
    check(11, "newArray: by opt-in (@arrays on Point) and for an array element type of a signature (Pair in Shelf)") {
      val points = Reflection.of[Point].newArray(3)
      val pairs  = Reflection.of[Pair[?]].newArray(2)
      points(0) = Point(1, 1)
      // Scala Native: every array of references is an ObjectArray without an element class (Platform).
      if Platform.arrayComponentTypes then
        expect(points.getClass.getComponentType eq classOf[Point], points.getClass.getName)
        expect(pairs.getClass.getComponentType eq classOf[Pair[?]], pairs.getClass.getName)
      s"${points.getClass.getSimpleName} ${points.length} ${pairs.getClass.getSimpleName} ${pairs.length}"
    }
    check(12, "newArray: an object has none; a class neither used in an array signature nor opted in has none") {
      Seq(
        fails[NotInvocableException](Reflection.registry.findObject("p1.Defaults").get.newArray(1)),
        fails[NotInvocableException](Reflection.of[Window].newArray(1))
      ).mkString(" | ")
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 2: by-name parameters (10.3)

  private def byName(): Unit =
    val lazyD = Reflection.of[Lazy]
    check(13, "by-name: parameters report isByName and the run-time class Function0") {
      val ps = lazyD.primaryConstructor.get.parameters ++ lazyD.methodsNamed("twice").head.parameters ++ lazyD.methodsNamed("unless").head.parameters
      ps.map(p => p.name + ":" + p.isByName + ":" + p.runtimeClass.getName).mkString(",")
    }
    check(14, "by-name: the callee evaluates the Function0 as often as it reads the parameter") {
      var calls  = 0
      val thunk  = new Function0[Int] { def apply(): Int = { calls += 1; 21 } }
      val target = lazyD.primaryConstructor.get.newInstance(thunk)
      val v1     = lazyD.property("value").get.get(target)
      val v2     = lazyD.property("value").get.get(target)
      val twice  = lazyD.methodsNamed("twice").head.invoke(target, thunk)
      val never  = lazyD.methodsNamed("never").head.invoke(target, thunk)
      expect(v1 == 21 && v2 == 21 && twice == 42 && never == 0 && calls == 4, s"$v1 $v2 $twice $never calls=$calls")
      s"value=$v1 twice=$twice never=$never calls=$calls"
    }
    check(15, "by-name: in a second clause, and two by-name parameters") {
      var evaluated = false
      val body      = new Function0[String] { def apply(): String = { evaluated = true; "ran" } }
      val target    = new Lazy(0)
      val skipped   = lazyD.methodsNamed("unless").head.invoke(target, true, body)
      val skippedEval = evaluated
      val ran       = lazyD.methodsNamed("unless").head.invoke(target, false, body)
      val both      = lazyD.methodsNamed("both").head.invoke(target, new Function0[Int] { def apply(): Int = 3 }, new Function0[String] { def apply(): String = "ab" })
      expect(skipped == "skipped" && !skippedEval && ran == "ran" && evaluated && both == "ababab", s"$skipped $skippedEval $ran $both")
      s"$skipped $ran $both"
    }
    check(16, "by-name: an argument that is not a Function0 is rejected before the call") {
      fails[ArgumentTypeException](lazyD.methodsNamed("twice").head.invoke(new Lazy(0), 5))
    }
    check(17, "by-name with a default: the default getter runs whenever the callee reads the parameter") {
      val before = Defaults.next()
      val result = lazyD.methodsNamed("orDefault").head.invokeWith(new Lazy(0), Arguments())
      val after  = Defaults.next()
      expect(after - before == 3 && result == (before + 1) + (before + 2), s"before=$before result=$result after=$after")
      "evaluated twice"
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 4: dynamic overload selection (10.4)

  private def overloads(): Unit =
    val o      = Reflection.of[Overloads]
    val target = new Overloads
    def selected(name: String, args: Any*): String =
      val m = o.resolveMethod(name, args)
      m.toString + " -> " + m.invoke(target, args*)
    check(18, "resolveMethod: one candidate, the most specific of several (subclasses, boxes), null for references") {
      val results = Seq(selected("pick", 1), selected("pick", "s"), selected("pick", new java.lang.StringBuilder("b")), selected("pick", 1.5), selected("pick", null))
      expect(results.map(_.split(" -> ").last) == Seq("Int", "String", "CharSequence", "Any", "String"), results.mkString(" | "))
      results.mkString(" | ")
    }
    check(19, "resolveMethod: ambiguous candidates are listed (AmbiguousOverloadException)") {
      fails[AmbiguousOverloadException](o.resolveMethod("pair", Seq("a", "b")))
    }
    check(20, "resolveMethod: no method of that name, or no overload accepts the arguments (MemberNotFoundException)") {
      Seq(
        fails[MemberNotFoundException](o.resolveMethod("nope", Seq(1))),
        fails[MemberNotFoundException](o.resolveMethod("pair", Seq(1, 2)))
      ).mkString(" | ")
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 4: every error of 7.5 that a described class can raise, with its message. MetadataAbiException and
  // RegistryConflictException need a broken class path; they are raised by RegistryAssemblySuite,
  // PrivateAccessLayoutSuite and the ABI compatibility run of milestone 5. 7.5 has no exception for an inaccessible
  // member (decision on Q-30): non-public members are described only with the author's accessor (ADR-027), so every
  // described member can be operated on. The proxy exceptions belong to phase 5.

  private def errors(): Unit =
    val o      = Reflection.of[Overloads]
    val target = new Overloads
    check(21, "UnknownTypeException: a type no module describes; the message names the modules and the plugin") {
      fails[UnknownTypeException](Reflection.of[java.util.UUID])
    }
    check(22, "ReadOnlyPropertyException: set on a val") {
      fails[ReadOnlyPropertyException](prop(o, "constant").setAny(target, 2))
    }
    check(23, "ArgumentCountException and ArgumentTypeException: count, class, null for a primitive, target") {
      val pickInt = o.method("pick", Reflection.typeOf[Int]).get
      Seq(
        fails[ArgumentCountException](pickInt.invoke(target, 1, 2)),
        fails[ArgumentTypeException](pickInt.invoke(target, "x")),
        fails[ArgumentTypeException](pickInt.invoke(target, null)),
        fails[ArgumentTypeException](pickInt.asInstanceOf[Method[Any]].invoke("not a target", 1))
      ).mkString(" | ")
    }
    check(24, "NotInvocableException carries the reason recorded at build time: inline method, abstract class") {
      Seq(
        fails[NotInvocableException](o.methodsNamed("twice").head.invoke(target, 2)),
        fails[NotInvocableException](Reflection.of[Shape].primaryConstructor.get.newInstance())
      ).mkString(" | ")
    }
    check(25, "AnnotationInstanceUnavailable: the annotation is present, its argument outside the subset") {
      val a = Reflection.of[Annotated]
      expect(a.isAnnotated[Note], "not annotated")
      a.findAnnotation[Note].get.values.toString + " " + fails[AnnotationInstanceUnavailable](a.annotation[Note])
    }
    check(26, "milestone 8: a context-function property is described but not readable; an operator; an implicit clause") {
      val c       = Reflection.of[Corners]
      val target  = new Corners
      val scaled  = prop(c, "scaled")
      expect(!scaled.isReadable && !scaled.isWritable, "scaled readable")
      val op      = c.methodsNamed(":\\").head.invoke(target, 41)
      val implied = c.methodsNamed("withImplicit").head.invoke(target, 6, 7)
      expect(op == 42 && implied == 42, s"$op $implied")
      fails[NotInvocableException](scaled.get(target)) + s" | :\\ -> $op | withImplicit -> $implied"
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 3a: modifiers, parameter lists, companions, invocability, override chains (7.2, 7.3, 7.4)

  private def structure(): Unit =
    def mods(m: Modifiers): String =
      Seq(m.isAbstract -> "abstract", m.isFinal -> "final", m.isSealed -> "sealed", m.isCase -> "case", m.isOpen -> "open", m.isValueClass -> "value")
        .collect { case (true, w) => w }.mkString("[", " ", "]")
    def mmods(m: MethodModifiers): String =
      Seq(m.isAbstract -> "abstract", m.isFinal -> "final", m.isOverride -> "override", m.isInline -> "inline", m.isExtension -> "extension", m.isInfix -> "infix")
        .collect { case (true, w) => w }.mkString("[", " ", "]")
    check(27, "class modifiers: sealed trait, open class, value class, final case class, abstract class") {
      val result = Seq(Reflection.of[Animal], Reflection.of[Dog], Reflection.of[Meter], Reflection.of[Point], Reflection.of[Shape])
        .map(d => d.name + mods(d.modifiers)).mkString(" ")
      expect(result == "Animal[abstract sealed] Dog[open] Meter[final value] Point[final case] Shape[abstract]", result)
      result
    }
    check(28, "method modifiers: override, final, infix, extension, inline, abstract") {
      val dog    = Reflection.of[Dog]
      val animal = Reflection.of[Animal]
      val dogObj = Reflection.registry.findObject("p1.Dog").get
      val result = Seq(
        "Dog.describe" + mmods(dog.methodsNamed("describe").head.modifiers),
        "Dog.bark" + mmods(dog.methodsNamed("bark").head.modifiers),
        "Animal.meets" + mmods(animal.methodsNamed("meets").head.modifiers),
        "Dog$.wag" + mmods(dogObj.methodsNamed("wag").head.modifiers),
        "Overloads.twice" + mmods(Reflection.of[Overloads].methodsNamed("twice").head.modifiers),
        "Shape.scale" + mmods(Reflection.of[Shape].methodsNamed("scale").head.modifiers)
      ).mkString(" ")
      expect(result == "Dog.describe[override] Dog.bark[final] Animal.meets[infix] Dog$.wag[extension] Overloads.twice[inline] Shape.scale[abstract]", result)
      result
    }
    check(29, "parameter lists keep the structure; the call takes the flattened arguments; an extension method's receiver is the first parameter") {
      val dog   = Reflection.of[Dog]
      val bark  = dog.methodsNamed("bark").head
      val lists = bark.parameterLists.map(l => l.kind.toString + l.parameters.map(_.name).mkString("(", ",", ")")).mkString
      val rex   = new Dog("rex")
      val woof  = bark.invoke(rex, 2, true)
      val dogObj = Reflection.registry.findObject("p1.Dog").get.asInstanceOf[ObjectDescriptor[Any]]
      val wag   = dogObj.methodsNamed("wag").head.invoke(dogObj.instance, rex)
      expect(lists == "Regular(times)Using(loud)" && woof == "WOOFWOOF" && wag == "rex wags", s"$lists $woof $wag")
      s"$lists -> $woof; wag(rex) -> $wag"
    }
    check(30, "companion links: class to object and back; a class without described companion has none") {
      val dog    = Reflection.of[Dog]
      val dogObj = Reflection.registry.findObject("p1.Dog").get
      expect(dog.companion.contains(dogObj) && dogObj.companionClass.contains(dog) && Reflection.of[Window].companion.isEmpty, "links")
      s"${dog.companion.map(_.id.value)} ${dogObj.companionClass.map(_.id.value)} ${Reflection.of[Window].companion}"
    }
    check(31, "invocability and override chain: abstract class constructor, invocable method, overridden member of a described ancestor") {
      val shapeK  = Reflection.of[Shape].primaryConstructor.get.invocability
      val dogK    = Reflection.of[Dog].primaryConstructor.get.invocability
      val over    = Reflection.of[Dog].methodsNamed("describe").head.overridden.map(_.toString)
      val generic = Reflection.of[Defaults].methodsNamed("pick").head.typeParameters.map(tp => tp.name + "<:" + tp.upperBound.show)
      expect(shapeK == Invocability.NotInvocable("abstract class") && dogK == Invocability.Invocable && over == Seq("p1.Animal.describe(prefix: String)"), s"$shapeK $dogK $over")
      s"$shapeK $dogK overridden=$over typeParameters(pick)=$generic"
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 3b: inherited members (7.4, ADR-012)

  private def inheritance(): Unit =
    def origin(m: Member): String = if m.isInherited then "<" + m.declaringClass.name else ""
    check(32, "inherited members of a described base class, with types as seen from the subclass; overridden ones left out") {
      val box   = Reflection.of[IntBox]
      val props = box.properties.map(p => p.name + ":" + p.tpe.show + origin(p)).mkString(" ")
      val meths = box.methods.map(m => m.name + m.parameters.map(_.tpe.show).mkString("(", ",", ")") + ":" + m.returnType.show + origin(m)).mkString(" ")
      val ib    = new IntBox(3)
      val put   = box.methodsNamed("put").head.invoke(ib, 4).asInstanceOf[Box[Int]].show
      val value = prop(box, "value").get(ib)
      expect(
        props == "show:String doubled:Int stamp:String<IntBox revision:Int<IntBox value:Int<Box" &&
          meths == "stamped(String):String<IntBox tagged(tagged()#0):String<IntBox put(Int):Box[Int]<Box" && put == "Box(4)" && value == 3,
        s"$props | $meths | $put | $value"
      )
      s"$props | $meths | put(4) -> $put, value -> $value"
    }
    check(33, "members of an ancestor without descriptor are flattened into the first described subclass: declared view, writable var") {
      val box      = Reflection.of[IntBox]
      val declared = box.declared.properties.map(_.name) ++ box.declared.methods.map(_.name)
      val ib       = new IntBox(5)
      val revision = prop(box, "revision")
      revision.set(ib, 7)
      val stamped = box.methodsNamed("stamped").head.invoke(ib, "rev ")
      val wrong   = fails[ArgumentTypeException](box.methodsNamed("put").head.asInstanceOf[Method[Any]].invoke(new Box(1), 2))
      expect(declared == Seq("show", "doubled", "stamp", "revision", "stamped", "tagged") && ib.revision == 7 && stamped == "rev v1", s"$declared ${ib.revision} $stamped")
      s"declared=${declared.mkString(",")} revision=${revision.get(ib)} stamped -> $stamped; put on a Box: $wrong"
    }
    check(34, "a library trait flattened: Ordered's comparisons on Version, its compare overridden") {
      val version = Reflection.of[Version]
      val names   = version.methods.map(m => m.name + origin(m)).mkString(" ")
      val less    = version.resolveMethod("<", Seq(new Version(2))).invoke(new Version(1), new Version(2))
      val cmp     = version.methodsNamed("compareTo").head.invoke(new Version(3), new Version(2))
      expect(names == "compare <<Version ><Version <=<Version >=<Version compareTo<Version" && less == true && cmp == 1, s"$names $less $cmp")
      s"$names; 1 < 2 -> $less; compareTo(3, 2) -> $cmp"
    }
    check(35, "a described ancestor's member reached through the subclass: declaringClass, invocation, resolveMethod") {
      val dog   = Reflection.of[Dog]
      val meets = dog.methodsNamed("meets").head
      val rex   = new Dog("rex")
      val r     = meets.invoke(rex, new Dog("fido"))
      val res   = dog.resolveMethod("meets", Seq(rex)) eq meets
      val same  = dog.methods eq dog.methods
      expect(meets.isInherited && meets.declaringClass == Reflection.of[Animal] && r == "rex meets fido" && res && same, s"$meets $r $res $same")
      s"$meets -> $r; resolveMethod finds it: $res; cached: $same"
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 3c: classes nested in objects (7.4)

  private def nestedClasses(): Unit =
    check(36, "a case class nested in an object: names, enclosing, construction, properties, update, lookup by instance") {
      val entry   = Reflection.of[Catalog.Entry]
      val catalog = Reflection.registry.findObject("p1.Catalog").get
      val e       = entry.primaryConstructor.get.newInstance("a", 1)
      val names   = s"${entry.id.value} ${entry.name} ${entry.fullName} ${entry.binaryName}"
      val updated = prop(entry, "value").updatedAny(e, 2)
      val found   = Reflection.ofInstance(Catalog.Entry("b", 3).asInstanceOf[AnyRef]).map(_.fullName)
      expect(
        names == "p1/Catalog.Entry# Entry p1.Catalog.Entry p1.Catalog$Entry" && entry.enclosing.contains(catalog) &&
          prop(entry, "describe").get(e) == "a=1" && updated == Catalog.Entry("a", 2) && found.contains("p1.Catalog.Entry") &&
          Reflection.registry.find("p1.Catalog.Entry").contains(entry),
        s"$names ${entry.enclosing} $updated $found"
      )
      s"$names enclosing=${entry.enclosing.map(_.fullName)} describe -> ${prop(entry, "describe").get(e)}; updated(value = 2) -> $updated; ofInstance -> $found"
    }
    check(37, "objects nested in objects, a class nested two objects deep; an inner class of a class is not described") {
      val catalog = Reflection.registry.findObject("p1.Catalog").get
      val nested  = catalog.nested.map(d => d.name + ":" + d.kind).mkString(" ")
      val limits  = Reflection.registry.findObject("p1.Catalog.Limits").get.asInstanceOf[ObjectDescriptor[Any]]
      val size    = prop(limits, "size").get(limits.instance)
      val deep    = Reflection.registry.find("p1.Catalog.Limits.Deep").get
      val level   = prop(deep, "level").get(deep.primaryConstructor.get.newInstance(3))
      val holder  = Reflection.registry.find("p1.Catalog.Holder").get
      val inner   = Reflection.registry.find("p1.Catalog.Holder.Inner")
      val props   = catalog.properties.map(_.name)
      expect(
        nested == "Entry:Class Holder:Class Limits:Object Visitor:Trait" && size == 16 && level == 3 && deep.enclosing.contains(limits) &&
          holder.nested.isEmpty && inner.isEmpty && props.isEmpty && Reflection.of[Dog].enclosing.isEmpty,
        s"$nested $size $level ${deep.enclosing} ${holder.nested} $inner $props"
      )
      s"Catalog.nested=$nested; Limits.size -> $size; Deep(3).level -> $level (enclosing ${deep.enclosing.map(_.fullName)}); Holder.Inner described: ${inner.isDefined}; Catalog properties: $props"
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 3d: enum cases (7.4)

  private def enumCases(): Unit =
    check(38, "enum cases in declaration order: singleton values through generated code, ordinals as Scala's, valueOf") {
      val signal = Reflection.of[Signal].asInstanceOf[EnumDescriptor[Signal]]
      val cases  = signal.cases.map(c => c.name + ":" + c.ordinal + c.caseClass.fold("")(k => "(" + k.kind + ")")).mkString(" ")
      val scala  = Seq(Signal.Red.ordinal, Signal.Amber.ordinal, Signal.Custom(1, 2, 3).ordinal, Signal.Green.ordinal, Signal.Blink().ordinal)
      val values = signal.cases.flatMap(_.value)
      val found  = Seq("Green", "Custom", "Nope").map(n => n + "->" + signal.valueOf(n))
      val byInstance = Reflection.ofInstance(Signal.Red).map(_.fullName)
      expect(
        cases == "Red:0 Amber:1 Custom:2(EnumCase) Green:3 Blink:4(EnumCase)" && scala == Seq(0, 1, 2, 3, 4) &&
          values == Seq(Signal.Red, Signal.Amber, Signal.Green) && signal.valueOf("Green").contains(Signal.Green) &&
          signal.valueOf("Custom").isEmpty && signal.valueOf("Nope").isEmpty && signal.kind == ClassKind.Enum &&
          byInstance.contains("p1.Signal"),
        s"$cases $scala $values $found"
      )
      s"$cases; Scala ordinals $scala; values $values; valueOf: ${found.mkString(", ")}; ofInstance(Red) -> $byInstance"
    }
    check(39, "a case with parameters is a class nested in the companion: construction, defaults, update; singleton cases with arguments") {
      val signal = Reflection.of[Signal].asInstanceOf[EnumDescriptor[Signal]]
      val custom = signal.cases(2).caseClass.get.asInstanceOf[ClassDescriptor[Any]]
      val blink  = signal.cases(4).caseClass.get.asInstanceOf[ClassDescriptor[Any]]
      val made   = custom.primaryConstructor.get.newInstance(1, 2, 3)
      val twice  = blink.primaryConstructor.get.newInstanceWith(Arguments())
      val bumped = prop(custom, "g").updatedAny(made, 9)
      val planet = Reflection.of[Planet].asInstanceOf[EnumDescriptor[Planet]]
      val earth  = planet.valueOf("Earth").get
      val mass   = prop(planet, "mass").get(earth)
      val heavy  = planet.methodsNamed("heavier").head.invoke(earth, planet.valueOf("Mercury").get)
      val names  = s"${custom.id.value} ${custom.fullName} ${custom.binaryName} enclosing=${custom.enclosing}"
      expect(
        made == Signal.Custom(1, 2, 3) && twice == Signal.Blink(2) && bumped == Signal.Custom(1, 9, 3) &&
          names == "p1/Signal.Custom# p1.Signal.Custom p1.Signal$Custom enclosing=None" && custom.isSubclassOf(signal) &&
          planet.cases.map(_.name) == Seq("Mercury", "Earth") && mass == 5.97 && heavy == true,
        s"$made $twice $bumped $names $mass $heavy"
      )
      s"$names; new(1, 2, 3) -> $made; Blink() with defaults -> $twice; updated(g = 9) -> $bumped; Planet.Earth.mass -> $mass; heavier(Mercury) -> $heavy"
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Milestone 3e: the remaining categories of 7.4 and phase-1 rows of 6.10, and the errors that depend on milestone 3

  private def categories(): Unit =
    check(40, "properties of every kind: constructor val and var, val, var, lazy val, def, def with a name_= setter") {
      val props  = Reflection.of[Props]
      val target = new Props(1, 2)
      val kinds  = props.properties.map(p => p.name + ":" + p.kind + (if p.isWritable then "/w" else "")).mkString(" ")
      prop(props, "mutable").set(target, 5)
      prop(props, "counter").set(target, 7)
      prop(props, "paired").set(target, 9)
      val before = Props.initialised
      val once   = Seq(prop(props, "once").get(target), prop(props, "once").get(target))
      val values = Seq("fixed", "mutable", "stored", "counter", "derived", "paired").map(n => n + "=" + prop(props, n).get(target)).mkString(" ")
      expect(
        kinds == "fixed:Val mutable:Var/w stored:Val counter:Var/w once:LazyVal derived:Def paired:Def/w" &&
          values == "fixed=1 mutable=5 stored=s counter=7 derived=6 paired=9" && once == Seq(42, 42) && Props.initialised == before + 1,
        s"$kinds | $values | $once ${Props.initialised - before}"
      )
      s"$kinds | after set: $values | lazy val read twice: $once, initialised ${Props.initialised - before} time(s)"
    }
    check(41, "type parameters with variance and bounds, base types with arguments, a generic method at its upper bound") {
      def tps(d: ClassDescriptor[?]) = d.typeParameters.map(tp => s"${tp.variance} ${tp.name} <: ${tp.upperBound.show}").mkString(",")
      val names  = Reflection.of[Names]
      val source = Reflection.of[Source[?]]
      val base   = names.baseType(source).map(_.show)
      val args   = names.typeArgumentsOf[Store[?]].map(_.map(_.show))
      val first  = names.property("first").map(p => p.name + ": " + p.tpe.show + " from " + p.declaringClass.name)
      val n      = new Names
      val longest = names.methodsNamed("longest").head
      val result = longest.invoke(n, List("a", "abc", "ab"))
      val bound  = longest.typeParameters.map(tp => tp.name + " <: " + tp.upperBound.show)
      names.methodsNamed("put").head.invoke(n, "x")
      expect(
        tps(source) == "Covariant A <: Any" && tps(Reflection.of[Sink[?]]) == "Contravariant A <: Any" &&
          tps(Reflection.of[Store[?]]) == "Invariant A <: CharSequence" && base.contains("Source[String]") &&
          args.contains(Seq("String")) && first.contains("first: String from Store") && result == 3 && n.last == "x" &&
          names.isSubclassOf(source) && names.baseType(Reflection.of[Props]).isEmpty,
        s"${tps(source)} $base $args $first $result"
      )
      s"Source[${tps(source)}] Sink[${tps(Reflection.of[Sink[?]])}] Store[${tps(Reflection.of[Store[?]])}]; Names.baseType(Source) = $base; " +
        s"typeArgumentsOf[Store] = $args; $first; longest$bound(List(a, abc, ab)) -> $result"
    }
    check(42, "type aliases dealiased; the top-level wrapper described (phase 6); not described: local and anonymous classes, non-public members") {
      val person  = Reflection.of[Person]
      val types   = person.properties.map(p => p.name + ": " + p.tpe.show).mkString(", ")
      val all     = Reflection.registry.classes.map(_.binaryName)
      val wrapper = all.filter(_.contains("$package")).mkString(",")
      val helper  = Reflection.registry.findObject("p1.Categories$package").map(_.asInstanceOf[ObjectDescriptor[Any]])
        .flatMap(w => w.property("helper").map(_.get(w.instance))).mkString
      val local   = all.filter(n => n.contains("Local") || n.contains("$anon"))
      val guarded = Reflection.of[Guarded]
      val members = (guarded.properties.map(_.name) ++ guarded.methods.map(_.name)).mkString(",")
      expect(types == "name: String, scores: Map[String, List[Int]]" && wrapper == "p1.Categories$package$" && helper == "1" && local.isEmpty && members == "visible",
        s"$types $wrapper $helper $local $members")
      s"Person: $types; wrappers described: $wrapper, helper $helper; local or anonymous classes described: ${local.size}; Guarded members: $members"
    }
    check(43, "errors that depend on milestone 3: inner class, newArray of a nested class, read-only inherited val, generic flattened member, enum constructor") {
      val box = Reflection.of[IntBox]
      Seq(
        fails[UnknownTypeException](Reflection.of[Catalog.Holder#Inner]),
        fails[NotInvocableException](Reflection.of[Catalog.Entry].newArray(1)),
        fails[ReadOnlyPropertyException](prop(box, "value").setAny(new IntBox(1), 2)),
        fails[NotInvocableException](box.methodsNamed("tagged").head.invoke(new IntBox(1), "t")),
        fails[NotInvocableException](Reflection.of[Signal].primaryConstructor.get.newInstance()),
        fails[MemberNotFoundException](box.resolveMethod("nope", Seq.empty))
      ).mkString(" | ")
    }
    check(44, "repeated parameters take one Seq; a value class as parameter, result and property type") {
      val m      = Reflection.of[Measures]
      val target = new Measures
      val total  = m.methodsNamed("total").head
      val sum    = total.invoke(target, Seq(1, 2, 3))
      val joined = m.methodsNamed("joined").head.invoke(target, "-", Seq("a", "b"))
      val longer = m.methodsNamed("longer").head
      val won    = longer.invoke(target, new Meter(1.0), new Meter(2.5)).asInstanceOf[Meter].value
      val unit   = prop(m, "unit").get(target).asInstanceOf[Meter].value
      val shapes = s"xs: ${total.parameters.head.tpe.show} repeated=${total.parameters.head.isRepeated} class ${total.parameters.head.runtimeClass.getName}; " +
        s"a: ${longer.parameters.head.tpe.show} class ${longer.parameters.head.runtimeClass.getName}"
      val wrong  = fails[ArgumentTypeException](longer.invoke(target, 1.0, new Meter(2.0)))
      expect(sum == 6 && joined == "a-b" && won == 2.5 && unit == 1.0 && total.parameters.head.isRepeated, s"$sum $joined $won $unit")
      s"$shapes; total(Seq(1, 2, 3)) -> $sum; joined(-, Seq(a, b)) -> $joined; longer -> Meter($won); unit -> Meter($unit); a Double for a Meter: $wrong"
    }
    check(45, "final corpus run: a member of an inaccessible class type, a singleton of one, an ambiguous flattened overload") {
      val exposes = Reflection.of[Exposes]
      val leaked  = prop(exposes, "leaked")
      val token   = prop(Reflection.of[Singletons], "token")
      val probe   = Reflection.of[Probe]
      val kinds   = probe.methodsNamed("exists").map(m => m.parameters.map(_.tpe.show).mkString("(", ",", ")") + (if m.isInherited then "<flattened" else "") + " " + m.invocability)
      val plain   = prop(exposes, "plain").get(new Exposes)
      val value   = token.get(new Singletons)
      expect(!leaked.isReadable && plain == 1 && token.runtimeClass == classOf[Object] && value.toString == "secret" && kinds.size == 2, s"$kinds")
      s"leaked: ${fails[NotInvocableException](leaked.get(new Exposes))}; token class ${token.runtimeClass.getName} -> $value; Probe.exists: ${kinds.mkString("; ")}"
    }
    check(46, "final corpus run: an override in an intermediate ancestor without descriptor hides the overridden member") {
      val layered = Reflection.of[Layered]
      val members = (layered.properties.map(p => p.name + "@" + p.id.value) ++ layered.methods.map(m => m.name + "@" + m.id.value)).mkString(" ")
      val target  = new Layered
      val level   = prop(layered, "level").get(target)
      val shifted = layered.methodsNamed("shift").head.invoke(target, 1)
      expect(members == "level@p1/Layer1#level(). bottom@p1/Layer0#bottom(). shift@p1/Layer1#shift()." && level == 1 && shifted == 2, members)
      s"$members; level -> $level; shift(1) -> $shifted"
    }

  // ---------------------------------------------------------------------------------------------------------------
  // Phase 1b (docs/phase1/phase1b.md): fields, constructor parameters, typed properties, sealed children, trait
  // descriptors (7.2, 7.3). Fixture: p1/Storage.scala, p1/Statics.scala and the classes of milestones 1 to 3.

  private def field(f: Field[?, ?]): String =
    f.name + (if f.isMutable then " var" else "") + (if f.isLazy then " lazy" else "") + (if f.isStatic then " static" else "") +
      (if f.visibility != Visibility.Public then " " + f.visibility.toString.toLowerCase else "") + ": " + f.tpe.show +
      (if f.isInherited then " from " + f.declaringClass.name else "") + f.declaredAnnotations.map(" " + _).mkString

  private def phase1b(): Unit =
    check(47, "fields: storage of every kind with mutability, laziness and the field's own annotations; none for defs, plain parameters, abstract and inline vals") {
      val stored  = Reflection.of[Stored]
      val fields  = stored.fields.map(field).mkString("; ")
      val code    = stored.fields.find(_.name == "code").get
      val id      = stored.fields.find(_.name == "id").get
      val shaped  = Reflection.of[Shaped].fields.map(field).mkString("; ")
      // The Scala.js build of the fixture leaves p1.Counters out (Statics.scala; docs/platforms/scalajs-core.md, milestone 3).
      val counter = Reflection.registry.findObject("p1.Counters").fold("not described")(_.fields.map(field).mkString("; "))
      val counted = if Platform.staticFields then "instances static: Int @static(); created: Long" else "not described"
      expect(
        stored.fields.map(_.name) == Seq("id", "code", "title", "count", "cached") && id.declaredAnnotations.isEmpty &&
          prop(stored, "id").declaredAnnotations.size == 1 && code.annotations.size == 1 && (code.annotations eq code.declaredAnnotations) &&
          // `@static` is a Scala annotation written on the field: the model reports it, as every annotation the user writes.
          (stored.fields eq stored.fields) && shaped == "label: String" && counter == counted,
        fields + " / " + shaped + " / " + counter
      )
      s"Stored: $fields; Shaped: $shaped; Counters: $counter"
    }
    check(48, "fields: flattened and inherited with types as seen from the class; an overriding val keeps both fields; private fields are not inherited") {
      def all(d: ClassDescriptor[?]) = d.fields.map(field).mkString(", ")
      val box     = Reflection.of[IntBox]
      val raised  = Reflection.of[Raised]
      val result = Seq(
        "IntBox: " + all(box) + " (declared: " + box.declared.fields.map(_.name).mkString(",") + ")",
        "Square: " + all(Reflection.of[Square]),
        "Raised: " + raised.fields.map(f => f.name + "@" + f.id.value).mkString(", "),
        "Account: " + all(Reflection.of[Account]),
        "Savings: " + all(Reflection.of[Savings])
      ).mkString("; ")
      expect(
        box.fields.map(_.name) == Seq("revision", "value") && box.fields(1).tpe.show == "Int" && box.declared.fields.map(_.name) == Seq("revision") &&
          raised.fields.map(_.id.value) == Seq("p1/Raised#level.", "p1/Plain#level.") &&
          Reflection.of[Savings].fields.map(_.name) == Seq("owner") && Reflection.of[Account].fields.map(_.visibility) == Seq(Visibility.Private, Visibility.Public),
        result
      )
      result
    }
    check(49, "constructorParameter: constructor vals and vars of every clause; none for body vals and private constructors; an inherited property's is its base class's") {
      def param(d: ClassDescriptor[?], name: String): String =
        prop(d, name).constructorParameter.fold(name + "=none")(p => name + "=" + p.name + "#" + p.index)
      val point = Reflection.of[Point]
      val box   = Reflection.of[IntBox]
      val same  = point.property("x").get.constructorParameter.exists(_ eq point.primaryConstructor.get.parameters.head)
      val base  = box.property("value").get.constructorParameter.exists(_ eq Reflection.of[Box[?]].primaryConstructor.get.parameters.head)
      val result = Seq(
        param(point, "x"), param(point, "label"), param(Reflection.of[Tagged], "tag"), param(Reflection.of[Sealed], "code"),
        param(Reflection.of[Stored], "code"), param(Reflection.of[Stored], "title"), param(box, "value"), param(Reflection.of[Planet], "mass"),
        param(Reflection.of[Account], "balance")
      ).mkString(" ")
      expect(
        same && base && result == "x=x#0 label=label#2 tag=tag#1 code=none code=code#1 title=none value=value#0 mass=mass#0 balance=balance#0",
        result + " same=" + same + " base=" + base
      )
      result
    }
    check(50, "typed: the value type is checked against the property's type as seen from the descriptor; the result is the same member") {
      val point = Reflection.of[Point]
      val x     = point.property("x").get
      val typed = x.typed[Int]
      val sum   = typed.map(_.get(Point(3, 4)) + 1)
      val boxed = Reflection.of[IntBox].property("value").get
      val result = Seq(
        "x as Int: " + typed.isDefined, "x as String: " + x.typed[String].isDefined, "x as Any: " + x.typed[Any].isDefined,
        "IntBox.value as Int: " + boxed.typed[Int].isDefined, "Box.value as Int: " + Reflection.of[Box[?]].property("value").get.typed[Int].isDefined,
        "Person.scores as Map[String, List[Int]]: " + Reflection.of[Person].property("scores").get.typed[Map[String, List[Int]]].isDefined,
        "get through the typed property: " + sum
      ).mkString("; ")
      expect(typed.exists(_ eq x) && sum.contains(4) && x.typed[String].isEmpty && x.typed[Any].isEmpty && boxed.typed[Int].exists(_ eq boxed), result)
      result
    }
    check(51, "sealedChildren in declaration order, objects included, undescribed children left out; TraitDescriptor for every trait") {
      def children(d: ClassDescriptor[?]) = d.sealedChildren.map(_.id.value).mkString("[", ", ", "]")
      val expr   = Reflection.of[Expr]
      val traits = Reflection.registry.classes.collect { case t: TraitDescriptor[?] => t.name }.sorted
      val kinds  = Reflection.registry.classes.filter(_.kind == ClassKind.Trait).map(_.name).sorted
      val result = Seq(
        "Expr " + children(expr), "Animal " + children(Reflection.of[Animal]), "Signal " + children(Reflection.of[Signal]),
        "Point " + children(Reflection.of[Point]), "traits " + traits.mkString(",")
      ).mkString("; ")
      expect(
        expr.sealedChildren.map(_.name) == Seq("Num", "Add", "Zero") && expr.sealedChildren(2).isInstanceOf[ObjectDescriptor[?]] &&
          (expr.sealedChildren.head eq Reflection.of[Num]) && Reflection.of[Point].sealedChildren.isEmpty && traits == kinds &&
          expr.isInstanceOf[TraitDescriptor[?]] && !Reflection.of[Dog].isInstanceOf[TraitDescriptor[?]],
        result
      )
      result
    }

  // ---------------------------------------------------------------------------------------------------------------
  // 1.0.1, RR-V4 (docs/guide/user-guide.md, section 3, "The order of properties"): the order of `properties` and
  // `declared.properties` that the guide promises. Fixture: p1/Order.scala. Each line names a class, its properties in
  // order and, after `|`, its declared ones; `<C` marks a property inherited from the described class C, `<=` one
  // flattened into the class from an ancestor without descriptor.

  private def propertyOrder(): Unit =
    def order(d: ClassDescriptor[?]): String =
      val all = d.properties.map(p => p.name + (if !p.isInherited then "" else if p.declaringClass eq d then "<=" else "<" + p.declaringClass.name))
      d.name + ": " + all.mkString(" ") + " | " + d.declared.properties.map(_.name).mkString(" ")
    check(52, "order of properties: constructor vals and vars of every clause, then the body in declaration order, private members in their place, objects") {
      val body = Reflection.of[OrderedBody]
      val kinds = body.properties.map(p => p.name + ":" + p.kind + (if p.isWritable then "/w" else "")).mkString(" ")
      val priv  = Reflection.of[OrderedPrivate].properties.map(p => p.name + (if p.visibility == Visibility.Private then "/private" else "")).mkString(" ")
      val lines = Seq(order(Reflection.of[OrderedCase]), order(body), order(Reflection.of[OrderedPrivate]), order(Reflection.of[OrderedSettings.type]))
      expect(
        lines == Seq(
          "OrderedCase: zulu alpha mike yankee bravo | zulu alpha mike yankee bravo",
          "OrderedBody: zulu alpha mike yankee bravo xray charlie whiskey echo | zulu alpha mike yankee bravo xray charlie whiskey echo",
          "OrderedPrivate: zulu alpha mike bravo yankee | zulu alpha mike bravo yankee",
          "OrderedSettings: zulu alpha mike | zulu alpha mike"
        ) && kinds == "zulu:Val alpha:Var/w mike:Val yankee:Def bravo:Val xray:Var/w charlie:LazyVal whiskey:Def/w echo:Val" &&
          priv == "zulu/private alpha mike bravo/private yankee",
        lines.mkString("; ") + " / " + kinds + " / " + priv
      )
      lines.mkString("; ") + "; kinds " + kinds + "; visibility " + priv
    }
    check(53, "order of properties: own, then flattened from ancestors without descriptor, then described base classes in linearisation order, each once") {
      val lines = Seq(
        order(Reflection.of[OrderedArticle]),
        order(Reflection.of[OrderedFeatured]),
        order(Reflection.of[OrderedPerson]),
        order(Reflection.of[OrderedPost]),
        order(Reflection.of[OrderedDiamond]),
        order(Reflection.of[OrderedRecord])
      )
      val ids = Reflection.of[OrderedFeatured].properties.map(_.id.value).mkString(" ")
      expect(
        lines == Seq(
          "OrderedArticle: title body label id<OrderedEntity createdBy<OrderedEntity | title body label",
          "OrderedFeatured: rank title<OrderedArticle body<OrderedArticle label<OrderedArticle id<OrderedEntity createdBy<OrderedEntity | rank",
          "OrderedPerson: name email created<OrderedTimestamped age<OrderedTimestamped nickname<OrderedNamed | name email",
          "OrderedPost: title body label created<OrderedTimestamped age<OrderedTimestamped id<OrderedEntity createdBy<OrderedEntity | title body label",
          "OrderedDiamond: own right<OrderedRight left<OrderedLeft base<OrderedBase | own",
          "OrderedRecord: payload auditor<= revisionNo<= created<OrderedTimestamped age<OrderedTimestamped | payload auditor revisionNo"
        ),
        lines.mkString("; ") + " / " + ids
      )
      lines.mkString("; ") + "; OrderedFeatured ids " + ids
    }

  // ---------------------------------------------------------------------------------------------------------------

  private def prop(c: ClassDescriptor[?], name: String): Property[Any, Any] =
    c.property(name).getOrElse(throw new AssertionError("no property " + name)).asInstanceOf[Property[Any, Any]]

  /** Runs `body`, which must throw `E`; returns the exception's simple class name and message. */
  private def fails[E <: Throwable](body: => Any)(using ct: scala.reflect.ClassTag[E]): String =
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

  private def expect(condition: Boolean, message: => String): Unit =
    if !condition then throw new AssertionError(message)
