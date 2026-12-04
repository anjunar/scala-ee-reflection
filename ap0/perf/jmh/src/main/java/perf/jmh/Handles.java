package perf.jmh;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * The JDK baselines of 14.4 (phase 6b), in Java so that the method and var handles are {@code static final} constants
 * that the JIT folds, as a hand-written framework would hold them, and so that {@code invokeExact} is called with its
 * exact type. Benchmark code only: the framework itself uses none of this (ADR-007).
 */
public final class Handles {
  private Handles() {}

  private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

  static final MethodHandle TARGET_NEW;
  static final MethodHandle TARGET_NAME_GET;
  static final MethodHandle TARGET_ZERO;
  static final MethodHandle TARGET_ONE;
  static final MethodHandle TARGET_FOUR;
  static final VarHandle TARGET_NAME;
  static final VarHandle COUNTER_COUNT;
  static final VarHandle COUNTER_TOTAL;

  public static final Constructor<?> TARGET_CONSTRUCTOR;
  public static final Method TARGET_NAME_METHOD;
  public static final Method TARGET_NAME_SETTER;
  public static final Method TARGET_ZERO_METHOD;
  public static final Method TARGET_ONE_METHOD;
  public static final Method TARGET_FOUR_METHOD;
  public static final Method COUNTER_COUNT_METHOD;
  public static final Method COUNTER_COUNT_SETTER;

  static {
    try {
      Class<?> t = ext.Target.class;
      TARGET_NEW = LOOKUP.findConstructor(t, MethodType.methodType(void.class, int.class, String.class));
      TARGET_NAME_GET = LOOKUP.findVirtual(t, "name", MethodType.methodType(String.class));
      TARGET_ZERO = LOOKUP.findVirtual(t, "zero", MethodType.methodType(int.class));
      TARGET_ONE = LOOKUP.findVirtual(t, "one", MethodType.methodType(int.class, int.class));
      TARGET_FOUR = LOOKUP.findVirtual(t, "four", MethodType.methodType(int.class, int.class, int.class, int.class, int.class));
      TARGET_NAME = MethodHandles.privateLookupIn(t, LOOKUP).findVarHandle(t, "name", String.class);
      COUNTER_COUNT = MethodHandles.privateLookupIn(perf.Counter.class, LOOKUP).findVarHandle(perf.Counter.class, "count", int.class);
      COUNTER_TOTAL = MethodHandles.privateLookupIn(perf.Counter.class, LOOKUP).findVarHandle(perf.Counter.class, "total", long.class);
      TARGET_CONSTRUCTOR = t.getConstructor(int.class, String.class);
      TARGET_NAME_METHOD = t.getMethod("name");
      TARGET_NAME_SETTER = t.getMethod("name_$eq", String.class);
      TARGET_ZERO_METHOD = t.getMethod("zero");
      TARGET_ONE_METHOD = t.getMethod("one", int.class);
      TARGET_FOUR_METHOD = t.getMethod("four", int.class, int.class, int.class, int.class);
      COUNTER_COUNT_METHOD = perf.Counter.class.getMethod("count");
      COUNTER_COUNT_SETTER = perf.Counter.class.getMethod("count_$eq", int.class);
    } catch (ReflectiveOperationException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  public static ext.Target newTarget(int seed, String name) throws Throwable { return (ext.Target) TARGET_NEW.invokeExact(seed, name); }
  public static String nameOf(ext.Target t) throws Throwable { return (String) TARGET_NAME_GET.invokeExact(t); }
  public static int zero(ext.Target t) throws Throwable { return (int) TARGET_ZERO.invokeExact(t); }
  public static int one(ext.Target t, int a) throws Throwable { return (int) TARGET_ONE.invokeExact(t, a); }
  public static int four(ext.Target t, int a, int b, int c, int d) throws Throwable { return (int) TARGET_FOUR.invokeExact(t, a, b, c, d); }

  public static String getName(ext.Target t) { return (String) TARGET_NAME.get(t); }
  public static void setName(ext.Target t, String v) { TARGET_NAME.set(t, v); }
  public static int getCount(perf.Counter c) { return (int) COUNTER_COUNT.get(c); }
  public static void setCount(perf.Counter c, int v) { COUNTER_COUNT.set(c, v); }
  public static long getTotal(perf.Counter c) { return (long) COUNTER_TOTAL.get(c); }
  public static void setTotal(perf.Counter c, long v) { COUNTER_TOTAL.set(c, v); }

  // Megamorphic call sites: one handle per class, each adapted to (Shape, int)int, so that one invokeExact call site
  // takes every handle; the handle is not a constant there.

  /** The method handle of {@code area} of {@code cls}, as (Shape, int)int. */
  public static MethodHandle area(Class<?> cls) throws ReflectiveOperationException {
    return LOOKUP.findVirtual(cls, "area", MethodType.methodType(int.class, int.class))
        .asType(MethodType.methodType(int.class, perf.mega.Shape.class, int.class));
  }

  public static int invokeArea(MethodHandle h, perf.mega.Shape s, int scale) throws Throwable { return (int) h.invokeExact(s, scale); }
}
