package synth.base

trait Repo[T]:
  def find(id: Long): Option[T] = None
  def all: List[T] = Nil
