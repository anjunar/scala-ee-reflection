package com.acme.domain

import java.util.UUID

@Entity(table = "users")
class User(val id: UUID, var name: String, val tags: Map[String, Option[List[String]]]):
  def greet(prefix: String): String = s"$prefix $name"
  def greet(times: Int): String = name * times
