package it.sveglialuoghi.domain

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class Place(val id: Long, val name: String, val lat: Double, val lon: Double, val radiusMeters: Int)

data class GeoPoint(val lat: Double, val lon: Double)

private const val EARTH_RADIUS_METERS = 6_371_000.0

/** Haversine great-circle distance. */
fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
    val lat1 = Math.toRadians(a.lat)
    val lat2 = Math.toRadians(b.lat)
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(h)))
}

/** Places whose circle contains the point (border inclusive). */
fun placesAt(point: GeoPoint, places: List<Place>): List<Place> =
    places.filter { distanceMeters(point, GeoPoint(it.lat, it.lon)) <= it.radiusMeters }
