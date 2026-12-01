package com.acme.domain

import java.util.UUID

trait Repository[T]:
  def findById(id: UUID): Option[T] = None
