package app.receptor.broker

import app.receptor.broker.storage.BrokerSchema
import kotlin.test.Test
import kotlin.test.assertEquals

class BrokerSchemaTest {
    private val versionsThatChangedOnlyStoredValues = setOf(25, 26, 27)

    @Test fun theSchemaMatchesTheHashPinnedForItsVersion() {
        assertEquals(
            BrokerSchemaHashes.BY_VERSION[BrokerSchema.VERSION],
            BrokerSchemaHashes.hashOf(BrokerSchema.STATEMENTS),
            "The broker schema changed. Add a step to BrokerUpgrade, a fixture for its version, and pin the new hash under that version.",
        )
    }

    @Test fun theVersionIsTheNewestPinnedVersion() {
        assertEquals(BrokerSchemaHashes.BY_VERSION.keys.max(), BrokerSchema.VERSION)
    }

    @Test fun everyPinnedVersionHasItsOwnSchemaUnlessItChangedOnlyStoredValues() {
        val tableVersions = BrokerSchemaHashes.BY_VERSION.filterKeys { it !in versionsThatChangedOnlyStoredValues }
        assertEquals(tableVersions.size, tableVersions.values.toSet().size)
    }
}
