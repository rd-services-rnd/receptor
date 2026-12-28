package receptor.core.protocol

import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.cli.Reason
import kotlin.test.Test
import kotlin.test.assertEquals

class ProtocolRefusalsTest {
    @Test fun theRefusalReasonsAreExactlyTheKeysAndExitCodeNamesInTheProtocolFile() {
        val exitNameByNumber = ProtocolFiles.getObject("exit-codes.json").entries.associate { (name, number) -> number.jsonPrimitive.int to name }
        val pinned = ProtocolFiles.getObject("refusals.json").mapValues { (_, refusal) -> refusal.jsonObject.getValue("exit").jsonPrimitive.content }
        val kept = Reason.entries.associate { reason ->
            reason.key to checkNotNull(exitNameByNumber[reason.exit]) { "Exit ${reason.exit} of ${reason.key} is not in exit-codes.json" }
        }
        assertEquals(pinned, kept)
    }
}
