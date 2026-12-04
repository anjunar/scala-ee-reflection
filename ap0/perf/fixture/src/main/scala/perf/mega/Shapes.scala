package perf.mega

// Phase 6b (14.4 "Method invocation", megamorphic call sites; 18, the rest of phase 1): a trait and 64 classes that
// override its method, so that one call site sees 1, 2, 8 or 64 receiver classes: directly (an interface call), through
// the trait's method descriptor (one dispatcher, the interface call inside it), through each class's own method
// descriptor (64 dispatchers behind one descriptor call site), `Method.invoke` and `MethodHandle`. Written by a shell
// loop (docs/phase6/performance.md); every class differs only in its constant.

trait Shape:
  def area(scale: Int): Int

@perf.Marked(0)
final class S00(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 0

final class S01(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 1

final class S02(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 2

final class S03(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 3

@perf.Marked(1)
final class S04(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 4

final class S05(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 5

final class S06(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 6

final class S07(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 7

@perf.Marked(2)
final class S08(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 8

final class S09(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 9

final class S10(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 10

final class S11(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 11

@perf.Marked(3)
final class S12(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 12

final class S13(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 13

final class S14(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 14

final class S15(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 15

@perf.Marked(4)
final class S16(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 16

final class S17(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 17

final class S18(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 18

final class S19(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 19

@perf.Marked(5)
final class S20(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 20

final class S21(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 21

final class S22(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 22

final class S23(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 23

@perf.Marked(6)
final class S24(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 24

final class S25(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 25

final class S26(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 26

final class S27(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 27

@perf.Marked(7)
final class S28(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 28

final class S29(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 29

final class S30(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 30

final class S31(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 31

@perf.Marked(8)
final class S32(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 32

final class S33(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 33

final class S34(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 34

final class S35(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 35

@perf.Marked(9)
final class S36(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 36

final class S37(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 37

final class S38(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 38

final class S39(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 39

@perf.Marked(10)
final class S40(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 40

final class S41(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 41

final class S42(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 42

final class S43(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 43

@perf.Marked(11)
final class S44(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 44

final class S45(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 45

final class S46(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 46

final class S47(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 47

@perf.Marked(12)
final class S48(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 48

final class S49(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 49

final class S50(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 50

final class S51(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 51

@perf.Marked(13)
final class S52(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 52

final class S53(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 53

final class S54(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 54

final class S55(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 55

@perf.Marked(14)
final class S56(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 56

final class S57(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 57

final class S58(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 58

final class S59(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 59

@perf.Marked(15)
final class S60(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 60

final class S61(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 61

final class S62(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 62

final class S63(val side: Int) extends Shape:
  def area(scale: Int): Int = side * scale + 63

