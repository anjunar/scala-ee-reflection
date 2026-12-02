package both

import com.anjunar.scalaee.reflection.*

/** Two modules adopted lib.money.Money: the registry refuses to start and names both (current behaviour). The
  * RegistryConflictException is thrown while the runtime's provider is instantiated, so on the JVM it reaches the caller
  * as the cause of ServiceLoader's ServiceConfigurationError (docs/phase3/report.md, open issues).
  */
object Main:
  def main(args: Array[String]): Unit =
    val message =
      try
        println("registry started with " + Reflection.registry.classes.size + " classes")
        ""
      catch
        case e: Throwable =>
          val chain = Iterator.iterate[Throwable](e)(_.getCause).takeWhile(_ != null).toVector
          println("thrown: " + chain.map(_.getClass.getSimpleName).mkString(" <- "))
          chain.collectFirst { case c: RegistryConflictException => c.getMessage }.getOrElse("")
    println("conflict: " + message)
    if !(message.contains("lib/money/Money#") && message.contains("'com_example_app'") && message.contains("'com_example_app2'")) then System.exit(1)
