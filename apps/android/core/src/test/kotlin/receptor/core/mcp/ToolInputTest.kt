package receptor.core.mcp

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToolInputTest {
    private val inputFailures = mutableListOf<String>()
    private fun parseView(args: JsonObject) = ViewInput.parse(args, inputFailures::add)
    private fun args(text: String) = ReceptorJson.parseToJsonElement(text).jsonObject

    @Test fun execPreservesNumericCoercionDefaultAndClamping() {
        for ((raw, seconds) in listOf(
            "null" to 120, "{}" to 120, "[]" to 120, "false" to 120,
            "\"bad\"" to 120, "\"NaN\"" to 1, "\"Infinity\"" to 3600,
            "-9" to 1, "0" to 1, "1.9" to 1, "\"2e1\"" to 20, "99999" to 3600,
        )) {
            val input = ExecInput.parse(args("""{"cmd":"  echo ok  ","timeout_s":$raw,"cwd":42}"""))
            assertEquals("  echo ok  ", input.cmd)
            assertEquals(seconds, input.timeoutSeconds, raw)
            assertNull(input.cwd)
            assertFalse(input.isBackground)
        }
        assertTrue(ExecInput.parse(args("""{"cmd":"x","background":"true"}""")).isBackground)
    }

    @Test fun execRequiredCommandErrorStaysExact() {
        for (body in listOf("{}", """{"cmd":null}""", """{"cmd":"  "}""", """{"cmd":1}""")) {
            assertEquals("cmd is required", assertFailsWith<ToolInputException> { ExecInput.parse(args(body)) }.message)
        }
    }

    @Test fun viewDefaultsWrongShapesAndClampsPixels() {
        for ((raw, pixels) in listOf("null" to 1568, "{}" to 1568, "0" to 64, "99999" to 4096, "\"NaN\"" to 64, "\"100.9\"" to 100)) {
            val input = parseView(args("""{"path":" file ","max_px":$raw,"lines":[],"crop":false}"""))
            assertEquals(" file ", input.path)
            assertEquals(pixels, input.maxPx)
            assertNull(input.crop.getOrThrow())
            assertEquals(ViewInput.LineRange(1, 200), input.lines.getOrThrow())
        }
        assertEquals("path is required", assertFailsWith<ToolInputException> { parseView(JsonObject(emptyMap())) }.message)
    }

    @Test fun viewKeepsFailuresAsTypedResultsUntilTheirOriginalStage() {
        val input = parseView(args("""{"path":"missing","crop":"1,x,3,4","lines":"2-1"}"""))
        assertEquals(listOf("Invalid view crop", "Invalid view lines"), inputFailures)
        assertEquals("missing", input.path)
        assertEquals("crop is x,y,w,h in pixels", assertFailsWith<ToolInputException> { input.crop.getOrThrow() }.message)
        assertEquals("lines: the end comes before the start", assertFailsWith<ToolInputException> { input.lines.getOrThrow() }.message)
    }

    @Test fun cropPreservesSignedValuesAndLineRangePreservesOpenEndAndZero() {
        val input = parseView(args("""{"path":"x","crop":" -1, 2, 0,4 ","lines":" 0-2 "}"""))
        assertEquals(listOf(-1, 2, 0, 4), input.crop.getOrThrow()!!.toIntArray().toList())
        assertEquals(ViewInput.LineRange(1, 2), input.lines.getOrThrow())
        val open = parseView(args("""{"path":"x","lines":"10-"}"""))
        assertEquals(ViewInput.LineRange(10, 209), open.lines.getOrThrow())
    }

    @Test fun oversizedLineNumbersKeepTheirNumberFormatException() {
        val input = parseView(buildJsonObject { put("path", "x"); put("lines", "99999999999999999999") })
        assertEquals("For input string: \"99999999999999999999\"", assertFailsWith<NumberFormatException> { input.lines.getOrThrow() }.message)
    }
}
