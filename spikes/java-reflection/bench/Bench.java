package bench;

import fx.ctors.Empty;
import fx.ctors.Primary;
import fx.domain.User;
import fx.values.Meters;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Part 3 of the AP0-R pre-study: warm cost per call. Simple timed loops: every variant runs in rounds of at least
 * 100 ms; 5 warm-up rounds, then 9 measured rounds; the median ns per call is reported. Results feed a sink so that
 * nothing is dead code. Arguments of reflective calls are pre-boxed arrays reused across calls (the cost of boxing is
 * not part of the number); the framework variant receives its arguments as varargs, as an application would pass them.
 *
 * <p>"constant" means the Method or MethodHandle sits in a static final field, which the JIT can fold; "holder" means it
 * is loaded from an ordinary object field, as a framework that caches members in descriptors does.
 *
 * <p>Usage: {@code Bench [filter]}; also {@code Bench first} for the cost of the first reflective call in a fresh process.
 */
public final class Bench {
  static long sink;
  /** Constructor results are stored here, so that the allocation cannot be removed and no identity hash is computed. */
  static Object last;

  interface Op { long run(int n) throws Throwable; }

  static final class Holder {
    Method zero, one, four, name, setName;
    Constructor<?> empty, primary;
    MethodHandle hZero, hOne, hFour, hName, hEmpty, hPrimary;
  }

  static final User U = new User(7L, "ann", 2.0);
  static final Object[] A0 = {};
  static final Object[] A1 = {Integer.valueOf(41)};
  static final Object[] A4 = {Integer.valueOf(1), Integer.valueOf(2), Integer.valueOf(3), Integer.valueOf(4)};
  static final Object[] C2 = {Integer.valueOf(1), "x"};

  static final Method M_ZERO, M_ONE, M_FOUR, M_NAME;
  static final Constructor<?> C_EMPTY, C_PRIMARY;
  static final MethodHandle H_ZERO, H_ONE, H_FOUR, H_NAME, H_EMPTY, H_PRIMARY;
  static final Holder HOLDER = new Holder();

