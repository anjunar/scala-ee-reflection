package com.acme.proxy

// Phase 6a (11.7 of docs/proxies/generated-proxies.md): extension methods and given members in proxied types, and
// serialisation of generated proxies.

/** A trait with an extension method and an abstract given: its proxy overrides both, the extension method with an
  * extension method.
  */
trait Formatter:
  extension (n: Int) def formatted: String
  given ordering: Ordering[String]

@p5.lib.Scoped
final class FormatterImpl extends Formatter:
  extension (n: Int) def formatted: String = "#" + n
  given ordering: Ordering[String]           = Ordering.String.reverse

/** A class with an extension method: its intercepted subclass (S4) intercepts it. */
@p5.lib.Scoped
class Labeler(prefix: String):
  extension (s: String) def labelled: String = prefix + s

/** A trait that declares java.io.Serializable, served by a trait shape (R151, an info). */
trait Ticket extends java.io.Serializable:
  def code(): String

@p5.lib.Scoped
final class TicketImpl(c: String) extends Ticket:
  def code(): String = c

/** A class that declares java.io.Serializable, with both class proxies (R151). */
@p5.lib.Scoped
class Visit(name: String) extends java.io.Serializable:
  def visitor(): String = name
