package com.acme.app

import com.acme.domain.{Entity, User}

/** The app module's own class: annotated with the domain module's annotation, refers to a domain class. */
@Entity(table = "audit_log")
final class AuditEntry(val user: User, val action: String):
  def describe: String = s"${user.name}: $action"
