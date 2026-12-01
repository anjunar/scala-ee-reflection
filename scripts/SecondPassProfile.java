import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The second compilation pass alone, measured (docs/phase1/spi-finalisation.md, milestones 3 and 4): compiles a
 * directory of generated sources with the Scala 3 compiler several times in one JVM, so that the later runs are warm, and
 * reports each run's compiler phase profile ({@code -Yprofile-enabled}, the measure of docs/phase1/abi2.md 7.2) and the
 * class files it wrote. Outside sbt on purpose: no incremental compiler, no action cache, the same input every run.
 *
 * <p>Usage: {@code java scripts/SecondPassProfile.java --compiler <jars> --classpath <cp> --sources <dir> --work <dir>
 * [--runs 6] [--label <text>]}. {@code --compiler} is the compiler's own class path (scala3-compiler, scala3-interfaces,
 * tasty-core, scala-asm, compiler-interface, util-interface, scala3-library, scala-library), {@code --classpath} the class
 * path of the compiled sources, both separated by the platform's path separator. Run 1 is the warm-up; the median and
 * range are taken over the others. The class files of the last run stay in {@code <work>/out-<runs>}.
 *
 * <p>On a machine that other work shares: {@code --variant <label>|<sources>|<classpath>} (repeated) instead of
 * {@code --sources}/{@code --classpath} compiles the variants interleaved, round by round in one JVM, so that a
 * disturbance falls on all of them alike; {@code --runs} is then the number of rounds.
 */
public final class SecondPassProfile {

