package p1

import com.anjunar.scalaee.reflection.PrivateAccess

/** RR-V4 (1.0.1): the order of `properties` and `declared.properties` that docs/guide/user-guide.md (section 3, "The
  * order of properties") promises. Checks 52 and 53 of `ap0/phase1-checks` pin it on the JVM, in a native image, on
  * Scala.js and on Scala Native; the generated code and the decoded model are pinned by the golden oracle
  * `ap0/phase1-metadata`. The names are chosen so that no rule coincides with alphabetical order.
  */

/** A case class: its constructor's parameters in order, then its body in declaration order. */
final case class OrderedCase(zulu: Int, alpha: String, mike: Boolean):
  def yankee: Int   = zulu * 2
  val bravo: String = alpha + "!"

/** Constructor `val`s and `var`s of every parameter clause in order (a plain parameter is no property), then the body
  * in declaration order, whatever kind each member is; a method with parameters is no property.
  */
class OrderedBody(val zulu: Int, plain: Int, var alpha: String)(val mike: Long):
  def yankee: Int             = zulu + plain
  val bravo: String           = "b"
  var xray: Int               = 0
  lazy val charlie: Int       = 3
  def whiskey: Int            = xray
  def whiskey_=(v: Int): Unit = xray = v
  def delta(x: Int): Int      = x
  val echo: Int               = 5

/** With `derives PrivateAccess` (ADR-027) private members are properties too, each in its place in the declaration. */
class OrderedPrivate(private val zulu: Int, val alpha: Int) derives PrivateAccess:
  val mike: Int          = 1
  private var bravo: Int = 2
  def yankee: Int        = zulu + bravo

/** An object: its body in declaration order. */
object OrderedSettings:
  val zulu: Int  = 1
  def alpha: Int = 2
  var mike: Int  = 3

/** A described base class: its properties follow those of a subclass. */
open class OrderedEntity(val id: Long):
  val createdBy: String = "system"
  def label: String     = "entity " + id

/** Validation's example (RR-V4): `title body`, then the base class's `id createdBy`. The overriding `label` stands in
  * the subclass's place; the base class's `label` is left out.
  */
class OrderedArticle(val title: String, val body: String, id: Long) extends OrderedEntity(id):
  override def label: String = "article " + title

/** Two described base classes: the nearer one first, then its own base class. */
class OrderedFeatured(heading: String) extends OrderedArticle(heading, "featured", 0L):
  val rank: Int = 1

/** Described traits: after the class's own properties, in linearisation order, which puts the trait mixed in last
  * first. A member the class implements (`name`) stands in the class's place.
  */
trait OrderedNamed:
  def name: String
  val nickname: String = "n"

trait OrderedTimestamped:
  val created: Long = 0L
  def age: Long     = 1L

class OrderedPerson(val name: String) extends OrderedNamed, OrderedTimestamped:
  val email: String = "e"

/** The example of the user guide: a described base class and a described trait. The trait comes first: it is nearer
  * in the linearisation (`OrderedPost, OrderedTimestamped, OrderedEntity`).
  */
class OrderedPost(val title: String, val body: String, id: Long) extends OrderedEntity(id), OrderedTimestamped:
  override def label: String = "post " + title

/** A diamond: every described base class once, in linearisation order. */
trait OrderedBase:
  def base: Int = 0

trait OrderedLeft extends OrderedBase:
  def left: Int = 1

trait OrderedRight extends OrderedBase:
  def right: Int = 2

class OrderedDiamond extends OrderedLeft, OrderedRight:
  def own: Int = 3

/** An ancestor without descriptor (qualified private, 7.4): its members are flattened into the first described
  * subclass and belong to that class's declared properties, after its own and before those of its described base
  * classes, although `OrderedTimestamped` comes before it in the linearisation.
  */
private[p1] trait OrderedAudited:
  def auditor: String = "a"
  val revisionNo: Int = 0

class OrderedRecord extends OrderedAudited, OrderedTimestamped:
  val payload: String = "p"
