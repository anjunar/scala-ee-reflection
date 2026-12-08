import java.nio.file.*;
import java.util.*;
import jdk.jfr.consumer.*;

/** Attributes the main thread's execution samples of Validation's `Profile cold <first> <second>` runs to the second
  * class's metadata build: the samples after the 300 ms pause whose stack holds ValidatorFactory's preload. Each sample
  * is counted once per category of its top frame, and inclusively for Reflection when any frame belongs to Scala EE
  * Reflection (its API, runtime or a generated $$Reflection class). Usage: java Analyse.java <dir with .jfr files>. */
public final class Analyse {
  public static void main(String[] args) throws Exception {
    Map<String, Integer> top = new TreeMap<>(), topFrames = new HashMap<>(), inclusiveFrames = new HashMap<>(), buckets = new HashMap<>(), codecInner = new HashMap<>(), codecTop = new HashMap<>();
    int total = 0, reflectionInclusive = 0, classLoading = 0, files = 0;
    try (DirectoryStream<Path> ds = Files.newDirectoryStream(Paths.get(args[0]), "*.jfr")) {
      for (Path p : ds) {
        files++;
        List<RecordedEvent> main = new ArrayList<>();
        for (RecordedEvent e : RecordingFile.readAllEvents(p)) {
          if (!e.getEventType().getName().equals("jdk.ExecutionSample")) continue;
          RecordedThread t = e.getThread("sampledThread");
          if (t != null && "main".equals(t.getJavaName())) main.add(e);
        }
        main.sort(Comparator.comparing(RecordedEvent::getStartTime));
        int cut = -1; long gap = 0;
        for (int i = 1; i < main.size(); i++) {
          long g = main.get(i).getStartTime().toEpochMilli() - main.get(i - 1).getStartTime().toEpochMilli();
          if (g > gap) { gap = g; cut = i; }
        }
        if (cut < 0 || gap < 200) continue;
        for (int i = cut; i < main.size(); i++) {
          RecordedStackTrace st = main.get(i).getStackTrace();
          if (st == null) continue;
          List<RecordedFrame> fs = st.getFrames();
          boolean inPreload = false, inReflection = false, loading = false;
          for (RecordedFrame f : fs) {
            String c = f.getMethod().getType().getName();
            if (c.startsWith("com.anjunar.scalaee.validation.ValidatorFactory")) inPreload = true;
            if (c.startsWith("com.anjunar.scalaee.reflection") || c.endsWith("$$Reflection")) inReflection = true;
            if (c.contains("ClassLoader") || c.startsWith("jdk.internal.loader")) loading = true;
          }
          if (!inPreload) continue;
          total++;
          if (inReflection) {
            reflectionInclusive++;
            for (int k = fs.size() - 1; k >= 0; k--) {
              RecordedFrame f = fs.get(k);
              String c = f.getMethod().getType().getName();
              if (c.startsWith("com.anjunar.scalaee.reflection") || c.endsWith("$$Reflection")) {
                inclusiveFrames.merge(c.replaceAll("\\$\\$Reflection$", "$$Reflection (generated)") + "." + f.getMethod().getName(), 1, Integer::sum);
                break;
              }
            }
          }
          if (loading) classLoading++;
          // Inclusive buckets, first match from the top of the stack.
          String bucket = "other";
          for (RecordedFrame f : fs) {
            String c = f.getMethod().getType().getName(), m = f.getMethod().getName();
            if (c.contains("ClassLoader") || c.startsWith("jdk.internal.loader")) { bucket = "class loading"; break; }
            if (c.endsWith("$$Reflection")) { bucket = "generated metadata class (" + m + ")"; break; }
            if (c.startsWith("com.anjunar.scalaee.reflection.internal.SpecCodec")) { bucket = "SpecCodec (decoding)"; break; }
            if (c.startsWith("com.anjunar.scalaee.reflection.runtime.AnnotationSupport") || c.startsWith("com.anjunar.scalaee.reflection.runtime.Inheritance")
                || c.startsWith("com.anjunar.scalaee.reflection.runtime.InheritedMembers")) { bucket = "effective annotations, inherited members"; break; }
            if (c.startsWith("com.anjunar.scalaee.reflection.runtime.Registry")) { bucket = "Registry (" + m + ")"; break; }
            if (c.startsWith("com.anjunar.scalaee.reflection.runtime") && (m.equals("build") || m.equals("load") || m.startsWith("<init>"))) { bucket = "descriptor build (" + c.substring(c.lastIndexOf('.') + 1) + "." + m + ")"; break; }
            if (c.startsWith("com.anjunar.scalaee.validation")) { bucket = "Validation"; break; }
          }
          buckets.merge(bucket, 1, Integer::sum);
          if (bucket.startsWith("SpecCodec")) {
            String inner = "?";
            for (RecordedFrame f : fs) {
              String c = f.getMethod().getType().getName();
              if (c.startsWith("com.anjunar.scalaee.reflection.internal.SpecCodec")) { inner = c.substring(c.lastIndexOf('.') + 1) + "." + f.getMethod().getName() + ":" + f.getLineNumber(); break; }
            }
            codecInner.merge(inner, 1, Integer::sum);
            codecTop.merge(fs.get(0).getMethod().getType().getName() + "." + fs.get(0).getMethod().getName(), 1, Integer::sum);
          }
          String c = fs.get(0).getMethod().getType().getName();
          String cat = c.endsWith("$$Reflection") ? "generated $$Reflection" : c.startsWith("com.anjunar.scalaee.reflection") ? "Reflection api/runtime"
            : c.startsWith("com.anjunar.scalaee.validation") ? "Validation" : c.startsWith("scala.") ? "Scala library" : "JDK";
          top.merge(cat, 1, Integer::sum);
          topFrames.merge(c + "." + fs.get(0).getMethod().getName(), 1, Integer::sum);
        }
      }
    }
    System.out.printf("files %d, samples in the second build %d%n", files, total);
    System.out.printf("inclusive: under a Reflection frame %d (%.0f %%); under class loading %d (%.0f %%)%n",
      reflectionInclusive, 100.0 * reflectionInclusive / total, classLoading, 100.0 * classLoading / total);
    System.out.println("top frame by origin:");
    final int all = total;
    top.forEach((k, v) -> System.out.printf("  %-24s %3d (%.0f %%)%n", k, v, 100.0 * v / all));
    System.out.println("inclusive bucket (innermost match):");
    buckets.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue())
      .forEach(e -> System.out.printf("  %3d (%2.0f %%) %s%n", e.getValue(), 100.0 * e.getValue() / all, e.getKey()));
    System.out.println("decoding: innermost SpecCodec frame (method:line):");
    codecInner.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(14)
      .forEach(e -> System.out.printf("  %3d %s%n", e.getValue(), e.getKey()));
    System.out.println("decoding: top frame:");
    codecTop.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(14)
      .forEach(e -> System.out.printf("  %3d %s%n", e.getValue(), e.getKey()));
    System.out.println("outermost Reflection frame of the samples under Reflection (where Validation calls in):");
    inclusiveFrames.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(12)
      .forEach(e -> System.out.printf("  %3d %s%n", e.getValue(), e.getKey()));
    System.out.println("top frames:");
    topFrames.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(15)
      .forEach(e -> System.out.printf("  %3d %s%n", e.getValue(), e.getKey()));
  }
}
