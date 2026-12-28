package app.receptor.module.pin

import receptor.core.modules.pin.PinLimits
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class PinCopyTest {
    private fun getText(name: String): String =
        checkNotNull(Regex("<string name=\"$name\">([^<]*)</string>").find(File("src/main/res/values/strings.xml").readText())).groupValues[1]

    @Test fun theLimitMessageNamesTheCapFromItsOneConstant() {
        assertEquals("You can save up to 128 PINs. Forget one to add another.", getText("pin_limit_reached").format(PinLimits.MAX_SAVED_PINS))
    }
}
