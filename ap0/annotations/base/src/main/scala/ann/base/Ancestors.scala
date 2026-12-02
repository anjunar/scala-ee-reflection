package ann.base

// Described ancestors in a module of their own: a diamond (Root, Left, Right), an abstract class with a declared-only
// annotation, a generic trait with a `using` clause and a generic method, a trait with an abstract `def` that a
// case-class accessor implements. The labels name the element that declares each occurrence.

@Marker("Root")
trait Root:
  @Marker("Root.m") def m(@Named("Root.m.x") x: Int): String
  @Marker("Root.over(Int)") def over(i: Int): String = "Root.over(Int)"
  @Marker("Root.over(String)") def over(s: String): String = "Root.over(String)"

@Marker("Left")
trait Left extends Root:
  @Marker("Left.m") override def m(@Named("Left.m.l") l: Int): String = "Left.m"

@Marker("Right")
trait Right extends Root:
  @Marker("Right.m") override def m(@Named("Right.m.r") r: Int): String = "Right.m"
  @Marker("Right.over(Int)") override def over(i: Int): String = "Right.over(Int)"

@Marker("Base") @Local("Base")
abstract class Base:
  @Marker("Base.prop") def prop: String
  @Local("Base.local") @Marker("Base.local") def local(): String = "Base.local"
  @Marker("Base.curried") def curried(@Named("Base.curried.a") a: Int)(@Named("Base.curried.b") b: Int): Int = a + b

@Marker("Repo")
trait Repo[T]:
  @Marker("Repo.save") def save(@Named("Repo.save.t") t: T)(using @Named("Repo.save.ev") ev: DummyImplicit): String
  @Marker("Repo.id") def id[X](@Named("Repo.id.x") x: X): X = x

@Marker("HasName")
trait HasName:
  @Marker("HasName.name") def name: String
