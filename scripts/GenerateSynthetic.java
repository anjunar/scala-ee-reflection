import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Writes the sources of the synthetic AP0 module (architecture document 17.5): {@code count} classes in packages
 * {@code synth.p0} to {@code synth.p<n>}, 100 per package, plus three shared supertypes in {@code synth.base}.
 *
 * <p>Every class has a generic parent class and a generic parent trait, an annotation with two arguments, a primary
 * constructor with four parameters (three of them properties, one of them {@code var}), two more properties declared
 * in the body ({@code var} and {@code val}), a computed property, three overloads of one method, a method with a
 * collection parameter and a generic method. Every tenth class has a companion object with a factory method.
 *
 * <p>Usage, from the project root: {@code java scripts/GenerateSynthetic.java ap0/synthetic/src/main/scala 1000
 * [ap0/synthetic-reach/src/main/scala]}. The output directory's {@code synth/p<n>} and {@code synth/base} trees are
 * replaced; everything else (the hand-written {@code synth/Main.scala} and {@code synth/edge}) is kept.
 *
 * <p>The third argument (default {@code ap0/synthetic-reach/src/main/scala}) receives {@code synth/reach/Main.scala}:
 * a main without metadata that keeps every member the generated dispatchers call reachable for the native-image
 * builder by calling it directly, behind a guard that is false at run time (docs/phase1/abi2.md, the third executable).
 */
public final class GenerateSynthetic {

  public static void main(String[] args) throws IOException {
    if (args.length == 3 && args[0].equals("--large-class")) {
      largeClass(Path.of(args[1]), Integer.parseInt(args[2]));
      return;
    }
    if (args.length == 3 && args[0].equals("--large-module")) {
      largeModule(Path.of(args[1]), Integer.parseInt(args[2]));
      return;
    }
    Path root = Path.of(args.length > 0 ? args[0] : "ap0/synthetic/src/main/scala");
    int count = args.length > 1 ? Integer.parseInt(args[1]) : 1000;
    Path synth = root.resolve("synth");
    if (Files.isDirectory(synth)) {
      try (Stream<Path> s = Files.list(synth)) {
        for (Path p : s.filter(p -> Files.isDirectory(p) && (p.getFileName().toString().matches("p[0-9]+") || p.getFileName().toString().equals("base"))).toList()) deleteTree(p);
      }
    }
    write(synth.resolve("base/Tag.scala"), String.join("\n",
        "package synth.base",
        "",
        "final class Tag(val name: String = \"\", val weight: Int = 0) extends scala.annotation.StaticAnnotation",
        ""));
    write(synth.resolve("base/Repo.scala"), String.join("\n",
        "package synth.base",
        "",
        "trait Repo[T]:",
        "  def find(id: Long): Option[T] = None",
        "  def all: List[T] = Nil",
        ""));
    write(synth.resolve("base/Base.scala"), String.join("\n",
        "package synth.base",
        "",
        "abstract class Base[K](val key: K):",
        "  def describe(prefix: String): String = prefix + key",
        ""));
    Path reachRoot = Path.of(args.length > 2 ? args[2] : "ap0/synthetic-reach/src/main/scala");
    StringBuilder reach = new StringBuilder();
    for (int i = 0; i < count; i++) {
      String pkg = "synth.p" + (i / 100);
      reachUse(reach, pkg, String.format("C%04d", i), i);
      String name = String.format("C%04d", i);
      String prev = i % 100 == 0 ? "Option[synth.base.Base[Long]]" : String.format("Option[C%04d]", i - 1);
      StringBuilder sb = new StringBuilder();
      sb.append("package ").append(pkg).append("\n\n");
      sb.append("import synth.base.{Base, Repo, Tag}\n\n");
      sb.append("@Tag(name = \"").append(name.toLowerCase()).append("\", weight = ").append(i).append(")\n");
      sb.append("class ").append(name)
          .append("(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: ").append(prev)
          .append(") extends Base[Long](id) with Repo[").append(name).append("]:\n");
      sb.append("  var score: Double = 0.0\n");
      sb.append("  val created: Long = ").append(i).append("L\n");
      sb.append("  def label: String = name + \"#\" + id\n");
      sb.append("  def greet(prefix: String): String = prefix + \" \" + name\n");
      sb.append("  def greet(times: Int): String = name * times\n");
      sb.append("  def greet(prefix: String, times: Int): String = prefix + name * times\n");
      sb.append("  def merge(other: ").append(name).append(", weights: Seq[Double]): Double = score + other.score + weights.sum\n");
      sb.append("  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)\n");
      if (i % 10 == 0) {
        sb.append("\nobject ").append(name).append(":\n");
        sb.append("  def create(name: String): ").append(name).append(" = new ").append(name)
            .append("(").append(i).append("L, name, Map.empty, None)\n");
      }
      write(synth.resolve("p" + (i / 100)).resolve(name + ".scala"), sb.toString());
    }
    writeReachMain(reachRoot.resolve("synth/reach/Main.scala"), reach, count);
    System.out.println("wrote " + count + " classes and 3 supertypes to " + synth + ", the reach main to " + reachRoot);
  }

