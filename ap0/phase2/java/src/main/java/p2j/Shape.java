package p2j;

/** A Java interface (phase 2, 7.4): abstract, default and static methods, a constant. */
public interface Shape {
  double area();
  default String describe() { return "shape of area " + (int) area(); }
  static Shape square(double side) { return new Square(side); }
  String KIND = "shape";
}
