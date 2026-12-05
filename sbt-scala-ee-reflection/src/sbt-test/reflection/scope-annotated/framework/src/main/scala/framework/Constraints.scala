package framework

import com.anjunar.scalaee.reflection.annotation.{notInherited, reflect}

// 1.1.0, Scala EE Validation's RR-V1 (docs/v1-1/report.md): a validation framework marks its constraint classes once;
// a class whose members carry them is a root of the Annotated scope (rule 5).
@reflect
final class NotBlank extends scala.annotation.StaticAnnotation

// A constraint that is not inherited (8.7): it makes a root only of the class that declares the member.
@reflect @notInherited
final class Local extends scala.annotation.StaticAnnotation

// An annotation whose class does not reach @reflect.
final class Remark extends scala.annotation.StaticAnnotation
