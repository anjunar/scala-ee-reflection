package app

import com.anjunar.scalaee.reflection.annotation.reflect
import framework.{Extension, Loop1, Produces, Qualifier, Scoped, Service}

// CDI RR-5, rule 1: a chain of meta-annotations that reaches @reflect. Boundary carries Stereotype, which carries
// Scoped, whose class carries @reflect; CheckoutService is a root, and so are both annotation classes.
@Scoped
class Stereotype extends scala.annotation.StaticAnnotation

@Stereotype
class Boundary extends scala.annotation.StaticAnnotation

@Boundary
class CheckoutService(val prefix: String)

// Rule 2: @reflect inherited from a framework trait.
class AuditExtension extends Extension

// Rule 3: an annotation class that carries a meta-annotation without @reflect.
@Qualifier
class Premium extends scala.annotation.StaticAnnotation

// Rule 4: the traits of a requested proxy shape, with what their signatures reach (Refund only through PaymentApi).
trait PaymentApi:
  def pay(amount: Int): Receipt
  def refund(refund: Refund): Boolean = false

class Receipt(val id: Long)
class Refund(val receipt: Long)

@Service
class PaymentService extends PaymentApi:
  def pay(amount: Int): Receipt = Receipt(amount.toLong)

// Rule 4 for a result type: Resources reaches PooledConnection by its signature, the shape adds its trait Connection.
trait Connection:
  def query(sql: String): String

class PooledConnection extends Connection:
  def query(sql: String): String = sql

@reflect
class Resources:
  @Produces def connection(): PooledConnection = PooledConnection()

// Not described: an annotation class without meta-annotations that nothing uses, one with the compiler's own only, a
// class whose annotation's chain of meta-annotations ends without @reflect, and one whose chain is a cycle.
class Plain extends scala.annotation.StaticAnnotation

@deprecated("not used", "1.0")
class Old extends scala.annotation.StaticAnnotation

@Premium
class PremiumPayment(val amount: Int)

@Loop1
class Looped
