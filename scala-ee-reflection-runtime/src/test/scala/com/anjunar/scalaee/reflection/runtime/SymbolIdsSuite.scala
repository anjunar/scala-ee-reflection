package com.anjunar.scalaee.reflection.runtime

/** The owner of a member `SymbolId` (SemanticDB syntax), which the runtime needs to follow override references (8.7). */
class SymbolIdsSuite extends munit.FunSuite:

  test("owner of methods, overloads, properties, constructors and backquoted names") {
    assertEquals(SymbolIds.owner("com/acme/User#greet()."), "com/acme/User#")
    assertEquals(SymbolIds.owner("com/acme/User#greet(+1)."), "com/acme/User#")
    assertEquals(SymbolIds.owner("com/acme/User#name."), "com/acme/User#")
    assertEquals(SymbolIds.owner("com/acme/Obj.name."), "com/acme/Obj.")
    assertEquals(SymbolIds.owner("com/acme/Registry.Nested#size()."), "com/acme/Registry.Nested#")
    assertEquals(SymbolIds.owner("com/acme/User#`<init>`()."), "com/acme/User#")
    assertEquals(SymbolIds.owner("com/acme/User#`odd.name#x`(+2)."), "com/acme/User#")
    assertEquals(SymbolIds.owner("com/acme/User#`a.b`."), "com/acme/User#")
    assertEquals(SymbolIds.owner("_empty_/Top#m()."), "_empty_/Top#")
  }
