package app.receptor.broker.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.response.ReadRecordsResponse
import androidx.health.connect.client.units.Mass
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FindOwnRecordTest {
    private val pages = mapOf(null to (listOf("one", "two") to "next"), "next" to (listOf("three") to null))
    private val tokensRead = mutableListOf<String?>()
    private val client = Proxy.newProxyInstance(HealthConnectClient::class.java.classLoader, arrayOf(HealthConnectClient::class.java)) { _, method, args ->
        check(method.name == "readRecords") { "Unexpected Health Connect call: ${method.name}" }
        val token = readPageToken(args[0] as ReadRecordsRequest<*>)
        tokensRead += token
        val (ids, next) = pages.getValue(token)
        buildResponse(ids.map(::buildWeight), next)
    } as HealthConnectClient

    @Test fun `a record past the first page is found`() = runBlocking {
        assertEquals("three", find("three")?.metadata?.clientRecordId)
        assertEquals(listOf(null, "next"), tokensRead)
    }

    @Test fun `reading stops at the page that holds the record`() = runBlocking {
        assertEquals("one", find("one")?.metadata?.clientRecordId)
        assertEquals(listOf<String?>(null), tokensRead)
    }

    @Test fun `a record on no page is missing`() = runBlocking {
        assertNull(find("four"))
        assertEquals(listOf(null, "next"), tokensRead)
    }

    private suspend fun find(id: String): Record? = findOwnRecord(client, WeightRecord::class, "app.receptor.broker", id)

    private fun buildWeight(id: String) =
        WeightRecord(time = Instant.EPOCH, zoneOffset = null, weight = Mass.kilograms(80.0), metadata = Metadata.manualEntry(clientRecordId = id))

    private fun readPageToken(request: ReadRecordsRequest<*>): String? =
        ReadRecordsRequest::class.java.methods.single { it.name.startsWith("getPageToken") }.invoke(request) as String?

    private fun buildResponse(records: List<Record>, pageToken: String?): Any =
        ReadRecordsResponse::class.java.declaredConstructors.single { it.parameterCount == 2 }.apply { isAccessible = true }.newInstance(records, pageToken)
}
