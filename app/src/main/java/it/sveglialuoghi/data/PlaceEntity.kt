package it.sveglialuoghi.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import it.sveglialuoghi.domain.Place

@Entity(tableName = "places")
data class PlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusMeters: Int,
)

fun PlaceEntity.toDomain() = Place(id, name, lat, lon, radiusMeters)
fun Place.toEntity() = PlaceEntity(id, name, lat, lon, radiusMeters)
