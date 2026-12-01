# sbt-wiring spike (AP0, piece 2)

Self-contained sbt 2.1.2 build that proves the build wiring of Anjunar Reflection with a dummy
generator. Findings, final wiring and scenario results: [docs/ap0/sbt-wiring.md](../../docs/ap0/sbt-wiring.md).

* `project/ReflectionPlugin.scala`: the wiring (AutoPlugin), the part piece 4 moves into the real build.
* `generator/`: dummy generator (Scala 3.9.0, TASTy Inspector, deterministic output).
* `spi/`, `lib/`, `app/`: service interface and fixture. `big` (in `build.sbt`): 1,000 synthetic classes for timings.
* `scenarios/`: file versions the scripts swap into `lib` (value class, removed class, superclass change, added class).
* `scripts/`: PowerShell scripts; each starts from a clean state and writes logs to `evidence/`.

```powershell
scripts/run-scenarios.ps1            # scenarios 1–8 and 10
scripts/run-scenario9.ps1            # Scala 3.10.1 and negative control
scripts/scenario5.ps1 -Mode none     # the A-4 failure of the wiring proposed in ARCHITECTURE 12.1
scripts/run-timings.ps1              # generator and second-pass timings
```

Environment switches read by the build (the sbt server must be restarted to change them; the scripts do):
`SPIKE_SCALA` (Scala version of lib/app/big), `SPIKE_INSPECTOR` (inspector version), `SPIKE_TRACKING`
(`analysis` | `stamp` | `none`), `SPIKE_FORK` (`true` runs the generator in a forked JVM). The scripts set
`SBT_LOCAL_CACHE` to `.sbt-cache/` so that the spike does not use the global sbt 2 action cache.
