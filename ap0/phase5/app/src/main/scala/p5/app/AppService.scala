package p5.app

import com.acme.proxy.{Auditable, Greeter}
import p5.lib.Clock

import scala.concurrent.Future

/** Requests the shape [Auditable, Clock] in the assembling module: traits of the fixture module and of the library
  * module (19, phase 5).
  */
@p5.lib.RequestScoped
final class AppService extends Clock, Auditable:
  def now(): Long           = 42L
  def zone: String          = "UTC"
  def find(id: Int): String = "app " + id
  def audit(): String       = "app.audit"

/** A target for the shape [Greeter, Clock], which only `reflectionProxyShapes` of this module declares (12.2): no
  * annotation requests it.
  */
final class ClockGreeter extends Greeter, Clock:
  def greet(name: String): String              = "tick " + name
  def greetLater(name: String): Future[String] = Future.successful(greet(name))
  def greeting: String                         = "tick"
  def now(): Long                              = 7L
  def zone: String                             = "CET"

/** Phase-5 follow-up: a trait no class of the build requests; only the result type of the producer below does (RR-3). */
trait Ledger:
  def balance(): Long

final class LedgerImpl(start: Long) extends Ledger:
  def balance(): Long = start

/** A trait only a decorator's delegate parameter requests (RR-22). */
trait Notifier:
  def send(message: String): String

final class LogNotifier extends Notifier:
  def send(message: String): String = "sent " + message

/** Producers: `@Produced` requests `[Ledger]`; `@Session`, which also carries `@proxied`, requests the shape of
  * `AppService`'s traits on the member, `[Auditable, Clock]`, and nothing for `Producers` itself, which has no trait.
  */
object Producers:
  @p5.lib.Produced def ledger: Ledger    = new LedgerImpl(100)
  @p5.lib.Session def service(): AppService = new AppService

/** A decorator whose delegate parameter requests `[Notifier]`. */
final class Decorated(@p5.lib.Delegate val delegate: Notifier) extends Notifier:
  def send(message: String): String = "[" + delegate.send(message) + "]"

/** Phase-5 follow-up, decision 4: an optional request of a class with a proxyable trait registers its shape as any. */
trait Inventory:
  def count(): Int

@p5.lib.OptionalScoped
final class InventoryImpl extends Inventory:
  def count(): Int = 3
