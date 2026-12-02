package p2j;

/** A Java record (phase 2, 7.4): components, canonical and other constructors, an instance and a static method. */
public record Point(int x, int y) {
  public Point { if (x < 0) throw new IllegalArgumentException("negative x"); }
  public Point(int both) { this(both, both); }
  public int sum() { return x + y; }
  public static Point origin() { return new Point(0, 0); }
}
