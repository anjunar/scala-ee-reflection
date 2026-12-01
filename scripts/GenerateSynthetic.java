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
 * <p>Usage, from the project root: {@code java scripts/GenerateSynthetic.java ap0/synthetic/src/main/scala 1000}.
 * The output directory's {@code synth/p<n>} and {@code synth/base} trees are replaced; everything else (the hand-written
 * {@code synth/Main.scala} and {@code synth/edge}) is kept.
 */
public final class GenerateSynthetic {

  public static void main(String[] args) throws IOException {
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
    for (int i = 0; i < count; i++) {
      String pkg = "synth.p" + (i / 100);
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
    System.out.println("wrote " + count + " classes and 3 supertypes to " + synth);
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
