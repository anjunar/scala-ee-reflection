package conformance

import fx.px.*
import fx.values.Meters
import java.lang.reflect.{InvocationHandler, InvocationTargetException, Method as JMethod}
import rt.Registry

/** Part 2, point 9, isolated for the registration ablation: targets are created with `new`, so the only reflection in
  * this program is the proxy shape and `Method.invoke` on the `Method` the proxy passes. Built as a native image against
  * fixture JARs whose generated metadata leaves out one kind of registration at a time (ablate.ps1).
  */
object ProxyMain:
  private def outcome(body: => Any): String =
    val s =
      try "= " + String.valueOf(body)
      catch case e: Throwable => "! " + e.getClass.getName + ": " + e.getMessage
    s.replaceAll("\\s*\\R\\s*", " ")

  def main(args: Array[String]): Unit =
    val reg = Registry.load(getClass.getClassLoader)
    def handler(target: AnyRef): InvocationHandler = (_: AnyRef, m: JMethod, a: Array[AnyRef]) =>
      try m.invoke(target, (if a == null then Array.empty[AnyRef] else a)*)
      catch case e: InvocationTargetException => throw e.getCause
    def line(label: String)(body: => Any): Unit = println(label + " " + outcome(body))
    var repo: UserRepo = null
    var dog: Dog = null
    line("create UserRepo proxy") { repo = reg.newProxy(Seq("fx.px.UserRepo"), handler(new UserRepoImpl)).asInstanceOf[UserRepo]; "ok" }
    line("create Dog proxy") { dog = reg.newProxy(Seq("fx.px.Dog"), handler(DogImpl("rex"))).asInstanceOf[Dog]; "ok" }
    if repo != null then
      line("UserRepo.save(String)")(repo.save("a"))
      line("Base.save(Object) through Base[String]")((repo: Base[String]).save("b"))
      line("Base.describe() concrete trait method")(repo.describe)
      line("UserRepo.find(int)")(repo.find(1))
      line("UserRepo.origin() trait val")(repo.origin)
      line("UserRepo.note_=(String), note()") { repo.note = "m"; repo.note }
      line("UserRepo.length(double) value class")(repo.length(new Meters(2.0)))
      line("Object.equals")(repo.equals(repo))
      line("Object.hashCode")(repo.hashCode)
      line("Object.toString")(repo.toString)
    if dog != null then
      line("Dog.self() covariant, through Dog")(dog.self)
      line("Dog.self() covariant, through Animal")((dog: Animal).self)
      line("Animal.kind() inherited")(dog.kind)
      line("Dog.bark(int) concrete trait method")(dog.bark(1))
