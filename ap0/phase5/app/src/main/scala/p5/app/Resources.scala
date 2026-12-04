package p5.app

/** Phase 6a (CDI requirement RR-15, Q-43): a producer of a JDK interface. `reflectionAdopt := Seq("java.io.Closeable")`
  * describes `java.io.Closeable` from its class file in this module, and with it `java.lang.AutoCloseable`, which it
  * extends; the producer's result type requests the shape [java.io.Closeable].
  */
object ResourceProducer:
  @p5.lib.Produced def resource: java.io.Closeable = new TrackedResource

/** Counts its closes. */
final class TrackedResource extends java.io.Closeable:
  @volatile var closes: Int = 0
  def close(): Unit = closes += 1
