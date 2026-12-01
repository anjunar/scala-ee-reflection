// Benchmark variant of `OrderRecord$$Reflection` (question 4): the same dispatch, but the accessor is read once, when
// the runtime instantiates the generated class (on first use of the descriptor), and kept in a field. That initialises
// the companion object at that point; the first variant initialises it on the first private call instead and reads the
// companion's lazy given on every call.
package ext

final class `OrderRecordCached$$Reflection` extends _root_.spike.spi.ClassMetadata[_root_.ext.OrderRecord]:

  private val access: _root_.spike.pa.PrivateAccess[_root_.ext.OrderRecord] = _root_.ext.OrderRecord.derived$PrivateAccess

  override def spec: _root_.java.lang.String = new _root_.ext.`OrderRecord$$Reflection`().spec

  override def verifyPrivateAccess(): _root_.scala.Unit = new _root_.ext.`OrderRecord$$Reflection`().verifyPrivateAccess()

  override def construct(index: _root_.scala.Int, args: _root_.scala.Array[_root_.scala.Any]): _root_.ext.OrderRecord =
    (index: @_root_.scala.annotation.switch) match
      case 0 => access.construct(0, args)
      case _ => noSuchMember(index)

  override def get(index: _root_.scala.Int, target: _root_.ext.OrderRecord): _root_.scala.Any =
    (index: @_root_.scala.annotation.switch) match
      case 0 => target.total
      case 1 => access.get(0, target)
      case 2 => access.get(1, target)
      case 3 => access.get(2, target)
      case 4 => access.get(3, target)
      case 5 => access.get(4, target)
      case _ => noSuchMember(index)

  override def set(index: _root_.scala.Int, target: _root_.ext.OrderRecord, value: _root_.scala.Any): _root_.scala.Unit =
    (index: @_root_.scala.annotation.switch) match
      case 1 => access.set(0, target, value)
      case 2 => access.set(1, target, value)
      case 3 => access.set(2, target, value)
      case 4 => access.set(3, target, value)
      case _ => noSuchMember(index)
