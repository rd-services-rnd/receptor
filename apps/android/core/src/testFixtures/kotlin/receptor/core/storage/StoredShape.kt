package receptor.core.storage

import kotlinx.serialization.KSerializer

class StoredShape(val serializer: KSerializer<*>, val requiredFields: Set<String>) {
    fun listRequiredFields(): Set<String> = serializer.descriptor.let { shape ->
        (0 until shape.elementsCount)
            .filterNot { shape.isElementOptional(it) || shape.getElementDescriptor(it).isNullable }
            .map(shape::getElementName)
            .toSet()
    }

    companion object {
        const val NEW_FIELD_RULE = "A field added to a stored class needs a default, or an upgrade step that rewrites the stored rows."
    }
}