  static {
    try {
      M_ZERO = User.class.getDeclaredMethod("zero");
      M_ONE = User.class.getDeclaredMethod("one", int.class);
      M_FOUR = User.class.getDeclaredMethod("four", int.class, int.class, int.class, int.class);
      M_NAME = User.class.getDeclaredMethod("name");
      C_EMPTY = Empty.class.getDeclaredConstructor();
      C_PRIMARY = Primary.class.getDeclaredConstructor(int.class, String.class);
      MethodHandles.Lookup l = MethodHandles.lookup();
      H_ZERO = l.unreflect(M_ZERO);
      H_ONE = l.unreflect(M_ONE);
      H_FOUR = l.unreflect(M_FOUR);
      H_NAME = l.unreflect(M_NAME);
      H_EMPTY = l.unreflectConstructor(C_EMPTY);
      H_PRIMARY = l.unreflectConstructor(C_PRIMARY);
      HOLDER.zero = M_ZERO; HOLDER.one = M_ONE; HOLDER.four = M_FOUR; HOLDER.name = M_NAME;
      HOLDER.empty = C_EMPTY; HOLDER.primary = C_PRIMARY;
      // the shape a framework caches: (Object target, Object[] args) -> Object
      HOLDER.hZero = generic(H_ZERO, 0, true);
      HOLDER.hOne = generic(H_ONE, 1, true);
      HOLDER.hFour = generic(H_FOUR, 4, true);
      HOLDER.hName = generic(H_NAME, 0, true);
      HOLDER.hEmpty = generic(H_EMPTY, 0, false);
      HOLDER.hPrimary = generic(H_PRIMARY, 2, false);
    } catch (ReflectiveOperationException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  static MethodHandle generic(MethodHandle h, int args, boolean hasTarget) {
    MethodHandle s = h.asSpreader(Object[].class, args);
    return hasTarget
        ? s.asType(MethodType.methodType(Object.class, Object.class, Object[].class))
        : s.asType(MethodType.methodType(Object.class, Object[].class));
  }

  static double measure(Op op) throws Throwable {
    int n = 1000;
    while (true) {
      long t0 = System.nanoTime();
      sink += op.run(n);
      long t = System.nanoTime() - t0;
      if (t > 100_000_000L || n > 1 << 29) break;
      n *= 2;
    }
    for (int i = 0; i < 5; i++) sink += op.run(n);
    double[] r = new double[9];
    for (int i = 0; i < r.length; i++) {
      long t0 = System.nanoTime();
      sink += op.run(n);
      r[i] = (System.nanoTime() - t0) / (double) n;
    }
    Arrays.sort(r);
    return r[r.length / 2];
  }

  record Case(String name, Op op) {}

  public static void main(String[] args) throws Throwable {
    if (args.length > 0 && args[0].equals("first")) { first(); return; }
    String filter = args.length > 0 ? args[0] : "";
    rt.Registry reg = rt.Registry.load(Bench.class.getClassLoader(), rt.Registry.IndexResource());
    rt.ClassDescriptor user = reg.describe("fx.domain.User");
    rt.Member fZero = user.method("zero", -1), fOne = user.method("one", -1), fFour = user.method("four", -1);
    rt.Property fName = user.property("name");
    rt.Member fEmpty = reg.describe("fx.ctors.Empty").constructor(), fPrimary = reg.describe("fx.ctors.Primary").constructor();
    Holder h = HOLDER;
    List<Case> cases = new ArrayList<>();
    // ---- 0 arguments
    cases.add(new Case("0 args  direct call", n -> { long s = 0; for (int i = 0; i < n; i++) s += U.zero(); return s; }));
    cases.add(new Case("0 args  Method.invoke, constant", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) M_ZERO.invoke(U, A0); return s; }));
    cases.add(new Case("0 args  Method.invoke, holder", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) h.zero.invoke(U, A0); return s; }));
    cases.add(new Case("0 args  MethodHandle.invokeExact, constant", n -> { long s = 0; for (int i = 0; i < n; i++) s += (int) H_ZERO.invokeExact(U); return s; }));
    cases.add(new Case("0 args  MethodHandle generic, holder", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) (Object) h.hZero.invokeExact((Object) U, A0); return s; }));
    cases.add(new Case("0 args  framework Member.invoke", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) fZero.invoke(U); return s; }));
    // ---- 1 argument
    cases.add(new Case("1 arg   direct call", n -> { long s = 0; for (int i = 0; i < n; i++) s += U.one(i); return s; }));
    cases.add(new Case("1 arg   Method.invoke, constant", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) M_ONE.invoke(U, A1); return s; }));
    cases.add(new Case("1 arg   Method.invoke, holder", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) h.one.invoke(U, A1); return s; }));
    cases.add(new Case("1 arg   MethodHandle.invokeExact, constant", n -> { long s = 0; for (int i = 0; i < n; i++) s += (int) H_ONE.invokeExact(U, i); return s; }));
    cases.add(new Case("1 arg   MethodHandle generic, holder", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) (Object) h.hOne.invokeExact((Object) U, A1); return s; }));
    cases.add(new Case("1 arg   framework Member.invoke", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) fOne.invoke(U, A1[0]); return s; }));
    // ---- 4 arguments
    cases.add(new Case("4 args  direct call", n -> { long s = 0; for (int i = 0; i < n; i++) s += U.four(i, 2, 3, 4); return s; }));
    cases.add(new Case("4 args  Method.invoke, constant", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) M_FOUR.invoke(U, A4); return s; }));
    cases.add(new Case("4 args  Method.invoke, holder", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) h.four.invoke(U, A4); return s; }));
    cases.add(new Case("4 args  MethodHandle.invokeExact, constant", n -> { long s = 0; for (int i = 0; i < n; i++) s += (int) H_FOUR.invokeExact(U, i, 2, 3, 4); return s; }));
    cases.add(new Case("4 args  MethodHandle generic, holder", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) (Object) h.hFour.invokeExact((Object) U, A4); return s; }));
    cases.add(new Case("4 args  framework Member.invoke", n -> { long s = 0; for (int i = 0; i < n; i++) s += (Integer) fFour.invoke(U, A4[0], A4[1], A4[2], A4[3]); return s; }));
    // ---- constructors
    cases.add(new Case("new()   direct", n -> { long s = 0; for (int i = 0; i < n; i++) { last = new Empty(); s++; } return s; }));
    cases.add(new Case("new()   Constructor.newInstance, holder", n -> { long s = 0; for (int i = 0; i < n; i++) { last = h.empty.newInstance(A0); s++; } return s; }));
    cases.add(new Case("new()   MethodHandle generic, holder", n -> { long s = 0; for (int i = 0; i < n; i++) { last = (Object) h.hEmpty.invokeExact(A0); s++; } return s; }));
    cases.add(new Case("new()   framework newInstance", n -> { long s = 0; for (int i = 0; i < n; i++) { last = fEmpty.newInstance(); s++; } return s; }));
    cases.add(new Case("new(2)  direct", n -> { long s = 0; for (int i = 0; i < n; i++) { Primary p = new Primary(i, "x"); last = p; s += p.a(); } return s; }));
    cases.add(new Case("new(2)  Constructor.newInstance, holder", n -> { long s = 0; for (int i = 0; i < n; i++) { Primary p = (Primary) h.primary.newInstance(C2); last = p; s += p.a(); } return s; }));
    cases.add(new Case("new(2)  MethodHandle generic, holder", n -> { long s = 0; for (int i = 0; i < n; i++) { Primary p = (Primary) (Object) h.hPrimary.invokeExact(C2); last = p; s += p.a(); } return s; }));
    cases.add(new Case("new(2)  framework newInstance", n -> { long s = 0; for (int i = 0; i < n; i++) { Primary p = (Primary) fPrimary.newInstance(C2[0], C2[1]); last = p; s += p.a(); } return s; }));
    // ---- accessor
    cases.add(new Case("getter  direct", n -> { long s = 0; for (int i = 0; i < n; i++) s += U.name().length(); return s; }));
    cases.add(new Case("getter  Method.invoke, holder", n -> { long s = 0; for (int i = 0; i < n; i++) s += ((String) h.name.invoke(U, A0)).length(); return s; }));
    cases.add(new Case("getter  MethodHandle generic, holder", n -> { long s = 0; for (int i = 0; i < n; i++) s += ((String) (Object) h.hName.invokeExact((Object) U, A0)).length(); return s; }));
    cases.add(new Case("getter  framework Property.get", n -> { long s = 0; for (int i = 0; i < n; i++) s += ((String) fName.get(U)).length(); return s; }));

    System.out.println("runtime: " + System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version") + ", " +
        (System.getProperty("org.graalvm.nativeimage.imagecode") != null ? "native image" : "HotSpot"));
    for (Case c : cases) {
      if (!c.name.contains(filter)) continue;
      System.out.printf("%-46s %9.2f ns/call%n", c.name, measure(c.op));
    }
    System.out.println("sink " + (sink & 1));
  }

  /** Cost of the first reflective call in a fresh process: lookup, first invoke, second invoke. */
  static void first() throws Throwable {
    long t0 = System.nanoTime();
    Class<?> c = Class.forName("fx.domain.User");
    Method m = c.getDeclaredMethod("one", int.class);
    long t1 = System.nanoTime();
    Object r1 = m.invoke(U, A1);
    long t2 = System.nanoTime();
    Object r2 = m.invoke(U, A1);
    long t3 = System.nanoTime();
    Method m2 = c.getDeclaredMethod("zero");
    Object r3 = m2.invoke(U, A0);
    long t3b = System.nanoTime();
    // an index name that no JAR has: the runtime's and the collections' class loading without any index to read
    // in a native image an unregistered resource name throws MissingResourceRegistrationError, so only on HotSpot
    if (System.getProperty("org.graalvm.nativeimage.imagecode") == null) rt.Registry.load(Bench.class.getClassLoader(), "META-INF/scala-ee-reflection/none.index");
    long t4 = System.nanoTime();
    rt.Registry reg = rt.Registry.load(Bench.class.getClassLoader(), rt.Registry.IndexResource());
    long t5 = System.nanoTime();
    rt.Member f = reg.describe("fx.domain.User").method("four", -1);
    long t6 = System.nanoTime();
    Object r4 = f.invoke(U, 1, 2, 3, 4);
    long t7 = System.nanoTime();
    Object r5 = f.invoke(U, 1, 2, 3, 4);
    long t8 = System.nanoTime();
    sink += r1.hashCode() + r2.hashCode() + r3.hashCode() + r4.hashCode() + r5.hashCode();
    System.out.printf("first: forName+getDeclaredMethod %.1f us | first invoke %.1f us | second invoke %.2f us | lookup+first invoke of another method %.1f us | empty registry load %.1f us | registry load, 2 modules %.1f us | describe+method %.1f us | first framework call %.1f us | second framework call %.2f us%n",
        (t1 - t0) / 1e3, (t2 - t1) / 1e3, (t3 - t2) / 1e3, (t3b - t3) / 1e3, (t4 - t3b) / 1e3, (t5 - t4) / 1e3, (t6 - t5) / 1e3, (t7 - t6) / 1e3, (t8 - t7) / 1e3);
  }
}
