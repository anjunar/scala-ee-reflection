package p2j;

import java.util.function.Function;

/** A generic Java class (phase 2, 7.4): class type parameter, generic method, wildcards. */
public class Box<T> {
  private T value;
  public Box(T value) { this.value = value; }
  public T getValue() { return value; }
  public void setValue(T value) { this.value = value; }
  public <R> Box<R> map(Function<? super T, ? extends R> f) { return new Box<>(f.apply(value)); }
  @Override public String toString() { return "Box(" + value + ")"; }
}
