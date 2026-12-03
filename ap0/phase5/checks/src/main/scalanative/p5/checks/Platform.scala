package p5.checks

import com.anjunar.scalaee.reflection.intercept.ProxyFactory

/** The platform seam of the phase-5 suite (generated proxies, milestone 5), Scala Native side. Threads exist (Scala
  * Native 0.5 links multithreading when a thread is started). Java sources do not compile for Scala Native, so check 12
  * (the Java interface `p5.lib.JNamed`) does not run.
  */
object Platform:
  val name: String = "Scala Native"

  val threads: Boolean = true

  def runOnThread(threadName: String)(task: Runnable): Unit =
    val worker = new Thread(task, threadName)
    worker.start()
    worker.join()

  val javaInterfaces: Option[ProxyFactory => String] = None

  /** Check 26 (phase 6a): no Java serialisation on this platform. */
  val serialize: Option[AnyRef => Option[String]] = None

  def exit(code: Int): Unit = System.exit(code)
