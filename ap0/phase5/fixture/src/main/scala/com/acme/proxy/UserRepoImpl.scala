package com.acme.proxy

import java.io.IOException

import scala.concurrent.Future

/** Final class behind the shape [Auditable, UserRepo], requested through `@RequestScoped`, which requests through
  * `@Scoped`, which carries `@proxied` (transitive, RR-2). Does not override `describe`.
  */
@p5.lib.RequestScoped
final class UserRepoImpl(val name: String) extends UserRepo, Auditable:
  def save(item: String): String            = name + ".save(" + item + ")"
  def saveAll(items: Array[String]): Int    = items.length
  def kind(): String                        = name + ".kind"
  def find(id: Int): String                 = name + ".find(Int " + id + ")"
  def find(n: String): String               = name + ".find(String " + n + ")"
  def find(id: Long, deep: Boolean): String = name + ".find(Long " + id + ", " + deep + ")"
  def label: String                         = name + ".label"
  val version: Int                          = 7
  var note: String                          = name + ".note"
  def risky(): String                       = throw new IOException(name + ": undeclared checked")
  def declared(): String                    = throw new IOException(name + ": declared checked")
  def fail(): String                        = throw new IllegalStateException(name + ": unchecked")
  def async(): Future[String]               = Future.successful(name + ".async")
  def audit(): String                       = name + ".audit"
