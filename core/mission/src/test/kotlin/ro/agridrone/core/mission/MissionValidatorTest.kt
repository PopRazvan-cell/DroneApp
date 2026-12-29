package ro.agridrone.core.mission

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MissionValidatorTest {
    private val fixture: String by lazy {
        checkNotNull(javaClass.classLoader.getResource("mission_v1.json")).readText()
    }

    @Test
    fun validMissionFromDroneApiIsAcceptedAndHashMatches() {
        val result = MissionValidator.validate(fixture)

        assertTrue(result is MissionValidationResult.Valid)
        val mission = (result as MissionValidationResult.Valid).mission
        assertEquals(1, mission.formatVersion)
        assertEquals("11111111-1111-1111-1111-111111111111", mission.missionId)
        assertEquals("Parcela Test", mission.name)
        assertEquals(30, mission.photoPoints.size)
        assertEquals(5, mission.legs.size)
        assertEquals(1, mission.estimates.batteries)
        assertEquals(30, mission.estimates.photos)
        assertEquals(
            "99a90ed134f175e59117b814b7f7421c8af637c51756eb0a451dca96c84dd9a4",
            MissionHash.computeForMissionJson(fixture),
        )
    }

    @Test
    fun formatVersion2IsRejectedWithClearUpdateMessage() {
        val root = Json.parseToJsonElement(fixture).jsonObject
        val modified = JsonObject(root + ("format_version" to JsonPrimitive(2)))

        val result = MissionValidator.validate(modified.toString())

        assertInvalid(result, MissionValidationError.UNSUPPORTED_FORMAT_VERSION)
        assertTrue((result as MissionValidationResult.Invalid).message.contains("Actualizează aplicația"))
    }

    @Test
    fun modifiedPointWithWrongHashIsRejected() {
        val root = Json.parseToJsonElement(fixture).jsonObject
        val points = root.getValue("photo_points").jsonArray.toMutableList()
        val firstPoint = points.first().jsonObject
        val movedLon = firstPoint.getValue("lon").jsonPrimitive.double + 0.001
        points[0] =
            JsonObject(
                firstPoint +
                    mapOf(
                        "lon" to JsonPrimitive(movedLon),
                    ),
            )
        val modified = JsonObject(root + ("photo_points" to JsonArray(points)))

        val result = MissionValidator.validate(modified.toString())

        assertInvalid(result, MissionValidationError.HASH_MISMATCH)
    }

    @Test
    fun photoPointOutsideGeofenceIsRejectedEvenWithValidHash() {
        val root = Json.parseToJsonElement(fixture).jsonObject
        val points = root.getValue("photo_points").jsonArray.toMutableList()
        val firstPoint = points.first().jsonObject
        points[0] =
            JsonObject(
                firstPoint +
                    mapOf(
                        "lon" to JsonPrimitive(0.0),
                        "lat" to JsonPrimitive(0.0),
                    ),
            )
        val unsigned = JsonObject(root + ("photo_points" to JsonArray(points)))
        val hash = MissionHash.sha256OfUnsigned(unsigned)
        val signed = JsonObject(unsigned + ("sha256" to JsonPrimitive(hash)))

        val result = MissionValidator.validate(signed.toString())

        assertInvalid(result, MissionValidationError.GEOFENCE_VIOLATION)
        assertTrue((result as MissionValidationResult.Invalid).message.contains("în afara geofence"))
    }

    private fun assertInvalid(
        result: MissionValidationResult,
        expected: MissionValidationError,
    ) {
        assertTrue(result is MissionValidationResult.Invalid)
        assertEquals(expected, (result as MissionValidationResult.Invalid).error)
    }
}
