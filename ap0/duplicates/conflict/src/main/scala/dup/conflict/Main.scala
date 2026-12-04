package dup.conflict

import com.anjunar.scalaee.reflection.*

/** 9.6 at run time: dup.lib.Common is adopted by com_anjunar_ap0_dup_a from version 1 and by com_anjunar_ap0_dup_c from
  * version 2, with different fingerprints. Without strict mode the registry starts with a warning on standard error and
  * the first module in id order describes the class; with -Dcom.anjunar.scalaee.reflection.strict=true it refuses to
  * start with a RegistryConflictException, thrown as it is, on every access. The last line counts the conflict
  * warnings the registry keeps (Q-42), which an image whose registry is assembled at build time carries from the build
  * (review finding F9 of docs/phase6/freeze.md).
  */
object Main:
  def main(args: Array[String]): Unit =
    def attempt(): String =
      try
        val registry = Reflection.registry
        "registry started; dup.lib.Common described by " +
          registry.modules.filter(_.classes.exists(_.value == "dup/lib/Common#")).map(_.id).mkString(", ")
      catch case e: RegistryConflictException => "RegistryConflictException: " + e.getMessage
    println("first access: " + attempt())
    println("second access: " + attempt())
    val kept =
      try Reflection.registry.warnings.count(_.startsWith("RegistryConflict")).toString
      catch case _: RegistryConflictException => "none, no registry"
    println("conflict warnings in the registry: " + kept)
