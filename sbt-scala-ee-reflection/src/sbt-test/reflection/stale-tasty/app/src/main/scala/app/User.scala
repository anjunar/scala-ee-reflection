package app

@Entity(table = "users")
class User(var name: String):
  def greet(prefix: String): String = s"$prefix $name"
