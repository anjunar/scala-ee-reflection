// Stand-in for the generator's output: a class without private members, dispatched as today (scenario (a)).
package ext

final class `Order$$Reflection` extends _root_.spike.spi.ClassMetadata[_root_.ext.Order]:

  override def spec: _root_.java.lang.String =
    "class ext.Order\nconstructor 0 public (long, java.lang.String, double, boolean)\nproperty id public 0 -1 long\nproperty customer public 1 -1 java.lang.String\nproperty amount public 2 -1 double\nproperty paid public 3 -1 boolean\n"

  override def construct(index: _root_.scala.Int, args: _root_.scala.Array[_root_.scala.Any]): _root_.ext.Order =
    (index: @_root_.scala.annotation.switch) match
      case 0 => new _root_.ext.Order(args(0).asInstanceOf[_root_.scala.Long], args(1).asInstanceOf[_root_.java.lang.String], args(2).asInstanceOf[_root_.scala.Double], args(3).asInstanceOf[_root_.scala.Boolean])
      case _ => noSuchMember(index)

  override def get(index: _root_.scala.Int, target: _root_.ext.Order): _root_.scala.Any =
    (index: @_root_.scala.annotation.switch) match
      case 0 => target.id
      case 1 => target.customer
      case 2 => target.amount
      case 3 => target.paid
      case _ => noSuchMember(index)
