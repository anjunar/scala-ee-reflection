package cold

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.annotation.reflect

// 1.1.0, Scala EE Validation's RR-V8 (docs/v1-1/report.md): constraint classes of the shape Validation's built-ins have
// (its scala-ee-validation-tests Domain.scala and bench Model.scala), without Validation itself. Every constraint class
// carries @reflect (typed instances) and the meta-annotation @Constraint; composed ones carry further constraints and
// @OverridesAttribute on a constructor parameter. Nothing here validates: the probe (Main.scala) only reads the metadata
// the way Validation's metadata build reads it.

/** The groups of 4.5 of Validation: `Default`, and groups that extend it or not. */
trait Default
trait Publication extends Default
trait Basic
trait Expensive

/** A rule object, passed to `@Satisfies` as a stable object (AnnotationValue.EnumCase). */
trait Rule

@reflect
final class Constraint(val validatedBy: Array[Class[?]] = Array()) extends StaticAnnotation

@reflect
final class OverridesAttribute(val constraint: Class[?], val name: String) extends StaticAnnotation

@reflect
final class Valid extends StaticAnnotation

@reflect @Constraint()
final class NotBlank(val message: String = "{cold.NotBlank.message}", val groups: Array[Class[?]] = Array()) extends StaticAnnotation

@reflect @Constraint()
final class Size(
    val min: Int = 0,
    val max: Int = Int.MaxValue,
    val message: String = "{cold.Size.message}",
    val groups: Array[Class[?]] = Array()
) extends StaticAnnotation

@reflect @Constraint()
final class Pattern(val regexp: String, val message: String = "{cold.Pattern.message}", val groups: Array[Class[?]] = Array())
    extends StaticAnnotation

@reflect @Constraint()
final class Email(val message: String = "{cold.Email.message}", val groups: Array[Class[?]] = Array()) extends StaticAnnotation

@reflect @Constraint()
final class Min(val value: Long, val message: String = "{cold.Min.message}", val groups: Array[Class[?]] = Array())
    extends StaticAnnotation

@reflect @Constraint()
final class GreaterThan(val other: String, val message: String = "{cold.GreaterThan.message}", val groups: Array[Class[?]] = Array())
    extends StaticAnnotation

@reflect @Constraint()
final class Satisfies(val rule: Rule, val message: String = "{cold.Satisfies.message}", val groups: Array[Class[?]] = Array())
    extends StaticAnnotation

/** Container element constraints, written as nested annotations (Validation's `@Each`, `@EachKey`, `@EachValue`). */
@reflect @Constraint()
final class Each(val value: Array[StaticAnnotation]) extends StaticAnnotation

@reflect @Constraint()
final class EachKey(val value: Array[StaticAnnotation]) extends StaticAnnotation

@reflect @Constraint()
final class EachValue(val value: Array[StaticAnnotation]) extends StaticAnnotation

/** Composed: every part applies; its `max` overrides the composing `@Size`'s. */
@reflect @Constraint() @NotBlank @Size(min = 3, max = 20) @Pattern(regexp = "[a-z0-9_]*")
final class Username(
    @OverridesAttribute(classOf[Size], "max") val max: Int = 20,
    val message: String = "{cold.Username.message}",
    val groups: Array[Class[?]] = Array()
) extends StaticAnnotation

/** Composed with a group of its own. */
@reflect @Constraint() @Pattern(regexp = "[a-z-]*") @Size(max = 30)
final class Slug(val message: String = "{cold.Slug.message}", val groups: Array[Class[?]] = Array()) extends StaticAnnotation
