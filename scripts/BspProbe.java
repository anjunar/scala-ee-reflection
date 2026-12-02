import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Phase 3, milestone 5 (A-11): what an IDE that imports the build through BSP sees. Starts the BSP server of an sbt build
 * the way an IDE does, from the connection file `.bsp/sbt.json` that `sbt bspConfig` writes, and asks it, over JSON-RPC
 * on standard input and output, for the build targets, their sources, a compile of every target, and the sources again.
 * Writes every exchange to the output file and a summary to standard output.
 *
 * Usage: java scripts/BspProbe.java <build directory> <output file>
 */
public class BspProbe {
  private static InputStream in;
  private static OutputStream out;
  private static final StringBuilder log = new StringBuilder();
  private static int nextId = 1;

  public static void main(String[] args) throws Exception {
    Path build = Paths.get(args[0]).toAbsolutePath();
    Path report = Paths.get(args[1]).toAbsolutePath();
    String connection = Files.readString(build.resolve(".bsp").resolve("sbt.json"));
    List<String> argv = new ArrayList<>();
    Matcher argvBlock = Pattern.compile("\"argv\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL).matcher(connection);
    if (!argvBlock.find()) throw new IllegalStateException("no argv in .bsp/sbt.json");
    Matcher s = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(argvBlock.group(1));
    while (s.find()) argv.add(s.group(1).replace("\\\\", "\\").replace("\\\"", "\""));
    log.append("# .bsp/sbt.json\n").append(connection).append("\n");
    Process p = new ProcessBuilder(argv).directory(build.toFile()).redirectError(ProcessBuilder.Redirect.to(report.resolveSibling(report.getFileName() + ".stderr").toFile())).start();
    in = p.getInputStream();
    out = p.getOutputStream();

    String rootUri = build.toUri().toString();
    String init = request("build/initialize", "{\"displayName\":\"BspProbe\",\"version\":\"1.0\",\"bspVersion\":\"2.1.0\",\"rootUri\":\"" + rootUri + "\",\"capabilities\":{\"languageIds\":[\"scala\",\"java\"]}}");
    notify("build/initialized", "{}");
    String targets = request("workspace/buildTargets", "{}");
    List<String> uris = new ArrayList<>();
    Matcher u = Pattern.compile("\"id\"\\s*:\\s*\\{\\s*\"uri\"\\s*:\\s*\"([^\"]+)\"").matcher(targets);
    while (u.find()) if (!uris.contains(u.group(1))) uris.add(u.group(1));
    String ids = String.join(",", uris.stream().map(x -> "{\"uri\":\"" + x + "\"}").toList());
    String sourcesBefore = request("buildTarget/sources", "{\"targets\":[" + ids + "]}");
    String compile = request("buildTarget/compile", "{\"targets\":[" + ids + "]}");
    String sourcesAfter = request("buildTarget/sources", "{\"targets\":[" + ids + "]}");
    String resources = request("buildTarget/resources", "{\"targets\":[" + ids + "]}");
    request("build/shutdown", "null");
    notify("build/exit", "null");
    p.waitFor(java.util.concurrent.TimeUnit.SECONDS.toMillis(60), java.util.concurrent.TimeUnit.MILLISECONDS);
    p.destroy();

    Files.writeString(report, log.toString());
    System.out.println("server: " + firstMatch(init, "\"displayName\"\\s*:\\s*\"([^\"]+)\"") + " " + firstMatch(init, "\"version\"\\s*:\\s*\"([^\"]+)\""));
    System.out.println("build targets: " + uris.size());
    for (String t : uris) System.out.println("  " + t);
    System.out.println("a target of a hidden configuration (reflect, reflect-test, reflect-tool, reflect-link): " +
        uris.stream().anyMatch(t -> t.toLowerCase(Locale.ROOT).contains("reflect")));
    System.out.println("generated metadata sources (src_managed/reflect) among the targets' sources before compile: " + sourcesBefore.contains("src_managed/reflect"));
    System.out.println("compile status: " + firstMatch(compile, "\"statusCode\"\\s*:\\s*(\\d+)") + " (1 = ok)");
    System.out.println("task notifications of the generator or the second pass during compile: " +
        (log.indexOf("reflectionGenerate[") >= 0 && log.indexOf("-reflect") >= 0));
    System.out.println("generated metadata sources among the targets' sources after compile: " + sourcesAfter.contains("src_managed/reflect"));
    System.out.println("generated resources (resource_managed/reflect) among the targets' resources: " + resources.contains("resource_managed/reflect"));
  }

  private static String firstMatch(String text, String regex) {
    Matcher m = Pattern.compile(regex).matcher(text);
    return m.find() ? m.group(1) : "?";
  }

  private static void send(String json) throws IOException {
    byte[] body = json.getBytes(StandardCharsets.UTF_8);
    out.write(("Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
    out.write(body);
    out.flush();
    log.append("--> ").append(json).append("\n");
  }

  private static void notify(String method, String params) throws IOException {
    send("{\"jsonrpc\":\"2.0\",\"method\":\"" + method + "\",\"params\":" + params + "}");
  }

  /** Sends a request and reads messages until its response, logging notifications on the way. */
  private static String request(String method, String params) throws IOException {
    int id = nextId++;
    send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"" + method + "\",\"params\":" + params + "}");
    while (true) {
      String message = read();
      if (message == null) throw new EOFException("the BSP server closed its output while waiting for " + method);
      log.append("<-- ").append(message).append("\n");
      if (Pattern.compile("\"id\"\\s*:\\s*" + id + "\\s*[,}]").matcher(message).find() && !message.contains("\"method\"")) return message;
    }
  }

  private static String read() throws IOException {
    int length = -1;
    StringBuilder line = new StringBuilder();
    while (true) {
      int c = in.read();
      if (c < 0) return null;
      if (c == '\n') {
        String header = line.toString().trim();
        line.setLength(0);
        if (header.isEmpty()) { if (length >= 0) break; else continue; }
        if (header.toLowerCase(Locale.ROOT).startsWith("content-length:")) length = Integer.parseInt(header.substring(15).trim());
      } else line.append((char) c);
    }
    byte[] body = in.readNBytes(length);
    return new String(body, StandardCharsets.UTF_8);
  }
}
