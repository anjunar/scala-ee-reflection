package com.acme.proxy

import java.util.concurrent.ConcurrentLinkedQueue

import scala.concurrent.{Future, Promise}

/** Case class behind the shape [Greeter]. Records the calls it receives and the thread they run on. */
final case class FriendlyGreeter(greeting: String) extends Greeter:
  @volatile var calls: Int         = 0
  @volatile var lastThread: String = ""
  private val pending              = new ConcurrentLinkedQueue[(String, Promise[String])]()

  // An interceptor binding on a member requests the class's shape [Greeter] (11.4).
  @p5.lib.Logged
  def greet(name: String): String =
    calls += 1
    lastThread = Thread.currentThread().getName
    greeting + ", " + name

  /** Returns an incomplete future; [[completePending]] completes it. */
  def greetLater(name: String): Future[String] =
    val p = Promise[String]()
    pending.add((name, p))
    p.future

  def completePending(): Int =
    var n    = 0
    var next = pending.poll()
    while next != null do
      next._2.success(greeting + ", " + next._1)
      n += 1
      next = pending.poll()
    n
