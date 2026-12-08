# 1.1.0 on `master` after the merge: the checks of 2026-12-08 (E-59)

The Anjunar stack plan's A-R2. `master` at `16a38ec`, the merge of `claude/loving-faraday-6fc495` (1.1.0: Scala EE
Validation's RR-V1, RR-V2 and RR-V8, RR-V7 designed; `../../report.md`), with the two requests built after the merge,
which were uncommitted when these checks ran and are committed together with this directory:

* Scala EE Servlet's **RR-S1**: a `name_=` setter makes a property writable only when it accepts the getter's type;
  a setter of another type is a method of its own and the property stays read-only (ARCHITECTURE 7.4; the compiler's
  `Extractor`; the scripted test `setter-types`).
* Scala EE CDI's **RR-35**: the plugin's setting `reflectionKeepGeneratedTasty` keeps the TASTy files of the generated
  classes in a module's JAR, so that TASTy-MiMa can read it (ARCHITECTURE 12.1, Q-18; the scripted test `basic`).

Windows 11, Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0, on a machine shared with other sessions'
builds; the scripted tests and the compatibility check ran on its E-cores (affinity `0xFFF0000`).

| Check | Result | File |
|---|---|---|
| `scripts/verify-static.ps1 -FreshCache`, Scala 3.9.0, 17:01 to 17:32 | 25 of 25 steps ok: unit, golden (generated code byte-identical), forbidden-API scan, native conformance, phases 1, 2, 4 and 5, concurrency, link check, Scala Native and the rest | `verify-static-3.9.0-summary.txt` (the step list and result hashes; the run's full directory, 25 MB of logs and dumps, is not kept) |
| `sbtScalaEeReflection/scripted`, scratch Ivy home | 14 of 14 passed, `setter-types` (new) and `basic` with RR-35's check included; 713 s | `scripted-summary.txt` |
| `scripts/verify-compatibility.ps1 -UsePublished` | all PASS against 1.0.0 and 1.0.1 from Maven Central: MiMa for api, test kit and plugin, TASTy-MiMa for api and test kit with their Scala.js rows and for the plugin; RR-35's new setting key is an addition | `compatibility-summary.txt` |

Not run on this state: `verify-static` with Scala 3.10.1, the samples, `verify-abi-compat.ps1` (generated code is
unchanged: the golden step), the measurements of 14.4 (RR-S1 and RR-35 change no generated code of the measured
modules: no setter of another type, no JAR setting), and CI, which runs after the owner's next push.
