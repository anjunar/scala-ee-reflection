package com.anjunar.scalaee.reflection.internal

/** Whether this code runs inside the GraalVM native-image builder (review finding F9 of docs/phase6/freeze.md). With
  * `--initialize-at-build-time=com.anjunar.scalaee.reflection,scala` (13.4) the registry is assembled there, while the
  * image is built, and stored in the image heap: what assembly reads and what it fails with belong to the build, not
  * to the run. The builder sets the system property `org.graalvm.nativeimage.imagecode` to `buildtime`; it is `runtime`
  * in the built image and unset on the JVM, on Scala.js and on Scala Native. Internal, as the whole package.
  */
private[reflection] object ImageBuild:

  final val ImageCodeProperty = "org.graalvm.nativeimage.imagecode"

  def inProgress: Boolean = "buildtime" == System.getProperty(ImageCodeProperty)