  /**
   * Size limits of 10.7, one class: {@code large.Wide} with {@code members} members, each annotated, in the repeating
   * order {@code var}, parameterless {@code def} (a property), method with two parameters. With 1,000 members the
   * encoded specification exceeds one string constant and every dispatch method exceeds one switch range.
   * Usage: {@code java scripts/GenerateSynthetic.java --large-class <dir> 1000}.
   */
  private static void largeClass(Path root, int members) throws IOException {
    write(root.resolve("large/Mark.scala"), String.join("\n",
        "// GENERATED by scripts/GenerateSynthetic.java --large-class. Do not edit.",
        "package large",
        "",
        "final class Mark(val name: String = \"\", val weight: Int = 0) extends scala.annotation.StaticAnnotation",
        ""));
    StringBuilder sb = new StringBuilder();
    sb.append("// GENERATED by scripts/GenerateSynthetic.java --large-class. Do not edit.\n");
    sb.append("package large\n\n");
    sb.append("/** ").append(members).append(" members, each annotated: vars, parameterless defs and methods in turn. */\n");
    sb.append("class Wide:\n");
    for (int i = 0; i < members; i++) {
      String n = String.format("%04d", i);
      sb.append("  @Mark(name = \"m").append(n).append("\", weight = ").append(i).append(") ");
      switch (i % 3) {
        case 0 -> sb.append("var v").append(n).append(": Int = ").append(i).append('\n');
        case 1 -> sb.append("def d").append(n).append(": String = \"").append(n).append("\"\n");
        // A default in every method: invokeWithDefaults is split into ranges as well (docs/phase1/completion.md).
        default -> sb.append("def m").append(n).append("(x: Int, y: String = \"d\"): String = y + (x + ").append(i).append(")\n");
      }
    }
    write(root.resolve("large/Wide.scala"), sb.toString());
    // A case class with 70 properties: update (copy) is split into two ranges, the constructor has 70 defaults.
    StringBuilder cc = new StringBuilder();
    cc.append("// GENERATED by scripts/GenerateSynthetic.java --large-class. Do not edit.\n");
    cc.append("package large\n\n");
    cc.append("/** 70 properties, each a parameter of copy and with a default; array creation by opt-in. */\n");
    cc.append("@com.anjunar.scalaee.reflection.annotation.arrays\n");
    cc.append("final case class WideCase(\n");
    for (int i = 0; i < 70; i++) cc.append(String.format("  f%02d: Int = %d%s\n", i, i, i < 69 ? "," : ""));
    cc.append(")\n");
    write(root.resolve("large/WideCase.scala"), cc.toString());
    System.out.println("wrote large.Wide with " + members + " members to " + root);
  }

  /**
   * Size limits of 10.7, one module: {@code classes} small classes in packages {@code big.p000} to {@code big.pNNN},
   * 100 per package, one file each. With 10,000 classes the module index needs many string constants and the module's
   * loader switch many ranges. Usage: {@code java scripts/GenerateSynthetic.java --large-module <dir> 10000}.
   */
  private static void largeModule(Path root, int classes) throws IOException {
    for (int i = 0; i < classes; i++) {
      String pkg = String.format("big.p%03d", i / 100);
      String name = String.format("C%05d", i);
      String text = "// GENERATED by scripts/GenerateSynthetic.java --large-module. Do not edit.\n"
          + "package " + pkg + "\n\n"
          + "class " + name + "(val id: Long, var name: String):\n"
          + "  def greet(prefix: String): String = prefix + name + id\n";
      write(root.resolve(pkg.replace('.', '/')).resolve(name + ".scala"), text);
    }
    System.out.println("wrote " + classes + " classes to " + root);
  }

