import java.io.File
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.jar.JarFile

import sbt.*
import sbt.Keys.*

/** 1.0.1, RR-V6 of Scala EE Validation (docs/guide/release.md, section 1): the git commit a published artifact was built
  * from, recorded in its JAR manifest as `Git-Revision`.
  *
  * The value is `git rev-parse --verify HEAD^{commit}` in the build's base directory, the full commit id, and `unknown`
  * where that fails: no git on the path, a checkout without `.git` (a source archive), git refusing the directory. It
  * names the commit checked out when the JAR is packaged; uncommitted changes are not recorded. It is not compiled into
  * any class, TASTy or generated source, so the class files, the generated files that CI compares across Linux and
  * Windows and the regeneration checks of the incremental scenarios do not depend on it; two builds of one commit write
  * the same manifest.
  */
object GitRevision {

  /** The manifest attribute. */
  val Attribute = "Git-Revision"

  /** The value where git cannot name the commit. */
  val Unknown = "unknown"

  // Not @transient: sbt 2 leaves a transient key out of the cache input of every task that reads it, and the
  // packageOptions appended below are cached tasks, so a new commit would replay the previous attribute, and with it the
  // previous JAR (found by gitRevisionCheck). As a cache input, the revision's value is part of their key.
  val gitRevision                 = taskKey[String]("The commit the build is made from (git rev-parse HEAD), or \"unknown\" without git: the Git-Revision attribute of the published JARs (RR-V6)")
  @transient val gitRevisionCheck = taskKey[Unit]("RR-V6: every published project's main, sources and Scaladoc JAR records the build's commit as Git-Revision; without git the value is \"unknown\"")

  private val CommitId = "[0-9a-f]{40}|[0-9a-f]{64}".r

  /** The commit checked out in `dir`, or [[Unknown]]. `git` is the command (a test passes one that does not exist). */
  def of(dir: File, git: String = "git", environment: Map[String, String] = Map.empty): String =
    try {
      val pb = new ProcessBuilder(git, "rev-parse", "--verify", "--quiet", "HEAD^{commit}")
        .directory(dir)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
      environment.foreach { case (k, v) => pb.environment().put(k, v) }
      val p = pb.start()
      p.getOutputStream.close()
      val out = new String(p.getInputStream.readAllBytes(), UTF_8).trim
      if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); Unknown }
      else if (p.exitValue() == 0 && CommitId.pattern.matcher(out).matches) out
      else Unknown
    } catch { case _: java.io.IOException | _: SecurityException => Unknown }

  /** The build-wide task, bare in build.sbt. Uncached: it has no input that changes with a commit, so sbt 2's action
    * cache would otherwise replay the first value it computed. One git call per command.
    */
  lazy val buildSetting: Setting[?] = ThisBuild / gitRevision := Def.uncached(of((ThisBuild / baseDirectory).value))

  /** For every published project (ReflectionBuild.publishedProjects): the attribute in its main, sources and Scaladoc
    * JARs. Each append is a cached task whose key includes the revision's value (gitRevision is not transient), and
    * sbt's packaging task is cached by its configuration, which includes the manifest attributes, so a new commit
    * packages a new JAR and an old one is not replayed; gitRevisionCheck fails on a JAR with another revision.
    */
  lazy val manifestSettings: Seq[Setting[?]] = Seq(
    Compile / packageBin / packageOptions += Pkg.ManifestAttributes(Attribute -> gitRevision.value),
    Compile / packageSrc / packageOptions += Pkg.ManifestAttributes(Attribute -> gitRevision.value),
    Compile / packageDoc / packageOptions += Pkg.ManifestAttributes(Attribute -> gitRevision.value)
  )

  private def attributeOf(jar: File): Option[String] = {
    val j = new JarFile(jar)
    try Option(j.getManifest).flatMap(m => Option(m.getMainAttributes.getValue(Attribute)))
    finally j.close()
  }

  /** The root's check (CI's plugin job): the main, sources and Scaladoc JARs of every published project carry the
    * build's revision, which on a checkout is a commit id; git in a directory outside any repository, and a git
    * command that does not exist, give [[Unknown]].
    */
  def checkSettings(projects: Seq[String]): Seq[Setting[?]] = Seq(
    gitRevisionCheck := Def.uncached {
      val converter = fileConverter.value
      val expected  = gitRevision.value
      val log       = streams.value.log
      val base      = (ThisBuild / baseDirectory).value
      val out       = base / "target" / "git-revision" / "git-revision-check.txt"
      val packaged = projects.flatMap { id =>
        Seq(
          Def.task(id + " main" -> (LocalProject(id) / Compile / packageBin).value),
          Def.task(id + " sources" -> (LocalProject(id) / Compile / packageSrc).value),
          Def.task(id + " scaladoc" -> (LocalProject(id) / Compile / packageDoc).value)
        )
      }.join.value
      val jars    = packaged.map { case (label, ref) => label -> converter.toPath(ref).toFile }
      val outside = Files.createTempDirectory("git-revision-check").toFile
      val noRepo =
        try of(outside, environment = Map("GIT_CEILING_DIRECTORIES" -> outside.getParentFile.getAbsolutePath))
        finally IO.delete(outside)
      val noGit = of(base, git = "git-command-that-does-not-exist")
      val rows  = jars.map { case (label, jar) => (label, jar, attributeOf(jar)) }
      val wrong = rows.filterNot(_._3.contains(expected))
      val lines =
        Seq(
          s"RR-V6: $Attribute of the build: $expected (a commit id: ${CommitId.pattern.matcher(expected).matches})",
          s"outside any repository: $noRepo; without git: $noGit"
        ) ++ rows.map { case (label, jar, value) => f"$label%-48s ${value.getOrElse("<missing>")}%s  ${jar.getName}" } ++
          Seq(s"result: ${if (wrong.isEmpty && noRepo == Unknown && noGit == Unknown && expected != Unknown) "PASS" else "FAIL"} (${rows.size} JARs, ${wrong.size} without the build's revision)")
      IO.write(out, lines.mkString("", "\n", "\n"))
      lines.foreach(l => log.info("[git-revision] " + l))
      if (wrong.nonEmpty || noRepo != Unknown || noGit != Unknown || expected == Unknown) sys.error("git revision check failed; see " + out)
    }
  )
}
