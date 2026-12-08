import sbt.*
import sbt.Keys.*

import com.anjunar.scalaee.reflection.sbt.internal.GeneratorRunner

/** Phase 5 (docs/phase5/report.md) and generated proxies: the negative check of ap0Phase5Negative, every unsupported case
  * of 11.4 and 11.5, which the generator must report with its code (ap0Phase5NegLib is a library without the plugin: a
  * value class and a trait without descriptor), and the project ap0Phase5NegativeGenerated, which compiles the code the
  * check generates.
  *
  * The generator runner it calls directly is internal to plugin and build (review finding F11 of docs/phase6/freeze.md).
  */
object Phase5Negative {

  @transient val phase5NegativeCheck = taskKey[Unit]("Phase 5: the generator reports every unsupported case of 11.4 and 11.5 with its code")

  /** ap0Phase5Negative's `phase5NegativeCheck`: the generator on its class directory, every diagnostic expected, nothing
    * else, and exactly the proxy classes of the proxyable traits and classes.
    */
  lazy val settings: Seq[Setting[?]] = Seq(
    phase5NegativeCheck := {
      val c        = fileConverter.value
      val log      = streams.value.log
      val _        = (Compile / compile).value
      val classDir = (Compile / classDirectory).value.toPath
      val deps     = (Compile / dependencyClasspath).value.map(e => c.toPath(e.data))
      val out      = target.value / "ap0" / "phase5-negative"
      IO.delete(out)
      val args = Seq(
        "--classes", classDir.toString,
        "--classpath", deps.map(_.toString).mkString(java.io.File.pathSeparator),
        "--sources-out", (out / "scala").toString,
        "--resources-out", (out / "resources").toString,
        "--module-id", "com_anjunar_ap0_phase5_negative",
        "--diagnostics", (out / "diagnostics.txt").toString,
        "--proxy-shapes", "neg.A1,neg.B1;neg.JSealed;neg.Missing",
        // Phase 6a (RR-15, Q-43): a JDK interface described from its class file, and a name that is no class.
        "--adopt", "java.sql.Connection,neg.NoSuchClass"
      )
      val output      = GeneratorRunner.runForked(Ap0Golden.goldenGenerator.value, args)
      val diagnostics = if ((out / "diagnostics.txt").exists) IO.readLines(out / "diagnostics.txt") else Nil
      val expected = Seq(
        ("warning R131", "trait neg.Sealed carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: it is a sealed trait: the generated proxy class, in another file, cannot extend it"),
        ("warning R130", "neg.Plain carries @p5.lib.RequestScoped, which requests a proxy, but it implements no proxyable trait"),
        ("warning R133", "neg.SvcImpl.extra carries @p5.lib.Logged, but no trait of its proxy shape [neg.Svc] declares it"),
        ("warning R131", "trait neg.Ctx of neg.CtxImpl is left out of its proxy shape: it is not proxyable: its property c is not readable"),
        ("warning R130", "neg.CtxImpl carries @p5.lib.RequestScoped"),
        ("warning R130", "Traits without descriptor, which no proxy class can dispatch (11.3): neglib.LibTrait"),
        ("warning R132", "proxy shape [neg.A1, neg.B1] declared with reflectionProxyShapes is not registered: its members neg.A1.id and neg.B1.id share the JVM method id() with the result types scala.Int and scala.Long, none of which conforms to the others"),
        // 8.7: the class inherits the trait's request.
        ("warning R130", "neg.SealedImpl carries @p5.lib.Remote (on neg.Sealed), which requests a proxy, but it implements no proxyable trait"),
        ("warning R131", "trait neg.Sealed of neg.SealedImpl is left out of its proxy shape: it is not proxyable: it is a sealed trait"),
        ("warning R131", "entry [neg.JSealed]: not registered: neg.JSealed is not proxyable: it is a Java sealed interface"),
        ("warning R135", "entry [neg.Missing]: neg.Missing is no class, trait or Java interface on the classpath"),
        ("warning R136", "neg.NegProducers.plain carries @p5.lib.Produced, which requests the proxy shape of its result type"),
        ("warning R136", "neg.NegProducers.number carries @p5.lib.Produced"),
        ("warning R136", "neg.NegProducers.sealedOne carries @p5.lib.Produced"),
        ("warning R136", "neg.NegProducers.generic carries @p5.lib.Produced, which requests the proxy shape of its result type T, but it is a type parameter"),
        ("warning R137", "parameter plain of neg.NegDecorator carries @p5.lib.Delegate, which requests the proxy shape of its type"),
        ("warning R137", "parameter sealedOne of neg.NegDecorator carries @p5.lib.Delegate"),
        ("info R130", "neg.PlainOptional carries @p5.lib.OptionalScoped, which requests a proxy, but it implements no proxyable trait or Java interface: a generated trait proxy needs one (11.5). It has no delegating class proxy (S5): it is final: no generated class can extend it; and no intercepted subclass (S4): it is final: no generated class can extend it. The request is optional"),
        ("info R130", "neg.PlainStereotyped carries @p5.lib.OptionalStereotype, which requests a proxy"),
        ("warning R130", "neg.PlainOptionalBound carries @p5.lib.OptionalScoped, @p5.lib.Logged (on neg.PlainOptionalBound.x), which requests a proxy"),
        ("warning R130", "neg.PlainMixed carries @p5.lib.MixedScope, which requests a proxy"),
        // Generated proxies (docs/proxies/generated-proxies.md, milestone 2): decisions D3 and D4, and what a proxy class
        // written in Scala source cannot extend or override.
        ("warning R131", "trait neg.WithVal carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: its member neg.WithVal.v is a val: a generated proxy cannot delegate a val per call; declare it as def (decision D3)"),
        ("warning R131", "trait neg.WithVar carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: its member neg.WithVar.n is a concrete var: a generated proxy class can override neither its getter nor its setter with methods; declare it abstract, or a def and a def n_= (decision D3)"),
        ("warning R131", "trait neg.WithLazy carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: its member neg.WithLazy.l is a lazy val"),
        ("warning R131", "trait neg.WithInit carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: the initialiser of neg.WithInit runs a statement (line "),
        ("warning R131", "trait neg.WithComputed carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: the initialiser of neg.WithComputed initialises start with code (line "),
        ("warning R131", "trait neg.WithFinal carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: its member neg.WithFinal.f is final: a generated proxy class cannot override it"),
        ("warning R131", "trait neg.WithParams carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: it has trait parameters"),
        ("warning R131", "trait neg.WithType carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: it has the abstract type member neg.WithType.T"),
        ("warning R131", "trait neg.WithSelf carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: it declares the self type neg.SelfPart, which a generated proxy class need not satisfy"),
        ("warning R131", "trait neg.WithHigherKinded carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: its type parameter F is higher-kinded"),
        // Generated proxies, milestone 3: class proxies (decisions D1 to D4). Classes without trait: R138 and R139 say
        // which form is missing and why, R130 when both are.
        ("info R138", "neg.OpenVal carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): its member neg.OpenVal.v is a val: a delegating proxy cannot delegate a val per call; declare it as def (decision D3)"),
        ("info R138", "neg.OpenInit carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): the initialiser of neg.OpenInit runs a statement (line "),
        ("info R138", "neg.OpenSuperArg carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): the constructor of neg.OpenSuperArg passes code to its superclass (line "),
        ("info R138", "neg.OpenFinalMember carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): its member neg.OpenFinalMember.f is final: a delegating proxy cannot override it"),
        ("info R138", "neg.OpenJavaSuper carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): its superclass neg.JBase is a Java class, whose constructor cannot be read"),
        ("info R138", "neg.OpenPackagePrivate carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): its member neg.OpenPackagePrivate.hidden is package-private"),
        ("info R138", "neg.OpenLazy carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): its member neg.OpenLazy.l is a lazy val"),
        ("info R138", "neg.OpenVar carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): its member neg.OpenVar.n is a concrete var"),
        ("info R138", "neg.OpenInline carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): its member neg.OpenInline.i is an inline method"),
        ("info R138", "neg.OpenFinalLogged carries @p5.lib.RequestScoped, @p5.lib.Logged (on neg.OpenFinalLogged.f), which requests a proxy, but it has no delegating class proxy (S5): its member neg.OpenFinalLogged.f is final"),
        ("warning R133", "neg.OpenFinalLogged.f carries @p5.lib.Logged, but its class proxies do not override it"),
        ("info R139", "neg.OpenAbstract carries @p5.lib.RequestScoped, which requests a proxy, but it has no intercepted subclass (S4): it is abstract"),
        ("warning R130", "neg.ClosedCtor carries @p5.lib.RequestScoped, which requests a proxy, but it implements no proxyable trait or Java interface: a generated trait proxy needs one (11.5). It has no delegating class proxy (S5): its primary constructor is private, so no generated class can call it; and no intercepted subclass (S4): its primary constructor is private"),
        // Phase 6a: optional result and parameter requests (Q-45), the forms a request names (RR-30), and a final class
        // result type, which now also says why it has no delegating class proxy (RR-3).
        ("warning R136", "neg.NegProducers.plain carries @p5.lib.Produced, which requests the proxy shape of its result type neg.Plain, but neg.Plain implements no proxyable trait or Java interface; and it has no delegating class proxy (S5): it is final"),
        ("info R136", "neg.NegOptionalProducers.optionalPlain carries @p5.lib.OptionalProduced, which requests the proxy shape of its result type neg.Plain, but neg.Plain implements no proxyable trait or Java interface; and it has no delegating class proxy (S5): it is final: no generated class can extend it. The request is optional"),
        ("info R137", "parameter plain of neg.NegOptionalDecorator carries @p5.lib.OptionalDelegate, which requests the proxy shape of its type neg.Plain, but neg.Plain implements no proxyable trait or Java interface. The request is optional"),
        ("warning R130", "neg.TracedFinal carries @p5.lib.Traced, which requests a proxy, but it requests the intercepted subclass only, and it has no intercepted subclass (S4): it is final: no generated class can extend it."),
        ("info R130", "neg.ScopedVal carries @p5.lib.NormalScoped, which requests a proxy, but it implements no proxyable trait or Java interface: a generated trait proxy needs one (11.5). It has no delegating class proxy (S5): its member neg.ScopedVal.v is a val: a delegating proxy cannot delegate a val per call; declare it as def (decision D3). The request is optional"),
        // Phase 6a, RR-19: calls through `this` where only a delegating proxy serves interception (R150).
        ("info R150", "neg.SelfCalling carries @p5.lib.RequestScoped, which requests interception, but only a delegating proxy serves it (its trait shape; no intercepted subclass: it is final: no generated class can extend it), and its own code calls proxied members through this, which run on the target and are not intercepted: twice calls inc (line 332), twice calls inc (line 333) (RR-19)"),
        ("info R139", "neg.SelfAbstract carries @p5.lib.RequestScoped, which requests a proxy, but it has no intercepted subclass (S4): it is abstract"),
        ("info R150", "neg.SelfAbstract carries @p5.lib.RequestScoped, which requests interception, but only a delegating proxy serves it (its delegating class proxy, S5; no intercepted subclass: it is abstract: the intercepted subclass is an instance of the class itself), and its own code calls proxied members through this, which run on the target and are not intercepted: b calls a (line 339) (RR-19)"),
        // Phase 6a, 11.7: private state reached through another instance.
        ("info R138", "neg.PeerState carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): the code of neg.PeerState reaches the private member neg.PeerState.secret of an instance other than this (line 347)"),
        ("info R138", "neg.CompanionPeek carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): the code of neg.CompanionPeek reaches the private member neg.CompanionPeek.token of an instance other than this (line 354)"),
        // Phase 6a, 11.7: the closed inertness rule set, one expression form each (R130 as an info: the delegating form only).
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertNewOther initialises r with code (line 369)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertNewArgument initialises a with code (line 375)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertFactoryElements initialises l with code (line 381)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertModuleMember initialises o with code (line 387)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertInterpolation initialises s with code (line 393)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertArithmetic initialises m with code (line 399)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertLambda initialises f with code (line 405)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertIf initialises b with code (line 411)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertMatch initialises m with code (line 417)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertThrow initialises t with code (line 425)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertWhile runs a statement (line 431)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertTry initialises t with code (line 437)"),
        ("info R130", "It has no delegating class proxy (S5): the initialiser of neg.InertAssignment runs a statement (line 444)"),
        ("info R130", "It has no delegating class proxy (S5): the default argument x$default$1 of neg.InertDefault runs code: it would be computed on the proxy, whose state is placeholders (decision D4)"),
        // Phase 6a, 11.7: extension methods (overridden in extension form), given members, JavaScript types, serialisation.
        ("warning R131", "trait neg.WithUsingExtension carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: its member neg.WithUsingExtension.bigger is an extension method whose receiver is not one parameter in its first clause"),
        ("warning R131", "trait neg.WithGivenAlias carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: its member neg.WithGivenAlias.given_Ordering_String is a given alias, which Scala makes final"),
        ("info R138", "neg.ClassGiven carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): its member neg.ClassGiven.ord is a given alias, which Scala makes final"),
        ("warning R131", "trait neg.JsFacade carries @p5.lib.Remote, which requests a proxy, but it is not proxyable: it is a JavaScript type (it extends scala.scalajs.js.Any)"),
        ("warning R130", "neg.JsBacked carries @p5.lib.RequestScoped, which requests a proxy, but it implements no proxyable trait or Java interface: a generated trait proxy needs one (11.5). It has no delegating class proxy (S5): it is a JavaScript type (it extends scala.scalajs.js.Any)"),
        ("info R151", "neg.TicketImpl carries @p5.lib.RequestScoped, which requests a proxy, and neg.Ticket declares java.io.Serializable, but generated proxies are not serializable"),
        ("info R151", "neg.Visit carries @p5.lib.RequestScoped, which requests a proxy, and neg.Visit declares java.io.Serializable, but generated proxies are not serializable"),
        // Phase 6a, RR-15: the base interfaces adopted with java.sql.Connection, and an adopt name that is no class.
        ("info R152", "Java interface java.sql.Wrapper is adopted with java.sql.Connection, which extends it"),
        ("info R152", "Java interface java.lang.AutoCloseable is adopted with java.sql.Connection, which extends it"),
        ("warning R153", "reflectionAdopt names neg.NoSuchClass, which matches no class with TASTy on the classpath and no Java class"),
        // Phase 6a, CDI RR-28: the constructor the class proxies call.
        ("warning R130", "neg.TwoInjected carries @p5.lib.RequestScoped, which requests a proxy, but it implements no proxyable trait or Java interface: a generated trait proxy needs one (11.5). It has no delegating class proxy (S5): its constructors this(s), this(b) all carry @proxiedConstructor: a generated class calls one constructor"),
        ("info R138", "neg.InjectedCode carries @p5.lib.RequestScoped, which requests a proxy, but it has no delegating class proxy (S5): its constructor neg/InjectedCode#`<init>`(+1)., which @proxiedConstructor chose, runs code (line 559)"),
        ("warning R130", "neg.ProtectedCtor carries @p5.lib.RequestScoped, which requests a proxy, but it implements no proxyable trait or Java interface: a generated trait proxy needs one (11.5). It has no delegating class proxy (S5): its primary constructor is not public: a generated class is constructed through a constructor its descriptor lists; a public constructor that carries @proxiedConstructor can be chosen instead (phase 6a)"),
        // 1.0.2 (the stack audit's F-AS23): private or protected members with a framework annotation and no PrivateAccess.
        ("warning R117", "of neg.HiddenWired is private and carries @neg.Wired, a framework annotation (it reaches @reflect), but the member is not described, so no framework sees it: add `derives PrivateAccess` to neg.HiddenWired (ADR-027) or make the member public"),
        ("warning R117", "of neg.HiddenWired is protected and carries @neg.Wired"),
        ("warning R117", "of neg.HiddenObject is private and carries @neg.Wired, a framework annotation (it reaches @reflect), but the member is not described, so no framework sees it: make the member public: an object has no PrivateAccess"),
        // 1.1.0 (Scala EE UI's F-UI18-2): classes that are not public but carry @reflect or are roots otherwise.
        ("warning R118", "class neg.HiddenReflected carries @reflect, but it is private[neg]: only public classes are described (7.4), so a framework that looks it up finds no descriptor; make it public"),
        ("warning R118", "class neg.HiddenMemberRoot is a root of the Annotated scope (a framework annotation on it, a base class or a member reaches @reflect, 9.1), but it is private[neg]"),
        ("warning R118", "class neg.HiddenHolder.NestedHidden carries @reflect, but it is protected")
      )
      val found      = expected.map { case (prefix, fragment) => (prefix, fragment, diagnostics.find(d => d.startsWith(prefix) && d.contains(fragment))) }
      val proxyLines = diagnostics.filter(d => Seq("R117", "R118", "R130", "R131", "R132", "R133", "R134", "R135", "R136", "R137", "R138", "R139", "R150", "R151", "R152", "R153").exists(code => d.contains(" " + code + " ")))
      val unexpected = proxyLines.filterNot(d => found.exists(_._3.contains(d)))
      val nativeImage = out / "resources" / "META-INF" / "native-image"
      val proxies     = out / "scala" / "com" / "anjunar" / "scalaee" / "reflection" / "generated" / "com_anjunar_ap0_phase5_negative" / "Proxies.scala"
      // The proxyable neg.Fine, neg.Svc and neg.WithInert (their classes warn only, or none), and the traits a generated
      // proxy class can implement where a JDK proxy could not: neg.IntBox and neg.NameBox (a primitive or value-class
      // result beside a generic one), neg.Io (an undeclared checked exception), neg.UsesCm (a value class without
      // descriptor). Phase 6 (CDI RR-20): neg.Thermo, whose method takes an opaque type, since the renderer erases opaque
      // parameter types (docs/phase6/types.md); ap0Phase5NegativeGenerated compiles its proxy class.
      // Milestone 3: the delegating class proxy of neg.OpenAbstract among the shapes, and the intercepted subclasses of
      // the classes R138 names.
      val registered  = Seq("java.sql.Connection", "neg.ClassExtension", "neg.Counter", "neg.Fine", "neg.InertAll", "neg.IntBox", "neg.Io", "neg.NameBox", "neg.Named", "neg.OpenAbstract", "neg.PrivateWired",
        "neg.SelfAbstract", "neg.SelfAliased", "neg.Svc", "neg.Thermo", "neg.Ticket", "neg.UsesCm", "neg.Visit", "neg.WithConcreteExtension", "neg.WithExtension", "neg.WithGiven",
        "neg.WithInert")
      val subclassed  = Seq("neg.CaseNamed", "neg.ClassExtension", "neg.ClassGiven", "neg.CompanionPeek", "neg.InjectedCode", "neg.OpenFinalLogged", "neg.OpenFinalMember", "neg.OpenInit", "neg.OpenInline", "neg.OpenJavaSuper", "neg.OpenLazy",
        "neg.OpenPackagePrivate", "neg.OpenSuperArg", "neg.OpenVal", "neg.OpenVar", "neg.PeerState", "neg.PrivateWired", "neg.SelfAliased", "neg.TracedOpen", "neg.Visit")
      val proxyText   = if (proxies.exists) IO.read(proxies) else ""
      val shapes      = "// Proxy shape \\d+: \\[([^\\]]*)\\]".r.findAllMatchIn(proxyText).map(_.group(1)).toSeq
      val subclasses  = "// Intercepted class \\d+: (\\S+)".r.findAllMatchIn(proxyText).map(_.group(1)).toSeq
      val onlyFine    = shapes == registered && "new `Proxy\\$".r.findAllMatchIn(proxyText).size == registered.size && !nativeImage.exists &&
        subclasses == subclassed && "new `Intercepted\\$".r.findAllMatchIn(proxyText).size == subclassed.size
      val ok = !output.startsWith("error") && found.forall(_._3.isDefined) && unexpected.isEmpty && onlyFine
      val report = Seq(
        "Phase 5 negative check (11.4, 11.5): the generator on the class directory of ap0/phase5/negative",
        "generator result: " + output.linesIterator.take(1).mkString
      ) ++ (if (output.startsWith("error")) output.linesIterator.drop(1).take(40).map("  " + _).toSeq else Nil) ++ Seq(
      ) ++ found.map { case (p, f, d) => (if (d.isDefined) "found    " else "MISSING  ") + p + " ... " + f + d.fold("")(" -> " + _) } ++
        unexpected.map("UNEXPECTED " + _) ++
        Seq("registered exactly the proxyable " + registered.map("[" + _ + "]").mkString(", ") + " and the intercepted subclasses of " + subclassed.mkString(", ") +
          " (generated classes, no reachability metadata): " + onlyFine + "; found " + shapes.map("[" + _ + "]").mkString(", ") + " and " + subclasses.mkString(", ")) ++
        Seq("all diagnostics:") ++ diagnostics.map("  " + _) ++
        Seq("result: " + (if (ok) "PASS" else "FAIL"))
      IO.write(out / "phase5-negative.txt", report.mkString("", "\n", "\n"))
      report.foreach(l => log.info("[phase5-negative] " + l))
      if (!ok) sys.error("phase-5 negative check failed; see " + (out / "phase5-negative.txt"))
    }
  )

  /** Generated proxies, milestone 2 (docs/proxies/generated-proxies.md): ap0Phase5NegativeGenerated compiles the code the
    * negative check generates against the negative module. It holds the proxy classes of the traits a generated class
    * can implement where a JDK proxy could not (neg.IntBox, neg.NameBox, neg.Io, neg.UsesCm) and of an inert initialiser
    * (neg.WithInert). `ap0Phase5NegativeGenerated/compile` runs the negative check first.
    */
  lazy val generatedSources: Setting[?] =
    Compile / sourceGenerators += Def.task {
      val _ = (LocalProject("ap0Phase5Negative") / phase5NegativeCheck).value
      ((LocalProject("ap0Phase5Negative") / target).value / "ap0" / "phase5-negative" / "scala" ** "*.scala").get()
    }.taskValue
}
