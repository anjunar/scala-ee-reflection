# Releasing Scala EE Reflection

For the owner: the steps that publish a release to Maven Central. The build was prepared in the 1.0 freeze
([docs/phase6/freeze.md](../phase6/freeze.md), work item 8), and 1.0.0 is released as the tag `v1.0.0` (section 3);
nothing in the build publishes by itself, and nothing here runs without the owner's credentials. Publishing to Maven Central works as in the owner's other repositories under
`com.anjunar` (json-mapper, scalajs-ui): `publishSigned` stages a signed bundle, `scripts/publish-central.ps1` uploads
it through the Central Portal API. No session of the project has published or uploaded anything.

## 1. What the build already has

| Item | Where |
|---|---|
| One version for every artifact: a snapshot between releases; a release commit sets the release version and is tagged `v<version>`, and the commit after it sets the next snapshot (section 3; review finding F10 of docs/phase6/freeze.md) | `version.sbt` |
| POM metadata: description, home page, SCM (`https://github.com/anjunar/scala-ee-reflection`), developer (`anjunar`, the repository's `git config user.name`, no e-mail address), `versionScheme := "early-semver"` | `build.sbt`, `ThisBuild / ...` |
| Signing: `sbt-pgp` 2.4.0 (`publishSigned`) with the GnuPG of `GPG_COMMAND`, else `C:/Program Files/GnuPG/bin/gpg.exe`, else `gpg` on the path (`Global / gpgCommand`, as in json-mapper) | `project/plugins.sbt`, `build.sbt` |
| Central Portal: `publishTo` is sbt's `localStaging` (`target/sona-staging`) for releases and Central's snapshot repository for snapshots; POMs without repositories (`pomIncludeRepository`) | `build.sbt` |
| The upload: zips `target/sona-staging`, uploads it to the Central Portal API and waits until the deployment is published (or validated); refuses snapshots, and a checkout other than the clean tag `v<version>` | `scripts/publish-central.ps1`, ported from scalajs-ui |
| The published artifacts | `publishedProjects` in `project/ReflectionBuild.scala`: api, runtime and testkit for the JVM, Scala.js and Scala Native; the generator; the sbt plugin |
| One command for all of them | `publishAllLocal` (into the local Ivy repository) and `publishAllSigned` (signed, into the staging directory): aliases of the root project in `build.sbt` |
| The commit in every JAR (since 1.0.2, Scala EE Validation's RR-V6): the manifest attribute `Git-Revision` in the main, sources and Scaladoc JAR of every published project, so that a JAR on Maven Central names the commit it was built from (below the table) | `project/GitRevision.scala`, `GitRevision.manifestSettings` of each published project in `build.sbt` |
| The compatibility baselines (1.0.0) | `project/compatibility-baselines.txt`, read by the build (`project/Compatibility.scala`, the MiMa and TASTy-MiMa settings) and `scripts/verify-compatibility.ps1` |

**`Git-Revision`.** The value is the full commit id of `HEAD` in the checkout the build runs in
(`git rev-parse --verify HEAD^{commit}`, 40 hexadecimal digits, or 64 in a SHA-256 repository), read once per build
when a JAR is packaged. Without `git` on the path, outside a Git checkout (a source archive, for example) or when the
command fails, it is the fixed word `unknown`, and the build goes on. Changes that are not committed are not recorded:
a release is built from the clean tag (`scripts/publish-central.ps1` refuses anything else), so its JARs name the
tagged commit. The JARs of 1.0.0 and 1.0.1 have no such attribute. The attribute is only in `META-INF/MANIFEST.MF`: class files,
TASTy, generated sources and resources and the metadata of every module are the same as before, so the comparison of
generated files between Linux and Windows (CI job `determinism`, `scripts/generated-digest.ps1`) is not affected; two
builds of one commit write the same attribute. A JAR packaged before a commit is packaged again after it, since the
attribute is part of what sbt caches the package by. `sbt --server -batch gitRevisionCheck` packages every published
JAR, checks that each carries the commit of the checkout and that the fallback gives `unknown` outside a repository
and without `git`, and writes `target/git-revision/git-revision-check.txt`; CI runs it in the job `plugin`. To read
the attribute of a JAR (in an empty directory: `jar xf` extracts into the current one):

```powershell
jar xf scala-ee-reflection-api_3-1.0.2.jar META-INF/MANIFEST.MF; Select-String Git-Revision META-INF/MANIFEST.MF
```

## 2. What only the owner can do, once

1. **A licence, first.** Done: the owner chose the MIT licence on 2026-12-04, before the release commit of section 3,
   so that the tagged commit carries it. It is the file `LICENSE`, the setting `ThisBuild / licenses := List(License.MIT)`
   in `build.sbt`, which puts it into every POM (Maven Central rejects a POM without one), and the README's licence
   line.
2. **The namespace.** Already there: `com.anjunar` is verified in the Central Portal (<https://central.sonatype.com>)
   for the owner's account, which publishes json-mapper and scalajs-ui under it.
3. **Credentials.** The same Central Portal user token as for those repositories: the environment variables
   `SONATYPE_CENTRAL_USERNAME` and `SONATYPE_CENTRAL_PASSWORD`, or the lines `user=...` and `password=...` of
   `~/.sbt/sonatype_central_credentials`, which `scripts/publish-central.ps1` reads. Never commit them: the repository
   is public.
4. **A signing key.** The same GPG key as for those repositories (its public part on a key server); `publishSigned`
   uses the local GnuPG and its agent, which asks for the passphrase.

## 3. Releasing 1.0.0

Done on 2026-12-05 by the main session: the commit "Release 1.0.0" on `master`, tagged `v1.0.0` once CI had passed
on it, and the snapshot `1.0.1-SNAPSHOT` after it. Publishing it to Maven Central is the owner's step below. The steps
stay the model for later releases (section 4).

**The release commit** (made by the main session of the project, not by the owner's tools; review finding F10): on
`master`, after the freeze is merged and the licence of section 2 is in, with CI green (including the job
`compatibility`, which until then compares with the last commit and says "no released baseline yet"):

1. `version.sbt`: `ThisBuild / version := "1.0.0"`; the fallback version of the three samples
   (`samples/*/project/plugins.sbt`) to `1.0.0`; `CHANGELOG.md`'s heading `1.0.0` with the date.
2. Commit as "Release 1.0.0" and tag that commit `v1.0.0` (annotated). The compatibility check takes its baseline from
   this tag from now on, and `scripts/verify-abi-compat.ps1` its archived ABI 4 build (section E).
3. The next commit sets `version.sbt` to the next snapshot, `1.0.1-SNAPSHOT` (or `1.1.0-SNAPSHOT` for a minor line).
   From then on a missing tag `v1.0.0` fails the compatibility check instead of comparing with the checkout itself.

**Publishing** (the owner): from a clean checkout of the tag,

```powershell
git checkout v1.0.0
```

```powershell
pwsh -File scripts/publish-central.ps1 -PublishingType USER_MANAGED
```

The script runs `sbt --server -batch clean publishAllSigned`, which signs every artifact and stages it in
`target/sona-staging`, zips that directory to `target/central-bundle-1.0.0.zip`, uploads it as the deployment
`com.anjunar:scala-ee-reflection:1.0.0` and waits until the Portal has validated it. Inspect the deployment in the
Portal's web interface (every artifact with `.jar`, `-sources.jar`, `-javadoc.jar`, `.pom` and an `.asc` per file;
the POM with licence, SCM and developer) and publish it there. Without `-PublishingType USER_MANAGED` the script
publishes at once (`AUTOMATIC`) and waits for `PUBLISHED`. To look at the bundle before it is uploaded, run
`sbt --server -batch clean publishAllSigned` first and the script with `-SkipPublishSigned` afterwards. Then:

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

**1.0.1, prepared on 2026-12-08** (the owner's decision of that day). The tag `v1.0.0` is already public, so the fix
of ADR-030 (`0f3c37d`, a Scala.js module that calls `js.JSON.stringify`) is not folded into 1.0.0 but released as
1.0.1, and the owner uploads 1.0.0 and 1.0.1 together. Its checks passed on 2026-12-08 against the tag `v1.0.0`:
`scripts/verify-compatibility.ps1` and `scripts/verify-abi-compat.ps1 -Abi4Commit v1.0.0`
([../platforms/scalajs-tasty.md](../platforms/scalajs-tasty.md), section 5; the ABI check needs `SBT_OPTS=-Xmx4g`).
`CHANGELOG.md` has its section. Released on 2026-12-08 from the branch `1.0.x` (the family's rule: `master` goes on as
`1.1.0-SNAPSHOT`): the release commit (`version.sbt` and the samples' fallback version `1.0.1`, the CHANGELOG's date),
the tag `v1.0.1`, the snapshot `1.0.2-SNAPSHOT` after it on `1.0.x`, publishing from the tag; `1.0.1` joins
`project/compatibility-baselines.txt` once it is on Maven Central. The family's other members move
from 1.0.0 to 1.0.1 together, just before they are published, so that no application mixes the two (Reflection's
check that the api and the runtime come from one release).

## 5. What the sessions did and did not do

Until 1.0.0 was tagged: no upload, no `publishSigned` with a real key, no change to the Central namespace or to other
repositories (json-mapper and scalajs-ui were only read, as the model for the upload), and `publishLocal` only into
scratch Ivy homes (scripts take `-IvyHome`). The one tag a session sets is a release tag (section 3).

Since then two things are done otherwise, each at the owner's word. The family's sessions publish Reflection's
snapshots into the local Ivy repository `~/.ivy2/local`, where its other members resolve them (1.0.0-SNAPSHOT from
2026-12-05, 1.0.2-SNAPSHOT from the branch `1.0.x` on 2026-12-08). And on 2026-12-08 the family's release thread
staged 1.0.0 and 1.0.1 from clean clones of their tags and uploaded them to Maven Central by the steps of sections 3
and 4 (`-SkipPublishSigned -PublishingType USER_MANAGED`), then published both through the Portal.

## 1.1.0, released on 2026-12-13

The twelve members of the family were published together, on the owner's word: in a release clone the branch `1.1.x`,
the release commit and the tag `v1.1.0`, the signed bundle from that tag, the upload as `USER_MANAGED`, and the Portal's
release of each member after the ones it depends on. Every sibling and plug-in is named at 1.1.0. `1.1.x` goes on as
1.1.1-SNAPSHOT and `master` as 1.2.0-SNAPSHOT, both on the siblings' releases from Maven Central; `project/compatibility-baselines.txt` lists 1.1.0 from here on.
