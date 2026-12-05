import sbt.*
import sbt.Keys.*

import com.typesafe.tools.mima.core.{Problem, ProblemFilters}
import com.typesafe.tools.mima.plugin.MimaPlugin.autoImport.*

/** 6c (docs/phase6/freeze.md, work item 4; docs/guide/compatibility.md): the API is frozen at 1.0.0. Every later release
  * keeps the binary (MiMa) and TASTy (TASTy-MiMa) compatibility of the api, the test kit and the sbt plugin with every
  * published 1.x release, by the rule of docs/guide/compatibility.md. The baselines are a set of published versions, one
  * per line in project/compatibility-baselines.txt, which scripts/verify-compatibility.ps1 reads as well (review finding
  * F7). Until 1.0.0 is published, the script publishes the baseline into a scratch Ivy home, from which these resolve it.
  * The runtime is no API: its contract is the service it registers and the ABI of generated code, which
  * scripts/verify-abi-compat.ps1 checks.
  */
object Compatibility {

  def baselines(root: File): Seq[String] =
    IO.readLines(root / "project" / "compatibility-baselines.txt").map(_.trim).filter(l => l.nonEmpty && !l.startsWith("#"))

  /** MiMa and TASTy-MiMa against every version of `baselines`. The api's package `internal` holds the macro
    * implementations (run by the compiler), the specification codec and the platform seam of discovery. Only the api
    * itself and the runtime and generator of the same release use it, never applications, frameworks or generated code
    * (docs/guide/compatibility.md: api and runtime come from one release, which the runtime checks at start-up), so its
    * changes are accepted.
    */
  def settings(internalPackages: Seq[String]): Seq[Setting[?]] = TastyMima.settings ++ Seq(
    mimaPreviousArtifacts := baselines((ThisBuild / baseDirectory).value).map(v => organization.value %% moduleName.value % v).toSet,
    mimaBinaryIssueFilters ++= internalPackages.map(p => ProblemFilters.exclude[Problem](p + ".*")),
    TastyMima.tastyMiMaPreviousArtifacts       := baselines((ThisBuild / baseDirectory).value).map(v => organization.value %% moduleName.value % v).toSet,
    TastyMima.tastyMiMaArtifactPrivatePackages := internalPackages,
    // 6c, section B: artifact-private covers only `private[pkg]` members that name those packages; the public members of
    // `internal` (and `private[reflection]` ones such as the generated ReleaseInfo, whose literal type changes with every
    // version) are excluded as MiMa excludes them.
    TastyMima.tastyMiMaProblemFilters := internalPackages.map(_ + ".*")
  )

  /** TASTy-MiMa for a Scala.js row (a nit of the review of f88b1ee, docs/phase6/freeze.md): the TASTy of the published
    * `<name>_sjs1_3` against the same baselines. MiMa runs on the JVM rows only, whose class files come from the same
    * shared sources; the Scala Native rows are not checked (docs/guide/compatibility.md says what is).
    */
  def jsSettings(internalPackages: Seq[String]): Seq[Setting[?]] = TastyMima.settings ++ Seq(
    TastyMima.tastyMiMaPreviousArtifacts       := baselines((ThisBuild / baseDirectory).value).map(v => organization.value % (moduleName.value + "_sjs1_3") % v).toSet,
    TastyMima.tastyMiMaArtifactPrivatePackages := internalPackages,
    TastyMima.tastyMiMaProblemFilters          := internalPackages.map(_ + ".*")
  )

  /** 6c: binary and TASTy compatibility of the sbt plugin with the published releases, for the plugins of downstream
    * frameworks that require it (docs/guide/framework-authors.md). Published as an sbt 2 plugin,
    * sbt-scala-ee-reflection_sbt2_3. Review finding F11: the package sbt.internal and reflectionBench are no contract.
    */
  lazy val pluginSettings: Seq[Setting[?]] = Seq(
    mimaPreviousArtifacts := baselines((ThisBuild / baseDirectory).value).map(v => organization.value % "sbt-scala-ee-reflection_sbt2_3" % v).toSet,
    mimaBinaryIssueFilters ++= Seq(
      ProblemFilters.exclude[Problem]("com.anjunar.scalaee.reflection.sbt.internal.*"),
      ProblemFilters.exclude[Problem]("com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.reflectionBench"),
      ProblemFilters.exclude[Problem]("com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.releaseMismatch")
    )
  ) ++ TastyMima.settings ++ Seq(
    TastyMima.tastyMiMaPreviousArtifacts      := baselines((ThisBuild / baseDirectory).value).map(v => organization.value % "sbt-scala-ee-reflection_sbt2_3" % v).toSet,
    TastyMima.tastyMiMaArtifactPrivatePackages := Seq("com.anjunar.scalaee.reflection.sbt.internal"),
    // The whole of sbt.internal, as for MiMa: artifact-private alone leaves its public members checked (6c, section B:
    // the generated PluginInfo.version has a literal type that changes with every version).
    TastyMima.tastyMiMaProblemFilters          := Seq("com.anjunar.scalaee.reflection.sbt.internal.*", "com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.reflectionBench", "com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.releaseMismatch"),
    TastyMima.tastyMiMaPreviousWithProvided    := true
  )
}
