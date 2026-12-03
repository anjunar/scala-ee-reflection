package com.acme.proxy

import java.io.IOException

import scala.concurrent.Future

/** Overloads, inherited and overridden generic members, parameterless members (a concrete one), an abstract `var`,
  * exceptions and a `Future` result. `version` and `origin` are `def`s: a generated proxy cannot delegate a `val` per
  * call (decision D3 of docs/proxies/generated-proxies.md; until milestone 2 they were `val`s).
  */
trait UserRepo extends Base[String]:
  override def save(item: String): String
  override def saveAll(items: Array[String]): Int
  def find(id: Int): String
  def find(name: String): String
  def find(id: Long, deep: Boolean): String
  def label: String
  def version: Int
  def origin: String = "UserRepo.origin"
  var note: String
  /** Throws an `IOException` without declaring it. */
  def risky(): String
  @throws[IOException]
  def declared(): String
  def fail(): String
  def async(): Future[String]
