// The version of the framework artifacts and of the sbt plugin (one version for all of them: the plugin resolves the
// framework in its own version). Read by the metabuild as well (project/plugins.sbt), which compiles the plugin's sources.
// A snapshot until the release commit, which sets the release version and is tagged v<version> (docs/guide/release.md;
// review finding F10 of docs/phase6/freeze.md).
ThisBuild / version := "1.0.0-SNAPSHOT"
