import java.util.ServiceLoader;

import com.anjunar.scalaee.reflection.spi.MetadataModule;
import com.anjunar.scalaee.reflection.internal.SpecCodec$;

/**
 * Where the JVM registry bootstrap goes (docs/phase1/abi2.md, 7.4): times, in a cold JVM, the steps of registry
 * assembly one by one: finding and instantiating the module through ServiceLoader (class loading, linking, verification
 * of the module class), reading the index chunks, decoding the index the first time, and decoding it again (warmer).
 * Then the whole registry through the public API. Run with the run-time classpath of a module with metadata:
 * {@code java -cp <classpath> scripts/BootstrapProbe.java}.
 */
public final class BootstrapProbe {
  public static void main(String[] args) {
    long t0 = System.nanoTime();
    MetadataModule module = null;
    for (ServiceLoader.Provider<MetadataModule> p : (Iterable<ServiceLoader.Provider<MetadataModule>>) ServiceLoader.load(MetadataModule.class).stream()::iterator)
      if (!p.type().getName().endsWith("NoMetadataModuleAnchor")) module = p.get();
    long t1 = System.nanoTime();
    String[] index = module.index();
    long t2 = System.nanoTime();
    int entries = SpecCodec$.MODULE$.decodeIndex(index, module.id()).size();
    long t3 = System.nanoTime();
    SpecCodec$.MODULE$.decodeIndex(index, module.id());
    long t4 = System.nanoTime();
    int classes = com.anjunar.scalaee.reflection.Reflection$.MODULE$.registry().classes().size();
    long t5 = System.nanoTime();
    System.out.printf("module %s: ServiceLoader and module class %d us; index chunks %d us (%d chunks, %d chars); first decode %d us (%d entries); second decode %d us; registry through the API %d us (%d classes)%n",
        module.id(), (t1 - t0) / 1000, (t2 - t1) / 1000, index.length, java.util.Arrays.stream(index).mapToInt(String::length).sum(),
        (t3 - t2) / 1000, entries, (t4 - t3) / 1000, (t5 - t4) / 1000, classes);
  }
}
