package receptor.core.remote

object NarrowStatement {
    private const val PURPOSE = "narrow"

    fun build(phoneId: RelayPhoneId, seq: Long, narrowing: RemoteNarrowing): ByteArray =
        RelayStatement.build(PURPOSE, phoneId.value, seq.toString(), narrowing.kind.wireName, narrowing.toRefText())
}
