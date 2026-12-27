package net.alummahnow.core.bridge.internal

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import net.alummahnow.core.bridge.AunLog

/**
 * A list from the server whose unreadable rows are left out and logged, so one row with a surprise in it never takes
 * the others with it. When there are several rows and none can be read, the list itself is not what this app expects:
 * that is an error, because an empty screen would hide it.
 */
internal class ServerRowsSerializer<T>(private val row: KSerializer<T>) : KSerializer<List<T>> {
    private val list = ListSerializer(row)
    override val descriptor: SerialDescriptor = list.descriptor

    override fun deserialize(decoder: Decoder): List<T> {
        val json = decoder as JsonDecoder
        val elements = json.decodeJsonElement() as? JsonArray ?: throw SerializationException("not a list")
        var failure: IllegalArgumentException? = null
        val rows = elements.mapNotNull { element ->
            try {
                json.json.decodeFromJsonElement(row, element)
            } catch (e: IllegalArgumentException) {
                AunLog.w("api", "a row could not be read", "row" to row.descriptor.serialName)
                failure = failure ?: e
                null
            }
        }
        if (rows.isEmpty() && elements.size > 1) failure?.let { throw it }
        return rows
    }

    override fun serialize(encoder: Encoder, value: List<T>) = list.serialize(encoder, value)
}
