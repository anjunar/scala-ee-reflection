package com.acme.proxy

/** Combined with the Java interface `p5.lib.JNamed` of another module in the shape [Counter, JNamed] (A-19; 19, phase 5:
  * traits of two modules in one shape), requested here by `NamedCounter`.
  */
trait Counter:
  def increment(by: Int): Int
  def total: Int

/** Implements a Scala trait of this module and a Java interface of the library module. */
@p5.lib.RequestScoped
final class NamedCounter(private var label: String) extends Counter, p5.lib.JNamed:
  private var sum                     = 0
  def increment(by: Int): Int         = { sum += by; sum }
  def total: Int                      = sum
  def getName(): String               = label
  def setName(name: String): Unit     = label = name
  def count(prefix: String): Int      = if label.startsWith(prefix) then label.length else 0
