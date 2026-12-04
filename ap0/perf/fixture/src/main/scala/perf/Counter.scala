package perf

/** Phase 6b (14.4 "Property access", 10.8 item 1): a class with primitive `var` properties next to a reference one, so
  * that the benchmarks can read and write an `Int` and a `Long` through descriptors, `Method.invoke` and `VarHandle`.
  */
final class Counter(var count: Int, var total: Long, var label: String):
  def add(a: Int): Int = { count += a; count }

/** An annotation for the lookup benchmarks (`annotatedWith`), on every fourth class of the shape family. */
final class Marked(val group: Int) extends scala.annotation.StaticAnnotation
