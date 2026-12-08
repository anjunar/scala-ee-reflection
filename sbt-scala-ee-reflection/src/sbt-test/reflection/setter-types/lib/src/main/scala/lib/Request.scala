package lib

/** The shape of Servlet's request (its S5): a setter of another type than its getter, and two that pair. */
trait Request:
  def characterEncoding: Option[String]
  def characterEncoding_=(encoding: String): Unit
  def name: String
  def name_=(value: String): Unit
  def tags: List[String]
  def tags_=(value: Seq[String]): Unit

final class SimpleRequest extends Request:
  private var encodingValue: Option[String] = None
  private var nameValue                    = ""
  private var tagsValue: List[String]      = Nil
  def characterEncoding: Option[String]           = encodingValue
  def characterEncoding_=(encoding: String): Unit = encodingValue = Some(encoding)
  def name: String                                = nameValue
  def name_=(value: String): Unit                 = nameValue = value
  def tags: List[String]                          = tagsValue
  def tags_=(value: Seq[String]): Unit            = tagsValue = value.toList
