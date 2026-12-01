package fx.generics

class Box[T](val value: T):
  def get: T = value
  def map[U](f: T => U): Box[U] = Box(f(value))
  def replace(v: T): Box[T] = Box(v)
  def arr(xs: Array[T]): Int = xs.length
  def same[S <: T](s: S): S = s

class NumBox[N <: Number](val n: N):
  def int: Int = n.intValue
  def put(m: N): NumBox[N] = NumBox(m)

class Signatures:
  def upper[A <: CharSequence](a: A): A = a
  def upperNum[A <: Number](a: A): Int = a.intValue
  def lower[A >: String](a: A): A = a
  def fbound[A <: Comparable[A]](a: A, b: A): Int = a.compareTo(b)
  def interBound[A <: CharSequence & Comparable[String]](a: A): A = a
  def union(x: Int | String): String = x.toString
  def union2(x: String | StringBuilder): CharSequence = x
  def union3(x: java.util.ArrayList[String] | java.util.LinkedList[String]): Int = x.size
  def unionResult(b: Boolean): Int | String = if b then 1 else "s"
  def inter(x: Runnable & AutoCloseable): Unit = ()
  def inter2(x: AutoCloseable & Runnable): Unit = ()
  def higher[F[_]](f: F[Int]): F[Int] = f
  def nullable(s: String | Null): Int = 0
  def generic2[A, B](a: A, b: B): (A, B) = (a, b)
  def wildcard(xs: List[?]): Int = xs.size
  def tuple(t: (Int, String)): Int = t._1
  def func(f: Int => String): String = f(1)
  def ctxFunc(f: Int ?=> String): String = f(using 1)
  def seqs(xs: Seq[Int], ys: scala.collection.mutable.Seq[Int]): Int = xs.size + ys.size
  def any(a: Any, b: AnyRef, c: AnyVal, d: Matchable): Int = 0
  def singleton(x: "lit"): Int = 0
  def alias(x: Signatures.Name): Signatures.Name = x
  def javaList(xs: java.util.List[String]): Int = xs.size
  def refined(x: CharSequence { def length(): Int }): Int = 0

object Signatures:
  type Name = String
