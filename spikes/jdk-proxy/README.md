# JDK proxy experiment (evidence E-18)

Throwaway experiment behind ADR-023 in `docs/ARCHITECTURE.md`. Not part of the build.

- `src/model.scala`: fixture traits `Base[T]`, `UserRepo`, `Auditable` and the implementation `UserRepoImpl`.
- `src/main.scala`: hand-written proxy key table and `@switch` dispatcher, a domain-neutral `InvocationHandler`, and the modes `inspect`, `const`, `dyn`, `dyn-single`, `targetless`, `bench`.
- `src/sigs.scala`: macro that prints the TASTy signatures the generator would see.
- `meta-b/`: the `reachability-metadata.json` that registers the proxy shape `[poc.Auditable, poc.UserRepo]`.
- `native.ps1`: builds two native images (`a` without metadata, `b` with `meta-b` on the class path) and runs every mode.

Run on the JVM:

```powershell
scala-cli run src --server=false -- const
```

Run the native comparison (PowerShell, GraalVM `native-image` on the PATH):

```powershell
.\native.ps1
```
