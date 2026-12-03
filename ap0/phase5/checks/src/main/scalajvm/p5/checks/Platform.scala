package p5.checks

import com.anjunar.scalaee.reflection.intercept.ProxyFactory

/** The platform seam of the phase-5 suite (generated proxies, milestone 5), JVM side; the native image runs the same
  * classes. Threads exist, and the Java interface `p5.lib.JNamed` is compiled, so check 12 runs.
  */
object Platform:
  val name: String = "JVM"

  /** Whether a call can be proceeded on another thread (check 3, A-15). */
  val threads: Boolean = true

  /** Runs `task` on a new thread named `threadName` and waits for it. */
  def runOnThread(threadName: String)(task: Runnable): Unit =
    val worker = new Thread(task, threadName)
    worker.start()
    worker.join()

  /** Check 12, which needs Java sources: the JVM compiles them. */
  val javaInterfaces: Option[ProxyFactory => String] = Some(JavaInterfaces.check)

  /** Check 26 (phase 6a): serialises `value` with an ObjectOutputStream; the exception it fails with, if it fails. In a
    * native image an unregistered class fails with `MissingSerializationRegistrationError`, an `Error`. `None` under the
    * agent trace of 13.5 (`phase5Agent` sets `p5.checks.agent`), which must record nothing but the ServiceLoader
    * resources and would record the serialisation this check performs on purpose.
    */
  val serialize: Option[AnyRef => Option[String]] =
    if java.lang.Boolean.getBoolean("p5.checks.agent") then None
    else
      Some { value =>
        try
          new java.io.ObjectOutputStream(new java.io.ByteArrayOutputStream).writeObject(value)
          None
        catch case e: Throwable => Some(e.getClass.getName + ": " + e.getMessage)
      }

  def exit(code: Int): Unit = System.exit(code)
