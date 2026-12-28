package app.receptor.broker

import app.receptor.broker.apps.AppGate
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals

class AppGateTest {
    @Test fun `the gate keeps no call between admissions, so concurrent agents can't swap the acting agent`() {
        val mutable = AppGate::class.java.declaredFields.filterNot { Modifier.isFinal(it.modifiers) }.map { it.name }
        assertEquals(emptyList(), mutable)
    }
}
