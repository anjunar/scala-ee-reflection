# Releasing Scala EE Reflection

For the owner: the steps that publish a release to Maven Central. The build is prepared (1.0 freeze,
[docs/phase6/freeze.md](../phase6/freeze.md), work item 8); nothing in it publishes by itself, and nothing here runs
without the owner's credentials. No session of the project has published, uploaded or tagged anything.

## 1. What the build already has

| Item | Where |
|---|---|
| Version `1.0.0-SNAPSHOT`, one version for every artifact, until the release commit sets `1.0.0` (section 3; review finding F10 of docs/phase6/freeze.md) | `version.sbt` |
| POM metadata: description, home page, SCM (`https://github.com/anjunar/scala-ee-reflection`), developer (`anjunar`, the repository's `git config user.name`, no e-mail address), `versionScheme := "early-semver"` | `build.sbt`, `ThisBuild / ...` |
| Signing: `sbt-pgp` 2.4.0 (`publishSigned`) | `project/plugins.sbt` |
| Central Portal: `publishTo` is sbt's `localStaging` for releases and Central's snapshot repository for snapshots; sbt 2's `sonaUpload` and `sonaRelease` upload the staged bundle | `build.sbt` |
| The published artifacts | `publishedProjects` in `build.sbt`: api, runtime and testkit for the JVM, Scala.js and Scala Native; the generator; the sbt plugin |
| One command for all of them | `publishAllLocal` (into the local Ivy repository) and `publishAllSigned` (signed, into the staging directory) |
| The compatibility baselines (1.0.0) | `project/compatibility-baselines.txt`, read by `build.sbt` and `scripts/verify-compatibility.ps1` |

## 2. What only the owner can do, once

1. **A licence, first.** Maven Central rejects a POM without one, and the repository has none. Add a `LICENSE` file
   and the matching setting, for example `ThisBuild / licenses := List("Apache-2.0" -> url("https://www.apache.org/licenses/LICENSE-2.0"))`;
   the choice is the owner's. Then the README's licence line. This comes before the release commit of section 3, so
   that the tagged commit carries it, and so before any upload.
2. **The namespace.** Register and verify the namespace `com.anjunar` in the Central Portal
   (<https://central.sonatype.com>). If it cannot be verified for this account, the organisation has to change (for
   example to an `io.github.` namespace verified through GitHub): that changes every artifact's coordinates, the
   plugin's `PluginInfo.organization` and the samples, and must happen before 1.0.0 is published.
3. **Credentials.** Generate a user token in the Central Portal and provide it as the environment variables
   `SONATYPE_USERNAME` and `SONATYPE_PASSWORD` (or in `~/.sbt/sonatype_central_credentials`). Never commit them: the
   repository is public.
4. **A signing key.** A GPG key whose public part is on a key server (`gpg --keyserver keyserver.ubuntu.com --send-keys
   <id>`); `publishSigned` uses the local `gpg` and its agent, or `PGP_PASSPHRASE`.

## 3. Releasing 1.0.0

**The release commit** (made by the main session of the project, not by the owner's tools; review finding F10): on
`master`, after the freeze is merged and the licence of section 2 is in, with CI green (including the job
`compatibility`, which until then compares with the last commit and says "no released baseline yet"):

1. `version.sbt`: `ThisBuild / version := "1.0.0"`; the fallback version of the three samples
   (`samples/*/project/plugins.sbt`) to `1.0.0`; `CHANGELOG.md`'s heading `1.0.0` with the date.
2. Commit as "Release 1.0.0" and tag that commit `v1.0.0` (annotated). The compatibility check takes its baseline from
   this tag from now on, and `scripts/verify-abi-compat.ps1` its archived ABI 4 build (section E).
3. The next commit sets `version.sbt` to the next snapshot, `1.0.1-SNAPSHOT` (or `1.1.0-SNAPSHOT` for a minor line).
   From then on a missing tag `v1.0.0` fails the compatibility check instead of comparing with the checkout itself.

**Publishing** (the owner): check out the tag `v1.0.0`, then

```powershell
sbt --server -batch clean publishAllSigned
```

The bundle is now in sbt's local staging directory (`localStaging`, under `target/sona-staging`). Inspect it: every
artifact with `.jar`,
`-sources.jar`, `-javadoc.jar`, `.pom` and an `.asc` per file; the POM with licence, SCM and developer.

```powershell
sbt --server -batch sonaUpload
```

uploads it for a manual release in the Portal's web interface (or `sonaRelease` to release it at once). Then:

1. Wait until the artifacts are on Maven Central (up to an hour), then check them as a user would: copy
   `samples/hello` to an empty directory and run `sbt -Dplugin.version=1.0.0 run` there with an empty Coursier
   cache; the same for `samples/hello-js` (`run` on Node.js) and `samples/hello-native`.
2. Optionally let CI resolve the baseline from Central: `scripts/verify-compatibility.ps1 -UsePublished`.

## 4. Later releases

- Patch or minor: the same steps; MiMa and TASTy-MiMa must pass against every baseline, or the release is a major one
  ([compatibility.md](compatibility.md)). Once the release is published, add its version to
  `project/compatibility-baselines.txt`, so that later releases stay compatible with what it added.
- Major: replace the list in `project/compatibility-baselines.txt` with the new major's first release once it is
  published, and raise `spi.Abi.Version` only here.
- `CHANGELOG.md` gets a section per release before the tag.

## 5. What the sessions did not do

No upload, no `publishSigned` with a real key, no tag, no change to the Central namespace or to other repositories.
`publishLocal` ran only into scratch Ivy homes (scripts take `-IvyHome`), never into `~/.ivy2/local`.
