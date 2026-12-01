package spike.matrix

/** Question 1: sbt 2's built-in projectMatrix with jvmPlatform, jsPlatform and nativePlatform. */
object Hello:
  def main(args: Array[String]): Unit = println("hello from " + System.getProperty("java.vm.name", "?"))
