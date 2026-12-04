import com.anjunar.scalaee.reflection.ClassDescriptor;
import com.anjunar.scalaee.reflection.ClassRegistry;
import com.anjunar.scalaee.reflection.Constructor;
import com.anjunar.scalaee.reflection.Method;
import com.anjunar.scalaee.reflection.ObjectDescriptor;
import com.anjunar.scalaee.reflection.Parameter;
import com.anjunar.scalaee.reflection.Property;
import com.anjunar.scalaee.reflection.intercept.Interceptor;
import com.anjunar.scalaee.reflection.intercept.ProxyFactory;
import com.anjunar.scalaee.reflection.intercept.ProxyHandler;
import com.anjunar.scalaee.reflection.intercept.ProxyShape;
import com.anjunar.scalaee.reflection.intercept.TargetSource$;

import java.util.ArrayList;
import java.util.List;

/**
 * ABI exercise (review finding F8 of docs/phase6/freeze.md; scripts/verify-abi-compat.ps1, section E): beyond decoding
 * (AbiProbe), runs the generated code of whatever modules are on the class path on this build's runtime. For every
 * described class, in SymbolId order, it calls each invocable constructor, then each invocable method and each readable
 * property on the first instance it built (the object itself for an object), all with placeholder arguments (zero,
 * false, the empty string, an empty array, else null); then, for every proxy shape of the registry, a target-less proxy
 * and a delegating proxy, for every class with a class shape a delegating class proxy, and for every interceptable
 * class an intercepted instance, and calls the members of each. Handler and interceptors throw a marker exception, so a
 * call that reaches them proves that the generated proxy linked against this runtime.
 *
 * What a call throws is the code's own business (a placeholder argument it rejects) and is only counted. A
 * {@link LinkageError} anywhere in the cause chain (NoSuchMethodError, AbstractMethodError, IncompatibleClassChangeError,
 * NoClassDefFoundError) is what the check is for: generated code of an earlier release that no longer links. Each is
 * printed as a line "LINKAGE <where>: <error>".
 *
 * Compiled against this build's api (the source launcher: {@code java -cp <classpath> scripts/AbiExercise.java}), so it
 * uses members that earlier releases may lack, and runs on this build's runtime only. Output: the first line
 * "exercised: ..." with the counts and "linkage errors N"; then the LINKAGE lines. The whole run is bounded by 300 s:
 * a call that does not return prints "timeout at <where>" and exits with code 2.
 */
public final class AbiExercise {
  /** Thrown by the handler and the interceptors of the exercise's proxies. */
  static final class Reached extends RuntimeException {
    Reached() { super("reached", null, false, false); }
  }

  static volatile String where = "start";
  static int classes, constructed, constructorsThrew, invoked, methodsThrew, read, propertiesThrew;
  static int targetless, delegating, classProxies, intercepted, proxyCalls, proxyCallsReached, proxyCallsThrew, proxiesRefused;
  static final List<String> linkage = new ArrayList<>();

