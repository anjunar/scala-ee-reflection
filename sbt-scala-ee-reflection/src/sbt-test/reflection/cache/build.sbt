// Phase 3, milestones 2 and 5 (Q-22, A-18): the generator task declares one archive as its output; a return to a state
// built before restores the generated sources from that archive, and so does a build that finds everything in another
// cache store. The "remote" cache is a second disk store in a directory of its own, shared by both stores' users: the
// cacheStores setting of sbt 2 takes any number of stores, written to all of them and read from the first that has an
// entry. A gRPC remote cache (Bazel's remote API) is the same interface over the network and is not tested here.
import sbt.util.DiskActionCacheStore

ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

Global / cacheStores := {
  val c = fileConverter.value
  List(
    DiskActionCacheStore(localCacheDirectory.value.toPath, c),
    DiskActionCacheStore((file(".").getAbsoluteFile / "shared-cache").toPath, c)
  )
}

lazy val lib = project
  .in(file("."))
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(run / fork := true)

// How the generated directories got their content: "generated" (the generator ran) or "restored" (extracted from the
// archive sbt restored from a cache store).
InputKey[Unit]("expectOutputs") := {
  val expected = complete.DefaultParsers.spaceDelimited("<generated|restored>").parsed.head
  val marker   = (Reflect / reflectionArchive).value.toPath.resolveSibling((Reflect / reflectionArchive).value.getName + ".extracted")
  val how      = sbt.io.IO.readLines(marker.toFile).drop(1).headOption.getOrElse("")
  if how != expected then sys.error(s"outputs are '$how', expected '$expected' ($marker)")
}

// The generated metadata of lib.Side names this member.
InputKey[Unit]("expectMember") := {
  val name      = complete.DefaultParsers.spaceDelimited("<member>").parsed.head
  val generated = (Reflect / reflectionSourceOutput).value / "lib" / "Side$$Reflection.scala"
  if !sbt.io.IO.read(generated).split("\\W+").contains(name) then sys.error(s"$generated does not name '$name'")
}
