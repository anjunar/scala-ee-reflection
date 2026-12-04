package p4

/** The shape of `scala.collection.IterableOps`. */
trait Ops[+A, +CC[_], +C]:
  def first: A
  def size: Int

/** A higher-kinded type parameter whose bound refers to the class's own parameters, as in
  * `scala.collection.IterableFactoryDefaults` (R113 before phase 6): `classOf[Seqish[?, ?]]` does not type-check, the
  * class literal is `Seqish[?, [L0_0] =>> Nothing]`.
  */
trait Seqish[A, CC[x] <: Ops[x, CC, CC[x]]] extends Ops[A, CC, CC[A]]:
  def again: CC[A]
  def sameSize(other: CC[A]): Boolean = other.size == size

final class Box1[A](val first: A) extends Seqish[A, Box1]:
  def again: Box1[A] = Box1(first)
  def size: Int = 1
