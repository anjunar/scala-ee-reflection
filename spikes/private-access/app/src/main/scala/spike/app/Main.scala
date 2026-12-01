package spike.app

/** `--bench` runs the benchmark after the checks; `--quick` shortens its rounds; `--rows N` sets the rows of the
  * scenario checks (default 1000, as in the prototype).
  */
object Main:
  def main(args: Array[String]): Unit =
    val all  = Platform.arguments(args)
    val rows = all.indexOf("--rows") match
      case -1 => 1000
      case i  => all(i + 1).toInt
    val failed = Checks.run(rows)
    if all.contains("--bench") then Bench.run(all.contains("--quick"))
    if failed > 0 then throw new RuntimeException(failed.toString + " checks failed")
