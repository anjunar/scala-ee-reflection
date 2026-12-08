# stack-scale spike (the Anjunar stack plan's A-R5 and CDI's A-C5)

A synthetic sbt build at the shape of the Anjunar stack's JVM side: 58 modules (platform-jvm and platform-lexical, the
domain and REST module of each of the 27 features, the adventure feature's narrative module and the server), the stack's
dependencies between the domain modules, and as many main source files per module as the stack has there (1,603;
`IdeaProjects/_stack/anjunar-stack` at `4402d10f`). Results and findings:
[docs/v1-1/evidence/stack-scale/README.md](../../docs/v1-1/evidence/stack-scale/README.md) (E-60), and Scala EE CDI's
E-C67 for the bootstrap.

* `generate.mjs` writes the build: `@Entity` classes with Scala EE Property's holders, `@ApplicationScoped` and
  `@Singleton` services that inject each other across modules, `@RequestScoped` resources, `@Dto` classes, plain helper
  objects, and `stack.server.Main`, which bootstraps Scala EE CDI's container five times in one JVM and calls every
  server service in a request. Deterministic. `--plain` writes the same sources without the plug-ins (the APIs as
  libraries), `--fork` sets `reflectionFork := true`.
* `measure.ps1` takes `IdeaProjects\LOADRUN.lock`, pins itself and its children to the P-cores (`0xFFFF`) and runs, per
  round and tree, each in a fresh sbt server with a fresh `SBT_LOCAL_CACHE`: `clean; compile`, a body change in
  platform-jvm, a public member in user-domain, both undone, and `stack-server/run`. `-Only plain,plugins` and
  `-CleanOnly` narrow it.
* `summarize.mjs` reads the logs: sbt's elapsed time, the modules of the first and the second pass, the generator's own
  time and its time with waiting per module, `cdiValidate`'s forked JVM and the bootstrap rounds.

```powershell
node generate.mjs $env:TEMP\stack-scale
node generate.mjs $env:TEMP\stack-scale-plain --plain
node generate.mjs $env:TEMP\stack-scale-fork --fork
pwsh -NoProfile -File measure.ps1 -Plugins $env:TEMP\stack-scale -Plain $env:TEMP\stack-scale-plain -Fork $env:TEMP\stack-scale-fork -Out $env:TEMP\stack-scale-run -Rounds 2
node summarize.mjs $env:TEMP\stack-scale-run
```

The build uses `sbt-scala-ee-cdi` 1.1.0-SNAPSHOT (with `sbt-scala-ee-reflection` 1.0.1) and `scala-ee-property` 1.0.0;
the snapshot must be in the local Ivy repository.
