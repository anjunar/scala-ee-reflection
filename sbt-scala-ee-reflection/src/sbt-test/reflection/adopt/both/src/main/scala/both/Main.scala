package both

import com.anjunar.scalaee.reflection.*

/** Two modules adopted lib.money.Money from the same version of lib: their descriptors have the same structural
  * fingerprint, so the registry starts and the first module in id order describes the class (9.6, phase 3 follow-up).
  */
object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    val owners   = registry.modules.filter(_.classes.exists(_.value == "lib/money/Money#")).map(_.id)
    val money    = registry.find("lib.money.Money")
    println("lib.money.Money described by: " + owners.mkString(", "))
    println("properties: " + money.map(_.properties.map(_.name).mkString(",")).getOrElse("none"))
    if owners != Seq("com_example_app") || money.isEmpty then System.exit(1)
