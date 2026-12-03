package oracle

import scala.collection.mutable

import com.anjunar.scalaee.reflection.*
import oracle.data.{OracleCorpus, OracleMacro}

/** Phase 4, milestones 1 and 2: the conformance algebra against the compiler.
  *
  * The corpus and the compiler's answers come from `OracleMacro` (compile time, `Quotes`). For every ordered pair of
  * corpus types the algebra must not answer `Yes` where the compiler says no, nor `No` where it says yes (6.8,
  * ADR-009); `Unknown` is counted with its cause. Base types and member types as seen from applied receivers must equal
  * the compiler's where the algebra gives one. The lines are the same on the JVM and on Node.js; the sbt task
  * `oracleCheck` compares them. The last line is `result: PASS` or `result: FAIL`.
  *
  * Two lookups: `full` knows every class, object and opaque type the corpus reaches (the algebra's own soundness and
  * reach); `described` knows only the fixture declarations and the built-in classes, as a registry does that has
  * descriptors for the fixtures and no skeletons of library classes.
  */
object Main:

  def main(args: Array[String]): Unit =
    val c      = OracleCorpus.decode(OracleMacro.corpus)
    val n      = c.types.size
    val params = c.parameters.map((o, i, p) => (o, i) -> p).toMap
    val full   = TypeLookup.of(c.infos, params)
    val described = TypeLookup.of(c.infos.filter(_.symbol.value.startsWith("oracle/")), params)
    val out       = Vector.newBuilder[String]
    var failures  = 0

    out += s"oracle: $n corpus types, ${n * n} ordered pairs, ${c.infos.size} type infos, ${c.parameters.size} method type parameters"
    val compilerYes = c.answers.count(_ == 'Y')
    val compilerNo  = c.answers.count(_ == 'N')
    val compilerErr = c.answers.count(_ == 'E')
    out += s"compiler: yes $compilerYes, no $compilerNo, failed $compilerErr"
    c.notes.sorted.foreach(note => out += "note: " + note)
    if c.notes.exists(_.startsWith("conversion collision")) then failures += 1

    def pairs(label: String, lookup: TypeLookup): Unit =
      var yes, no, unknown, unknownWhereYes, wrong = 0
      val causes   = mutable.TreeMap.empty[String, Int]
      val causeYes = mutable.TreeMap.empty[String, Int]
      val examples = mutable.TreeMap.empty[String, String]
      val wrongs   = Vector.newBuilder[String]
      for i <- 0 until n; j <- 0 until n do
        val expected = c.answers.charAt(i * n + j)
        if expected != 'E' then
          val r = TypeAlgebra.conforms(c.types(i), c.types(j), lookup)
          r match
            case Conformance.Yes =>
              yes += 1
              if expected == 'N' then
                wrong += 1
                wrongs += s"  $label: ${c.labels(i)} <: ${c.labels(j)}: algebra Yes, compiler no"
            case Conformance.No =>
              no += 1
              if expected == 'Y' then
                wrong += 1
                wrongs += s"  $label: ${c.labels(i)} <: ${c.labels(j)}: algebra No, compiler yes"
            case Conformance.Unknown(reason) =>
              unknown += 1
              if expected == 'Y' then unknownWhereYes += 1
              val cause = reason.takeWhile(_ != ':')
              causes(cause) = causes.getOrElse(cause, 0) + 1
              if expected == 'Y' then causeYes(cause) = causeYes.getOrElse(cause, 0) + 1
              if !examples.contains(cause) then examples(cause) = s"${c.labels(i)} <: ${c.labels(j)} ($reason)".replace('\n', ' ')
      val decided = yes + no + unknown
      out += f"algebra, $label lookup: yes $yes, no $no, unknown $unknown (${percent(unknown, decided)}), of which the compiler says yes $unknownWhereYes; disagreements $wrong"
      causes.toSeq.sortBy((k, v) => (-v, k)).foreach { (k, v) =>
        out += s"  unknown cause ($label): $k: $v (compiler yes ${causeYes.getOrElse(k, 0)}), e.g. ${examples(k)}"
      }
      val ws = wrongs.result()
      ws.take(200).foreach(out += _)
      if ws.size > 200 then out += s"  ... ${ws.size - 200} more"
      failures += wrong

    if args.contains("--dump") then
      // Analysis aid, not part of the check: every pair with the compiler's and the algebra's answer.
      for i <- 0 until n; j <- 0 until n do
        val r = TypeAlgebra.conforms(c.types(i), c.types(j), full)
        println(s"pair ${c.answers.charAt(i * n + j)} ${r match { case Conformance.Unknown(x) => "U(" + x + ")"; case o => o.toString }} | ${c.labels(i)} <: ${c.labels(j)}")
      return

    pairs("full", full)
    pairs("described", described)

    // Base types (6.8 baseType): equal to the compiler's wherever the algebra gives one.
    var baseEqual, baseMissing, baseWrong = 0
    c.baseTypes.foreach { (i, b, expected) =>
      TypeAlgebra.baseType(c.types(i), b, full) match
        case Some(t) if t == expected => baseEqual += 1
        case Some(t) =>
          baseWrong += 1
          out += s"  baseType: ${c.labels(i)} for ${b.value}: algebra ${t.show}, compiler ${expected.show}"
        case None =>
          baseMissing += 1
          out += s"  baseType missing: ${c.labels(i)} for ${b.value} (compiler ${expected.show})"
    }
    out += s"baseType, full lookup: ${c.baseTypes.size} checks, equal $baseEqual, none $baseMissing, different $baseWrong"
    failures += baseWrong

    // Member types as seen from applied receivers (6.4, 7.3): asSeenFrom over the stored base types.
    var memberEqual, memberMissing, memberWrong = 0
    val levels = mutable.TreeMap.empty[Int, Int]
    c.members.foreach { (label, receiver, owner, declared, expected) =>
      TypeAlgebra.asSeenFrom(declared, receiver, owner, full) match
        case Some(t) if t == expected =>
          memberEqual += 1
          val depth = label.takeWhile(_ != '|').toInt
          levels(depth) = levels.getOrElse(depth, 0) + 1
        case Some(t) =>
          memberWrong += 1
          out += s"  asSeenFrom: $label: algebra ${t.show}, compiler ${expected.show}"
        case None =>
          memberMissing += 1
          out += s"  asSeenFrom missing: $label"
    }
    out += s"asSeenFrom, full lookup: ${c.members.size} member types, equal $memberEqual, none $memberMissing, different $memberWrong"
    out += "  equal by levels of inheritance between receiver and owner: " + levels.map((k, v) => s"$k: $v").mkString(", ")
    failures += memberWrong + memberMissing

    out += (if failures == 0 then "result: PASS" else s"result: FAIL ($failures)")
    out.result().foreach(println)

  private def percent(a: Int, b: Int): String =
    if b == 0 then "0.0 %"
    else
      val tenths = (a.toLong * 1000 + b / 2) / b
      s"${tenths / 10}.${tenths % 10} %"
