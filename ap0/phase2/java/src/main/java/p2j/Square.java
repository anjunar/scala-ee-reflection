package p2j;

/** Implements a Java interface (phase 2). */
public final class Square implements Shape {
  private final double side;
  public Square(double side) { this.side = side; }
  public double area() { return side * side; }
  public double getSide() { return side; }
}
