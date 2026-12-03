package ann.checks

import com.anjunar.scalaee.reflection.*
import ann.app.{C, D, Person, Plain, PlainAudited}
import ann.base.{Base, Local, Marker, Named, Right}

/** Conformance checks of effective annotations (architecture document 8.7, ADR-025; docs/phase1/annotations-and-private-
  * access.md, milestone 2). No test framework (14.1): one result line per check on standard output, identical on the
  * JVM and in a native image; the exit code is 1 if a check fails.
  *
  * An annotation prints as `@Type(value)`; an inherited one adds `<source`, the element that declares it.
  * `--effective <class>` prints the effective class annotations of one class and exits (incremental scenarios).
  */
object AnnotationChecks:

  private var passed = 0
  private var failed = 0

  def main(args: Array[String]): Unit =
    args.toList match
      case "--views" :: Nil =>
        // The views the incremental scenario of Q-20 compares across builds.
        val c = Reflection.of[C]
        println("C " + list(c.annotations))
        println("C.m " + list(c.methodsNamed("m").head.annotations))
        println("C.audit " + list(c.methodsNamed("audit").head.annotations))
        println("C.audit(who) " + list(c.methodsNamed("audit").head.parameters.head.annotations))
        println("annotatedWith[Marker] " + ids(Reflection.registry.annotatedWith[Marker]))
        return
      case _ => ()

    println("Effective annotations (8.7)")
    val c      = Reflection.of[C]
    val d      = Reflection.of[D]
    val person = Reflection.of[Person]

    check(1, "class: linearisation, diamond, ancestor without descriptor, @notInherited") {
      same("C declared", list(c.declaredAnnotations), "[@Marker(C)]")
      same("C effective", list(c.annotations),
        "[@Marker(C), @Marker(Audited)<ann/lib/Audited#, @Marker(Repo)<ann/base/Repo#, @Marker(Right)<ann/base/Right#, " +
          "@Marker(Left)<ann/base/Left#, @Marker(Root)<ann/base/Root#, @Marker(Base)<ann/base/Base#]")
      "C " + list(c.annotations)
    }

    check(2, "class: described ancestor in the same module, declared-only annotation, trait chain") {
      same("D declared", list(d.declaredAnnotations), "[@Marker(D), @Local(D)]")
      same("D effective", list(d.annotations),
        "[@Marker(D), @Local(D), @Marker(C)<ann/app/C#, @Marker(Audited)<ann/lib/Audited#, @Marker(Repo)<ann/base/Repo#, " +
          "@Marker(Right)<ann/base/Right#, @Marker(Left)<ann/base/Left#, @Marker(Root)<ann/base/Root#, @Marker(Base)<ann/base/Base#]")
      val right = Reflection.of[Right]
      same("Right effective", list(right.annotations), "[@Marker(Right), @Marker(Root)<ann/base/Root#]")
      "D " + list(d.annotations) + "; Right " + list(right.annotations)
    }

    check(3, "method: override chain across a diamond, renamed parameter matched by position") {
      val m = one(c.methodsNamed("m"))
      same("C.m", list(m.annotations), "[@Marker(C.m), @Marker(Right.m)<ann/base/Right#m()., @Marker(Left.m)<ann/base/Left#m()., @Marker(Root.m)<ann/base/Root#m().]")
      val z = m.parameters.head
      same("C.m(z) name", z.name, "z")
      same("C.m(z) declared", list(z.declaredAnnotations), "[]")
      same("C.m(z)", list(z.annotations), "[@Named(Right.m.r)<ann/base/Right#m()., @Named(Left.m.l)<ann/base/Left#m()., @Named(Root.m.x)<ann/base/Root#m().]")
      "m " + list(m.annotations) + "; z " + list(z.annotations)
    }

    check(4, "method: overriding member of a described class in the same module") {
      val m = one(d.methodsNamed("m"))
      same("D.m", list(m.annotations),
        "[@Marker(D.m), @Marker(C.m)<ann/app/C#m()., @Marker(Right.m)<ann/base/Right#m()., @Marker(Left.m)<ann/base/Left#m()., @Marker(Root.m)<ann/base/Root#m().]")
      val q = m.parameters.head
      same("D.m(q)", list(q.annotations),
        "[@Named(D.m.q), @Named(Right.m.r)<ann/base/Right#m()., @Named(Left.m.l)<ann/base/Left#m()., @Named(Root.m.x)<ann/base/Root#m().]")
      "m " + list(m.annotations) + "; q " + list(q.annotations)
    }

    check(5, "overloads: each overload follows its own chain") {
      val overInt    = c.method("over", Reflection.typeOf[Int]).get
      val overString = c.method("over", Reflection.typeOf[String]).get
      same("over(Int)", list(overInt.annotations), "[@Marker(Right.over(Int))<ann/base/Right#over()., @Marker(Root.over(Int))<ann/base/Root#over().]")
      same("over(String)", list(overString.annotations), "[@Marker(Root.over(String))<ann/base/Root#over(+1).]")
      "over(Int) " + list(overInt.annotations) + "; over(String) " + list(overString.annotations)
    }

    check(6, "property: a val that overrides a def; @notInherited on a member") {
      val prop = c.property("prop").get
      same("prop declared", list(prop.declaredAnnotations), "[]")
      same("prop", list(prop.annotations), "[@Marker(Base.prop)<ann/base/Base#prop().]")
      val local = one(c.methodsNamed("local"))
      same("local", list(local.annotations), "[@Marker(Base.local)<ann/base/Base#local().]")
      "prop " + list(prop.annotations) + "; local " + list(local.annotations)
    }

    check(7, "several parameter lists; generic trait with a using clause; generic method") {
      val curried = one(c.methodsNamed("curried"))
      val save    = one(c.methodsNamed("save"))
      val id      = one(c.methodsNamed("id"))
      same("curried", list(curried.annotations), "[@Marker(Base.curried)<ann/base/Base#curried().]")
      same("curried params", curried.parameters.map(p => p.name + " " + list(p.annotations)).mkString("; "),
        "a [@Named(Base.curried.a)<ann/base/Base#curried().]; b [@Named(Base.curried.b)<ann/base/Base#curried().]")
      same("save", list(save.annotations), "[@Marker(Repo.save)<ann/base/Repo#save().]")
      same("save params", save.parameters.map(p => p.name + " " + list(p.annotations)).mkString("; "),
        "s [@Named(Repo.save.t)<ann/base/Repo#save().]; d [@Named(Repo.save.ev)<ann/base/Repo#save().]")
      same("id", list(id.annotations) + " " + list(id.parameters.head.annotations),
        "[@Marker(Repo.id)<ann/base/Repo#id().] [@Named(Repo.id.x)<ann/base/Repo#id().]")
      "curried " + list(curried.annotations) + "; save " + list(save.annotations) + "; id " + list(id.annotations)
    }

    check(8, "members of an ancestor without descriptor: copied with their source") {
      val audit = one(c.methodsNamed("audit"))
      same("audit", list(audit.annotations), "[@Marker(Audited.audit)<ann/lib/Audited#audit().]")
      same("audit(who)", list(audit.parameters.head.annotations), "[@Named(Audited.audit.who)<ann/lib/Audited#audit().]")
      same("typed instance of a copy", audit.annotation[Marker].map(_.value), Some("Audited.audit"))
      "audit " + list(audit.annotations) + "; who " + list(audit.parameters.head.annotations)
    }

    check(9, "repeated annotations in source order; annotation[A] nearest, annotationsOf[A] nearest first") {
      val repeated = one(c.methodsNamed("repeated"))
      same("repeated", list(repeated.declaredAnnotations), "[@Marker(C.rep1), @Marker(C.rep2), @Named(C.rep3)]")
      same("annotation[Marker]", repeated.annotation[Marker].map(_.value), Some("C.rep1"))
      same("annotationsOf[Marker]", repeated.annotationsOf[Marker].map(_.value), Seq("C.rep1", "C.rep2"))
      same("C annotationsOf[Marker]", c.annotationsOf[Marker].map(_.value), Seq("C", "Audited", "Repo", "Right", "Left", "Root", "Base"))
      same("C annotation[Marker]", c.annotation[Marker].map(_.value), Some("C"))
      val m = one(c.methodsNamed("m"))
      same("C.m annotationsOf[Marker]", m.annotationsOf[Marker].map(_.value), Seq("C.m", "Right.m", "Left.m", "Root.m"))
      same("C.m(z) annotation[Named]", m.parameters.head.annotation[Named].map(_.value), Some("Right.m.r"))
      same("isAnnotated[Local] on C and D, annotation[Local] on Base",
        (c.isAnnotated[Local], d.isAnnotated[Local], Reflection.of[Base].annotation[Local].map(_.value)), (false, true, Some("Base")))
      "repeated " + list(repeated.annotations) + "; C annotationsOf[Marker] " + c.annotationsOf[Marker].map(_.value).mkString(",")
    }

    check(10, "case class: the constructor parameter is a site of the property; the accessor overrides a trait def") {
      val name  = person.property("name").get
      val param = person.primaryConstructor.get.parameters.head
      same("Person", list(person.annotations), "[@Marker(Person), @Marker(HasName)<ann/base/HasName#]")
      same("Person.name declared", list(name.declaredAnnotations), "[@Marker(Person.name)]")
      same("Person.name", list(name.annotations), "[@Marker(Person.name), @Marker(HasName.name)<ann/base/HasName#name().]")
      same("constructor parameter", list(param.declaredAnnotations) + " " + list(param.annotations), "[@Marker(Person.name)] [@Marker(Person.name)]")
      "name " + list(name.annotations) + "; constructor parameter " + list(param.annotations)
    }

    check(11, "registry: annotatedWith uses the effective class annotations, declaredAnnotatedWith the declared ones") {
      val effective = ids(Reflection.registry.annotatedWith[Marker])
      val declared  = ids(Reflection.registry.declaredAnnotatedWith[Marker])
      same("annotatedWith[Marker]", effective,
        "ann/app/C#, ann/app/D#, ann/app/Person#, ann/app/Plain#, ann/app/PlainAudited#, ann/base/Base#, ann/base/HasName#, " +
          "ann/base/Left#, ann/base/Repo#, ann/base/Right#, ann/base/Root#")
      same("declaredAnnotatedWith[Marker]", declared,
        "ann/app/C#, ann/app/D#, ann/app/Person#, ann/base/Base#, ann/base/HasName#, ann/base/Left#, ann/base/Repo#, ann/base/Right#, ann/base/Root#")
      same("annotatedWith[Local]", ids(Reflection.registry.annotatedWith[Local]), "ann/app/D#, ann/base/Base#")
      same("declaredAnnotatedWith[Local]", ids(Reflection.registry.declaredAnnotatedWith[Local]), "ann/app/D#, ann/base/Base#")
      same("Plain, PlainAudited", list(Reflection.of[Plain].annotations) + " " + list(Reflection.of[PlainAudited].annotations),
        "[@Marker(Right)<ann/base/Right#, @Marker(Root)<ann/base/Root#] [@Marker(Audited)<ann/lib/Audited#]")
      "annotatedWith[Marker] " + effective.split(", ").length + " classes, declaredAnnotatedWith[Marker] " + declared.split(", ").length
    }

    check(12, "provenance: declared = effective minus the inherited occurrences, every source named") {
      var elements = 0
      val classes  = Reflection.registry.classes.filter(_.packageName.startsWith("ann."))
      def element(where: String, owner: String, declared: Seq[Annotation], effective: Seq[Annotation]): Unit =
        elements += 1
        expect(declared.forall(a => !a.isInherited && a.source.value == owner), where + ": declared " + list(declared))
        expect(effective.take(declared.size).map(show) == declared.map(show), where + ": effective starts with the declared")
        expect(effective.drop(declared.size).forall(a => a.isInherited && a.source.value != owner), where + ": inherited " + list(effective))
      classes.foreach { cd =>
        element(cd.id.value, cd.id.value, cd.declaredAnnotations, cd.annotations)
        cd.properties.foreach(p => element(p.id.value, p.id.value, p.declaredAnnotations, p.annotations))
        (cd.constructors ++ cd.methods).foreach { e =>
          element(e.id.value, e.id.value, e.declaredAnnotations, e.annotations)
          e.parameters.foreach(p => element(e.id.value + "(" + p.name + ")", e.id.value, p.declaredAnnotations, p.annotations))
        }
      }
      s"${classes.size} classes, $elements annotated elements: declared ones are not inherited and name their element; the rest are inherited with another source"
    }

    println(s"RESULT: $passed passed, $failed failed")
    // A failed check ends the main with an exception: exit code 1 on the JVM, in a native image and on Node.js
    // (System.exit does not exist on Scala.js; docs/platforms/scalajs-core.md, milestone 3).
    if failed > 0 then throw new IllegalStateException(s"$failed checks failed")

  private def show(a: Annotation): String =
    val v = a.values.get("value") match
      case Some(AnnotationValue.Str(s)) => s
      case Some(other)                  => other.toString
      case None                         => ""
    "@" + a.annotationType.simpleName + "(" + v + ")" + (if a.isInherited then "<" + a.source.value else "")

  private def list(as: Seq[Annotation]): String = as.map(show).mkString("[", ", ", "]")

  private def ids(ds: Seq[ClassDescriptor[?]]): String = ds.map(_.id.value).filter(_.startsWith("ann/")).mkString(", ")

  private def one[A](xs: Seq[A]): A =
    expect(xs.size == 1, "expected exactly one, got " + xs.size)
    xs.head

  private def same(what: String, actual: Any, expected: Any): Unit =
    expect(actual == expected, s"$what: expected $expected, got $actual")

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
