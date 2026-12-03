package com.anjunar.scalaee.reflection

/** The error model of 7.5 (phase 1b, milestone 2): the exceptions phase 1 can raise exist and extend
  * `ReflectionException`; `InaccessibleMemberException` does not exist (decision on Q-30: no member is described without
  * its accessor, ADR-027). Test code may look classes up by name; the framework does not (ADR-007).
  */
class ErrorModelSuite extends munit.FunSuite:

  private def exists(name: String): Boolean =
    try
      Class.forName(name, false, getClass.getClassLoader)
      true
    catch case _: ClassNotFoundException => false

  test("every exception of 7.5 is a ReflectionException") {
    val model = Seq(
      "UnknownTypeException", "MemberNotFoundException", "ReadOnlyPropertyException", "ArgumentCountException", "ArgumentTypeException",
      "AmbiguousOverloadException", "NotInvocableException", "AnnotationInstanceUnavailable", "MetadataAbiException", "RegistryConflictException",
      // Phase 5 (11.4).
      "UnregisteredProxyShapeException"
    )
    model.foreach { n =>
      val c = Class.forName("com.anjunar.scalaee.reflection." + n, false, getClass.getClassLoader)
      assert(classOf[ReflectionException].isAssignableFrom(c), n)
    }
  }

  test("InaccessibleMemberException is not part of the error model") {
    assert(!exists("com.anjunar.scalaee.reflection.InaccessibleMemberException"))
  }

  test("UnmappedProxyMethodException is not part of the error model since generated proxies (milestone 4)") {
    // A generated proxy class overrides each member in Scala source: no java.lang.reflect.Method reaches a key table.
    assert(!exists("com.anjunar.scalaee.reflection.UnmappedProxyMethodException"))
  }
