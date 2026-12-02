package p1.hidden

/** Found by the final corpus run (`scala.collection.mutable.ArraySeq.ofBoolean.elemTag`): a public member whose type is
  * a class that is private to another package. Generated code of that package cannot name it.
  */
private[hidden] class Secret:
  override def toString: String = "secret"

object Gate:
  val secret: Secret = new Secret

/** The singleton type of a public value whose class is private to this package (as `ClassTag.Boolean.type`). */
object Tokens:
  val shared: Secret = new Secret
