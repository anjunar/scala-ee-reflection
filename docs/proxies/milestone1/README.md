# Milestone 1 experiments: how a generated proxy can proxy a class

Sources of the experiments of `docs/proxies/generated-proxies.md`, section 2. They are not part of the sbt build (no
project has `docs/` as a source directory); each is run with scala-cli 1.16.0 on its own. Outputs are in
[`../evidence/`](../evidence/) as `m1-*.txt`. The "generated" classes here are written by hand, in the form the generator
would emit (no lambdas, no string interpolation, `import scala.language.adhocExtensions`); their names contain `$`
unquoted, which Scala 3.9 warns about (E230, filtered from the evidence); the real generator quotes such names with
backticks.

| Directory | What it shows | Evidence |
|---|---|---|
| `rules/` | What a generated subclass can override and extend: `Lib.scala` and `Lib2.scala` with one file of `cases/` each, Scala 3.9.0 and 3.10.1, three option sets | `m1-compiler-rules.txt` |
| `macro/` | A macro-built proxy member with `Flags.StableRealizable` delegates a `val`, and `-Xcheck-macros` rejects the flag | `m1-macro-stable.txt` |
| `run/shared` | The fixture (`Fixture.scala`), a minimal interceptor runtime (`Runtime.scala`), the hand-written proxies of strategies S1, S2, S5 and S4 (`Generated.scala`) and the scenarios (`Scenarios.scala`, `Main.scala`) | `m1-run-*.txt` |
| `run/jvm`, `run/java` | A Java class with an injecting and a protected no-argument constructor, proxied both ways (JVM and native image only) | `m1-run-jvm.txt`, `m1-run-native-image.txt` |
| `inert/`, `inspect/Inspect.scala` | The fixture with more cases, and a TASTy-Inspector prototype of the build-time inertness check | `m1-inert-check.txt` |
| `xmod/`, `inspect/Flags.scala` | Trees and the `NoInits` flag of superclasses and traits from another module | `m1-cross-module-trees.txt` |

## Reproduce (Git Bash, from this directory)

scala-cli from Git Bash is `scala-cli.bat` and needs `--server=false`.

```sh
# compiler rules (one case; the evidence loops over all of them, two Scala versions, three option sets)
cd rules && scala-cli.bat compile --server=false --scala 3.9.0 Lib.scala cases/06-case.scala; cd ..

# JVM
cd run && mkdir -p javaclasses && javac -d javaclasses java/m1/*.java && (cd javaclasses && jar cf ../javaclasses.jar m1)
scala-cli.bat run --server=false --scala 3.9.0 shared jvm --jar javaclasses.jar --main-class m1.JvmMain

# native image (exact reachability metadata, no hand-written metadata)
scala-cli.bat --power package --server=false --scala 3.9.0 shared jvm --jar javaclasses.jar --main-class m1.JvmMain \
  --assembly --preamble=false -o m1-assembly.jar -f
native-image.cmd -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -jar m1-assembly.jar -o m1-native
./m1-native.exe

# Scala.js on Node.js, development and release mode; Scala Native (LLVM_BIN must point at LLVM's bin directory)
scala-cli.bat run --server=false --scala 3.9.0 --js --js-version 1.23.0 shared --main-class m1.Main
scala-cli.bat run --server=false --scala 3.9.0 --js --js-version 1.23.0 --js-mode release shared --main-class m1.Main
LLVM_BIN="C:/Program Files/LLVM/bin" scala-cli.bat run --server=false --scala 3.9.0 --native --native-version 0.5.13 shared --main-class m1.Main
cd ..

# the inertness check: compile the fixture, then inspect its TASTy
cd inert && OUT=$(scala-cli.bat compile --server=false --scala 3.9.0 Fixture.scala --print-class-path | tr ';' '\n' | head -1); cd ..
scala-cli.bat run --server=false inspect/Inspect.scala -- "$OUT"
```
