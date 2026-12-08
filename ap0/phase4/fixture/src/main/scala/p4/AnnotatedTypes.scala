package p4

// 1.1.0, Scala EE Validation's RR-V2 (docs/v1-1/report.md): members whose types carry annotations, `List[String @A]` as
// Jakarta's container element constraints write them, are invocable and updatable; until 1.0 they were R101 and R110
// ("outside the renderable subset"). The generated code renders an annotated type as its underlying type; the model keeps
// the annotations. The checks are AnnotatedTypeChecks in ap0/phase4/checks.

/** A constraint-like annotation with arguments, as Validation's `@NotBlank` and `@Size`. */
final class elementCheck(val text: String = "", val max: Int = 0) extends scala.annotation.StaticAnnotation

/** A case class whose constructor parameters and properties have annotated type arguments (R101 and R110 before 1.1). */
final case class Tagged(names: List[String @elementCheck("name")], scores: Map[String @mark, Int @elementCheck(max = 9)], label: String @mark)

/** A plain class: annotated types in a `var`, in method parameters and results, by-name, repeated, a generic array. */
class Annotations:
  var items: List[String @mark]                                       = Nil
  def join(xs: List[String @elementCheck("x")], separator: String @mark): String = xs.mkString(separator)
  def count(xs: (String @mark)*): Int                                 = xs.size
  def lazily(x: => Int @mark): Int                                    = x + 1
  def first[T](xs: Array[T] @mark): T                                 = xs(0)
  def firstOf(xs: Array[Int @mark]): Int                              = xs(0)
  def nested(m: Map[String, List[Option[Int @mark]]]): Int            = m.valuesIterator.map(_.flatten.sum).sum
