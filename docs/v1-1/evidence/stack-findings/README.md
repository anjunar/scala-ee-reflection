# Evidence: two findings of the Anjunar stack move (plan M6 and M7, E-61)

Built on `master` for 1.1.0 on 2026-12-08; plan `docs/v1-1/plan.md`, section 4; requests in `docs/requests.md` (the
ORM's "secondary constructors", Scala EE UI's F-UI18-2). Windows 11, Scala 3.9.0, one `sbt --server -batch` call per
task, judged by the logs.

## M6: typed instances through a secondary constructor

| Check | Result | File |
|---|---|---|
| `ap0Phase2Checks/phase2ChecksJvm`, check 25 | PASS, 26 of 26: `@Widened("x")` has its instance built by `this(name)` (length `-1`), `@Widened("y", 10)` by the primary constructor, `@Measured(size = 5)` by `this(size)` (Scala drops the alternative with defaults: the generated `new Measured(size = 5)` compiles and selects it), `@Measured(label = "l")` by the primary, `@Twin("abc")` by `this(n: String)` | `phase2-checks-jvm-25.txt` |
| `ap0Phase2Negative/phase2NegativeCheck` | PASS: seven R102 warnings where eight were (o5 has its instance now), each secondary constructor with a repeated parameter named as such; the ten expected `new` written, none forbidden | `phase2-negative.txt` |
| `ap0Phase4Checks/phase4Checks` | PASS, 152 lines: `@Weight(kilos = 2.5)` has the instance `2500 kg`, `@Span(length = 3)` the instance `0 3`; the values of P8 unchanged | `phase4-checks-secondary.txt` |
| `ap0GoldenUpdate`, then `ap0GoldenTest` | PASS; the oracle changes in the phase-2 fixture only (its new classes `Widened` and `Measured`, the instances of `Overloads`); the synthetic, realistic, annotation, extension and app modules are byte-identical | `git diff` of the commit |

The check before the expectations were adjusted showed the model's own order: the structural data lists values by
name (`length` before `name`) and marks merged defaults with `~` (`Measured#(label="l",~size=0:Int)`).

## M7: R118

| Check | Result | File |
|---|---|---|
| `ap0Phase5Negative/phase5NegativeCheck` | PASS: R118 for `neg.HiddenReflected` (`@reflect`, `private[neg]`), `neg.HiddenMemberRoot` (a `@Wired` member makes it a root, `private[neg]`) and `neg.HiddenHolder.NestedHidden` (nested in an object, `protected[neg]`); none for `neg.PlainHidden` (no root) and `neg.HiddenUnreflected` (`@unreflected`); no other R118 | `phase5-negative-r118.txt` |
| `ap0Phase5NegativeGenerated/compile` | PASS | — |
| `scalaEeReflectionCompiler/test` | passed | — |

## Not run here

The Scala.js and Scala Native runs of the phase-2 and phase-4 checks (`jsConformance`, the native rows), the corpus
run, the scripted tests, and MiMa: the api, the test kit and the plugin, which MiMa and TASTy-MiMa compare, are
unchanged; the change is in the generator and the fixtures. CI runs the rest when the branch is pushed.
