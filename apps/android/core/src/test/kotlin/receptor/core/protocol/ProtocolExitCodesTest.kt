package receptor.core.protocol

import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Exit
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals

class ProtocolExitCodesTest {
    private fun listExitConstants(): Map<String, Int> = Exit::class.java.declaredFields
        .filter { Modifier.isPublic(it.modifiers) && Modifier.isStatic(it.modifiers) && it.type == Int::class.javaPrimitiveType }
        .associate { it.name to it.getInt(null) }

    @Test fun theExitConstantsAreExactlyTheNamesAndNumbersInTheProtocolFile() {
        val pinned = ProtocolFiles.getObject("exit-codes.json").mapValues { (_, number) -> number.jsonPrimitive.int }
        assertEquals(pinned, listExitConstants())
    }
}
