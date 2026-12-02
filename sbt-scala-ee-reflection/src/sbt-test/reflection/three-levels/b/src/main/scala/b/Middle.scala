package b

@a.Tag("ranked")
trait Ranked:
  def rank: Int = 1

class Middle(id: Long, val level: Int) extends a.Base(id):
  def name: String = "middle"
