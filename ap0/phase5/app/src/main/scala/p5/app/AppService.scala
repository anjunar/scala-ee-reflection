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
