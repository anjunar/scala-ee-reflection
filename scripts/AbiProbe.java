import com.anjunar.scalaee.reflection.ClassDescriptor;
import com.anjunar.scalaee.reflection.ClassRegistry;
import com.anjunar.scalaee.reflection.ReflectionException;

/**
 * ABI compatibility probe (docs/phase1/completion.md, milestone 5): assembles the registry of whatever runtime and
 * modules are on the class path and prints one line. A rejected module prints the framework exception that rejected
 * it (unwrapped from ServiceLoader's and the class initialiser's wrappers); an accepted registry prints its modules and
 * then, for every class, the member counts of its decoded specification, so that the runtime's codec reads every
 * specification, including the extension records it does not know. Uses only API members that every runtime of ABI 2
 * has. Run with {@code java -cp <classpath> scripts/AbiProbe.java}. For a runtime from before the rename of Q-1
 * (docs/rename-q1.md), scripts/verify-abi-compat.ps1 runs a copy with the old package names ({@code anjunar.reflection}).
 */
public final class AbiProbe {
  public static void main(String[] args) {
    try {
      ClassRegistry registry = com.anjunar.scalaee.reflection.Reflection$.MODULE$.registry();
      System.out.println("accepted: modules " + registry.modules().mkString(", "));
      scala.collection.Iterator<ClassDescriptor<?>> it = registry.classes().iterator();
      while (it.hasNext()) {
        ClassDescriptor<?> d = it.next();
        System.out.println("  " + d.id() + " constructors " + d.constructors().size() + ", properties " + d.properties().size() + ", methods " + d.methods().size());
      }
    } catch (Throwable e) {
      Throwable t = e;
      while (t.getCause() != null && !(t instanceof ReflectionException)) t = t.getCause();
      System.out.println("rejected: " + t.getClass().getName() + ": " + t.getMessage());
    }
  }
}
