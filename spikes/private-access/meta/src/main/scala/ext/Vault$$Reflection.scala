// Stand-in for the generator's output for the prototype's `Vault`: public members direct, private and protected
// members through the companion's accessor.
package ext

final class `Vault$$Reflection` extends _root_.spike.spi.ClassMetadata[_root_.ext.Vault]:

  override def spec: _root_.java.lang.String =
    "class ext.Vault\naccess derived$PrivateAccess\nconstructor 0 private (java.lang.String, java.lang.String)\nconstructor 1 private ()\nproperty owner public 0 -1 java.lang.String\nproperty summary public 1 -1 java.lang.String\nproperty secret private 2 2 java.lang.String\nproperty created private 3 -1 long\nproperty hint protected 4 -1 java.lang.String\nmethod reveal private 0 (int)\n"

  def privateLayout: _root_.java.lang.String =
    _root_.spike.pa.PrivateAccess.checkedLayout[_root_.ext.Vault](
      "c0 private <init>(scala.Predef.String, scala.Predef.String): ext.Vault; c1 private <init>(): ext.Vault; p0 private secret: scala.Predef.String rw; p1 private created: scala.Long r; p2 protected hint: scala.Predef.String r; m0 private reveal(scala.Int): scala.Predef.String"
    )

  override def verifyPrivateAccess(): _root_.scala.Unit =
    _root_.spike.pa.PrivateAccess.verify("ext.Vault", privateLayout, _root_.ext.Vault.derived$PrivateAccess)

  override def construct(index: _root_.scala.Int, args: _root_.scala.Array[_root_.scala.Any]): _root_.ext.Vault =
    (index: @_root_.scala.annotation.switch) match
      case 0 => _root_.ext.Vault.derived$PrivateAccess.construct(0, args)
      case 1 => _root_.ext.Vault.derived$PrivateAccess.construct(1, args)
      case _ => noSuchMember(index)

  override def get(index: _root_.scala.Int, target: _root_.ext.Vault): _root_.scala.Any =
    (index: @_root_.scala.annotation.switch) match
      case 0 => target.owner
      case 1 => target.summary
      case 2 => _root_.ext.Vault.derived$PrivateAccess.get(0, target)
      case 3 => _root_.ext.Vault.derived$PrivateAccess.get(1, target)
      case 4 => _root_.ext.Vault.derived$PrivateAccess.get(2, target)
      case _ => noSuchMember(index)

  override def set(index: _root_.scala.Int, target: _root_.ext.Vault, value: _root_.scala.Any): _root_.scala.Unit =
    (index: @_root_.scala.annotation.switch) match
      case 2 => _root_.ext.Vault.derived$PrivateAccess.set(0, target, value)
      case _ => noSuchMember(index)

  override def invoke(index: _root_.scala.Int, target: _root_.ext.Vault, args: _root_.scala.Array[_root_.scala.Any]): _root_.scala.Any =
    (index: @_root_.scala.annotation.switch) match
      case 0 => _root_.ext.Vault.derived$PrivateAccess.invoke(0, target, args)
      case _ => noSuchMember(index)
