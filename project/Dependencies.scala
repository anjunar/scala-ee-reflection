import sbt.*

/** The library dependencies of build.sbt (as `Dependencies` of the owner's anjunar stack). The sbt plugins are in
  * project/plugins.sbt.
  */
object Dependencies {

  /** The unit tests of api, runtime, testkit and generator. */
  val munit = "org.scalameta" %% "munit" % "1.2.0"

  /** The inspector (and with it the compiler) of the processed module's Scala version, which the build integration
    * supplies at run time (ReflectTool configuration): the generator declares it `Provided` (12.1, A-6).
    */
  def tastyInspector(scalaVersion: String) = "org.scala-lang" %% "scala3-tasty-inspector" % scalaVersion

  /** Two libraries of the corpus run (ap0Corpus), whose TASTy files the generator reads as adopted types. */
  def scala3Compiler(scalaVersion: String) = "org.scala-lang" %% "scala3-compiler" % scalaVersion
  val scalatestCore                        = "org.scalatest" %% "scalatest-core" % "3.2.20"
}
