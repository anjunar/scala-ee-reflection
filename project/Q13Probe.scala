import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.Keys.*
import sbt.util.Logger

import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.autoImport.*
import com.anjunar.scalaee.reflection.sbt.internal.GeneratorRunner

/** Phase 3, milestone 8 (Q-13): what extraction limited to the recompiled classes could save on an edit.
  *
  * The generator runs in a warm, cached class loader (as the plugin runs it) over the whole class directory of a module
  * and over copies holding only 1, 10 and 100 of its TASTy files, the rest of the module on the inspector's class path.
  * A run over k files is the floor of a partial run that re-extracts k classes: it pays the inspector's start, reads
  * k files and describes k classes, but neither merges with earlier results nor finds the classes a change affects
  * beyond the recompiled ones (subclasses, users of a changed annotation, the module index). Five runs each after three
  * warm-up runs; medians.
  */
object Q13Probe {

  @transient val q13Probe = taskKey[Unit]("Q-13: generator time over the whole module and over 1, 10 and 100 of its TASTy files, warm class loader")

  def run(classDir: Path, deps: Seq[Path], generator: Seq[(Path, String)], moduleId: String, out: File, log: Logger): Unit = {
    IO.delete(out)
    IO.createDirectory(out)
    val all = {
      val s = Files.walk(classDir)
      try s.iterator.asScala.filter(_.toString.endsWith(".tasty")).toVector.sortBy(_.toString)
      finally s.close()
    }
    def subset(k: Int): Path =
      if (k >= all.size) classDir
      else {
        val dir = out.toPath.resolve(s"subset-$k")
        // Evenly spread over the module, so that a subset is not one package.
        val step = all.size.toDouble / k
        (0 until k).map(i => all((i * step).toInt)).foreach { f =>
          val target = dir.resolve(classDir.relativize(f))
          Files.createDirectories(target.getParent)
          Files.copy(f, target)
        }
        dir
      }
    def once(dir: Path, tag: String, i: Int): (Long, Long) = {
      val root = out.toPath.resolve("runs").resolve(s"$tag-$i")
      val args = Seq(
        "--classes", dir.toString,
        "--classpath", (classDir +: deps).map(_.toString).mkString(java.io.File.pathSeparator),
        "--sources-out", root.resolve("src").toString,
        "--resources-out", root.resolve("res").toString,
        "--module-id", moduleId
      )
      val t0  = System.nanoTime()
      val res = GeneratorRunner.run(generator, args, fork = false)._2
      val ms  = (System.nanoTime() - t0) / 1000000
      if (res.startsWith("error")) sys.error(res)
      val own = """generator-ms=(\d+)""".r.findFirstMatchIn(res).map(_.group(1).toLong).getOrElse(-1L)
      IO.delete(root.toFile)
      (ms, own)
    }
    val lines = Seq.newBuilder[String]
    lines += s"Q-13 probe: module $moduleId, ${all.size} TASTy files; generator in a warm class loader; 3 warm-up and 5 measured runs per set"
    for (k <- Seq(all.size, 100, 10, 1)) {
      val dir = subset(k)
      (1 to 3).foreach(i => once(dir, s"warm-$k", i))
      val runs = (1 to 5).map(i => once(dir, s"k-$k", i))
      val calls = runs.map(_._1).sorted
      val owns  = runs.map(_._2).sorted
      lines += f"$k%5d TASTy files: generator-ms median ${owns(2)}%5d (${owns.mkString(", ")}); call median ${calls(2)}%5d ms"
    }
    val text = lines.result()
    IO.write(out / "q13-probe.txt", text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[q13] " + l))
  }

  /** The root's `q13Probe` (phase 3, milestone 8, Q-13): the generator over the synthetic module and over 1, 10 and 100
    * of its TASTy files.
    */
  lazy val settings: Seq[Setting[?]] = Seq(
    q13Probe := Def.uncached {
      val c = fileConverter.value
      val _ = (LocalProject("ap0Synthetic") / Compile / compile).value
      Q13Probe.run(
        (LocalProject("ap0Synthetic") / Compile / classDirectory).value.toPath,
        (LocalProject("ap0Synthetic") / Reflect / reflectionDependencyClasspath).value.map(c.toPath(_)),
        ((LocalProject("ap0Synthetic") / Reflect / reflectionGeneratorClasspath).value ++ (LocalProject("ap0Synthetic") / reflectionToolClasspath).value).map(r => (c.toPath(r), r.contentHashStr)),
        (LocalProject("ap0Synthetic") / Reflect / reflectionModuleId).value,
        target.value / "ap0" / "q13",
        streams.value.log
      )
    }
  )
}
