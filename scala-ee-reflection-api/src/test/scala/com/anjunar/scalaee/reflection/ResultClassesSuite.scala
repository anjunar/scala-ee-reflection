package com.anjunar.scalaee.reflection

/** The result classes of review finding F5 (docs/phase6/freeze.md): final classes instead of the case classes of the
  * development builds, with the same accessors, `equals` and printed form, and a `hashCode` consistent with `equals`.
  * The printed form is what the case classes printed, so that logs, probes and comparisons across runtimes read as
  * before (scripts/verify-abi-compat.ps1, section E, compares a 1.0 runtime's lines with an earlier build's).
  */
class ResultClassesSuite extends munit.FunSuite:

  private val ids = Seq(SymbolId("p/A#"), SymbolId("p/B#"))

  test("ModuleInfo prints, compares and hashes as the case class did") {
    val m = new ModuleInfo("com_acme_app", 4, ids)
    assertEquals(m.toString, "ModuleInfo(com_acme_app,4,List(p/A#, p/B#))")
    assertEquals(m, new ModuleInfo("com_acme_app", 4, ids.toVector))
    assertEquals(m.hashCode, new ModuleInfo("com_acme_app", 4, ids.toVector).hashCode)
    assertNotEquals(m, new ModuleInfo("com_acme_app", 3, ids))
  }

  test("Modifiers and MethodModifiers print their six flags in the order of the accessors") {
    val m = Modifiers.of(isAbstract = false, isFinal = true, isSealed = false, isCase = true, isOpen = false, isValueClass = false)
    assertEquals(m.toString, "Modifiers(false,true,false,true,false,false)")
    assertEquals(Modifiers.Empty.toString, "Modifiers(false,false,false,false,false,false)")
    assertEquals(m, Modifiers.fromBits(Modifiers.FinalBit | Modifiers.CaseBit))
    assert(m.isFinal && m.isCase && !m.isAbstract && !m.isSealed && !m.isOpen && !m.isValueClass)
    val mm = MethodModifiers.of(isAbstract = false, isFinal = false, isOverride = true, isInline = false, isExtension = false, isInfix = true)
    assertEquals(mm.toString, "MethodModifiers(false,false,true,false,false,true)")
  }

  test("ParameterList and TypeInfo.ClassInfo print their fields comma-separated, as the case classes did") {
    assertEquals(new ParameterList(ParameterListKind.Using, Nil).toString, "ParameterList(Using,List())")
    val c = new TypeInfo.ClassInfo(ids(0), ClassKind.Class, TypeInfoLevel.Skeleton, Nil, Nil, Nil, Modifiers.Empty)
    assertEquals(c.toString, "ClassInfo(p/A#,Class,Skeleton,List(),List(),List()," + Modifiers.Empty + ")")
    assertEquals(c, new TypeInfo.ClassInfo(ids(0), ClassKind.Class, TypeInfoLevel.Skeleton, Vector.empty, Vector.empty, Vector.empty, Modifiers.Empty))
    assertEquals(c.hashCode, new TypeInfo.ClassInfo(ids(0), ClassKind.Class, TypeInfoLevel.Skeleton, Vector.empty, Vector.empty, Vector.empty, Modifiers.Empty).hashCode)
  }

  test("SourcePosition prints file:line:column, or the file alone without a line") {
    assertEquals(new SourcePosition("src/p/A.scala", 4, 3).toString, "src/p/A.scala:4:3")
    assertEquals(new SourcePosition("src/p/A.scala", 0, 0).toString, "src/p/A.scala")
  }
