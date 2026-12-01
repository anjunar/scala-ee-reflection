# AP0-P: JDK proxy proof of concept

Architecture section 17.9; report and results: `docs/ap0/proxy-poc.md`.

A separate sbt build (sbt 2.1.2, Scala 3.9.0) against the published `reflection-api` and `reflection-runtime`
0.1.0-SNAPSHOT from the local Ivy repository. Projects:

- `proxy-api`, `proxy-runtime`: the proxy API (`anjunar.reflection.intercept`, SPI stand-ins) and the domain-neutral
  runtime (`anjunar.reflection.runtime.proxy`), later part of `reflection-api` and `reflection-runtime`.
- `fixture`, `fixture-metadata`: the 17.9 fixture and its hand-written metadata in the generated form (key tables,
  `@switch` proxy call sites, `src/native-json/.../reachability-metadata.json`); the JVM key-table test.
- `app`, `native`: conformance mains and the run-time assembly with the tasks of `project/ProxyPoc.scala`.
- `bench`, `size/size{1,10,100}`: check 11 (JMH; synthetic modules from `project/SizeGen.scala`).
- `q16`: `invokeDefault` and the static trait forwarder in a native image (`q16/native-q16.ps1`).

From Git Bash (from PowerShell use `sbt.bat` with one quoted argument, `"a; b"`):

```text
sbt --server -batch fixtureMetadata/test native/jvmOnly proxyScan native/agentTrace native/check9
sbt --server -batch native/sizeMeasure native/firstCall native/overhead "bench/Jmh/run -prof gc"
```
