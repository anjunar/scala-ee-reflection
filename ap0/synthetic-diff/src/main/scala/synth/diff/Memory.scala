package synth.diff

import java.lang.management.ManagementFactory

import scala.jdk.CollectionConverters.*

import anjunar.reflection.*

/** Memory of the registry, AP0-R prototype (docs/ap0r/prototype.md): heap retained after every descriptor of the
  * synthetic module has been materialised (members decoded) and one member of each class resolved and executed
  * (the primary constructor, or the object instance), measured as the difference of used heap after full collections;
  * plus the metaspace and the number of loaded classes, where the static backend's generated classes go.
  *
  * Run on the JVM with `-XX:+UseSerialGC` for stable numbers. The instances created are not retained; the registry is
  * (it is a singleton).
  */
object Memory:

  @volatile private var keep: Any = null

  def main(args: Array[String]): Unit =
    val classLoading = ManagementFactory.getClassLoadingMXBean
    // load the API and the Scala collections used below before the baseline
    keep = Vector(1, 2, 3).map(_ + 1).toList
    val (heap0, meta0, classes0) = (usedHeap(), metaspace(), classLoading.getLoadedClassCount)

    val registry  = Reflection.registry
    val described = registry.classes
    val (heap1, meta1, classes1) = (usedHeap(), metaspace(), classLoading.getLoadedClassCount)

    var members  = 0
    var resolved = 0
    described.foreach { d =>
      members += d.constructors.size + d.properties.size + d.methods.size
      val executed = d match
        case o: ObjectDescriptor[?] => scala.util.Try(o.instance).isSuccess
        case _ =>
          d.primaryConstructor.exists { c =>
            scala.util.Try(c.newInstance(c.parameters.map(p => Calls.sampleFor(registry, p.runtimeClass))*)).isSuccess
          }
      if executed then resolved += 1
    }
    val (heap2, meta2, classes2) = (usedHeap(), metaspace(), classLoading.getLoadedClassCount)
    keep = registry
    val backend = registry.modules.map(_.backend).distinct.mkString("+")
    println(s"memory, backend $backend: ${described.size} classes, $members members materialised, $resolved classes with one member executed")
    println(f"registry bootstrap:          heap ${(heap1 - heap0) / 1024.0}%10.1f KiB, metaspace ${(meta1 - meta0) / 1024.0}%10.1f KiB, classes loaded ${classes1 - classes0}")
    println(f"after materialisation:       heap ${(heap2 - heap0) / 1024.0}%10.1f KiB, metaspace ${(meta2 - meta0) / 1024.0}%10.1f KiB, classes loaded ${classes2 - classes0}")
    println(f"per described class:         heap ${(heap2 - heap0) / 1024.0 / described.size}%10.2f KiB, metaspace ${(meta2 - meta0) / 1024.0 / described.size}%10.2f KiB")

  private def usedHeap(): Long =
    var i = 0
    while i < 4 do
      System.gc()
      Thread.sleep(50)
      i += 1
    ManagementFactory.getMemoryMXBean.getHeapMemoryUsage.getUsed

  private def metaspace(): Long =
    ManagementFactory.getMemoryPoolMXBeans.asScala.filter(p => p.getName == "Metaspace" || p.getName == "Compressed Class Space")
      .map(_.getUsage.getUsed).sum
