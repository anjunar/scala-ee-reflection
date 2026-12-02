package app

import com.anjunar.scalaee.reflection.*
import lib.money.Money

object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    val names    = registry.classes.map(_.fullName)
    println("modules: " + registry.modules.map(m => m.id + " " + m.classes.map(_.value).mkString("[", ",", "]")).mkString("; "))
    val money = Reflection.of[Money]
    val m     = money.constructors.head.newInstance(5L, "EUR")
    val plus  = money.methodsNamed("plus").head.invoke(m, Money(2L, "EUR"))
    val moved = money.property("amount").get.asInstanceOf[Property[Money, Long]].updated(m, 9L)
    println("adopted: " + names.filter(_.startsWith("lib.")).mkString(", ") + "; plus -> " + plus + "; updated -> " + moved)
    val appModule = registry.modules.find(_.id == "com_example_app").get
    val ok =
      names.contains("lib.money.Money") && names.contains("lib.money.Rates") && !names.contains("lib.other.Ignored") &&
        plus == Money(7L, "EUR") && moved == Money(9L, "EUR") &&
        // owner.Thing is described by its own module, not adopted by app
        !appModule.classes.exists(_.value.startsWith("owner/")) && names.contains("owner.Thing")
    if !ok then System.exit(1)
