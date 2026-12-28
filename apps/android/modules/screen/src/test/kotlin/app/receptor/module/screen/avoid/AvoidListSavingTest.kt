package app.receptor.module.screen.avoid

import app.receptor.module.screen.avoid.AvoidListSaving.State
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals

class AvoidListSavingTest {
    private var isAsking = false
    private var approve: (() -> Unit)? = null
    private var canWrite = true
    private var savedCount = 0
    private val writes = mutableListOf<Set<String>>()
    private val saving = AvoidListSaving(
        CoroutineScope(Dispatchers.Unconfined),
        isAsking = { isAsking },
        askFingerprint = { approve = it },
        write = { writes.add(it); canWrite },
        onSaved = { savedCount++ },
    )

    @Test fun `nothing is written before the fingerprint`() {
        saving.save(setOf("a.bank"))
        assertEquals(emptyList(), writes)
        assertEquals(0, savedCount)
    }

    @Test fun `the list written is the one the owner confirmed`() {
        val chosen = mutableSetOf("a.bank")
        saving.save(chosen)
        chosen.add("a.mail")
        approve?.invoke()
        assertEquals(listOf(setOf("a.bank")), writes)
        assertEquals(1, savedCount)
    }

    @Test fun `a failed save reports it and the owner can try again`() {
        canWrite = false
        saving.save(emptySet())
        approve?.invoke()
        assertEquals(State.FAILED, saving.state)
        assertEquals(0, savedCount)
        canWrite = true
        saving.save(emptySet())
        assertEquals(State.IDLE, saving.state)
        approve?.invoke()
        assertEquals(1, savedCount)
    }

    @Test fun `a second tap while the prompt is open asks nothing`() {
        isAsking = true
        saving.save(emptySet())
        assertEquals(null, approve)
    }
}
