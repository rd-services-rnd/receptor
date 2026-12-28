package app.receptor.broker

import app.receptor.broker.health.HealthRecordTypes
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class HealthRecordTypesTest {
    @Test fun `every record type has an owner noun that is not its key`() {
        HealthRecordTypes.all.keys.forEach { key ->
            val noun = HealthRecordTypes.toNoun(key)
            assertFalse('_' in noun, key)
            assertFalse(noun.isBlank(), key)
        }
    }

    @Test fun `record types read the way people say them`() {
        assertEquals("VO₂ max", HealthRecordTypes.toNoun("vo2_max"))
        assertEquals("active calories", HealthRecordTypes.toNoun("active_calories"))
        assertEquals("floors climbed", HealthRecordTypes.toNoun("floors"))
        assertEquals("body fat", HealthRecordTypes.toNoun("body_fat"))
    }

    @Test fun `a permission reads as the same noun as its record type`() {
        assertEquals("VO₂ max", HealthRecordTypes.findNounByPermission(HealthPermission.getReadPermission(Vo2MaxRecord::class)))
        assertEquals("active calories", HealthRecordTypes.findNounByPermission(HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)))
        assertEquals("body fat", HealthRecordTypes.findNounByPermission(HealthPermission.getWritePermission(BodyFatRecord::class)))
    }

    @Test fun `the chooser requests record access and history only`() {
        val reads = HealthRecordTypes.all.values.map { HealthPermission.getReadPermission(it) }
        val writes = HealthRecordTypes.writable.values.map { HealthPermission.getWritePermission(it) }
        val expected = reads.toSet() + writes + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
        assertEquals(expected, HealthRecordTypes.requestedPermissions())
    }

    @Test fun `background and history permissions are not record types`() {
        assertNull(HealthRecordTypes.findNounByPermission(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND))
        assertNull(HealthRecordTypes.findNounByPermission(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY))
    }
}
