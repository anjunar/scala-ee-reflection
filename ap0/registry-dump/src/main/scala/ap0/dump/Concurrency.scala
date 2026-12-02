package ap0.dump

import java.util.concurrent.{CountDownLatch, CyclicBarrier, TimeUnit}
import java.util.concurrent.atomic.AtomicReferenceArray

import com.anjunar.scalaee.reflection.*

/** Concurrent first access (architecture document 9.7, 14.1 layer L5; docs/phase1/completion.md, milestone 5).
  *
  * 32 threads wait at a barrier and then make the process's first call to `Reflection.registry` at the same moment.
  * Each thread then visits every described class in its own order (rotated by the thread number): the descriptor by
  * name, by symbol and by run-time class, its constructors, properties and methods (which decode the specification on
  * first use), its effective annotations, and its members' effective annotations. The results must be one registry, one
  * descriptor per class whichever query found it, one published member list per class (the same instances), and equal
  * annotation views. Must run in a process of its own: only the first access is under test. One result line per check;
  * exit code 1 if one fails. The lines are identical on the JVM and in a native image.
  */
object Concurrency:

  final val Threads = 32

  /** What one thread saw. */
  final class Seen(val registry: ClassRegistry, val descriptors: Vector[ClassDescriptor[?]], val members: Vector[(AnyRef, AnyRef, AnyRef)], val annotations: Vector[String], val fields: Vector[AnyRef])

  def main(args: Array[String]): Unit =
    val barrier = new CyclicBarrier(Threads)
    val done    = new CountDownLatch(Threads)
    val seen    = new AtomicReferenceArray[Seen](Threads)
    val errors  = new AtomicReferenceArray[Throwable](Threads)
    var t       = 0
    while t < Threads do
      val n = t
      val thread = new Thread(() =>
        try
          barrier.await()
          val registry = Reflection.registry
          val names    = registry.classes.map(_.fullName).distinct
          val order    = names.drop(n % names.size) ++ names.take(n % names.size)
          val visited  = order.flatMap(name => registry.find(name).toList ++ registry.findObject(name).toList).distinct
          val byId     = visited.sortBy(_.id.value).toVector
          val again    = byId.map(d => registry.bySymbol(d.id).get)
          val viaClass = byId.map(d => registry.forClass(d.runtimeClass).get)
          if !byId.indices.forall(i => (again(i) eq byId(i)) && (viaClass(i) eq byId(i))) then
            throw new AssertionError("a query returned another descriptor instance in thread " + n)
          val members = byId.map(d => (d.constructors.asInstanceOf[AnyRef], d.properties.asInstanceOf[AnyRef], d.methods.asInstanceOf[AnyRef]))
          val annotations = byId.map { d =>
            d.id.value + " " + d.annotations.map(_.toString).mkString(",") + " | " +
              (d.properties ++ d.methods).map(m => m.name + m.annotations.map(_.toString).mkString("[", ",", "]")).mkString(" ")
          }
          // Phase 1b: fields are assembled on their own first use, also under the descriptor's lock.
          val fields = byId.map(d => d.fields.asInstanceOf[AnyRef])
          seen.set(n, new Seen(registry, byId, members, annotations, fields))
        catch case e: Throwable => errors.set(n, e)
        finally done.countDown()
      )
      thread.start()
      t += 1
    val finished = done.await(120, TimeUnit.SECONDS)

    var failed = 0
    def line(ok: Boolean, text: String): Unit =
      if !ok then failed += 1
      println((if ok then "[PASS] " else "[FAIL] ") + text)

    println(s"Concurrent first access: $Threads threads")
    val failures = (0 until Threads).flatMap(i => Option(errors.get(i)).map(e => s"thread $i: $e"))
    line(finished && failures.isEmpty, "every thread finished without an exception" + (if failures.isEmpty then "" else ": " + failures.mkString("; ")))
    val all = (0 until Threads).flatMap(i => Option(seen.get(i)))
    if all.size == Threads then
      val first = all.head
      line(all.forall(_.registry eq first.registry), "one registry instance")
      line(all.forall(s => s.descriptors.size == first.descriptors.size && s.descriptors.indices.forall(i => s.descriptors(i) eq first.descriptors(i))),
        s"identical descriptor instances for all ${first.descriptors.size} classes, whichever query found them")
      line(all.forall(s => s.members.indices.forall(i => (s.members(i)._1 eq first.members(i)._1) && (s.members(i)._2 eq first.members(i)._2) && (s.members(i)._3 eq first.members(i)._3))),
        "identical member lists (constructors, properties, methods) per class: the specification was published once")
      line(all.forall(_.annotations == first.annotations), "equal effective annotation views of classes and members")
      line(all.forall(s => s.fields.indices.forall(i => s.fields(i) eq first.fields(i))), "identical field lists per class (phase 1b)")
      val ids = first.descriptors.map(_.id.value)
      println(s"classes: ${ids.size}, from ${ids.headOption.getOrElse("-")} to ${ids.lastOption.getOrElse("-")}")
    else line(false, s"only ${all.size} of $Threads threads reported")
    println(s"Summary: ${if failed == 0 then "all checks passed" else s"$failed check(s) failed"}")
    if failed > 0 then System.exit(1)
