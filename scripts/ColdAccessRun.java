import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingFile;

/**
 * 1.1.0, Scala EE Validation's RR-V8 (docs/v1-1/report.md): runs the cold-access probe {@code cold.Main}
 * (ap0/cold-access) in fresh JVMs and reports medians; profiles it with JFR and attributes the samples.
 *
 * <pre>
 *   java scripts/ColdAccessRun.java measure --out DIR --runs N [--aot] [--pause] [--configs default,c2] --variant NAME=CPFILE ...
 *   java scripts/ColdAccessRun.java profile --out DIR --runs N [--config c2] --variant NAME=CPFILE
 *   java scripts/ColdAccessRun.java analyse --out DIR
 * </pre>
 *
 * A class-path file holds one entry per line ({@code ap0ColdAccess/coldAccessClasspath} writes one). Variants are
 * class paths that differ in the api and runtime JARs (before and after a change). Configurations: {@code default}
 * (the JVM's default JIT; on Oracle GraalVM the Graal JIT through JVMCI), {@code c2} ({@code -XX:-EnableJVMCI}), and
 * with {@code --aot} {@code aot} (C2 with JDK 25's AOT cache, one training run per variant first; the AOT cache needs
 * {@code -XX:-EnableJVMCI}, see project/Startup.scala). Each round runs every configuration of every variant once, the
 * variants in turn forwards and backwards (ABBA), so that a drift of the machine falls on both. The processor affinity
 * is inherited from the shell that starts this program. With {@code --pause} the probe sleeps 300 ms between the walks,
 * so that the JIT finishes what the first walk queued before the next walk starts; without it the next walk follows at
 * once and its time includes running in the interpreter what is still being compiled.
 *
 * Profiles: JFR execution samples every 1 ms ({@code profile.jfc} written into DIR), the probe with {@code --pause}
 * and {@code -Dcold.jfr=true}, which marks each walk with a {@code cold.Walk} event; the samples of the main thread
 * inside a walk are attributed: to Reflection or to the probe by the framework frame nearest the leaf; as linking of
 * call sites where a {@code java.lang.invoke} frame is on the stack, as class loading where a class loader is; and,
 * counted inclusively, to the decoder, the first load of a descriptor's state, the inherited members and the
 * effective annotations. JFR does not sample a thread while it runs inside the VM (class definition, verification),
 * so the shares are of the samples, not of the time.
 */
public class ColdAccessRun {

    record Variant(String name, List<String> classpath) {}

    record Result(String variant, String config, int round, int exit, long wallMillis, Map<String, Long> micros, String counts) {}

    private static final Pattern MICROS = Pattern.compile("^# (registry|cold first \\S+|cold next \\S+) ([0-9]+) us");

