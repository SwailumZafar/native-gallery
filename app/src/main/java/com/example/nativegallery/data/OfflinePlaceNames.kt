package com.example.nativegallery.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor

internal data class NearbyCity(val name: String, val countryCode: String, val latitude: Double, val longitude: Double)

internal class NearbyCityIndex(cities: List<NearbyCity>) {
    private val cells = cities.groupBy { floor(it.latitude).toInt() to floor(wrapLongitude(it.longitude)).toInt() }

    fun nearest(latitude: Double, longitude: Double, radiusKm: Double = 75.0): NearbyCity? {
        if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        val row = floor(latitude).toInt()
        val column = floor(wrapLongitude(longitude)).toInt()
        val latRadius = ceil(radiusKm / 110.0).toInt()
        val lonRadius = ceil(radiusKm / (110.0 * cos(Math.toRadians(latitude)).coerceAtLeast(0.001))).toInt().coerceAtMost(180)
        var nearest: NearbyCity? = null
        var distance = radiusKm
        for (lat in (row - latRadius)..(row + latRadius)) for (offset in -lonRadius..lonRadius) {
            val lon = ((column + offset + 180) % 360 + 360) % 360 - 180
            for (city in cells[lat to lon].orEmpty()) {
                val candidate = haversineKm(latitude, longitude, city.latitude, city.longitude)
                if (candidate < distance) { nearest = city; distance = candidate }
            }
        }
        return nearest
    }
}

/** Loaded only when Places needs names; the library scanner never reads this catalogue. */
internal object OfflinePlaceNames {
    @Volatile private var cached: NearbyCityIndex? = null

    suspend fun labels(context: Context, places: List<PlaceCluster>): Map<String, String> = withContext(Dispatchers.IO) {
        if (places.isEmpty()) return@withContext emptyMap()
        val index = cached ?: synchronized(this@OfflinePlaceNames) {
            cached ?: runCatching {
                GZIPInputStream(context.applicationContext.assets.open("places/cities15000.tsv.gz")).bufferedReader().useLines { lines ->
                    NearbyCityIndex(lines.mapNotNull { line ->
                        val fields = line.split('\t')
                        if (fields.size != 4) null else {
                            val lat = fields[2].toDoubleOrNull()
                            val lon = fields[3].toDoubleOrNull()
                            if (lat == null || lon == null) null else NearbyCity(fields[0], fields[1], lat, lon)
                        }
                    }.toList())
                }
            }.getOrElse { NearbyCityIndex(emptyList()) }.also { cached = it }
        }
        places.mapNotNull { place ->
            index.nearest(place.latitude, place.longitude)?.let { city ->
                val country = Locale.Builder().setRegion(city.countryCode).build().getDisplayCountry(Locale.ENGLISH)
                place.id to "Near ${city.name}${if (country.isBlank()) "" else ", $country"}"
            }
        }.toMap()
    }
}
