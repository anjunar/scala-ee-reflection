package app

import com.anjunar.scalaee.reflection.annotation.unreflected
import framework.{Local, NotBlank, Remark}

// 1.1.0, Scala EE Validation's RR-V1 (docs/v1-1/report.md; its docs/v2/rr-v1.md), rule 5: a class is a root when a
// member carries an annotation whose class reaches @reflect: a constructor parameter, a def, a var, a type argument of a
// member's type, a method parameter, or a member inherited from a trait.
final case class Person(@NotBlank name: String)

class Greeter:
  @NotBlank def greeting: String = "hello"

class Counter:
  @NotBlank var label: String = ""

class Basket(val items: List[String @NotBlank])

class Worker:
  def work(@NotBlank task: String): String = task

trait Titled:
  @NotBlank def title: String

class Book(val title: String) extends Titled

trait Marked:
  @Local def mark: String

// Not roots: an annotation that does not reach @reflect, an inherited one whose class is @notInherited (Marked itself is
// a root), and a member left out by @unreflected.
class Loose(@Remark val note: String)

class MarkedImpl(val mark: String) extends Marked

class Skipped:
  @unreflected @NotBlank def hidden: String = ""