    public static void main(String[] args) throws Exception {
        if (args.length == 0) usage();
        String mode = args[0];
        Path out = null;
        int runs = 21;
        boolean aot = false;
        boolean pause = false;
        List<String> configs = new ArrayList<>(List.of("default", "c2"));
        List<Variant> variants = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--out" -> out = Path.of(args[++i]).toAbsolutePath();
                case "--runs" -> runs = Integer.parseInt(args[++i]);
                case "--aot" -> aot = true;
                case "--pause" -> pause = true;
                case "--configs", "--config" -> configs = new ArrayList<>(List.of(args[++i].split(",")));
                case "--variant" -> {
                    String v = args[++i];
                    int eq = v.indexOf('=');
                    List<String> cp = Files.readAllLines(Path.of(v.substring(eq + 1)), StandardCharsets.UTF_8).stream()
                            .map(String::trim).filter(s -> !s.isEmpty()).toList();
                    variants.add(new Variant(v.substring(0, eq), cp));
                }
                default -> usage();
            }
        }
        if (out == null) usage();
        Files.createDirectories(out);
        switch (mode) {
            case "measure" -> measure(out, runs, aot, pause, configs, variants);
            case "profile" -> { profile(out, runs, configs.get(configs.size() - 1), variants); analyse(out); }
            case "analyse" -> analyse(out);
            default -> usage();
        }
    }

    private static void usage() {
        System.err.println("usage: ColdAccessRun measure|profile|analyse --out DIR [--runs N] [--aot] [--pause] [--configs default,c2] --variant NAME=CPFILE ...");
        System.exit(2);
    }

    private static Path java() {
        String home = System.getProperty("java.home");
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows");
        return Path.of(home, "bin", windows ? "java.exe" : "java");
    }

    private static List<String> options(String config) {
        return switch (config) {
            case "default" -> List.of();
            case "c2", "aot" -> List.of("-XX:-EnableJVMCI");
            default -> throw new IllegalArgumentException("configuration " + config);
        };
    }

    private static Result run(Path out, Variant v, String config, int round, List<String> extraJvm, List<String> programArgs, String label) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(java().toString());
        command.addAll(options(config));
        command.addAll(extraJvm);
        command.add("-cp");
        command.add(String.join(java.io.File.pathSeparator, v.classpath()));
        command.add("cold.Main");
        command.addAll(programArgs);
        Path stdout = out.resolve(label + "-stdout.txt");
        Path stderr = out.resolve(label + "-stderr.txt");
        ProcessBuilder pb = new ProcessBuilder(command).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
        long start = System.nanoTime();
        int exit = pb.start().waitFor();
        long wall = (System.nanoTime() - start) / 1_000_000L;
        Map<String, Long> micros = new LinkedHashMap<>();
        String counts = "";
        for (String line : Files.readAllLines(stdout, StandardCharsets.UTF_8)) {
            Matcher m = MICROS.matcher(line);
            if (m.find()) micros.put(m.group(1).replaceAll(" \\S+$", ""), Long.parseLong(m.group(2)));
            if (line.startsWith("counts: ")) counts = line.substring("counts: ".length());
        }
        if (exit != 0) System.err.println("run " + label + " exited " + exit + "; see " + stderr);
        return new Result(v.name(), config, round, exit, wall, micros, counts);
    }

    // ---- measure ----------------------------------------------------------------------------------------------------

    private static void measure(Path out, int runs, boolean aot, boolean pause, List<String> configs, List<Variant> variants) throws Exception {
        List<String> probe = pause ? List.of("--pause") : List.of();
        List<String> all = new ArrayList<>(configs);
        if (aot) all.add("aot");
        List<String> report = new ArrayList<>();
        report.add("# cold access (1.1.0, RR-V8): " + runs + " rounds" + (pause ? ", probe with --pause" : "") + "; configurations " + all + "; variants " + variants.stream().map(Variant::name).toList() + "; " + java.time.LocalDateTime.now());
        report.add("# java " + System.getProperty("java.version") + " (" + System.getProperty("java.vm.name") + ")");
        Map<String, Path> caches = new LinkedHashMap<>();
        if (aot) {
            for (Variant v : variants) {
                Path cache = out.resolve(v.name() + ".aot");
                Files.deleteIfExists(cache);
                Result train = run(out, v, "aot", 0, List.of("-XX:AOTCacheOutput=" + cache), probe, v.name() + "-aot-train");
                report.add("# AOT cache " + v.name() + ": training exit " + train.exit() + ", " + train.wallMillis() + " ms, " + (Files.exists(cache) ? Files.size(cache) + " bytes" : "not written"));
                caches.put(v.name(), cache);
            }
        }
        List<Result> results = new ArrayList<>();
        for (int r = 1; r <= runs; r++) {
            for (String config : all) {
                List<Variant> order = new ArrayList<>(variants);
                if (r % 2 == 0) java.util.Collections.reverse(order);
                for (Variant v : order) {
                    List<String> extra = config.equals("aot") ? List.of("-XX:AOTCache=" + caches.get(v.name())) : List.of();
                    results.add(run(out, v, config, r, extra, probe, v.name() + "-" + config + "-" + r));
                }
            }
        }
        List<String> raw = new ArrayList<>();
        for (Result r : results) raw.add(r.variant() + " " + r.config() + " " + r.round() + " exit " + r.exit() + " wall " + r.wallMillis() + " ms " + r.micros() + " " + r.counts());
        Files.write(out.resolve("cold-access-raw.txt"), raw, StandardCharsets.UTF_8);
        for (String config : all) {
            for (Variant v : variants) {
                List<Result> rs = results.stream().filter(x -> x.variant().equals(v.name()) && x.config().equals(config) && x.exit() == 0).toList();
                report.add(String.format(Locale.ROOT, "%-8s %-10s registry %s; first %s; next %s; process wall %s", config, v.name(),
                        stats(rs, "registry"), stats(rs, "cold first"), stats(rs, "cold next"), statsOf(rs.stream().map(Result::wallMillis).toList(), "ms", 1)));
            }
        }
        results.stream().map(Result::counts).distinct().forEach(c -> report.add("# counts: " + c));
        Files.write(out.resolve("cold-access.txt"), report, StandardCharsets.UTF_8);
        report.forEach(System.out::println);
    }

    private static String stats(List<Result> rs, String key) {
        return statsOf(rs.stream().filter(r -> r.micros().containsKey(key)).map(r -> r.micros().get(key)).toList(), "ms", 1000);
    }

    private static String statsOf(List<Long> xs, String unit, double divisor) {
        if (xs.isEmpty()) return "n/a";
        List<Long> s = new ArrayList<>(xs);
        s.sort(null);
        double median = s.size() % 2 == 1 ? s.get(s.size() / 2) : (s.get(s.size() / 2 - 1) + s.get(s.size() / 2)) / 2.0;
        double q1 = s.get(s.size() / 4), q3 = s.get((3 * s.size()) / 4);
        return String.format(Locale.ROOT, "median %.2f %s (IQR %.2f to %.2f, min %.2f, max %.2f, n %d)", median / divisor, unit,
                q1 / divisor, q3 / divisor, s.get(0) / divisor, s.get(s.size() - 1) / divisor, s.size());
    }

    // ---- profile ----------------------------------------------------------------------------------------------------

    private static final String JFC = """
            <?xml version="1.0" encoding="UTF-8"?>
            <configuration version="2.0" label="cold-access" description="Execution samples every 1 ms and the probe's walks">
              <event name="jdk.ExecutionSample"><setting name="enabled">true</setting><setting name="period">1 ms</setting></event>
              <event name="cold.Walk"><setting name="enabled">true</setting><setting name="threshold">0 ms</setting><setting name="stackTrace">false</setting></event>
            </configuration>
            """;

    private static void profile(Path out, int runs, String config, List<Variant> variants) throws Exception {
        Path jfc = out.resolve("profile.jfc");
        Files.writeString(jfc, JFC, StandardCharsets.UTF_8);
        for (int r = 1; r <= runs; r++) {
            for (Variant v : variants) {
                Path jfr = out.resolve(v.name() + "-" + r + ".jfr");
                Files.deleteIfExists(jfr);
                run(out, v, config, r, List.of("-Dcold.jfr=true", "-XX:StartFlightRecording=filename=" + jfr + ",settings=" + jfc), List.of("--pause"), v.name() + "-profile-" + r);
            }
        }
    }

    // ---- analyse ----------------------------------------------------------------------------------------------------

    private static final String REFLECTION = "com.anjunar.scalaee.reflection.";

    private static final class Tally {
        int samples, reflection, probe, other, linking, linkingInReflection, classLoading, walks;
        long walkMicros;
        final Map<String, Integer> inclusive = new LinkedHashMap<>();
        final Map<String, Integer> selfReflection = new TreeMap<>();
        final Map<String, Integer> linkSites = new TreeMap<>();
        final Map<String, Integer> loadSites = new TreeMap<>();

        void add(Map<String, Integer> m, String k) { m.merge(k, 1, Integer::sum); }
    }

    private static void analyse(Path out) throws IOException {
        Map<String, Map<String, Tally>> byVariant = new TreeMap<>();
        List<Path> files;
        try (var s = Files.list(out)) { files = s.filter(p -> p.toString().endsWith(".jfr")).sorted().toList(); }
        for (Path f : files) {
            String name = f.getFileName().toString();
            String variant = name.substring(0, name.lastIndexOf('-'));
            List<RecordedEvent> events = RecordingFile.readAllEvents(f);
            List<RecordedEvent> walks = events.stream().filter(e -> e.getEventType().getName().equals("cold.Walk")).toList();
            for (RecordedEvent w : walks) {
                Tally t = byVariant.computeIfAbsent(variant, k -> new LinkedHashMap<>()).computeIfAbsent(w.getString("label"), k -> new Tally());
                t.walks++;
                t.walkMicros += Duration.between(w.getStartTime(), w.getEndTime()).toNanos() / 1000;
                long thread = w.getThread().getJavaThreadId();
                Instant from = w.getStartTime(), to = w.getEndTime();
                for (RecordedEvent e : events) {
                    if (!e.getEventType().getName().equals("jdk.ExecutionSample")) continue;
                    if (e.getThread("sampledThread") == null || e.getThread("sampledThread").getJavaThreadId() != thread) continue;
                    if (e.getStartTime().isBefore(from) || e.getStartTime().isAfter(to)) continue;
                    attribute(t, e.getStackTrace());
                }
            }
        }
        List<String> report = new ArrayList<>();
        report.add("# JFR attribution of the cold-access walks (" + files.size() + " recordings); shares of the main thread's execution samples inside each walk");
        for (var v : byVariant.entrySet()) {
            for (var w : v.getValue().entrySet()) {
                Tally t = w.getValue();
                report.add("");
                report.add("== " + v.getKey() + ", " + w.getKey() + ": " + t.walks + " walks, mean " + (t.walks == 0 ? 0 : t.walkMicros / t.walks) + " us, " + t.samples + " samples");
                report.add(line("Reflection nearest the leaf", t.reflection, t.samples));
                report.add(line("probe nearest the leaf", t.probe, t.samples));
                report.add(line("neither (JDK only)", t.other, t.samples));
                report.add(line("linking a call site (java.lang.invoke on the stack)", t.linking, t.samples));
                report.add(line("  of which Reflection nearest the leaf", t.linkingInReflection, t.samples));
                report.add(line("class loading (a class loader on the stack)", t.classLoading, t.samples));
                for (var i : t.inclusive.entrySet()) report.add(line("inclusive: " + i.getKey(), i.getValue(), t.samples));
                report.add("  Reflection frames nearest the leaf (self), top 30:");
                top(t.selfReflection, 30).forEach(e -> report.add(String.format(Locale.ROOT, "    %5d  %s", e.getValue(), e.getKey())));
                report.add("  call sites being linked (the first frame outside the JDK), top 30:");
                top(t.linkSites, 30).forEach(e -> report.add(String.format(Locale.ROOT, "    %5d  %s", e.getValue(), e.getKey())));
                report.add("  classes being loaded from (the first frame outside the JDK), top 20:");
                top(t.loadSites, 20).forEach(e -> report.add(String.format(Locale.ROOT, "    %5d  %s", e.getValue(), e.getKey())));
            }
        }
        Files.write(out.resolve("profile.txt"), report, StandardCharsets.UTF_8);
        report.forEach(System.out::println);
    }

    private static List<Map.Entry<String, Integer>> top(Map<String, Integer> m, int n) {
        return m.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(n).toList();
    }

    private static String line(String label, int n, int total) {
        return String.format(Locale.ROOT, "  %-60s %5d  %5.1f %%", label, n, total == 0 ? 0.0 : 100.0 * n / total);
    }

    private static String frameName(RecordedFrame f) {
        return f.getMethod().getType().getName() + "." + f.getMethod().getName();
    }

    private static boolean jdk(String type) {
        return type.startsWith("java.") || type.startsWith("jdk.") || type.startsWith("sun.");
    }

    private static void attribute(Tally t, RecordedStackTrace st) {
        if (st == null) return;
        List<RecordedFrame> frames = st.getFrames();
        t.samples++;
        String owner = "other";
        String selfFrame = null;
        boolean linking = false, loading = false;
        String firstOutsideJdk = null;
        for (RecordedFrame f : frames) {
            String type = f.getMethod().getType().getName();
            if (owner.equals("other")) {
                if (type.startsWith(REFLECTION)) { owner = "reflection"; selfFrame = frameName(f); }
                else if (type.startsWith("cold.")) owner = "probe";
            }
            if (type.startsWith("java.lang.invoke.")) linking = true;
            if (type.startsWith("jdk.internal.loader.") || (type.equals("java.lang.ClassLoader") && f.getMethod().getName().startsWith("loadClass"))) loading = true;
            if (firstOutsideJdk == null && !jdk(type)) firstOutsideJdk = frameName(f) + ":" + f.getLineNumber();
        }
        switch (owner) {
            case "reflection" -> { t.reflection++; t.add(t.selfReflection, selfFrame); }
            case "probe" -> t.probe++;
            default -> t.other++;
        }
        if (linking) {
            t.linking++;
            if (owner.equals("reflection")) t.linkingInReflection++;
            t.add(t.linkSites, String.valueOf(firstOutsideJdk));
        } else if (loading) {
            t.classLoading++;
            t.add(t.loadSites, String.valueOf(firstOutsideJdk));
        }
        // Inclusive phases of Reflection's first read (each counted once per sample).
        boolean decode = false, load = false, inherited = false, effective = false, registryQuery = false, typed = false;
        for (RecordedFrame f : frames) {
            String type = f.getMethod().getType().getName();
            String method = f.getMethod().getName();
            if (!type.startsWith(REFLECTION)) continue;
            if (type.endsWith("internal.SpecCodec$") && method.startsWith("decode")) decode = true;
            if (type.endsWith("ClassDescriptorImpl") && (method.equals("load") || method.equals("build"))) load = true;
            if (type.contains("InheritedMembers")) inherited = true;
            if (method.equals("assembleEffective") || type.endsWith("Inheritance$")) effective = true;
            if (type.endsWith("runtime.Registry") && (method.startsWith("bySymbol") || method.startsWith("forClass") || method.startsWith("metaAnnotationsOf"))) registryQuery = true;
            if (method.equals("annotationInstance") || type.endsWith("$$Reflection")) typed = true;
        }
        if (decode) t.add(t.inclusive, "SpecCodec.decode*");
        if (load) t.add(t.inclusive, "ClassDescriptorImpl.load/build (first load of a descriptor's state)");
        if (inherited) t.add(t.inclusive, "InheritedMembers (inherited members)");
        if (effective) t.add(t.inclusive, "effective annotations (assembleEffective, Inheritance)");
        if (registryQuery) t.add(t.inclusive, "Registry.bySymbol/forClass/metaAnnotationsOf");
        if (typed) t.add(t.inclusive, "generated metadata class code ($$Reflection)");
    }
}
