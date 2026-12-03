package com.acme.proxy

import scala.concurrent.Future

trait Greeter:
  def greet(name: String): String
  def greetLater(name: String): Future[String]
  def greeting: String
  /** Concrete; calls `greet` on `this`, which is the target: self-invocation is not intercepted (11.5). */
  def shout(name: String): String = greet(name).toUpperCase
