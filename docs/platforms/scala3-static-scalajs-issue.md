# Draft: upstream issue on `@static` fields with Scala.js (proposal P5)

Draft of the issue the owner files with Scala 3 (`scala/scala3`), proposal P5 of `docs/platforms/scalajs-core.md`,
accepted on 2026-12-03. Nothing was filed and no external service was contacted for this draft.

Notes for the owner, not part of the issue:

* Every output below was reproduced locally on 2026-12-03 (Windows 11, GraalVM for JDK 25, Node.js 26.4.0). The sbt
  reproductions were run with sbt 2.1.2, the only launcher of this machine; they use nothing specific to sbt 2. With sbt
  1.x (`sbt.version=1.11.7`, the same plugin line) they are expected to behave the same, but that was not tried.
* Scala CLI 1.16.0 reproduces the compiler crash. It cannot link the second case, because its Scala.js linker (1.22)
  refuses the 1.23 IR (`IRVersionNotSupportedException`); a newer Scala CLI may link it, not tried.
* Before filing: search the issue tracker for an existing report (`@static` with `Scala.js`, "Trying to access the this
  of another class"). That search was not done, because it would have meant contacting GitHub.
* The cause analysis reads the sources of `scala3-compiler_3-3.9.0-sources.jar`; line numbers are those of 3.9.0. The
  fix direction at the end was not tried.
* The issue tracker's template asks for the compiler version, a minimised code example, the output and the expectation;
  the text below has these sections.

---

## Title

Scala.js: `@static` val/var in a companion object crashes the back end, or links to code that reads `undefined`

## Compiler version

3.9.0 and 3.10.1, Scala.js 1.23.0 (sbt-scalajs 1.23.0; also Scala CLI 1.16.0 for the first case).

## Minimized code

Case 1, the field read from another class. As one file for Scala CLI (`scala-cli compile Repro.scala`):

```scala
//> using scala 3.9.0
//> using platform js
//> using jsVersion 1.23.0
import scala.annotation.static

class Counters
object Counters:
  @static val instances: Int = 7

object Main:
  def main(args: Array[String]): Unit =
    println(Counters.instances)
```

Or as an sbt project:

```scala
// project/build.properties
sbt.version=2.1.2

// project/plugins.sbt
addSbtPlugin("org.scala-js" % "sbt-scalajs" % "1.23.0")

// build.sbt
scalaVersion := "3.9.0"
enablePlugins(ScalaJSPlugin)
scalaJSUseMainModuleInitializer := true

// src/main/scala/Repro.scala
import scala.annotation.static

class Counters
object Counters:
  @static val instances: Int = 7

object Main:
  def main(args: Array[String]): Unit =
    println(Counters.instances)
```

Case 2, the field read only inside its object. The same sbt project with this `src/main/scala/Repro.scala`, then
`sbt run fullLinkJS`:

```scala
import scala.annotation.static

class Counters
object Counters:
  @static val instances: Int = 7
  def read: Int = instances

object Main:
  def main(args: Array[String]): Unit =
    println(Counters.read)
```

## Output

Case 1: the compiler crashes in the Scala.js back end (3.9.0; 3.10.1 the same):

```
[error] ## Exception when compiling 1 sources to .../target/out/sjs1/scala-3.9.0/sbt/classes
[error] java.lang.AssertionError: assertion failed: Trying to access the this of another class: tree.symbol = class Counters, class symbol = module class Main$
[error] scala.runtime.Scala3RunTime$.assertFailed(Scala3RunTime.scala:10)
[error] dotty.tools.backend.sjs.JSCodeGen.genStatOrExpr(JSCodeGen.scala:1908)
[error] dotty.tools.backend.sjs.JSCodeGen.genExpr(JSCodeGen.scala:1770)
[error] dotty.tools.backend.sjs.JSCodeGen.qual$1(JSCodeGen.scala:4795)
[error] dotty.tools.backend.sjs.JSCodeGen.genAssignableField(JSCodeGen.scala:4838)
[error] dotty.tools.backend.sjs.JSCodeGen.genStatOrExpr(JSCodeGen.scala:1924)
[error] dotty.tools.backend.sjs.JSCodeGen.genStatOrExpr$$anonfun$4(JSCodeGen.scala:1944)
[error] scala.Option.fold(Option.scala:302)
[error] dotty.tools.backend.sjs.JSCodeGen.genStatOrExpr(JSCodeGen.scala:1943)
[error] dotty.tools.backend.sjs.JSCodeGen.genExpr(JSCodeGen.scala:1770)
[error] dotty.tools.backend.sjs.JSCodeGen.genApply(JSCodeGen.scala:2271)
[error] dotty.tools.backend.sjs.JSCodeGen.genStatOrExpr(JSCodeGen.scala:1896)
```

Case 2: it compiles, and `fastLinkJS` (without IR checking, the default) links a program that prints `undefined`:

```
[info] Running Main.
undefined
```

The linked code reads the field of class `Counters` on the module instance `Counters$`:

```js
function $s_LMain__main__AT__V(args) {
  var x = $m_LCounters$().LCounters__f_instances;
  ...
```

`fullLinkJS`, or `fastLinkJS` with `scalaJSLinkerConfig ~= (_.withCheckIR(true))`, refuses the class:

```
[error] .../src/main/scala/Repro.scala(5:32:MethodDef): a member can have a static constructor name iff it is in the static constructor namespace
[error] .../src/main/scala/Repro.scala(5:32:MethodDef): The non JS class Counters cannot have a class initializer
[error] (1:1:VarRef): Cannot find variable `this` in scope
[error] There were 3 ClassDef checking errors.
[error] (Compile / fullLinkJS) There were 3 ClassDef checking errors.
```

Both cases behave the same with 3.10.1.

## Expectation

Both programs print `7`, as they do on the JVM (`scala-cli run --scala 3.9.0 Repro.scala` prints `7` for each), or the
compiler reports that `@static` fields are not supported on Scala.js. It should neither crash nor emit IR that the
linker refuses or that reads `undefined`.

Variants, with Scala 3.9.0 and Scala.js 1.23.0:

| Variant | Result |
|---|---|
| `@static val` read from another class (case 1) | `AssertionError` above |
| The same, read through a value of type `Counters.type` (`val t: Counters.type = Counters; t.instances`) | The same `AssertionError` |
| `@static var` written from another class (`Counters.count = 5`) | The same `AssertionError` |
| `@static val` read only inside its object (case 2) | Compiles; `undefined` with `fastLinkJS`; IR checking errors |
| `@static def` called from another class | Compiles; works |

## Cause (from reading the 3.9.0 sources)

`MoveStatics` moves `@static` members from the module class to the companion class. It does not set `JavaStatic` on
them ("do NOT put Flags.JavaStatic here"), and for `@static` fields it adds a synthetic `<clinit>` method, annotated with
`@static`, that assigns the fields.

The JVM back end treats a member as static when it has either mark: `isStaticMember` is `sym.is(JavaStatic) ||
sym.isScalaStatic || sym.isStaticModuleField` (`backend/jvm/SymbolUtils.scala`), which gives `GETSTATIC` and `PUTSTATIC`
in `fieldOp`.

The Scala.js back end (`backend/sjs/JSCodeGen.scala`) does this for methods only: `isMethodStaticInIR` is
`sym.is(JavaStatic) || sym.isScalaStatic`, so `@static def` works. For fields it looks at `JavaStatic` alone:

* `genClassFields` (line 963: `val isJavaStatic = f.is(JavaStatic)`) emits the `@static` field as an instance field of
  class `Counters` (namespace `Public`).
* The `Select` case of `genStatOrExpr` (line 1914) and `genAssignableField` (line 4835: `if sym.is(JavaStatic) then
  js.SelectStatic(...) else js.Select(qual, ...)`) generate an instance field access with the qualifier the tree has.
  From another class that qualifier is `This(Counters)` (the assertion names `class Counters`), which fails the
  assertion of the `This` case (line 1904). Inside the object it is the module class, which `genLoadModule` turns into
  the module instance, so the field of `Counters` is read on `Counters$`, which has no such field: `undefined` (case 2).
* The synthetic `<clinit>` is `@static`, so `genMethod` emits it as a static method (namespace `PublicStatic` or
  `PrivateStatic`) with the class initializer's name, and its body assigns the instance field through `this`, which a
  static method does not have. That matches the three IR checking errors.

A possible direction, not tried: treat `isScalaStatic` fields like `JavaStatic` ones in `genClassFields`, the `Select`
case and `genAssignableField` (static field, `js.SelectStatic`), and emit `MoveStatics`' `<clinit>` as the class's
static initializer, or as code that runs before the first access, since a non-JS class cannot have a class initializer
in the IR. Or reject `@static` fields when compiling for Scala.js, with a message, if they are not meant to be supported.

Workaround: on Scala.js, a plain `val` in the object instead of a `@static val`.
