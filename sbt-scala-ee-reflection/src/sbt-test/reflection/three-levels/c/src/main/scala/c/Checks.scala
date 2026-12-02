package c

import com.anjunar.scalaee.reflection.*

/** Checks over three modules; one line per check, exit code 1 if one fails. The first argument is the expected value
  * of the Tag on Named.
  */
object Checks:
  private var failed = 0
  private def check(n: Int, title: String)(ok: Boolean, detail: => String): Unit =
    println((if ok then "[PASS] " else "[FAIL] ") + n + " " + title + ": " + detail)
    if !ok then failed += 1

  def main(args: Array[String]): Unit =
    val expectedTag = args.headOption.getOrElse("named")
    val registry    = Reflection.registry
    val modules     = registry.modules.map(_.id)
    check(1, "three modules")(modules == Seq("com_example_a", "com_example_b", "com_example_c"), modules.mkString(", "))
    val subtypes = registry.subtypesOf[a.Base].map(_.fullName)
    check(2, "subtypes of a.Base across modules")(subtypes == Seq("b.Middle", "c.Leaf"), subtypes.mkString(", "))
    val leaf = Reflection.of[Leaf]
    val l    = leaf.constructors.head.newInstance(7L, 3, true)
    val id   = leaf.property("id").map(_.get(l))
    val lvl  = leaf.property("level").map(_.get(l))
    check(3, "inherited properties from b and a, read through Leaf")(id.contains(7L) && lvl.contains(3), s"id=$id level=$lvl")
    val describe = leaf.methodsNamed("describe").headOption.map(_.invoke(l, "item"))
    check(4, "a method of a, invoked on Leaf")(describe.contains("item leaf #7"), describe.toString)
    val rank = leaf.property("rank").map(_.get(l))
    check(5, "an override of b's member in c")(rank.contains(30), rank.toString)
    val tags = leaf.annotations.filter(_.annotationType.value == "a/Tag#").map(t => t.values.get("value").map(_.toString).getOrElse("") + "@" + t.source.value)
    val expected = Seq(s"Str($expectedTag)@a/Named#", "Str(ranked)@b/Ranked#")
    check(6, "effective annotations of Leaf from two modules up, with their source")(tags.toSet == expected.toSet, tags.mkString(", "))
    val annotated = registry.annotatedWith[a.Tag].map(_.fullName)
    check(7, "annotatedWith across modules")(annotated == Seq("a.Base", "a.Named", "b.Middle", "b.Ranked", "c.Leaf"), annotated.mkString(", "))
    println("Summary: " + (7 - failed) + " passed, " + failed + " failed")
    if failed > 0 then System.exit(1)
