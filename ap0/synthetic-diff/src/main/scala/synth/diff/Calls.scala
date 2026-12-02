package synth.diff

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.util.hashing.MurmurHash3

import com.anjunar.scalaee.reflection.*

/** Calls every constructor, property getter and
  * setter and method of every class of the registry through the public API, with arguments chosen from the run-time
  * classes of the parameters, and writes one line per call with its result or exception: an oracle that two builds
  * behave alike (first written for the AP0-R prototype, docs/ap0r/prototype.md).
  *
  * Instances: one per class, from its primary constructor (or the object instance). Results are printed with identity
  * hashes masked. `--out <file>` writes the lines; standard output gets the summary.
  */
object Calls:

  def main(args: Array[String]): Unit =
    val out      = args.sliding(2).collectFirst { case Array("--out", f) => f }.getOrElse("calls.txt")
    val registry = Reflection.registry
    val lines    = Vector.newBuilder[String]
    val classes = registry.classes.sortBy(_.id.value)
    val start   = System.nanoTime()
    var calls   = 0
    classes.foreach { d0 =>
      val d = d0.asInstanceOf[ClassDescriptor[Any]]
      lines += "class " + d.id.value
      val instance: Option[Any] = d match
        case o: ObjectDescriptor[?] => attemptValue(o.instance)
        case _ =>
          d.primaryConstructor.flatMap { c =>
            attemptValue(c.newInstance(arguments(registry, c.parameters, 0)*))
          }
      d.constructors.foreach { c =>
        calls += 1
        lines += "  new " + c.id.value + " -> " + attempt(c.newInstance(arguments(registry, c.parameters, 0)*))
      }
      d.properties.foreach { p0 =>
        val p = p0.asInstanceOf[Property[Any, Any]]
        instance.foreach { target =>
          calls += 1
          lines += "  get " + p.id.value + " -> " + attempt(p.get(target))
          if p.isWritable then
            calls += 2
            lines += "  set " + p.id.value + " -> " + attempt(p.setAny(target, sample(registry, p.runtimeClass, 0)))
            lines += "  get after set " + p.id.value + " -> " + attempt(p.get(target))
        }
      }
      d.methods.foreach { m =>
        calls += 1
        val target = instance.getOrElse(null)
        lines += "  invoke " + m.id.value + " -> " + attempt(m.invoke(target, arguments(registry, m.parameters, 0)*))
      }
    }
    val ms = (System.nanoTime() - start) / 1000000
    val all = lines.result()
    val path = Path.of(out)
    if path.getParent != null then Files.createDirectories(path.getParent)
    Files.write(path, all.mkString("", "\n", "\n").getBytes(UTF_8))
    val digest = Integer.toHexString(MurmurHash3.stringHash(all.drop(1).mkString("\n")))
    println("differential calls: " + classes.size + " classes, " + calls + " calls, digest of the call lines " + digest)
    System.err.println("# call lines written to " + out)
    System.err.println("# differential calls took " + ms + " ms")

  /** A sample argument for a parameter of run-time class `c` (also used by [[Memory]]). */
  def sampleFor(registry: ClassRegistry, c: Class[?]): Any = sample(registry, c, 0)

  /** One argument per parameter, from its run-time class; `depth` limits instances of described classes. */
  private def arguments(registry: ClassRegistry, ps: Seq[Parameter], depth: Int): Seq[Any] =
    ps.map(p => if p.isByName then byName(p.tpe) else sample(registry, p.runtimeClass, depth))

  /** A by-name parameter takes a `Function0` (10.3, milestone 2): one that returns a sample of the parameter's type, so
    * that the callee's read succeeds alike on the JVM and in a native image (a `null` function fails with a
    * `NullPointerException` whose message only the JVM fills in).
    */
  private def byName(t: Type): Function0[Any] =
    val value: Any = t match
      case Type.ByName(u) =>
        u.classSymbol.map(_.value) match
          case Some("scala/Int#")                                  => 3
          case Some("scala/Long#")                                 => 5L
          case Some("scala/Double#")                               => 1.5d
          case Some("scala/Boolean#")                              => true
          case Some("java/lang/String#") | Some("scala/Predef.String#") => "s"
          case _                                                   => null
      case _ => null
    () => value

  private def sample(registry: ClassRegistry, c: Class[?], depth: Int): Any =
    if c == java.lang.Integer.TYPE then 3
    else if c == java.lang.Long.TYPE then 5L
    else if c == java.lang.Double.TYPE then 1.5d
    else if c == java.lang.Boolean.TYPE then true
    else if c == java.lang.Float.TYPE then 2.5f
    else if c == java.lang.Short.TYPE then 4.toShort
    else if c == java.lang.Byte.TYPE then 6.toByte
    else if c == java.lang.Character.TYPE then 'c'
    else if c == classOf[String] then "s"
    else if c == classOf[scala.collection.immutable.Map[?, ?]] then Map("k" -> List(1, 2))
    else if c == classOf[scala.collection.immutable.List[?]] then List(1, 2)
    else if c == classOf[scala.collection.immutable.Seq[?]] then Seq(1.5d, 2.5d)
    else if c == classOf[Option[?]] then None
    else if c == classOf[Array[Int]] then Array(1, 2, 3)
    else if c == classOf[Array[String]] then Array("a", "b")
    else if c == classOf[Comparable[?]] then "c"
    else if c == classOf[Object] then "o"
    else
      registry.forClass(c) match
        case Some(d) if depth < 2 =>
          d.primaryConstructor.flatMap(k => attemptValue(k.newInstance(arguments(registry, k.parameters, depth + 1)*))).orNull
        case _ => null

  private def attemptValue(body: => Any): Option[Any] =
    try Some(body)
    catch case _: Throwable => None

  private def attempt(body: => Any): String =
    try "ok " + render(body)
    catch case e: Throwable => "throws " + e.getClass.getName + ": " + mask(String.valueOf(e.getMessage))

  private def render(v: Any): String = v match
    case null                 => "null"
    case a: Array[?]          => a.map(render).mkString("Array(", ", ", ")")
    case u: scala.runtime.BoxedUnit => "()"
    case other                => mask(other.toString) + " : " + other.getClass.getName

  /** Identity hashes of default `toString` differ between runs; one call per line (type descriptions from TASTy can
    * contain line breaks).
    */
  private def mask(s: String): String = s.replaceAll("@[0-9a-f]{3,8}", "@<hash>").replace("\n", "\\n")
