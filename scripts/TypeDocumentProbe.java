import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import com.anjunar.scalaee.reflection.spi.MetadataModule;
import com.anjunar.scalaee.reflection.internal.SpecCodec$;
import com.anjunar.scalaee.reflection.internal.TypeFactory;

/**
 * Phase 6b (phase-4 report 11.3, open issue 4): what the first conformance question of a module costs for decoding its
 * type document, which the registry decodes as a whole on the first query for a symbol without descriptor
 * ({@code Registry.typeInfo}). Times, in a cold JVM: the registry bootstrap through the public API; the first and
 * second {@code typeInfo} of a symbol that only a type document records (the first symbol of a document's text that the
 * index does not describe), the first being the registry's decode of every module's type document; then per module the
 * size of the type document and two more decodes through {@code SpecCodec.decodeTypes} (warm). Run with the run-time
 * classpath of a module with metadata: {@code java -cp <classpath> scripts/TypeDocumentProbe.java}.
 */
public final class TypeDocumentProbe {
  public static void main(String[] args) {
    long t0 = System.nanoTime();
    var registry = com.anjunar.scalaee.reflection.Reflection$.MODULE$.registry();
    long t1 = System.nanoTime();
    System.out.printf("registry bootstrap through the API: %d us (%d classes)%n", (t1 - t0) / 1000, registry.classes().size());
    List<MetadataModule> modules = new ArrayList<>();
    for (ServiceLoader.Provider<MetadataModule> p : (Iterable<ServiceLoader.Provider<MetadataModule>>) ServiceLoader.load(MetadataModule.class).stream()::iterator)
      if (!p.type().getName().endsWith("NoMetadataModuleAnchor")) modules.add(p.get());
    // A symbol of a type document without descriptor, found in the text (lines "<letter> <symbol> ..."), not decoded.
    String probe = null;
    for (MetadataModule m : modules) {
      String[] chunks = m.types();
      if (chunks == null || probe != null) continue;
      for (String chunk : chunks) {
        for (String line : chunk.split("\n")) {
          String[] parts = line.split(" ");
          if (parts.length >= 2 && parts[0].length() == 1 && parts[1].endsWith("#") && registry.bySymbol(parts[1]).isEmpty()) { probe = parts[1]; break; }
        }
        if (probe != null) break;
      }
    }
    if (probe == null) System.out.println("no symbol without descriptor in any type document");
    else {
      long d = System.nanoTime();
      var first = registry.typeInfo(probe);
      long e = System.nanoTime();
      registry.typeInfo(probe);
      long f = System.nanoTime();
      System.out.printf("first typeInfo(%s) through the registry (decodes every module's type document): %d us (%s); second %d us%n",
          probe, (e - d) / 1000, first.isDefined() ? "found" : "not found", (f - e) / 1000);
    }
    for (MetadataModule module : modules) {
      String[] chunks = module.types();
      if (chunks == null) { System.out.printf("module %s: no type document%n", module.id()); continue; }
      long chars = 0;
      for (String c : chunks) chars += c.length();
      long a = System.nanoTime();
      var infos = SpecCodec$.MODULE$.decodeTypes(chunks, new TypeFactory(), "module " + module.id());
      long b = System.nanoTime();
      SpecCodec$.MODULE$.decodeTypes(chunks, new TypeFactory(), "module " + module.id());
      long c = System.nanoTime();
      System.out.printf("module %s: type document %d chunks, %d chars, %d entries; decoded again %d us and %d us%n",
          module.id(), chunks.length, chars, infos.size(), (b - a) / 1000, (c - b) / 1000);
    }
  }
}
