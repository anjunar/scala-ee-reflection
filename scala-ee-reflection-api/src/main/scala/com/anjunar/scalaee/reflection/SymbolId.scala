package com.anjunar.scalaee.reflection

/** Identity of a declaration in SemanticDB symbol syntax (architecture document 6.2, ADR-010).
  *
  * | Declaration                                    | `SymbolId`                      |
  * |------------------------------------------------|---------------------------------|
  * | class `com.acme.User`                          | `com/acme/User#`                |
  * | object `com.acme.User`                         | `com/acme/User.`                |
  * | class `Nested` in object `com.acme.Registry`   | `com/acme/Registry.Nested#`     |
  * | `var name` in `User`                           | `com/acme/User#name.`           |
  * | `def greet(prefix: String)`, first overload    | `com/acme/User#greet().`        |
  * | `def greet(times: Int)`, second overload       | `com/acme/User#greet(+1).`      |
  * | type parameter `T` of `Repository`             | `com/acme/Repository#[T]`       |
  * | primary constructor of `User`                  | ``com/acme/User#`<init>`().``   |
  *
  * Names that are not Java identifiers are enclosed in backquotes, as in SemanticDB.
  */
opaque type SymbolId = String

/** Construction of and operations on [[SymbolId]]s. */
object SymbolId:

  /** The symbol with that text; not validated. */
  def apply(value: String): SymbolId = value

  extension (id: SymbolId)

    /** The symbol's text. */
    def value: String = id

    /** `true` for classes, traits, type aliases and abstract types (`...#`). */
    def isType: Boolean = id.endsWith("#")

    /** `true` for objects, vals, vars and methods (`...(.)`). */
    def isTerm: Boolean = id.endsWith(".")

    /** `true` for packages (`.../`). */
    def isPackage: Boolean = id.endsWith("/")

    /** The last name in the symbol, without descriptor and without backquotes: `com/acme/User#` gives `User`. */
    def simpleName: String =
      val body  = if isType || isTerm || isPackage then id.substring(0, id.length - 1) else id
      val start = math.max(body.lastIndexOf('/'), math.max(body.lastIndexOf('#'), body.lastIndexOf('.'))) + 1
      unquote(body.substring(start))

    /** Scala full name of a class or object symbol: `com/acme/Registry.Nested#` gives `com.acme.Registry.Nested`. */
    def fullName: String =
      val body = if isType || isTerm then id.substring(0, id.length - 1) else id
      unquote(body.replace('/', '.').replace('#', '.'))

    /** Package of a top-level class or object symbol: `com/acme/User#` gives `com.acme`; empty for the empty package. */
    def packageName: String =
      val slash = id.lastIndexOf('/')
      if slash < 0 then "" else if id.startsWith("_empty_/") then "" else id.substring(0, slash).replace('/', '.')

  private def unquote(s: String): String = s.replace("`", "")
