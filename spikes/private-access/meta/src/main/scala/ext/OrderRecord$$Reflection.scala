// Stand-in for what the generator would write in the second pass (ABI 2 shape, docs/phase1/abi2.md), written by hand
// for the spike. Public members are dispatched directly, as today. Private members get ordinary dispatch indices in
// the specification; their cases delegate to the accessor that `derives PrivateAccess` expanded in the companion,
// reached through the given's name, which the generator reads from TASTy (spike: `inspect`).
package ext

final class `OrderRecord$$Reflection` extends _root_.spike.spi.ClassMetadata[_root_.ext.OrderRecord]:

  override def spec: _root_.java.lang.String =
    "class ext.OrderRecord\naccess derived$PrivateAccess\nconstructor 0 private ()\nproperty total public 0 -1 double\nproperty id private 1 1 long\nproperty customer private 2 2 java.lang.String\nproperty amount private 3 3 double\nproperty paid private 4 4 boolean\nproperty version private 5 -1 int\n"

  /** The layout the generator computed from TASTy; checked against the class at compile time of this file. */
  def privateLayout: _root_.java.lang.String =
    _root_.spike.pa.PrivateAccess.checkedLayout[_root_.ext.OrderRecord](
      "c0 private <init>(): ext.OrderRecord; p0 private id: scala.Long rw; p1 private customer: scala.Predef.String rw; p2 private amount: scala.Double rw; p3 private paid: scala.Boolean rw; p4 private version: scala.Int r"
    )

  override def verifyPrivateAccess(): _root_.scala.Unit =
    _root_.spike.pa.PrivateAccess.verify("ext.OrderRecord", privateLayout, _root_.ext.OrderRecord.derived$PrivateAccess)

  override def construct(index: _root_.scala.Int, args: _root_.scala.Array[_root_.scala.Any]): _root_.ext.OrderRecord =
    (index: @_root_.scala.annotation.switch) match
      case 0 => _root_.ext.OrderRecord.derived$PrivateAccess.construct(0, args)
      case _ => noSuchMember(index)

  override def get(index: _root_.scala.Int, target: _root_.ext.OrderRecord): _root_.scala.Any =
    (index: @_root_.scala.annotation.switch) match
      case 0 => target.total
      case 1 => _root_.ext.OrderRecord.derived$PrivateAccess.get(0, target)
      case 2 => _root_.ext.OrderRecord.derived$PrivateAccess.get(1, target)
      case 3 => _root_.ext.OrderRecord.derived$PrivateAccess.get(2, target)
      case 4 => _root_.ext.OrderRecord.derived$PrivateAccess.get(3, target)
      case 5 => _root_.ext.OrderRecord.derived$PrivateAccess.get(4, target)
      case _ => noSuchMember(index)

  override def set(index: _root_.scala.Int, target: _root_.ext.OrderRecord, value: _root_.scala.Any): _root_.scala.Unit =
    (index: @_root_.scala.annotation.switch) match
      case 1 => _root_.ext.OrderRecord.derived$PrivateAccess.set(0, target, value)
      case 2 => _root_.ext.OrderRecord.derived$PrivateAccess.set(1, target, value)
      case 3 => _root_.ext.OrderRecord.derived$PrivateAccess.set(2, target, value)
      case 4 => _root_.ext.OrderRecord.derived$PrivateAccess.set(3, target, value)
      case _ => noSuchMember(index)
