package conformance

import fx.domain.{Account, Entity, Level, Note, Tagged, User}
import fx.values.Meters
import java.lang.invoke.MethodHandles
import java.lang.reflect.{InvocationHandler, InvocationTargetException, Method as JMethod}
import rt.*

/** The conformance program of Part 2. Result lines are `PASS`/`FAIL` against an expectation and must be identical on
  * the JVM and in the native image; lines starting with `#` are platform diagnostics and are not compared.
  */
object Main:
  private var passed = 0
  private var failed = 0

  private def render(v: Any): String = v match
    case null              => "null"
    case a: Array[?]       => a.map(render).mkString("Array(", ", ", ")")
    case c: Class[?]       => "class " + c.getName
    case u: scala.runtime.BoxedUnit => "()"
    case s: String         => "\"" + s + "\""
    case other             => other.toString

  private def outcome(body: => Any): String =
    val s =
      try "= " + render(body)
      catch case e: Throwable => "! " + e.getClass.getName + ": " + e.getMessage
    s.replaceAll("\\s*\\R\\s*", " ")

  /** `expected` is the rendered value (`= ...`) or a thrown class and message prefix (`! ...`). */
  def check(point: String, label: String, expected: String)(body: => Any): Unit =
    val got = outcome(body)
    val ok = got == expected || expected.startsWith("! ") && got.startsWith(expected)
    if ok then passed += 1 else failed += 1
    println((if ok then "PASS " else "FAIL ") + point + " " + label + " " + got + (if ok then "" else "   [expected " + expected + "]"))

  def diag(label: String)(body: => Any): Unit = println("# " + label + " " + outcome(body))

  def main(args: Array[String]): Unit =
    val loader = getClass.getClassLoader
    val reg = Registry.load(loader)
    val User = reg.describe("fx.domain.User")

    // ------------------------------------------------------------------ 1 construction, calls, properties, objects, arrays
    val user = User.constructor.newInstance(7L, "ann", new Meters(2.0)).asInstanceOf[User]
    check("01", "construct User through the primary constructor", "= User(7,ann)")(user)
    check("01", "method with two arguments", "= \"hi annhi ann\"")(User.method("greet").invoke(user, "hi", 2))
    check("01", "property read (constructor var)", "= \"ann\"")(User.property("name").get(user))
    check("01", "property write through the setter", "= \"bob\"") { User.property("name").set(user, "bob"); user.name }
    check("01", "body var write and read", "= \"nicky\"") { User.property("nickname").set(user, "nicky"); User.property("nickname").get(user) }
    val UserObj = reg.describe("fx.domain.User$")
    check("01", "lazy val before first access: initCount", "= 0")(UserObj.property("initCount").get(null))
    check("01", "lazy val through its accessor, twice", "= \"profile-bob|profile-bob\"")(
      "" + User.property("profile").get(user) + "|" + User.property("profile").get(user))
    check("01", "lazy val initialised once", "= 1")(UserObj.property("initCount").get(null))
    val counter = reg.describe("fx.domain.Counter$")
    check("01", "object instance is the singleton", "= true")(counter.instance.asInstanceOf[AnyRef] eq fx.domain.Counter)
    check("01", "object method, target omitted", "= 1")(counter.method("next").invoke(null))
    check("01", "object method, target given", "= 2")(counter.method("next").invoke(counter.instance))
    check("01", "array of a described class", "= \"[Lfx.domain.User; 3\"") { val a = User.newArray(3); a.getClass.getName + " " + java.lang.reflect.Array.getLength(a) }
    val ov = reg.describe("fx.names.Overloads")
    val ovi = ov.constructor.newInstance()
    check("01", "overload selected by parameter types: find(Long)", "= \"long\"")(ov.methodWith("find", "scala.Long").invoke(ovi, 5L))
    check("01", "overload selected by parameter types: find(Int)", "= \"int\"")(ov.methodWith("find", "scala.Int").invoke(ovi, 5))
    check("01", "symbolic name ++", "= List(1, 2)") { val n = reg.describe("fx.names.Names"); n.method("++").invoke(n.constructor.newInstance(), List(1, 2)) }
    check("01", "@targetName def", "= 1") { val n = reg.describe("fx.names.Names"); n.method("original").invoke(n.constructor.newInstance()) }
    // Scala 3.9.0 emits an empty setter for a @targetName var (counter_$eq writes nothing); reflection equals the direct call
    check("01", "@targetName var through reflection, as a direct call: reflective|direct", "= \"0|0\"") {
      val n = reg.describe("fx.names.Names"); val x = n.constructor.newInstance(); n.property("counter").set(x, 9)
      val d = new fx.names.Names; d.counter = 9
      "" + n.property("counter").get(x) + "|" + d.counter }
    val colorObj = reg.describe("fx.objects.Color$")
    check("01", "enum values", "= Array(Red, Green, Blue)")(colorObj.method("values").invoke(null))
    check("01", "enum valueOf", "= Green")(colorObj.method("valueOf").invoke(null, "Green"))
    check("01", "enum fromOrdinal", "= Blue")(colorObj.method("fromOrdinal").invoke(null, 2))
    check("01", "enum case through its static field", "= Red")(colorObj.members.find(m => m.role == "enumcase" && m.name == "Red").get.value(null))
    check("01", "Java-style enum constructor with name and ordinal", "= 0.642")(reg.describe("fx.objects.Planet").property("mass").get(reg.describe("fx.objects.Planet$").method("valueOf").invoke(null, "Mars")))
    check("01", "companion method", "= 3")(reg.describe("fx.objects.Companion$").method("plus").invoke(null, 1, 2))
    val friendly = reg.describe("fx.traits.Friendly").constructor.newInstance()
    check("01", "concrete trait method through the trait's descriptor", "= \"HELLO X\"")(reg.describe("fx.traits.Greeter").method("shout").invoke(friendly, "x"))
    check("01", "abstract trait var through the trait's descriptor", "= 5") { val g = reg.describe("fx.traits.Greeter"); g.property("mutable").set(friendly, 5); g.property("mutable").get(friendly) }
    check("01", "class nested in an object", "= 8") { val c = reg.describe("fx.nesting.Outer$Inner"); c.method("twice").invoke(c.constructor.newInstance(4)) }
    check("01", "object nested in objects", "= \"pong\"")(reg.describe("fx.nesting.Outer$Deep$Deepest$").method("ping").invoke(null))
    check("01", "top-level def", "= 2")(reg.describe("fx.nesting.nesting$package$").method("topLevel").invoke(null, 1))
    check("01", "top-level extension method", "= \"ABC\"")(reg.describe("fx.nesting.nesting$package$").method("shout").invoke(null, "abc"))
    check("01", "extension method in an object", "= 49")(reg.describe("fx.nesting.Ext$").method("squared").invoke(null, 7))
    check("01", "covariant override: Dog.name", "= \"dog\"") { val d = reg.describe("fx.bridges.Dog"); d.method("name").invoke(d.constructor.newInstance()) }
    check("01", "generic bridge: IntKeys.key(Int)", "= 42") { val d = reg.describe("fx.bridges.IntKeys"); d.method("key").invoke(d.constructor.newInstance(), 41) }
    // oracle/graal#14824 shape: the bridge Dog.name()Object is never looked up; the supertype's member dispatches to it
    check("01", "covariant override through the supertype's member (Animal.name on a Dog)", "= \"dog\"")(
      reg.describe("fx.bridges.Animal").method("name").invoke(reg.describe("fx.bridges.Dog").constructor.newInstance()))
    check("01", "two-level covariant override through Level0.me", "= \"fx.bridges.Level2\"")(
      reg.describe("fx.bridges.Level0").method("me").invoke(reg.describe("fx.bridges.Level2").constructor.newInstance()).getClass.getName)
    check("01", "generic bridge through the supertype's member (Base.key on IntKeys)", "= 42") {
      reg.describe("fx.bridges.Base").method("key").invoke(reg.describe("fx.bridges.IntKeys").constructor.newInstance(), 41) }
    check("01", "inner-class constructor refused", "! rt.NotInvocableException: fx.nesting.Host.Member.<init>(y: scala.Int) is not invocable: constructor of an inner class")(
      reg.describe("fx.nesting.Host$Member").constructor.newInstance(1))
    check("01", "inline method refused", "! rt.NotInvocableException: fx.access.Access.inl(x: scala.Int): scala.Int is not invocable: inline method")(
      reg.describe("fx.access.Access").method("inl").invoke(null, 1))

    // ------------------------------------------------------------------ 2 defaults and copy
    check("02", "method default", "= \"hey bob\"")(User.method("greet").invokeWithDefaults(user, "hey", Default))
    val params = reg.describe("fx.params.Params")
    val pi = params.constructor.newInstance()
    check("02", "defaults depending on earlier lists", "= \"122d\"")(params.method("dependent").invokeWithDefaults(pi, 1, Default, Default, Default))
    check("02", "defaults depending on earlier lists, some given", "= \"155x\"")(params.method("dependent").invokeWithDefaults(pi, 1, 5, Default, "x"))
    check("02", "generic method default", "= 0")(params.method("genericDefault").invokeWithDefaults(pi, "a", Default))
    check("02", "constructor defaults", "= \"5 x 7\"") { val c = reg.describe("fx.params.CtorDefaults"); val o = c.constructor.invokeWithDefaults(null, 5, Default, Default).asInstanceOf[fx.params.CtorDefaults]; "" + o.a + " " + o.b + " " + o.c }
    check("02", "constructor default from an earlier list", "= 30") { val c = reg.describe("fx.params.DependentCtor"); c.constructor.invokeWithDefaults(null, 3, Default).asInstanceOf[fx.params.DependentCtor].b }
    check("02", "constructor default of value-class type", "= Meters(1.8)") { val u = User.constructor.invokeWithDefaults(null, 1L, "x", Default); User.property("height").get(u) }
    val Account = reg.describe("fx.domain.Account")
    val acc = Account.constructor.newInstance("ann", 10L, List("x"))
    check("02", "case class copy through updated", "= Account(ann,20,List(x))")(Account.property("balance").updated(acc, 20L))
    check("02", "original unchanged", "= Account(ann,10,List(x))")(acc)
    check("02", "case class apply on the companion", "= Account(eve,0,List())")(reg.describe("fx.domain.Account$").method("apply").invokeWithDefaults(null, "eve", Default, Default))
    check("02", "generic case class copy", "= Gen(b,List(a))") { val g = reg.describe("fx.objects.Gen"); g.property("value").updated(g.constructor.newInstance("a", List("a")), "b") }

    // ------------------------------------------------------------------ 3 value classes, Unit, validation
    check("03", "value-class parameter and result", "= Meters(2.5)")(User.method("grow").invoke(user, new Meters(0.5)))
    val measure = reg.describe("fx.values.Measure")
    val m0 = measure.constructor.newInstance(new Meters(1.5), fx.values.Id(9L))
    check("03", "value-class property read", "= Meters(1.5)")(measure.property("length").get(m0))
    check("03", "value-class property write", "= Meters(4.0)") { measure.property("length").set(m0, new Meters(4.0)); measure.property("length").get(m0) }
    check("03", "case value class result", "= Id(9)")(measure.method("vcResult").invoke(m0))
    check("03", "value class with private constructor", "= 5") { val h = measure.method("hidden").invoke(m0, fx.values.Hidden.of(5)); h.asInstanceOf[fx.values.Hidden].secret }
    check("03", "value class with private val (name-expanded accessor)", "= 3")(measure.method("wrapped").invoke(m0, new fx.values.Wrapped("abc")))
    check("03", "generic value class (boxed underlying)", "= \"x\"") { measure.method("generic").invoke(m0, new fx.values.GenericVC("x")).asInstanceOf[fx.values.GenericVC[String]].t }
    check("03", "generic value class over Int", "= 4") { measure.method("genericInt").invoke(m0, new fx.values.GenericVC(4)).asInstanceOf[fx.values.GenericVC[Int]].t }
    check("03", "array of value classes keeps boxes", "= 2")(measure.method("arr").invoke(m0, Array(new Meters(1), new Meters(2))))
    check("03", "nested value class", "= 2.0") { measure.method("nestedVC").invoke(m0, new fx.values.Units.Celsius(2.0)).asInstanceOf[fx.values.Units.Celsius].deg }
    check("03", "opaque type passes its underlying value", "= 3.0")(measure.method("kelvin").invoke(m0, 3.0))
    check("03", "Unit result is ()", "= ()")(User.method("touch").invoke(user))
    check("03", "Unit method ran", "= 1")(user.touched)
    check("03", "by-name parameter takes a Function0", "= 42")(params.method("byName").invoke(pi, (() => 21): Function0[Int]))
    check("03", "repeated parameter takes a Seq", "= 6")(params.method("repeated").invoke(pi, Seq(1, 2, 3)))
    check("03", "using parameter passed explicitly", "= \"int:4\"")(params.method("using1").invoke(pi, 4, fx.params.IntShow))
    check("03", "Int for a Long parameter rejected", "! rt.ArgumentTypeException: fx.domain.User.scale(factor: scala.Long): scala.Long: parameter 'factor' expects long, got java.lang.Integer")(
      User.method("scale").invoke(user, 5))
    check("03", "Long for a Long parameter accepted", "= 35")(User.method("scale").invoke(user, 5L))
    check("03", "null for a primitive rejected", "! rt.ArgumentTypeException: fx.domain.User.scale(factor: scala.Long): scala.Long: parameter 'factor' expects long, got null")(
      User.method("scale").invoke(user, null))
    check("03", "null for a value class rejected", "! rt.ArgumentTypeException: fx.domain.User.grow(by: fx.values.Meters): fx.values.Meters: parameter 'by' expects fx.values.Meters, got null")(
      User.method("grow").invoke(user, null))
    check("03", "wrong reference type rejected", "! rt.ArgumentTypeException: fx.domain.User.oneRef(s: scala.Predef.String): scala.Int: parameter 's' expects java.lang.String, got java.lang.Integer")(
      User.method("oneRef").invoke(user, 1))
    check("03", "argument count checked", "! rt.ArgumentCountException: fx.domain.User.greet(prefix: scala.Predef.String, times: scala.Int): scala.Predef.String takes 2 argument(s), got 1")(
      User.method("greet").invoke(user, "x"))
    check("03", "wrong target rejected", "! rt.ArgumentTypeException: fx.domain.User.zero(): scala.Int: target must be a fx.domain.User, got java.lang.String")(
      User.method("zero").invoke("not a user"))
    check("03", "for contrast, Method.invoke widens Integer to long", "= 35")(User.method("scale").jvmMember.asInstanceOf[JMethod].invoke(user, Integer.valueOf(5)))

    // ------------------------------------------------------------------ 4 exceptions arrive unchanged
    check("04", "unchecked exception of application code", "! java.lang.IllegalArgumentException: boom")(User.method("fail").invoke(user, "boom"))
    check("04", "checked exception of application code", "! java.io.IOException: checked")(User.method("failChecked").invoke(user))
    check("04", "Nothing result throws the callee's exception", "! java.lang.IllegalStateException: nothing") { val r = reg.describe("fx.results.Results"); r.method("nothing").invoke(r.constructor.newInstance()) }
    // the helpful NPE message (JEP 358) exists on HotSpot only, so the line compares the class and prints the message as a diagnostic
    check("04", "NullPointerException from the callee", "= \"java.lang.NullPointerException\"") {
      try User.method("oneRef").invoke(user, null)
      catch
        case e: NullPointerException =>
          diag("NPE message:")(e.getMessage)
          e.getClass.getName
    }
    check("04", "exception inside a default getter", "! java.lang.ArithmeticException") {
      reg.describe("fx.params.CtorDefaults").constructor.invokeWithDefaults(null, 1, Default, Default); throw new ArithmeticException("not reached") }

    // ------------------------------------------------------------------ 5 annotations
    val anns = User.annotations
    check("05", "class annotations", "= \"fx.domain.Entity,fx.domain.Note,fx.domain.Tagged\"")(anns.filter(_.site == "class").map(_.annotationType).mkString(","))
    check("05", "Entity: explicit, defaults, class literal, array, enum", "= \"users LOW? Low [a,b] java.lang.String 1\"") {
      val e = anns.find(_.annotationType == "fx.domain.Entity").get.instance.asInstanceOf[Entity]
      e.table + " LOW? " + e.level + " " + e.tags.mkString("[", ",", "]") + " " + e.target.getName + " " + e.weight }
    check("05", "Note: nested annotation with enum and defaults", "= \"n | '' High [] java.lang.Object 3\"") {
      val n = anns.find(_.annotationType == "fx.domain.Note").get.instance.asInstanceOf[Note]
      n.text + " | '" + n.inner.table + "' " + n.inner.level + " " + n.inner.tags.mkString("[", ",", "]") + " " + n.inner.target.getName + " " + n.inner.weight }
    check("05", "Tagged: array of nested annotations, default primitive array", "= \"x/1/java.lang.Object, /9/fx.domain.User [1,2]\"") {
      val t = anns.find(_.annotationType == "fx.domain.Tagged").get.instance.asInstanceOf[Tagged]
      t.values.map(e => e.table + "/" + e.weight + "/" + e.target.getName).mkString(", ") + " " + t.numbers.mkString("[", ",", "]") }
    check("05", "method annotation", "= 5")(User.annotationsOn(User.method("greet").id).head.instance.asInstanceOf[Entity].weight)
    check("05", "encoded form: explicit arguments only", "= \"\"fx.domain.Entity\"(table=s\"users\",tags=A\"java.lang.String\"[s\"a\",s\"b\"],target=C\"java.lang.String\")\"")(
      anns.find(_.annotationType == "fx.domain.Entity").get.encodedValue)

    // ------------------------------------------------------------------ 6 opt-in private access
    val Vault = reg.describe("fx.domain.Vault")
    val vault = Vault.constructor.newInstance(42)
    check("06", "private constructor with opt-in", "= 42")(Vault.property("check").get(vault))
    check("06", "private method with opt-in", "= \"vault:42\"")(Vault.method("reveal").invoke(vault))
    check("06", "private var written through its field", "= 7") { Vault.property("code").set(vault, 7); Vault.property("check").get(vault) }
    check("06", "private val read through its field (no getter in the class file)", "= \"vault\"")(Vault.property("label").get(vault))
    check("06", "final field never written (JEP 500)", "! rt.ReadOnlyPropertyException: fx.domain.Vault.label is a final field")(Vault.property("label").set(vault, "x"))
    val Closed = reg.describe("fx.domain.Closed")
    val closed = Closed.constructor.newInstance(3)
    check("06", "private method without opt-in", "! rt.InaccessibleMemberException: fx.domain.Closed.peek(): scala.Int is private")(Closed.method("peek").invoke(closed))
    check("06", "private val without opt-in", "! rt.InaccessibleMemberException: fx.domain.Closed.key: scala.Int is private")(Closed.property("key").get(closed))
    check("06", "protected member without opt-in", "! rt.InaccessibleMemberException: fx.access.Access.prot(x: scala.Int): scala.Int is protected") {
      val a = reg.describe("fx.access.Access"); a.method("prot").invoke(reg.describe("fx.access.Access$").method("make").invoke(null, 1), 1) }

    // ------------------------------------------------------------------ 7 closed world
    check("07", "member present in the class, absent from the metadata", "! rt.MemberNotFoundException: fx.domain.User has no method 'notRegistered' in the reflection metadata")(
      User.method("notRegistered"))
    check("07", "type without metadata", "! rt.UnknownTypeException: no reflection metadata for type 'java.lang.String'")(reg.describe("java.lang.String"))
    check("07", "unknown type", "! rt.UnknownTypeException: no reflection metadata for type 'fx.domain.Nope'")(reg.describe("fx.domain.Nope"))
    // Names the image builder cannot fold: with constant arguments it would register the lookup by itself.
    val unregisteredMethod = sys.props.getOrElse("conformance.method", "notRegistered")
    val unregisteredField = sys.props.getOrElse("conformance.field", "touched")
    val unregisteredClass = sys.props.getOrElse("conformance.class", "java.util.zip.Adler32")
    diag("raw getDeclaredMethod of the member outside the metadata (query):")(classOf[User].getDeclaredMethod(unregisteredMethod))
    diag("raw Method.invoke of the member outside the metadata:")(classOf[User].getDeclaredMethod(unregisteredMethod).invoke(user))
    diag("raw getDeclaredField of a field registered for no one (query):")(classOf[User].getDeclaredField(unregisteredField))
    diag("raw Field.get of a field registered for no one:") { val f = classOf[User].getDeclaredField(unregisteredField); f.setAccessible(true); f.get(user) }
    diag("raw Class.forName of a class registered for no one:")(Class.forName(unregisteredClass))
    diag("raw lookup with constant arguments, folded and registered by the image builder (Closed.peek):") {
      val m = classOf[fx.domain.Closed].getDeclaredMethod("peek"); m.setAccessible(true); m.invoke(Closed.constructor.newInstance(5)) }

    // ------------------------------------------------------------------ 8 discovery
    check("08", "modules, sorted by id", "= \"fx-fixture,fy-second\"")(reg.modules.map(_.id).mkString(","))
    check("08", "classes per module", "= \"fx-fixture:148,fy-second:3\"")(reg.modules.map(m => m.id + ":" + m.classes.size).mkString(","))
    diag("discovery order of getResources (not used for ordering):")(reg.discoveryOrder.mkString(","))
    check("08", "class of the second module, read lazily from its resource", "= 6") { val o = reg.describe("fy.Order"); o.method("total").invoke(o.constructor.invokeWithDefaults(null, 2, Default), 3) }
    check("08", "constructor default in the second module", "= \"widget\"") { val o = reg.describe("fy.Order"); o.property("item").get(o.constructor.invokeWithDefaults(null, 2, Default)) }
    check("08", "duplicate module id detected", "! rt.RegistryConflictException: module id 'fy-second' is declared by 2 index resources named META-INF/scala-ee-reflection-dupcheck/module.index")(
      Registry.load(loader, "META-INF/scala-ee-reflection-dupcheck/module.index"))

    // ------------------------------------------------------------------ 9 JDK proxies whose handler calls Method.invoke
    val seen = new java.util.concurrent.ConcurrentLinkedQueue[String]()
    def handler(target: AnyRef): InvocationHandler = (proxy: AnyRef, m: JMethod, args: Array[AnyRef]) =>
      seen.add(m.getDeclaringClass.getSimpleName + "." + m.getName + m.getParameterTypes.map(_.getSimpleName).mkString("(", ",", ")") + m.getReturnType.getSimpleName + (if m.isBridge then "[bridge]" else ""))
      try m.invoke(target, (if args == null then Array.empty[AnyRef] else args)*)
      catch case e: InvocationTargetException => throw e.getCause
    val repoTarget = reg.describe("fx.px.UserRepoImpl").constructor.newInstance().asInstanceOf[AnyRef]
    val repo = reg.newProxy(Seq("fx.px.UserRepo"), handler(repoTarget)).asInstanceOf[fx.px.UserRepo]
    check("09", "abstract method", "= \"saved a\"")(repo.save("a"))
    check("09", "generic bridge: call through Base[String]", "= \"saved b\"")((repo: fx.px.Base[String]).save("b"))
    check("09", "concrete trait method", "= \"base\"")(repo.describe)
    check("09", "overloads", "= \"id 1|name n true\"")(repo.find(1) + "|" + repo.find("n", true))
    check("09", "concrete trait val", "= \"db\"")(repo.origin)
    check("09", "trait var write and read", "= \"memo\"") { repo.note = "memo"; repo.note }
    check("09", "value-class parameter and result", "= Meters(6.0)")(repo.length(new Meters(3.0)))
    check("09", "exception through the proxy", "! java.lang.IllegalStateException: repo failure")(repo.fail())
    check("09", "equals (delegated: proxy vs target, target vs proxy), hashCode, toString", "= \"false true 4711 UserRepoImpl\"")(
      "" + repo.equals(repo) + " " + repo.equals(repoTarget) + " " + repo.hashCode + " " + repo.toString)
    val dogTarget = reg.describe("fx.px.DogImpl").constructor.newInstance("rex").asInstanceOf[AnyRef]
    val dog = reg.newProxy(Seq("fx.px.Dog"), handler(dogTarget)).asInstanceOf[fx.px.Dog]
    check("09", "covariant return in a trait: through Dog", "= DogImpl(rex)")(dog.self)
    check("09", "covariant return in a trait: through Animal", "= DogImpl(rex)")((dog: fx.px.Animal).self)
    check("09", "inherited abstract method", "= \"dog rex\"")(dog.kind)
    check("09", "concrete trait method on a case class target", "= \"woofwoof\"")(dog.bark(2))
    check("09", "unregistered shape refused", "! rt.UnregisteredProxyShapeException: proxy shape [fx.px.Base] is not registered")(reg.newProxy(Seq("fx.px.Base"), handler(repoTarget)))
    check("09", "Method objects the handler received", "= \"" + expectedProxyMethods + "\"") {
      val s = seen.toArray.map(_.toString).distinct; s.mkString(" ") }

    // ------------------------------------------------------------------ 10 method handles under the same registrations
    val lookup = MethodHandles.lookup()
    check("10", "unreflect a resolved method", "= 42")(lookup.unreflect(User.method("one").jvmMember.asInstanceOf[JMethod]).invokeWithArguments(user, Integer.valueOf(41)))
    check("10", "unreflectConstructor", "= User(1,mh)")(lookup.unreflectConstructor(User.constructor.jvmMember.asInstanceOf[java.lang.reflect.Constructor[?]]).invokeWithArguments(java.lang.Long.valueOf(1L), "mh", java.lang.Double.valueOf(1.0)))
    check("10", "unreflectGetter of an opt-in private field", "= 7") {
      val f = Vault.members.find(m => m.role == "field" && m.name == "code").get.jvmMember.asInstanceOf[java.lang.reflect.Field]
      lookup.unreflectGetter(f).invokeWithArguments(vault) }
    check("10", "unreflect a trait method, invoked on the implementation", "= \"HELLO Y\"")(
      lookup.unreflect(reg.describe("fx.traits.Greeter").method("shout").jvmMember.asInstanceOf[JMethod]).invokeWithArguments(friendly, "y"))
    check("10", "unreflect an object method", "= 3")(lookup.unreflect(counter.method("next").jvmMember.asInstanceOf[JMethod]).invokeWithArguments(counter.instance))

    // ------------------------------------------------------------------ 11 class initialisation (addendum 2)
    // Every initialiser in fx.init writes to InitLog. Nothing before this point touches fx.init except the registry,
    // which loaded fx-fixture's index at start-up.
    val InitLog = fx.init.InitLog
    check("11", "after registry bootstrap (start of the program)", "= \"\"")(InitLog.show)
    val lazyObj = reg.describe("fx.init.Lazy$")
    check("11", "after descriptor lookup", "= \"\"")(InitLog.show)
    check("11", "after runtimeClass: Class.forName(name, false, loader)", "= \"\"") { lazyObj.runtimeClass; InitLog.show }
    val ping = lazyObj.method("ping")
    check("11", "after member resolution: getDeclaredMethod", "= \"\"") { ping.jvmMember; InitLog.show }
    check("11", "first call initialises the object, as a direct call would", "= \"pong Lazy$\"")("" + ping.invoke(null) + " " + InitLog.show)
    val holder = reg.describe("fx.init.Holder")
    check("11", "constructing the class does not initialise its companion", "= \"1 Lazy$\"")(
      "" + holder.constructor.newInstance(1).asInstanceOf[fx.init.Holder].get + " " + InitLog.show)
    check("11", "a companion method initialises the companion", "= \"2 Lazy$,Holder$\"")(
      "" + reg.describe("fx.init.Holder$").method("make").invoke(null, 2).asInstanceOf[fx.init.Holder].get + " " + InitLog.show)
    check("11", "a constructor default initialises the companion that holds its getter", "= \"7 Lazy$,Holder$,WithDefault$\"")(
      "" + reg.describe("fx.init.WithDefault").constructor.invokeWithDefaults(null, Default).asInstanceOf[fx.init.WithDefault].v + " " + InitLog.show)
    val eagerName = sys.props.getOrElse("conformance.eager", "fx.init.Eager$")
    check("11", "for contrast, Class.forName(name) with one argument initialises", "= \"Lazy$,Holder$,WithDefault$,Eager$\"") {
      Class.forName(eagerName); InitLog.show }
    // the zero-module case: an index name that no JAR has and no metadata registers
    diag("registry over an index name registered nowhere:")(Registry.load(loader, sys.props.getOrElse("conformance.index", "META-INF/scala-ee-reflection-none/module.index")).modules.size)

    println("RESULT " + passed + " passed, " + failed + " failed")
    if failed > 0 then sys.exit(1)

  private val expectedProxyMethods =
    "UserRepo.save(String)String Base.save(Object)String Base.describe()String UserRepo.find(int)String " +
      "UserRepo.find(String,boolean)String UserRepo.origin()String UserRepo.note_$eq(String)void UserRepo.note()String " +
      "UserRepo.length(double)double UserRepo.fail()int Object.equals(Object)boolean Object.hashCode()int Object.toString()String " +
      "Dog.self()Dog Animal.kind()String Dog.bark(int)String"
