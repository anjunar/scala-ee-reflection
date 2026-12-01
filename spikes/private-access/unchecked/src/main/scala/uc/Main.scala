package uc

import spike.pa.PrivateAccess

/** Runs every operation of the unchecked accessor and prints what happens, one line per operation. */
object Main:

  private def attempt(label: String)(body: => Any): Unit =
    val result =
      try "ok " + String.valueOf(body)
      catch case e: Throwable => e.getClass.getName + ": " + e.getMessage
    println(s"  $label -> $result")

  def main(args: Array[String]): Unit =
    println(Infer.flags)
    println(Params.flags)
    println("after both accessors were expanded, " + Infer.flagsAfter)
    println("strict layout:    " + Infer.strictAccess.layout)
    println("unchecked layout: " + Infer.access.layout)
    val a = Infer.access
    val i = Infer.make()
    for p <- 0 until 3 do attempt(s"get $p")(a.get(p, i))
    attempt("invoke 0 helper(10)")(a.invoke(0, i, Array[Any](10)))
    attempt("invoke 1 neverUsed(2)")(a.invoke(1, i, Array[Any](2)))
    attempt("construct 0, then sum")(a.construct(0, Array.empty[Any]).sum)
