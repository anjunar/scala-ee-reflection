package com.acme.proxy

import scala.concurrent.Future

/** Its shape [Auditable, Greeter] is deliberately not registered (check 8). */
final class AuditedGreeter extends Greeter, Auditable:
  def greet(name: String): String              = "audited " + name
  def greetLater(name: String): Future[String] = Future.successful(greet(name))
  def greeting: String                         = "audited"
  def find(id: Int): String                    = "AuditedGreeter.find " + id
  def audit(): String                          = "AuditedGreeter.audit"
