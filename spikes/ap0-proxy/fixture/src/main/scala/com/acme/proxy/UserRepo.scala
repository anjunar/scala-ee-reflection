package com.acme.proxy

import java.io.IOException

import scala.concurrent.Future

/** Overloads, inherited and overridden generic members, abstract and concrete `val`, an abstract `var`, exceptions and
  * a `Future` result.
  */
trait UserRepo extends Base[String]:
  override def save(item: String): String
  override def saveAll(items: Array[String]): Int
  def find(id: Int): String
  def find(name: String): String
  def find(id: Long, deep: Boolean): String
  def label: String
  val version: Int
  val origin: String = "UserRepo.origin"
  var note: String
  /** Throws an `IOException` without declaring it. */
  def risky(): String
  @throws[IOException]
  def declared(): String
  def fail(): String
  def async(): Future[String]