  /** One method per package: what the dispatchers of class {@code name} and its companion call. */
  private static void reachUse(StringBuilder sb, String pkg, String name, int i) {
    if (i % 100 == 0) {
      if (i > 0) sb.append("\n");
      sb.append("  private def ").append(pkg.replace("synth.", "")).append("(): Unit =\n");
    }
    String c = pkg + "." + name;
    sb.append("    locally {\n");
    sb.append("      val c = new ").append(c).append("(").append(i).append("L, \"n\", Map.empty, None)\n");
    sb.append("      sink(c.name); c.name = \"m\"; sink(c.tags); sink(c.prev); sink(c.score); c.score = 1.0; sink(c.created); sink(c.label)\n");
    sb.append("      sink(c.greet(\"p\")); sink(c.greet(2)); sink(c.greet(\"p\", 2)); sink(c.merge(c, Nil)); sink(c.pick[Any](Nil, 0))\n");
    if (i % 10 == 0) sb.append("      sink(").append(c).append("); sink(").append(c).append(".create(\"n\"))\n");
    sb.append("    }\n");
  }

  private static void writeReachMain(Path file, StringBuilder uses, int count) throws IOException {
    StringBuilder sb = new StringBuilder();
    sb.append("// GENERATED by scripts/GenerateSynthetic.java. Do not edit.\n");
    sb.append("package synth.reach\n\n");
    sb.append("import synth.base.{Base, Repo, Tag}\n");
    sb.append("import synth.edge.*\n\n");
    sb.append("/** The third native executable of docs/phase1/abi2.md: no metadata, but every member that the generated\n");
    sb.append("  * dispatchers of the synthetic module call is reachable, because this main calls it directly behind a guard\n");
    sb.append("  * that is false at run time. The run itself does what `synth.Main` does (on a classpath without metadata: an\n");
    sb.append("  * empty registry). Executable size with metadata minus this size is the cost of the metadata alone; this size\n");
    sb.append("  * minus the size without metadata is the application code that the dispatchers make reachable.\n");
    sb.append("  */\n");
    sb.append("object Main:\n\n");
    sb.append("  @volatile private var sunk: Any = null\n\n");
    sb.append("  private def sink(value: Any): Unit = sunk = value\n\n");
    sb.append("  def main(args: Array[String]): Unit =\n");
    sb.append("    synth.Main.main(Array.empty)\n");
    sb.append("    if args.length == 99 then use()\n\n");
    sb.append("  private def use(): Unit =\n");
    sb.append("    sink(new Tag(name = \"t\", weight = 1)); sink(synth.Main)\n");
    sb.append("    base()\n");
    sb.append("    edge()\n");
    for (int p = 0; p * 100 < count; p++) sb.append("    p").append(p).append("()\n");
    sb.append("\n");
    sb.append("  private def base(): Unit =\n");
    sb.append("    val b: Base[Long] = new synth.p0.C0000(0L, \"n\", Map.empty, None)\n");
    sb.append("    sink(b.key); sink(b.describe(\"p\"))\n");
    sb.append("    val r: Repo[Any] = new synth.p0.C0000(0L, \"n\", Map.empty, None).asInstanceOf[Repo[Any]]\n");
    sb.append("    sink(r.find(1L)); sink(r.all)\n\n");
    sb.append("  private def edge(): Unit =\n");
    sb.append("    val e = new Edge(Nil)\n");
    sb.append("    sink(e.shapes); sink(e.x); e.x = 1\n");
    sb.append("    sink(e.curried(1)(2)); sink(e.contextual(1)(using 2)); sink(e.varargs(\"a\", \"b\")); sink(e.arrays(Array(1), Array(\"a\")))\n");
    sb.append("    sink(e.union(1)); sink(e.generic[Any](Nil)); e.annotatedWithComputation(); e.javaAnnotated()\n");
    sb.append("    val s: Shape = null\n");
    sb.append("    if s != null then sink(s.area)\n");
    sb.append("    sink(Limits); sink(Limits.Max); sink(Limits.computed)\n");
    sb.append("    val t: Template = null\n");
    sb.append("    if t != null then { sink(t.name); sink(t.render) }\n");
    sb.append("    val box = new Box[AnyRef](\"v\")\n");
    sb.append("    sink(box.value); sink(box.replace(\"w\"))\n");
    sb.append("    val ranked: Ranked[String] = null\n");
    sb.append("    if ranked != null then sink(ranked.item)\n");
    sb.append("    val point = new Point(1, 2)\n");
    sb.append("    sink(point.x); sink(point.y)\n");
    sb.append("    sink(Color.Red)\n\n");
    sb.append(uses);
    write(file, sb.toString());
  }

  private static void write(Path file, String text) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, text, StandardCharsets.UTF_8);
  }

  private static void deleteTree(Path dir) throws IOException {
    try (Stream<Path> s = Files.walk(dir)) {
      for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
    }
  }
}
