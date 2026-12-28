package app.receptor.broker

import app.receptor.broker.health.HealthAccess
import app.receptor.broker.health.HealthRecordTypes
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Exit
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HealthAccessTest {
    private val readSteps = HealthPermission.getReadPermission(StepsRecord::class)
    private val readSleep = HealthPermission.getReadPermission(SleepSessionRecord::class)
    private val readWeight = HealthPermission.getReadPermission(WeightRecord::class)
    private val writeWeight = HealthPermission.getWritePermission(WeightRecord::class)

    private fun rows(access: HealthAccess) = access.toTypeRows().associateBy { (it["type"] as JsonPrimitive).content }

    private fun JsonObject.flag(key: String) = (getValue(key) as JsonPrimitive).content.toBoolean()

    @Test fun readingNeedsTheTypeToBeChosenAndGranted() {
        val access = HealthAccess.of(chosen = setOf(readSteps), granted = setOf(readSteps, readSleep))
        access.requireRead("steps", StepsRecord::class)
        assertFailsWith<CommandFailure> { access.requireRead("sleep", SleepSessionRecord::class) }
    }

    @Test fun aReadGrantedInHealthConnectButNotChosenIsRefusedLikeAGrantThatIsMissing() {
        val notGranted = assertFailsWith<CommandFailure> {
            HealthAccess.of(chosen = emptySet(), granted = emptySet()).requireRead("sleep", SleepSessionRecord::class)
        }
        val notChosen = assertFailsWith<CommandFailure> {
            HealthAccess.of(chosen = emptySet(), granted = setOf(readSleep)).requireRead("sleep", SleepSessionRecord::class)
        }
        assertEquals(Reason.ABILITY_OFF, notChosen.refusal)
        assertEquals(Exit.DENIED, notChosen.code)
        assertEquals(notGranted.refusal, notChosen.refusal)
        assertEquals(notGranted.code, notChosen.code)
        assertEquals(notGranted.message, notChosen.message)
        assertEquals(notGranted.hint, notChosen.hint)
    }

    @Test fun aChosenReadThatHealthConnectNoLongerHoldsIsRefused() {
        assertFailsWith<CommandFailure> {
            HealthAccess.of(chosen = setOf(readSleep), granted = emptySet()).requireRead("sleep", SleepSessionRecord::class)
        }
    }

    @Test fun writingNeedsTheTypeToBeChosenAndGranted() {
        HealthAccess.of(chosen = setOf(writeWeight), granted = setOf(writeWeight)).requireWrite("weight", WeightRecord::class)
        assertFailsWith<CommandFailure> {
            HealthAccess.of(chosen = emptySet(), granted = setOf(writeWeight)).requireWrite("weight", WeightRecord::class)
        }
        assertFailsWith<CommandFailure> {
            HealthAccess.of(chosen = setOf(writeWeight), granted = emptySet()).requireWrite("weight", WeightRecord::class)
        }
    }

    @Test fun aWriteGrantedInHealthConnectButNotChosenIsRefusedLikeAGrantThatIsMissing() {
        val notGranted = assertFailsWith<CommandFailure> {
            HealthAccess.of(chosen = setOf(readWeight), granted = setOf(readWeight)).requireWrite("weight", WeightRecord::class)
        }
        val notChosen = assertFailsWith<CommandFailure> {
            HealthAccess.of(chosen = setOf(readWeight), granted = setOf(readWeight, writeWeight)).requireWrite("weight", WeightRecord::class)
        }
        assertEquals(Reason.ABILITY_OFF, notChosen.refusal)
        assertEquals(notGranted.code, notChosen.code)
        assertEquals(notGranted.message, notChosen.message)
        assertEquals(notGranted.hint, notChosen.hint)
    }

    @Test fun choosingOnlyTheReadOfATypeDoesNotAllowWritingIt() {
        val access = HealthAccess.of(chosen = setOf(readWeight), granted = setOf(readWeight, writeWeight))
        access.requireRead("weight", WeightRecord::class)
        assertFailsWith<CommandFailure> { access.requireWrite("weight", WeightRecord::class) }
    }

    @Test fun theTypesListingMarksOnlyChosenAndGrantedTypesReadableAndWritable() {
        val listed = rows(HealthAccess.of(chosen = setOf(readSteps, writeWeight), granted = setOf(readSteps, readSleep, readWeight, writeWeight)))
        assertTrue(listed.getValue("steps").flag("readable"))
        assertTrue(!listed.getValue("sleep").flag("readable"))
        assertTrue(!listed.getValue("weight").flag("readable"))
        assertTrue(listed.getValue("weight").flag("writable"))
    }

    @Test fun theTypesListingShowsAnUnchosenGrantExactlyAsAMissingGrant() {
        val grantedOnly = HealthAccess.of(chosen = emptySet(), granted = setOf(readSteps, readWeight, writeWeight)).toTypeRows()
        val nothingGranted = HealthAccess.of(chosen = emptySet(), granted = emptySet()).toTypeRows()
        assertEquals(nothingGranted, grantedOnly)
        assertTrue(grantedOnly.all { !it.flag("readable") })
        assertTrue(grantedOnly.filter { "writable" in it }.all { !it.flag("writable") })
    }

    @Test fun theTypesListingKeepsEveryTypeAndTheWritableKeyOnWritableTypesOnly() {
        val listed = HealthAccess.of(chosen = emptySet(), granted = emptySet()).toTypeRows()
        assertEquals(HealthRecordTypes.all.keys.toList(), listed.map { (it["type"] as JsonPrimitive).content })
        assertEquals(HealthRecordTypes.writable.keys, listed.filter { "writable" in it }.map { (it["type"] as JsonPrimitive).content }.toSet())
    }
}
