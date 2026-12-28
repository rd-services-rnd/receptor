package app.receptor.module.pin

import receptor.core.screen.SavedPin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PinSavingTest {
    private val prompts = mutableListOf<() -> Unit>()
    private val saves = mutableListOf<Pair<PinChoice, String?>>()
    private var isAsking = false
    private var canWrite = true
    private var savedCount = 0

    private inner class Visit(hasSavedPin: Boolean = false) {
        val first = FakeDigits()
        val second = FakeDigits()
        var choice = PinChoice("Pay", ask = true)
        val saving = PinSaving(
            form = PinForm(hasSavedPin, first, second),
            readChoice = { choice },
            isAsking = { isAsking },
            askFingerprint = {
                prompts += it
                isAsking = true
            },
            write = ::write,
            onSaved = { savedCount++ },
        )

        fun type(pin: String, again: String = pin) {
            first.text = pin
            second.text = again
        }
    }

    private fun write(choice: PinChoice, pin: SavedPin?): Boolean {
        if (canWrite) saves += choice to pin?.revealDigitsToSealOrType()
        return canWrite
    }

    private fun succeed(index: Int) {
        isAsking = false
        prompts[index]()
    }

    @Test fun `the right finger saves once and clears both fields`() {
        val visit = Visit()
        visit.choice = PinChoice(" Pay ", ask = false)
        visit.type("5001")
        visit.saving.save()
        assertEquals(emptyList(), saves)
        succeed(0)
        succeed(0)
        assertEquals(listOf<Pair<PinChoice, String?>>(PinChoice("Pay", ask = false) to "5001"), saves)
        assertEquals("", visit.first.text + visit.second.text)
        assertEquals(1, savedCount)
    }

    @Test fun `pressing Done twice asks once and saves once`() {
        val visit = Visit()
        visit.type("5001")
        visit.saving.save()
        visit.saving.save()
        assertEquals(1, prompts.size)
        succeed(0)
        assertEquals(1, saves.size)
    }

    @Test fun `an answer after the page stopped and started again saves nothing`() {
        val visit = Visit(hasSavedPin = true)
        visit.type("5001")
        visit.saving.save()
        visit.saving.end()
        assertEquals("", visit.first.text + visit.second.text)
        visit.type("5002")
        succeed(0)
        assertEquals(emptyList(), saves)
    }

    @Test fun `an answer for the page before a rotation or a new target saves nothing`() {
        val before = Visit(hasSavedPin = true)
        before.type("5001")
        before.saving.save()
        before.saving.end()
        isAsking = false
        val after = Visit()
        after.type("5002")
        after.saving.save()
        succeed(0)
        assertEquals(emptyList(), saves)
        succeed(1)
        assertEquals(listOf("5002"), saves.map { it.second })
    }

    @Test fun `trying again after cancelling saves what the fields hold then`() {
        val visit = Visit()
        visit.type("5001")
        visit.saving.save()
        isAsking = false
        assertEquals("5001", visit.first.text)
        visit.type("5002")
        visit.saving.save()
        succeed(0)
        assertEquals(emptyList(), saves)
        succeed(1)
        assertEquals(listOf("5002"), saves.map { it.second })
    }

    @Test fun `the fields are checked again after the finger`() {
        val visit = Visit()
        visit.type("5001")
        visit.saving.save()
        visit.type("5001", again = "5002")
        succeed(0)
        assertEquals(emptyList(), saves)
        assertEquals(PinProblem.MISMATCH, visit.saving.problem)
    }

    @Test fun `a failed save keeps what was typed and can be tried again`() {
        val visit = Visit()
        visit.type("5001")
        canWrite = false
        visit.saving.save()
        succeed(0)
        assertEquals(PinProblem.NOT_SAVED, visit.saving.problem)
        assertEquals("5001", visit.first.text)
        assertEquals(0, savedCount)

        canWrite = true
        visit.saving.save()
        succeed(1)
        assertEquals(listOf("5001"), saves.map { it.second })
        assertNull(visit.saving.problem)
    }

    @Test fun `two empty fields save the choice and keep the PIN`() {
        val visit = Visit(hasSavedPin = true)
        visit.saving.save()
        succeed(0)
        assertEquals(listOf<Pair<PinChoice, String?>>(PinChoice("Pay", ask = true) to null), saves)
    }

    @Test fun `a wrong form never asks for the finger`() {
        val visit = Visit()
        visit.type("5001", again = "")
        visit.saving.save()
        assertEquals(0, prompts.size)
        assertEquals(PinProblem.MISMATCH, visit.saving.problem)
        visit.saving.onEdited()
        assertNull(visit.saving.problem)
    }

    @Test fun `losing focus while the prompt is open shows no error`() {
        val visit = Visit()
        visit.type("5001")
        visit.saving.save()
        visit.type("50", again = "5")
        visit.saving.onFirstLeft()
        visit.saving.onSecondLeft()
        assertNull(visit.saving.problem)
    }
}
