package fy

/** The second module of Part 2, point 8: compiled and packaged on its own, found through its own index resource. */
class Order(val id: Int, val item: String = "widget"):
  def total(qty: Int): Int = qty * id

object Orders:
  def first: Order = new Order(1)
