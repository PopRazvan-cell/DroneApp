@file:Suppress("MagicNumber")

package ro.agridrone.core.mission.safety

import ro.agridrone.core.mission.GeoPoint
import ro.agridrone.core.mission.GeoPolygon
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

object GeofenceMath {
    data class Status(
        val inside: Boolean,
        val distanceToBoundaryM: Double,
    )

    fun status(
        latitude: Double,
        longitude: Double,
        polygon: GeoPolygon,
    ): Status {
        val rings = polygon.rings
        require(rings.isNotEmpty()) { "Geofence-ul nu are inele." }
        val metersPerDegreeLon =
            METERS_PER_DEGREE_LAT * max(cos(Math.toRadians(latitude)), MIN_COS_LAT)

        fun toLocal(point: GeoPoint): LocalPoint =
            LocalPoint(
                east = (point.lon - longitude) * metersPerDegreeLon,
                north = (point.lat - latitude) * METERS_PER_DEGREE_LAT,
            )

        val localRings = rings.map { ring -> ring.map(::toLocal) }
        val outer = localRings.first()
        var inside = pointInRing(0.0, 0.0, outer)
        if (!inside && distanceToRing(0.0, 0.0, outer) <= BOUNDARY_EPSILON_M) {
            inside = true
        }
        for (holeIndex in 1 until localRings.size) {
            val hole = localRings[holeIndex]
            val inHole = pointInRing(0.0, 0.0, hole)
            val onHoleBoundary = distanceToRing(0.0, 0.0, hole) <= BOUNDARY_EPSILON_M
            if (inHole && !onHoleBoundary) {
                inside = false
            }
        }
        val distance = localRings.minOf { ring -> distanceToRing(0.0, 0.0, ring) }
        return Status(inside = inside, distanceToBoundaryM = distance)
    }

    fun horizontalDistanceMeters(
        latitude1: Double,
        longitude1: Double,
        latitude2: Double,
        longitude2: Double,
    ): Double {
        val meanLat = Math.toRadians((latitude1 + latitude2) / 2.0)
        val north = (latitude1 - latitude2) * METERS_PER_DEGREE_LAT
        val east =
            (longitude1 - longitude2) *
                METERS_PER_DEGREE_LAT *
                max(cos(meanLat), MIN_COS_LAT)
        return hypot(north, east)
    }

    private fun pointInRing(
        x: Double,
        y: Double,
        ring: List<LocalPoint>,
    ): Boolean {
        var inside = false
        var previous = ring.last()
        for (current in ring) {
            if (onSegment(0.0, 0.0, previous, current)) {
                return true
            }
            val crosses = (current.north > y) != (previous.north > y)
            if (crosses) {
                val intersectionX =
                    (previous.east - current.east) * (y - current.north) /
                        (previous.north - current.north) + current.east
                if (x < intersectionX) {
                    inside = !inside
                }
            }
            previous = current
        }
        return inside
    }

    private fun onSegment(
        x: Double,
        y: Double,
        start: LocalPoint,
        end: LocalPoint,
    ): Boolean {
        val cross =
            (x - start.east) * (end.north - start.north) -
                (y - start.north) * (end.east - start.east)
        if (abs(cross) > BOUNDARY_EPSILON_M) {
            return false
        }
        return x >= min(start.east, end.east) - BOUNDARY_EPSILON_M &&
            x <= max(start.east, end.east) + BOUNDARY_EPSILON_M &&
            y >= min(start.north, end.north) - BOUNDARY_EPSILON_M &&
            y <= max(start.north, end.north) + BOUNDARY_EPSILON_M
    }

    private fun distanceToRing(
        x: Double,
        y: Double,
        ring: List<LocalPoint>,
    ): Double {
        var best = Double.MAX_VALUE
        var previous = ring.last()
        for (current in ring) {
            best = min(best, pointToSegmentDistance(x, y, previous, current))
            previous = current
        }
        return best
    }

    private fun pointToSegmentDistance(
        x: Double,
        y: Double,
        start: LocalPoint,
        end: LocalPoint,
    ): Double {
        val dx = end.east - start.east
        val dy = end.north - start.north
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= BOUNDARY_EPSILON_M) {
            return hypot(x - start.east, y - start.north)
        }
        val t =
            (((x - start.east) * dx + (y - start.north) * dy) / lengthSquared)
                .coerceIn(0.0, 1.0)
        val projectionEast = start.east + t * dx
        val projectionNorth = start.north + t * dy
        return hypot(x - projectionEast, y - projectionNorth)
    }

    private data class LocalPoint(
        val east: Double,
        val north: Double,
    )

    private const val METERS_PER_DEGREE_LAT = 111_320.0
    private const val MIN_COS_LAT = 1e-6
    private const val BOUNDARY_EPSILON_M = 1e-6
}
