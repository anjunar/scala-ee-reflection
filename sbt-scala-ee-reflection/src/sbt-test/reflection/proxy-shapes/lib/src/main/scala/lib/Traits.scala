package lib

trait Clock:
  def now(): Long

trait Greeter:
  def greet(name: String): String

final class Both extends Clock, Greeter:
  def now(): Long                  = 42L
  def greet(name: String): String = "hello " + name

final class Resource extends java.io.Closeable:
  var closes = 0
  def close(): Unit = closes += 1
