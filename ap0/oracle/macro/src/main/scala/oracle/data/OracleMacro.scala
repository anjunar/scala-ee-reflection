package oracle.data

import scala.collection.mutable
import scala.quoted.{Expr, Quotes}

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.internal.quoted.TypeConversion

/** Phase 4, milestone 2: the compiler as oracle of the conformance algebra.
  *
  * At compile time, through `Quotes`, the macro builds a corpus of types over the fixtures in package `oracle` and over
  * library types, converts each with the shared conversion (the one the generator and the `TypeToken` macro use) and asks
  * the compiler's own subtype check (`TypeRepr.<:<`) for every ordered pair. It also records the type information the
  * algebra needs (base types as the compiler computes them, type parameters, opaque types), the compiler's base types of
  * every corpus type and its member types as seen from applied receivers. The check program (`oracle.Main`) compares the
  * algebra's answers with these on the JVM and on Node.js.
  */
object OracleMacro:

  inline def corpus: Array[String] = ${ corpusImpl }

  def corpusImpl(using q: Quotes): Expr[Array[String]] =
    val text = OracleCorpus.encode(new Build[q.type](q).run())
    Expr(OracleCodec.chunk(text))

private final class Build[Q <: Quotes](val q: Q):
  import q.reflect.*
  private given Quotes = q

  private val conv = new TypeConversion[q.type](q)

  private def cls(name: String): Symbol = Symbol.requiredClass(name)
  private def mod(name: String): Symbol = Symbol.requiredModule(name)
  private def t(name: String): TypeRepr = cls(name).typeRef
  private def ap(name: String, args: TypeRepr*): TypeRepr = cls(name).typeRef.appliedTo(args.toList)
  private def obj(name: String): TypeRepr = mod(name).termRef
  private def or(ts: TypeRepr*): TypeRepr  = ts.reduceLeft(OrType(_, _))
  private def and(ts: TypeRepr*): TypeRepr = ts.reduceLeft(AndType(_, _))

  private val any      = TypeRepr.of[Any]
  private val nothing  = TypeRepr.of[Nothing]
  private val nul      = TypeRepr.of[Null]
  private val string   = TypeRepr.of[String]
  private val int      = TypeRepr.of[Int]
  private def wild(lo: TypeRepr = nothing, hi: TypeRepr = any): TypeRepr = TypeBounds(lo, hi)

  private val dog    = t("oracle.Dog")
  private val cat    = t("oracle.Cat")
  private val pet    = t("oracle.Pet")
  private val animal = t("oracle.Animal")
  private val named  = t("oracle.Named")

  private val units                   = mod("oracle.Units")
  private def unitsType(name: String) = units.termRef.select(units.moduleClass.typeMember(name))
  private def typeParam(owner: Symbol, i: Int): TypeRepr =
    (if owner.isClassDef then owner.declaredTypes.filter(_.isTypeParam) else owner.paramSymss.flatten.filter(_.isTypeParam))(i).typeRef
  private val methods = mod("oracle.Methods").moduleClass
  private val poly    = methods.declaredMethod("poly").head
  private val pattern = methods.declaredMethod("pattern").head

  private def corpus: Vector[TypeRepr] =
    val b = Vector.newBuilder[TypeRepr]
    // Lattice and library classes.
    b ++= Seq(any, TypeRepr.of[AnyVal], TypeRepr.of[AnyRef], TypeRepr.of[Matchable], nothing, nul, TypeRepr.of[scala.Singleton])
    b ++= Seq(int, TypeRepr.of[Long], TypeRepr.of[Double], TypeRepr.of[Boolean], TypeRepr.of[Char], TypeRepr.of[Unit])
    b ++= Seq(string, t("java.lang.CharSequence"), t("java.io.Serializable"), t("java.lang.Integer"), t("java.lang.Number"))
    b ++= Seq(t("scala.Product"), t("scala.Tuple"), t("scala.NonEmptyTuple"), obj("scala.EmptyTuple"))
    // Fixture classes, objects, enum, value class.
    b ++= Seq(animal, named, pet, dog, cat, t("oracle.Puppy"), t("oracle.StrBag"), t("oracle.Leaf3"), t("oracle.SwapLeaf"))
    b ++= Seq(t("oracle.FbLeaf"), t("oracle.ListHK"), t("oracle.Circle"), t("oracle.Shape"), t("oracle.ValueC"), t("oracle.Color"))
    b ++= Seq(obj("oracle.Singleton1"), obj("oracle.Singleton2"), obj("oracle.Empty"), obj("scala.None"), obj("scala.collection.immutable.Nil"))
    b ++= Seq(TermRef(obj("oracle.Color"), "Red"), TermRef(obj("oracle.Color"), "Green"))
    b += mod("oracle.Color").moduleClass.typeMember("Custom").typeRef
    // Constants.
    b ++= Seq(IntConstant(1), IntConstant(2), LongConstant(1L), StringConstant("a"), BooleanConstant(true), CharConstant('c'), DoubleConstant(2.5))
      .map(ConstantType(_))
    // Generic classes applied to a grid of arguments, wildcards included.
    val constructors = Seq(
      "oracle.Box", "oracle.CoBox", "oracle.ContraBox", "scala.collection.immutable.List", "scala.Option", "oracle.Container",
      "oracle.Bag", "scala.Array", "java.lang.Comparable", "java.util.List"
    )
    val arguments = Seq(dog, pet, animal, string, any, nothing, wild(), wild(hi = pet), wild(lo = dog))
    for c <- constructors; a <- arguments do b += ap(c, a)
    // Further applied types: two parameters, functions, three levels of generic inheritance, F-bounds, higher kinds.
    b ++= Seq(ap("oracle.Pair", dog, pet), ap("oracle.Pair", dog, animal), ap("oracle.Pair", pet, dog), ap("oracle.Pair", wild(), dog))
    b ++= Seq(ap("scala.collection.immutable.Map", string, int), ap("scala.collection.immutable.Map", string, any), ap("scala.collection.immutable.Map", any, int))
    b ++= Seq(ap("scala.Function1", pet, dog), ap("scala.Function1", dog, pet), ap("scala.Function1", any, nothing), ap("scala.Function1", nothing, any))
    val listString = ap("scala.collection.immutable.List", string)
    b ++= Seq(ap("oracle.Base0", listString, int), ap("oracle.Base0", string, int), ap("oracle.Base0", dog, ap("oracle.Box", pet)))
    b ++= Seq(ap("oracle.Base1", listString), ap("oracle.Base1", string), ap("oracle.Base2", string), ap("oracle.Base2", int))
    b ++= Seq(ap("oracle.Mixed", dog), ap("oracle.Mixed", pet), ap("oracle.Base1", ap("scala.Option", dog)), ap("oracle.Base1", ap("scala.Option", pet)))
    b ++= Seq(ap("oracle.Swap", dog, ap("oracle.Box", pet)), ap("oracle.Swap", ap("oracle.Box", pet), dog))
    b ++= Seq(ap("oracle.Fb", t("oracle.FbLeaf")), ap("oracle.Fb", wild()), ap("oracle.Fb", wild(hi = ap("oracle.Fb", wild()))))
    b ++= Seq(ap("oracle.HK", t("scala.collection.immutable.List")), ap("oracle.HK", t("scala.collection.immutable.Seq")), ap("oracle.HK", t("scala.Option")))
    b ++= Seq(ap("oracle.Bounded", dog), ap("oracle.Bounded", wild()), ap("oracle.Bounded", wild(hi = pet)), ap("oracle.Lower", pet), ap("oracle.Lower", wild(lo = dog)))
    b ++= Seq(ap("scala.collection.immutable.Seq", pet), ap("scala.collection.Iterable", animal), ap("scala.collection.Seq", dog))
    b ++= Seq(ap("scala.Some", string), ap("scala.Some", dog), ap("scala.util.Either", string, int), ap("scala.util.Right", nothing, int), ap("scala.util.Left", string, nothing))
    b ++= Seq(ap("java.util.ArrayList", string), ap("java.util.Collection", wild(hi = t("java.lang.CharSequence"))), ap("java.util.Collection", string))
    // Tuples: TupleN and the generic tuple *:.
    b ++= Seq(ap("scala.Tuple2", int, string), ap("scala.Tuple2", any, any), ap("scala.*:", int, ap("scala.*:", string, obj("scala.EmptyTuple"))), ap("scala.Tuple1", int))
    // Unions and intersections.
    b ++= Seq(or(dog, cat), or(dog, string), or(int, string), or(pet, nul), or(dog, nul), or(string, nul))
    b ++= Seq(or(ap("oracle.CoBox", dog), ap("oracle.CoBox", cat)), or(obj("oracle.Singleton1"), obj("oracle.Singleton2")))
    b ++= Seq(or(ConstantType(IntConstant(1)), ConstantType(IntConstant(2))), or(ap("scala.Option", dog), ap("scala.collection.immutable.List", dog)))
    b ++= Seq(and(pet, named), and(dog, named), and(animal, t("java.io.Serializable")), and(ap("oracle.CoBox", dog), ap("oracle.CoBox", cat)))
    b ++= Seq(and(named, animal, pet), and(ap("java.lang.Comparable", string), t("java.lang.CharSequence")), or(and(dog, named), cat))
    b ++= Seq(ap("oracle.CoBox", or(dog, cat)), ap("oracle.CoBox", and(pet, named)), ap("oracle.Box", or(dog, cat)))
    // Opaque types and aliases (dealiased by the conversion).
    b ++= Seq(unitsType("Meters"), unitsType("Tagged").appliedTo(dog), unitsType("Tagged").appliedTo(pet), unitsType("Id").appliedTo(int))
    b ++= Seq(unitsType("Id").appliedTo(any), unitsType("Name"), unitsType("Alias"), unitsType("Pairing").appliedTo(dog))
    // Type parameters of classes and methods.
    b ++= Seq(typeParam(cls("oracle.Bounded"), 0), typeParam(cls("oracle.Box"), 0), typeParam(cls("oracle.Lower"), 0), typeParam(cls("oracle.Fb"), 0))
    b ++= Seq(typeParam(poly, 0), typeParam(poly, 1), typeParam(pattern, 0))
    // Higher kinds: unapplied constructors and type lambdas; a refinement.
    b ++= Seq(t("scala.collection.immutable.List"), t("scala.Option"))
    b += TypeLambda(List("X"), _ => List(TypeBounds.empty), tl => ap("scala.collection.immutable.Map", string, tl.param(0)))
    b += TypeLambda(List("X"), _ => List(TypeBounds.empty), tl => ap("scala.collection.immutable.List", tl.param(0)))
    b += Refinement(animal, "name", string)
    b.result()

  def run(): OracleCorpus =
    val notes = Vector.newBuilder[String]

    // The corpus, deduplicated by the converted type. Two compiler types that convert to one canonical type must be
    // equivalent for the compiler; otherwise the conversion loses information, a finding of its own.
    val reprs  = mutable.ArrayBuffer.empty[TypeRepr]
    val types  = mutable.ArrayBuffer.empty[Type]
    val byType = mutable.HashMap.empty[Type, Int]
    corpus.foreach { r =>
      val c = conv.toType(r)
      byType.get(c) match
        case None =>
          byType(c) = types.size
          reprs += r
          types += c
        case Some(i) =>
          val same = try reprs(i) =:= r catch case e: Throwable => false
          if !same then notes += "conversion collision: " + reprs(i).show + " and " + r.show + " both convert to " + c.show
    }
    val n = types.size

    // The compiler's answers.
    val answers = new StringBuilder(n * n)
    for i <- 0 until n; j <- 0 until n do
      val a =
        try if reprs(i) <:< reprs(j) then 'Y' else 'N'
        catch
          case e: Throwable =>
            notes += "compiler failed on " + reprs(i).show + " <: " + reprs(j).show + ": " + e.getClass.getName
            'E'
      answers += a

    // Type information: every class, object and opaque type the corpus reaches, through base types and bounds.
    val values   = mutable.LinkedHashMap.empty[Symbol, TypeRepr]
    val classes  = mutable.LinkedHashMap.empty[Symbol, Unit]
    val opaques  = mutable.LinkedHashMap.empty[Symbol, TypeRepr]
    val queue    = mutable.Queue.empty[Symbol]
    val visiting = mutable.HashSet.empty[TypeRepr]
    def addClass(s: Symbol): Unit =
      if s.isClassDef && s != defn.NothingClass && s != defn.NullClass && !classes.contains(s) then
        classes(s) = ()
        queue.enqueue(s)
    def walk(t: TypeRepr): Unit =
      if visiting.add(t) then
        t match
          case AppliedType(f, as) => walk(f); as.foreach(walk)
          case tr: TypeRef =>
            val s = tr.typeSymbol
            if s.isClassDef then addClass(s)
            else if s.flags.is(Flags.Opaque) then
              if !opaques.contains(s) then
                opaques(s) = tr.qualifier
                opaqueBounds(s, tr.qualifier).foreach(walk)
            else if s.isAliasType then walk(tr.dealias)
          case tr: TermRef =>
            val s = tr.termSymbol
            if s.flags.is(Flags.Module) then addClass(s.moduleClass)
            else
              if !values.contains(s) then values(s) = tr.widen
              walk(tr.widen)
          case OrType(a, b)        => walk(a); walk(b)
          case AndType(a, b)       => walk(a); walk(b)
          case TypeBounds(lo, hi)  => walk(lo); walk(hi)
          case tl: TypeLambda      => walk(tl.resType)
          case AnnotatedType(u, _) => walk(u)
          case ConstantType(_)     => walk(t.widen)
          case ByNameType(u)       => walk(u)
          case Refinement(p, _, i) => walk(p); walk(i)
          case _                   => ()
    def opaqueBounds(s: Symbol, prefix: TypeRepr): List[TypeRepr] = prefix.memberType(s) match
      case tl: TypeLambda => List(tl.resType)
      case other          => List(other)
    reprs.foreach(walk)
    List(poly, pattern).foreach(m => m.paramSymss.flatten.filter(_.isTypeParam).foreach(tp => walk(tp.typeRef)))
    val infos = Vector.newBuilder[TypeInfo]
    while queue.nonEmpty do
      val s    = queue.dequeue()
      val self = This(s).tpe
      self.baseClasses.foreach { b =>
        addClass(b)
        walk(self.baseType(b))
      }
      if !s.flags.is(Flags.Module) then
        s.declaredTypes.filter(_.isTypeParam).foreach(tp => walk(self.memberType(tp)))
      infos += conv.classInfo(s, TypeInfoLevel.Skeleton)
    opaques.foreach((s, prefix) => infos += conv.opaqueInfo(s, prefix))
    values.foreach((s, widened) => infos += TypeInfo.ValueInfo(conv.symbolId(s), conv.toType(widened)))

    val parameters = List(poly, pattern).flatMap { m =>
      conv.typeParameterInfos(m).zipWithIndex.map((tp, i) => (conv.symbolId(m), i, tp))
    }.toVector

    // The compiler's base types of every corpus type of a class, applied, singleton or constant form.
    val baseTypes = Vector.newBuilder[(Int, SymbolId, Type)]
    for i <- 0 until n do
      types(i) match
        case Type.Class(_) | Type.Applied(Type.Class(_), _) | Type.Singleton(_) | Type.Constant(_, _) =>
          val r = reprs(i)
          r.baseClasses.foreach { b =>
            if b != defn.NothingClass && b != defn.NullClass then baseTypes += ((i, conv.symbolId(b), conv.toType(r.baseType(b))))
          }
        case _ => ()

    // Member types as seen from applied receivers: every member declared in a generic fixture base class.
    val members = Vector.newBuilder[(String, Type, SymbolId, Type, Type)]
    def signature(t: TypeRepr): Type = t match
      case mt: MethodType => Type.Applied(Type.Class(SymbolId("<method>")), mt.paramTypes.map(conv.toType) :+ conv.toType(mt.resType))
      case other          => conv.toType(other)
    def hasWildcard(t: Type): Boolean = t match
      case _: Type.Wildcard    => true
      case Type.Applied(c, as) => hasWildcard(c) || as.exists(hasWildcard)
      case _                   => false
    def parentsOf(c: Symbol): List[Symbol] = c.tree match
      case cd: ClassDef =>
        cd.parents.map {
          case tt: TypeTree => tt.tpe.typeSymbol
          case term: Term   => term.tpe.typeSymbol
          case _            => Symbol.noSymbol
        }
      case _ => Nil
    // Levels of inheritance from c up to owner: 0 for the owner itself, 1 for a direct subclass.
    def levels(c: Symbol, owner: Symbol): Int =
      if c == owner then 0
      else
        val ds = parentsOf(c).filter(p => p.isClassDef && p.typeRef.baseClasses.contains(owner)).map(levels(_, owner))
        if ds.isEmpty then -1 else ds.min + 1
    for i <- 0 until n do
      types(i) match
        // Receivers with wildcard arguments are left out: the compiler's member type is then a selection on the
        // receiver (`Container[?]#A`), which the conversion maps to the parameter; the algebra approximates instead.
        case receiver @ (Type.Class(_) | Type.Applied(Type.Class(_), _)) if !hasWildcard(receiver) =>
          val r = reprs(i)
          r.baseClasses.filter(b => b.fullName.startsWith("oracle.") && b.declaredTypes.exists(_.isTypeParam)).foreach { owner =>
            owner.declarations
              .filter(m => (m.isDefDef || m.isValDef) && !m.isClassConstructor && !m.flags.is(Flags.Synthetic) && !m.flags.is(Flags.Private) &&
                m.paramSymss.flatten.forall(!_.isTypeParam) && !m.flags.is(Flags.ParamAccessor))
              .foreach { m =>
                val declared = signature(This(owner).tpe.memberType(m))
                val seen     = signature(r.memberType(m))
                members += ((levels(r.typeSymbol, owner).toString + "|" + r.show + " # " + owner.name + "." + m.name, receiver, conv.symbolId(owner), declared, seen))
              }
          }
        case _ => ()

    OracleCorpus(
      types.toVector,
      reprs.map(_.show).toVector,
      answers.toString,
      infos.result(),
      parameters,
      baseTypes.result(),
      members.result(),
      Vector.empty,
      notes.result()
    )
