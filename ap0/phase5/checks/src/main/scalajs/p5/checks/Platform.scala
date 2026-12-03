package p5.checks

import com.anjunar.scalaee.reflection.intercept.ProxyFactory

/** The platform seam of the phase-5 suite (generated proxies, milestone 5), Scala.js side. There are no threads, so
  * check 3 does not proceed on another thread; Java sources do not compile for Scala.js, so check 12 (the Java
  * interface `p5.lib.JNamed`) does not run.
  */
object Platform:
  val name: String = "Scala.js"

  val threads: Boolean = false

  def runOnThread(threadName: String)(task: Runnable): Unit =
    throw new UnsupportedOperationException("no threads on Scala.js")

  val javaInterfaces: Option[ProxyFactory => String] = None

  def exit(code: Int): Unit =
    scala.scalajs.js.Dynamic.global.process.exit(code)
    ()
