import sbt.*

/** Phase 3: the plugin is `com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin` (module sbt-scala-ee-reflection/,
  * compiled into this metabuild by project/plugins.sbt). This alias keeps `enablePlugins(ReflectionPlugin)` working for
  * fixture blocks written before the extraction (the phase-2 branch adds such blocks at the end of build.sbt); it enables
  * the plugin and adds nothing. Remove it once no block uses it.
  */
object ReflectionPlugin extends AutoPlugin {
  override def requires = com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin
  override def trigger  = noTrigger
}
