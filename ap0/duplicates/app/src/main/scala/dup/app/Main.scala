package dup.app

import com.anjunar.scalaee.reflection.*

/** 9.6 at run time, with modules the plugin generated. dup.lib.Shared is described by its owning module
  * (com_anjunar_ap0_dup_owner) and adopted by com_anjunar_ap0_dup_a and com_anjunar_ap0_dup_b: the owner's descriptor
  * wins. dup.lib.Common is adopted by both with the same fingerprint: the first in id order wins. No warning.
  */
object Main:
  def main(args: Array[String]): Unit =
    val registry = Reflection.registry
    registry.modules.foreach(m => println("module " + m.id + ": " + m.classes.map(_.value).mkString(", ")))
    val shared = registry.find("dup.lib.Shared").get.asInstanceOf[ClassDescriptor[Any]]
    val s      = shared.constructors.head.newInstance(21)
    println("dup.lib.Shared: properties " + shared.properties.map(_.name).mkString(",") + "; twice " + shared.property("twice").get.get(s))
    val common = registry.find("dup.lib.Common").get.asInstanceOf[ClassDescriptor[Any]]
    val c      = common.constructors.head.newInstance("ada")
    println("dup.lib.Common: methods " + common.methods.map(_.name).sorted.mkString(",") + "; greet " + common.methodsNamed("greet").head.invoke(c, "hello"))
