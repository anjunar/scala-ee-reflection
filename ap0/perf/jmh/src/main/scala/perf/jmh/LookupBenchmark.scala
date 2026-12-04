package perf.jmh

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import com.anjunar.scalaee.reflection.*

/** Phase 6b, 14.4 "Lookup": the registry's queries, warm, against a hash map lookup. The registry holds the synthetic
  * module (1,112 classes), the extension corpus and the 6b fixture (`perf`): `find` by name (hit and miss), `forClass`,
  * `Reflection.of` (by type token), `annotatedWith` with 16 results (`perf.Marked`) and with 1,112 (`synth.base.Tag`),
  * `subtypesOf` without type arguments (64 results, `perf.mega.Shape`) and with one (`synth.base.Repo[C0500]`, decided
  * by conformance). The baseline is `java.util.HashMap.get` over the same names. Run with `-prof gc`.
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
class LookupBenchmark:

  var registry: ClassRegistry                                = null
  var map: java.util.HashMap[String, ClassDescriptor[?]]    = null
  var hit: String                                            = "synth.p5.C0500"
  var miss: String                                           = "synth.p5.Missing"
  var cls: Class[?]                                          = classOf[perf.Counter]

  @Setup
  def setup(): Unit =
    registry = Reflection.registry
    map = new java.util.HashMap[String, ClassDescriptor[?]]()
    registry.classes.foreach(d => map.put(d.fullName, d))
    if registry.find(hit).isEmpty then throw new IllegalStateException("the synthetic module is not on the class path")
    if registry.annotatedWith[synth.base.Tag].size < 1000 then throw new IllegalStateException("annotatedWith[Tag] is too small")

  @Benchmark def hashMap_get(): AnyRef                 = map.get(hit)
  @Benchmark def find_hit(): Option[ClassDescriptor[?]]  = registry.find(hit)
  @Benchmark def find_miss(): Option[ClassDescriptor[?]] = registry.find(miss)
  @Benchmark def forClass(): Option[ClassDescriptor[?]] = registry.forClass(cls)
  @Benchmark def of_typeToken(): ClassDescriptor[?]     = Reflection.of[perf.Counter]
  @Benchmark def annotatedWith_16(): Seq[ClassDescriptor[?]]   = registry.annotatedWith[perf.Marked]
  @Benchmark def annotatedWith_1112(): Seq[ClassDescriptor[?]] = registry.annotatedWith[synth.base.Tag]
  @Benchmark def subtypesOf_64(): Seq[ClassDescriptor[?]]      = registry.subtypesOf[perf.mega.Shape]
  @Benchmark def subtypesOf_applied(): Seq[ClassDescriptor[?]] = registry.subtypesOf[synth.base.Repo[synth.p5.C0500]]
