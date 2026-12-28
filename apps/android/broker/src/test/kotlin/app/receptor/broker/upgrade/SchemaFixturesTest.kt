package app.receptor.broker.upgrade

import app.receptor.broker.storage.BrokerSchema
import app.receptor.broker.BrokerSchemaHashes
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.storage.SchemaFixture
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SchemaFixturesTest {
    private val upgradableVersions = BrokerSchema.OLDEST_UPGRADABLE_VERSION..BrokerSchema.VERSION

    private fun readFixture(version: Int): SchemaFixture {
        val resource = requireNotNull(javaClass.getResource("/${SchemaFixture.FOLDER}/${SchemaFixture.toFileName(version)}")) {
            "Schema $version has no fixture. Add ${SchemaFixture.FOLDER}/${SchemaFixture.toFileName(version)} built from its own CREATE statements."
        }
        return SchemaFixture.parse(resource.readText())
    }

    @Test fun everyUpgradableVersionHasAFixtureAndNoOtherVersionDoes() {
        val folder = File(requireNotNull(javaClass.getResource("/${SchemaFixture.FOLDER}")).toURI())
        assertEquals(upgradableVersions.map(SchemaFixture::toFileName).toSet(), folder.list().orEmpty().toSet())
    }

    @Test fun eachFixtureIsBuiltFromTheSchemaPinnedForItsVersion() {
        for (version in upgradableVersions) {
            val fixture = readFixture(version)
            assertEquals(version, fixture.version)
            assertEquals(BrokerSchemaHashes.BY_VERSION[version], BrokerSchemaHashes.hashOf(fixture.schema), "Schema of fixture $version")
        }
    }

    @Test fun theNewestFixtureUsesTheCurrentSchema() {
        assertEquals(BrokerSchema.STATEMENTS, readFixture(BrokerSchema.VERSION).schema)
    }

    @Test fun everyFixtureHoldsRowsInEveryTableAndAnAuditLogThatVerifies() {
        for (version in upgradableVersions) {
            val fixture = readFixture(version)
            val tables = fixture.schema.mapNotNull { Regex("^CREATE TABLE (\\w+)\\(").find(it)?.groupValues?.get(1) }
            tables.forEach { assertTrue(fixture.listRows(it).isNotEmpty(), "Fixture $version has no rows in $it") }
            val store = MemoryAuditStore().apply { entries += fixture.listAuditEntries() }
            assertEquals(AuditLog.Verification(true, store.entries.size.toLong(), null), AuditLog(store) { 0 }.verify(), "Audit chain of fixture $version")
        }
    }
}
