package app.receptor.broker

import app.receptor.broker.health.HealthStore
import app.receptor.broker.notify.Notices
import app.receptor.broker.storage.Prefs
import receptor.core.storage.StoredShape
import kotlin.test.Test
import kotlin.test.assertEquals

class BrokerStoredShapesTest {
    private val shapes = listOf(
        StoredShape(Notices.Notice.serializer(), setOf("key", "kind", "at")),
        StoredShape(Prefs.AppRule.serializer(), setOf("allowed", "decidedAt")),
        StoredShape(HealthStore.Item.serializer(), setOf("type", "id", "connectionId")),
    )

    @Test fun brokerStoredClassesRequireOnlyTheFieldsTheyHadWhenTheirRowsWereWritten() {
        for (shape in shapes) assertEquals(shape.requiredFields, shape.listRequiredFields(), "${shape.serializer.descriptor.serialName}: ${StoredShape.NEW_FIELD_RULE}")
    }
}
