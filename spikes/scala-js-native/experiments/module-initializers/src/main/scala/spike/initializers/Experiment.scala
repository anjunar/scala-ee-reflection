package spike.initializers

import scala.collection.mutable.ArrayBuffer

/** Question 3, linker-level option: Scala.js module initializers. Each "module" contributes a registration entry point;
  * the build adds one `ModuleInitializer` per module to the linker configuration (build.sbt, project
  * experimentInitializersJS). Nothing refers to the modules statically. Does the registry see them, and in which order
  * relative to `main`?
  */
abstract class FakeModule:
  def id: String

object Modules:
  val registered = ArrayBuffer.empty[FakeModule]
  def register(m: FakeModule): Unit =
    println("register " + m.id + " (registry seen by main so far: " + registered.map(_.id).mkString(",") + ")")
    registered += m

final class DomainModule extends FakeModule:
  def id = "com_anjunar_ap0_domain"

final class AppModule extends FakeModule:
  def id = "com_anjunar_ap0_app"

/** What the generator would add per module: a registration entry point. */
object RegisterDomain:
  def main(): Unit = Modules.register(new DomainModule)

object RegisterApp:
  def main(): Unit = Modules.register(new AppModule)

object Main:
  def main(args: Array[String]): Unit =
    println("main: modules " + Modules.registered.map(_.id).mkString(", "))
