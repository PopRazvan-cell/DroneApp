package ro.agridrone.core.mission

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

object MissionHash {
    fun canonicalJson(element: JsonElement): String =
        buildString {
            appendCanonical(element)
        }

    fun sha256OfUnsigned(payload: JsonObject): String {
        val unsigned = JsonObject(payload.filterKeys { it != SHA_FIELD })
        val canonical = canonicalJson(unsigned)
        val digest =
            MessageDigest
                .getInstance("SHA-256")
                .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
    }

    fun computeForMissionJson(json: String): String? =
        runCatching {
            val root = Json.parseToJsonElement(json) as JsonObject
            sha256OfUnsigned(root)
        }.getOrNull()

    private fun StringBuilder.appendCanonical(element: JsonElement) {
        when (element) {
            is JsonObject -> appendObject(element)
            is JsonArray -> appendArray(element)
            is JsonNull -> append("null")
            is JsonPrimitive ->
                if (element.isString) {
                    appendJsonString(element.content)
                } else {
                    append(element.content)
                }
        }
    }

    private fun StringBuilder.appendObject(obj: JsonObject) {
        append('{')
        obj.keys.sorted().forEachIndexed { index, key ->
            if (index > 0) {
                append(',')
            }
            appendJsonString(key)
            append(':')
            appendCanonical(obj.getValue(key))
        }
        append('}')
    }

    private fun StringBuilder.appendArray(array: JsonArray) {
        append('[')
        array.forEachIndexed { index, value ->
            if (index > 0) {
                append(',')
            }
            appendCanonical(value)
        }
        append(']')
    }

    private fun StringBuilder.appendJsonString(value: String) {
        append('"')
        value.forEach { char ->
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else ->
                    if (char < ' ') {
                        append("\\u")
                        append(char.code.toString(HEX_RADIX).padStart(HEX_WIDTH, '0'))
                    } else {
                        append(char)
                    }
            }
        }
        append('"')
    }

    private const val SHA_FIELD = "sha256"
    private const val HEX_RADIX = 16
    private const val HEX_WIDTH = 4
}