  public static void main(String[] args) throws Exception {
    Thread worker = new Thread(AbiExercise::exercise, "abi-exercise");
    worker.setDaemon(true);
    worker.start();
    worker.join(300_000);
    if (worker.isAlive()) {
      System.out.println("timeout at " + where);
      System.exit(2);
    }
    System.out.println("exercised: classes " + classes
      + "; constructors " + constructed + " (" + constructorsThrew + " threw)"
      + "; methods " + invoked + " (" + methodsThrew + " threw)"
      + "; properties " + read + " (" + propertiesThrew + " threw)"
      + "; proxies: target-less " + targetless + ", delegating " + delegating + ", class " + classProxies + ", intercepted " + intercepted
      + " (" + proxiesRefused + " refused); proxy calls " + proxyCalls + " (" + proxyCallsReached + " reached handler or interceptor, " + proxyCallsThrew + " threw)"
      + "; linkage errors " + linkage.size());
    for (String l : linkage) System.out.println(l);
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  static void exercise() {
    try {
      ClassRegistry registry = com.anjunar.scalaee.reflection.Reflection$.MODULE$.registry();
      ProxyFactory proxies = registry.proxies();
      List<ClassDescriptor> descriptors = new ArrayList<>();
      scala.collection.Iterator it = registry.classes().iterator();
      while (it.hasNext()) descriptors.add((ClassDescriptor) it.next());
      descriptors.sort((a, b) -> a.id().compareTo(b.id()));

      ProxyHandler handler = (proxy, member, arguments) -> { throw new Reached(); };
      Interceptor interceptor = context -> { throw new Reached(); };
      scala.collection.immutable.Seq interceptors = seq(List.of(interceptor));
      scala.Function1 chain = member -> interceptors;

      for (ClassDescriptor d : descriptors) {
        classes++;
        String id = d.id();
        Object instance = null;
        if (d instanceof ObjectDescriptor o) {
          where = id + " instance";
          try { instance = o.instance(); } catch (Throwable t) { record(where, t); }
        }
        Constructor first = null;
        scala.collection.Iterator cs = d.constructors().iterator();
        while (cs.hasNext()) {
          Constructor c = (Constructor) cs.next();
          if (!invocable(c.invocability())) continue;
          if (first == null) first = c;
          where = id + " constructor " + c.id();
          try {
            Object made = c.newInstance(placeholders(c.parameters()));
            constructed++;
            if (instance == null) instance = made;
          } catch (Throwable t) { constructorsThrew++; record(where, t); }
        }
        if (instance != null) {
          scala.collection.Iterator ms = d.methods().iterator();
          while (ms.hasNext()) {
            Method m = (Method) ms.next();
            if (!invocable(m.invocability())) continue;
            where = id + " method " + m.id();
            try { m.invoke(instance, placeholders(m.parameters())); invoked++; }
            catch (Throwable t) { methodsThrew++; record(where, t); }
          }
          scala.collection.Iterator ps = d.properties().iterator();
          while (ps.hasNext()) {
            Property p = (Property) ps.next();
            if (!p.isReadable()) continue;
            where = id + " property " + p.id();
            try { p.get(instance); read++; }
            catch (Throwable t) { propertiesThrew++; record(where, t); }
          }
          // A delegating class proxy around the instance (S5).
          scala.util.Either classShape = proxies.classShape(d);
          if (classShape.isRight()) {
            ProxyShape shape = (ProxyShape) classShape.toOption().get();
            where = id + " class proxy";
            try {
              Object proxy = proxies.newProxy(shape, TargetSource$.MODULE$.fixed(instance), chain);
              classProxies++;
              callAll(proxy, d, id + " class proxy");
            } catch (Throwable t) { proxiesRefused++; record(where, t); }
          }
        }
        // An intercepted instance (S4), with the placeholders of the first invocable constructor.
        if (proxies.interceptable(d).isRight() && first != null) {
          where = id + " intercepted instance";
          try {
            Object made = proxies.newIntercepted(d, placeholders(first.parameters()), chain);
            intercepted++;
            callAll(made, d, id + " intercepted instance");
          } catch (Throwable t) { proxiesRefused++; record(where, t); }
        }
      }

      // Trait proxies of every shape the modules register: target-less, and delegating to a target-less one.
      scala.collection.Iterator shapes = proxies.shapes().iterator();
      while (shapes.hasNext()) {
        ProxyShape shape = (ProxyShape) shapes.next();
        String label = "shape " + shape.id();
        where = label + " target-less proxy";
        Object targetlessProxy = null;
        try {
          targetlessProxy = proxies.newTargetless(shape, handler);
          targetless++;
        } catch (Throwable t) { proxiesRefused++; record(where, t); }
        if (targetlessProxy == null) continue;
        where = label + " delegating proxy";
        Object delegatingProxy = null;
        try {
          delegatingProxy = proxies.newProxy(shape, TargetSource$.MODULE$.fixed(targetlessProxy), member -> seq(List.of()));
          delegating++;
        } catch (Throwable t) { proxiesRefused++; record(where, t); }
        scala.collection.Iterator is = shape.interfaces().iterator();
        while (is.hasNext()) {
          ClassDescriptor i = (ClassDescriptor) is.next();
          callAll(targetlessProxy, i, label + " target-less proxy");
          if (delegatingProxy != null) callAll(delegatingProxy, i, label + " delegating proxy");
        }
      }
    } catch (Throwable t) {
      record("registry", t);
    }
  }

  /** Every invocable method and readable property of `d` on `proxy`. */
  @SuppressWarnings({"rawtypes", "unchecked"})
  static void callAll(Object proxy, ClassDescriptor d, String label) {
    scala.collection.Iterator ms = d.methods().iterator();
    while (ms.hasNext()) {
      Method m = (Method) ms.next();
      if (!invocable(m.invocability())) continue;
      where = label + " " + m.id();
      proxyCalls++;
      try { m.invoke(proxy, placeholders(m.parameters())); }
      catch (Throwable t) { proxyOutcome(t); }
    }
    scala.collection.Iterator ps = d.properties().iterator();
    while (ps.hasNext()) {
      Property p = (Property) ps.next();
      if (!p.isReadable()) continue;
      where = label + " " + p.id();
      proxyCalls++;
      try { p.get(proxy); }
      catch (Throwable t) { proxyOutcome(t); }
    }
  }

  static void proxyOutcome(Throwable t) {
    for (Throwable c = t; c != null; c = c.getCause()) {
      if (c instanceof Reached) { proxyCallsReached++; return; }
    }
    proxyCallsThrew++;
    record(where, t);
  }

  /** A LinkageError anywhere in the cause chain is recorded; anything else is the called code's own outcome. */
  static void record(String at, Throwable t) {
    for (Throwable c = t; c != null; c = c.getCause()) {
      if (c instanceof LinkageError) {
        linkage.add("LINKAGE " + at + ": " + c);
        return;
      }
    }
  }

  static boolean invocable(Object invocability) {
    return !String.valueOf(invocability).startsWith("NotInvocable");
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  static scala.collection.immutable.Seq placeholders(scala.collection.immutable.Seq parameters) {
    List<Object> values = new ArrayList<>();
    scala.collection.Iterator it = parameters.iterator();
    while (it.hasNext()) values.add(placeholder(((Parameter) it.next()).runtimeClass()));
    return seq(values);
  }

  static Object placeholder(Class<?> c) {
    if (c == int.class || c == Integer.class) return 0;
    if (c == long.class || c == Long.class) return 0L;
    if (c == boolean.class || c == Boolean.class) return false;
    if (c == double.class || c == Double.class) return 0.0d;
    if (c == float.class || c == Float.class) return 0.0f;
    if (c == short.class || c == Short.class) return (short) 0;
    if (c == byte.class || c == Byte.class) return (byte) 0;
    if (c == char.class || c == Character.class) return ' ';
    if (c == String.class) return "";
    if (c.isArray()) return java.lang.reflect.Array.newInstance(c.getComponentType(), 0);
    return null;
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  static scala.collection.immutable.Seq seq(List values) {
    return scala.jdk.javaapi.CollectionConverters.asScala(values).toList();
  }
}
