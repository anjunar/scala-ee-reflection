import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Where the bytes of class files go (docs/phase1/abi2.md, analysis of the class-file budget of 14.4). Reads the class
 * files below the given directories (or the given files) with a plain parser of the class-file format and sums, over all
 * of them: the constant pool (and within it the largest string constant of each class, the encoded specification),
 * the bytecode of every method, each method attribute by name (StackMapTable, LineNumberTable, LocalVariableTable,
 * ...), the methods that are compiler bridges, and the class attributes (TASTY, InnerClasses, ...).
 *
 * <p>Usage: {@code java scripts/ClassFileSizes.java [--filter <substring>] <dir or .class file>...}
 */
public final class ClassFileSizes {

  private static final Map<String, Long> totals = new TreeMap<>();
  private static long files;

  private static void add(String key, long n) { totals.merge(key, n, Long::sum); }

  public static void main(String[] args) throws IOException {
    String filter = null;
    List<Path> inputs = new ArrayList<>();
    for (int i = 0; i < args.length; i++) {
      if (args[i].equals("--filter")) filter = args[++i];
      else inputs.add(Path.of(args[i]));
    }
    for (Path in : inputs) {
      List<Path> classFiles;
      if (Files.isDirectory(in)) try (Stream<Path> s = Files.walk(in)) { classFiles = s.filter(p -> p.toString().endsWith(".class")).sorted().toList(); }
      else classFiles = List.of(in);
      for (Path p : classFiles) if (filter == null || p.toString().contains(filter)) read(p);
    }
    long total = totals.getOrDefault("total", 0L);
    System.out.printf("%d class files, %d bytes, %.0f bytes per file%n", files, total, files == 0 ? 0.0 : (double) total / files);
    for (Map.Entry<String, Long> e : totals.entrySet())
      System.out.printf("  %-48s %10d bytes  %6.1f%%  %8.0f per file%n", e.getKey(), e.getValue(), 100.0 * e.getValue() / Math.max(1, total), (double) e.getValue() / Math.max(1, files));
  }

  private static void read(Path p) throws IOException {
    byte[] bytes = Files.readAllBytes(p);
    files++;
    add("total", bytes.length);
    DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(bytes));
    in.readInt(); in.readUnsignedShort(); in.readUnsignedShort();
    int count = in.readUnsignedShort();
    String[] utf8 = new String[count];
    int poolStart = 10, pos = poolStart;
    int largestString = 0;
    for (int i = 1; i < count; i++) {
      int tag = in.readUnsignedByte();
      pos++;
      switch (tag) {
        case 1 -> { int len = in.readUnsignedShort(); byte[] b = in.readNBytes(len); utf8[i] = new String(b, StandardCharsets.UTF_8); pos += 2 + len; largestString = Math.max(largestString, len); }
        case 3, 4 -> { in.readInt(); pos += 4; }
        case 5, 6 -> { in.readLong(); pos += 8; i++; }
        case 7, 8, 16, 19, 20 -> { in.readUnsignedShort(); pos += 2; }
        case 9, 10, 11, 12, 17, 18 -> { in.readInt(); pos += 4; }
        case 15 -> { in.readUnsignedByte(); in.readUnsignedShort(); pos += 3; }
        default -> throw new IOException("constant pool tag " + tag + " in " + p);
      }
    }
    add("constant pool (without the largest string)", pos - poolStart - largestString - 3);
    add("constant pool: largest string constant (the spec)", largestString + 3);
    in.readUnsignedShort(); in.readUnsignedShort(); in.readUnsignedShort();
    int interfaces = in.readUnsignedShort();
    in.skipBytes(2 * interfaces);
    add("header, interfaces", 10 + 6 + 2 + 2 * interfaces);
    int fields = in.readUnsignedShort();
    for (int f = 0; f < fields; f++) { in.skipBytes(6); add("fields", 8); members(in, utf8, "field attribute ", false); }
    int methods = in.readUnsignedShort();
    add("header, interfaces", 4);
    for (int m = 0; m < methods; m++) {
      int access = in.readUnsignedShort();
      in.readUnsignedShort(); in.readUnsignedShort();
      boolean bridge = (access & 0x0040) != 0;
      add(bridge ? "bridge methods (all bytes)" : "method headers", 8);
      members(in, utf8, bridge ? "bridge methods (all bytes)" : "method attribute ", bridge);
    }
    int attributes = in.readUnsignedShort();
    add("header, interfaces", 2);
    for (int a = 0; a < attributes; a++) {
      String name = utf8[in.readUnsignedShort()];
      int len = in.readInt();
      in.skipBytes(len);
      add("class attribute " + name, 6 + len);
    }
  }

  /** Attributes of a field or method; Code is split into bytecode and its own attributes. */
  private static void members(DataInputStream in, String[] utf8, String prefix, boolean bridge) throws IOException {
    int attributes = in.readUnsignedShort();
    add(bridge ? prefix : "method headers", 2);
    for (int a = 0; a < attributes; a++) {
      String name = utf8[in.readUnsignedShort()];
      int len = in.readInt();
      if (name.equals("Code")) {
        in.readUnsignedShort(); in.readUnsignedShort();
        int codeLength = in.readInt();
        in.skipBytes(codeLength);
        int exceptions = in.readUnsignedShort();
        in.skipBytes(8 * exceptions);
        add(bridge ? prefix : "bytecode (Code without its attributes)", 6 + 8 + codeLength + 2 + 8 * exceptions + 2);
        int codeAttributes = in.readUnsignedShort();
        for (int c = 0; c < codeAttributes; c++) {
          String cname = utf8[in.readUnsignedShort()];
          int clen = in.readInt();
          in.skipBytes(clen);
          add(bridge ? prefix : prefix + cname, 6 + clen);
        }
      } else {
        in.skipBytes(len);
        add(bridge ? prefix : prefix + name, 6 + len);
      }
    }
  }
}