  public static void main(String[] args) throws Exception {
    String compiler = null, classpath = null, label = "";
    Path sources = null, work = null;
    int runs = 6;
    List<String[]> variants = new ArrayList<>();
    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--compiler" -> compiler = args[++i];
        case "--classpath" -> classpath = args[++i];
        case "--sources" -> sources = Path.of(args[++i]);
        case "--work" -> work = Path.of(args[++i]);
        case "--runs" -> runs = Integer.parseInt(args[++i]);
        case "--label" -> label = args[++i];
        case "--variant" -> variants.add(args[++i].split("\\|", 3));
        default -> throw new IllegalArgumentException("unknown option " + args[i]);
      }
    }
    if (!variants.isEmpty()) {
      interleaved(compiler, variants, work, runs);
      return;
    }
    if (compiler == null || classpath == null || sources == null || work == null) throw new IllegalArgumentException("--compiler, --classpath, --sources and --work are required");
    List<String> files;
    try (Stream<Path> s = Files.walk(sources)) { files = s.filter(p -> p.toString().endsWith(".scala")).map(Path::toString).sorted().toList(); }
    List<URL> urls = new ArrayList<>();
    for (String e : compiler.split(java.io.File.pathSeparator)) urls.add(Path.of(e).toUri().toURL());
    ClassLoader loader = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
    Method process = Class.forName("dotty.tools.dotc.Main", true, loader).getMethod("process", String[].class);
    Files.createDirectories(work);

    System.out.println("# second pass: " + files.size() + " sources from " + sources + (label.isEmpty() ? "" : " (" + label + ")"));
    System.out.println("# java " + System.getProperty("java.version") + ", " + Runtime.getRuntime().availableProcessors() + " processors, max heap " + (Runtime.getRuntime().maxMemory() >> 20) + " MiB");
    List<Map<String, long[]>> profiles = new ArrayList<>();
    List<Long> walls = new ArrayList<>();
    for (int run = 1; run <= runs; run++) {
      Path out = work.resolve("out-" + run);
      delete(out);
      Files.createDirectories(out);
      Path csv = work.resolve("profile-" + run + ".csv");
      Files.deleteIfExists(csv);
      List<String> a = new ArrayList<>(List.of("-deprecation", "-feature", "-unchecked", "-classpath", classpath, "-d", out.toString(),
          "-Yprofile-enabled", "-Yprofile-destination", csv.toString()));
      a.addAll(files);
      System.gc();
      long t0 = System.nanoTime();
      Object reporter = process.invoke(null, (Object) a.toArray(String[]::new));
      long wall = (System.nanoTime() - t0) / 1_000_000;
      boolean errors = (Boolean) reporter.getClass().getMethod("hasErrors").invoke(reporter);
      if (errors) throw new IllegalStateException("compilation failed in run " + run);
      Map<String, long[]> p = profile(csv);
      profiles.add(p);
      walls.add(wall);
      long[] typer = p.getOrDefault("typer", new long[2]);
      long[] total = p.get("TOTAL");
      System.out.printf("run %d%s: compile %,d ms; typer wall %,d ms, cpu %,d ms; all phases wall %,d ms; class files %d%n", run, run == 1 ? " (warm-up)" : "",
          wall, typer[0], typer[1], total[0], countClasses(out));
      if (run > 1 && run < runs) delete(out);
    }
    System.out.println();
    System.out.println("median (min to max) over runs 2 to " + runs + ", wall ms:");
    for (String phase : profiles.get(profiles.size() - 1).keySet()) {
      long[] values = profiles.subList(1, profiles.size()).stream().mapToLong(m -> m.getOrDefault(phase, new long[2])[0]).sorted().toArray();
      System.out.printf("  %-44s %8d (%d to %d)%n", phase, values[values.length / 2], values[0], values[values.length - 1]);
    }
    long[] w = walls.subList(1, walls.size()).stream().mapToLong(Long::longValue).sorted().toArray();
    System.out.printf("  %-44s %8d (%d to %d)%n", "compile call (wall clock)", w[w.length / 2], w[0], w[w.length - 1]);
    long[] cpu = profiles.subList(1, profiles.size()).stream().mapToLong(m -> m.getOrDefault("typer", new long[2])[1]).sorted().toArray();
    System.out.printf("  %-44s %8d (%d to %d)%n", "typer cpu", cpu[cpu.length / 2], cpu[0], cpu[cpu.length - 1]);
  }

  /**
   * Several variants in one JVM, interleaved: every round compiles each variant once, in the given order, so that a
   * disturbance of the machine falls on all variants alike. Round 1 is the warm-up. {@code --variant label|sources|classpath}
   * per variant.
   */
  private static void interleaved(String compiler, List<String[]> variants, Path work, int rounds) throws Exception {
    List<URL> urls = new ArrayList<>();
    for (String e : compiler.split(java.io.File.pathSeparator)) urls.add(Path.of(e).toUri().toURL());
    ClassLoader loader = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
    Method process = Class.forName("dotty.tools.dotc.Main", true, loader).getMethod("process", String[].class);
    Files.createDirectories(work);
    int n = variants.size();
    long[][] typer = new long[n][rounds], typerCpu = new long[n][rounds], total = new long[n][rounds], wall = new long[n][rounds];
    long[] classes = new long[n];
    System.out.println("# second pass, " + n + " variants interleaved, " + rounds + " rounds (round 1 is the warm-up); java " + System.getProperty("java.version")
        + ", " + Runtime.getRuntime().availableProcessors() + " processors, max heap " + (Runtime.getRuntime().maxMemory() >> 20) + " MiB");
    for (int round = 1; round <= rounds; round++) {
      for (int v = 0; v < n; v++) {
        String[] var = variants.get(v);
        List<String> files;
        try (Stream<Path> s = Files.walk(Path.of(var[1]))) { files = s.filter(p -> p.toString().endsWith(".scala")).map(Path::toString).sorted().toList(); }
        Path out = work.resolve("out-" + var[0]);
        delete(out);
        Files.createDirectories(out);
        Path csv = work.resolve("profile-" + var[0] + "-" + round + ".csv");
        Files.deleteIfExists(csv);
        List<String> a = new ArrayList<>(List.of("-deprecation", "-feature", "-unchecked", "-classpath", var[2], "-d", out.toString(),
            "-Yprofile-enabled", "-Yprofile-destination", csv.toString()));
        a.addAll(files);
        System.gc();
        long t0 = System.nanoTime();
        Object reporter = process.invoke(null, (Object) a.toArray(String[]::new));
        wall[v][round - 1] = (System.nanoTime() - t0) / 1_000_000;
        if ((Boolean) reporter.getClass().getMethod("hasErrors").invoke(reporter)) throw new IllegalStateException("compilation failed: " + var[0]);
        Map<String, long[]> p = profile(csv);
        typer[v][round - 1] = p.getOrDefault("typer", new long[2])[0];
        typerCpu[v][round - 1] = p.getOrDefault("typer", new long[2])[1];
        total[v][round - 1] = p.get("TOTAL")[0];
        classes[v] = countClasses(out);
        System.out.printf("round %d%s %-16s %4d sources: typer wall %,6d ms, cpu %,6d ms; all phases %,6d ms; compile call %,6d ms; %d class files%n", round,
            round == 1 ? " (warm-up)" : "", var[0], files.size(), typer[v][round - 1], typerCpu[v][round - 1], total[v][round - 1], wall[v][round - 1], classes[v]);
      }
    }
    System.out.println();
    System.out.println("median (min to max) over rounds 2 to " + rounds + ", ms; typer wall | typer cpu | all phases | compile call");
    for (int v = 0; v < n; v++) {
      System.out.printf("  %-16s %s | %s | %s | %s%n", variants.get(v)[0], stat(typer[v]), stat(typerCpu[v]), stat(total[v]), stat(wall[v]));
    }
  }

  private static String stat(long[] perRound) {
    long[] s = Arrays.copyOfRange(perRound, 1, perRound.length);
    Arrays.sort(s);
    return String.format("%,6d (%,d to %,d)", s[s.length / 2], s[0], s[s.length - 1]);
  }

  /** Wall and cpu milliseconds per phase of the main thread, and their sum as TOTAL. */
  private static Map<String, long[]> profile(Path csv) throws IOException {
    Map<String, long[]> m = new LinkedHashMap<>();
    long wall = 0, cpu = 0;
    for (String line : Files.readAllLines(csv)) {
      if (!line.startsWith("MAIN,")) continue;
      String[] f = line.trim().split(",", -1);
      // MAIN,startNs,endNs,runId,phaseId,phaseName,purpose,task-count,threadId,threadName,runNs,idleNs,cpuTimeNs,...
      long run = Long.parseLong(f[10]) / 1_000_000, c = Long.parseLong(f[12]) / 1_000_000;
      long[] prev = m.get(f[5]);
      m.put(f[5], prev == null ? new long[] {run, c} : new long[] {prev[0] + run, prev[1] + c});
      wall += run;
      cpu += c;
    }
    m.put("TOTAL", new long[] {wall, cpu});
    return m;
  }

  private static long countClasses(Path dir) throws IOException {
    try (Stream<Path> s = Files.walk(dir)) { return s.filter(p -> p.toString().endsWith(".class")).count(); }
  }

  private static void delete(Path dir) throws IOException {
    if (!Files.exists(dir)) return;
    try (Stream<Path> s = Files.walk(dir)) { for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); }
  }
}
