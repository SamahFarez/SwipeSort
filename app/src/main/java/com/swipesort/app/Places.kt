package com.swipesort.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.location.Address
import android.location.Geocoder
import android.media.MediaMetadataRetriever
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** Where a photo/video was taken. */
data class Place(val country: String?, val region: String?, val city: String?) {
    /** Village / town, or region if unknown. */
    val local: String? get() = city ?: region
    val label: String get() = listOfNotNull(local, country).distinct().joinToString(", ").ifEmpty { UNKNOWN }

    companion object { const val UNKNOWN = "Unknown place" }
}

data class GeoPoint(val lat: Double, val lng: Double)

/** Small SQLite cache so GPS reading & place names only happen once per file. */
private const val LOC_TABLE =
    "CREATE TABLE loc(id INTEGER PRIMARY KEY, modified INTEGER, lat REAL, lng REAL, has INTEGER, camera TEXT)"

class PlaceDb(ctx: Context) : SQLiteOpenHelper(ctx, "places.db", null, 4) {

    data class Loc(val modified: Long, val point: GeoPoint?, val camera: String?)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(LOC_TABLE)
        db.execSQL("CREATE TABLE geo(k TEXT PRIMARY KEY, country TEXT, region TEXT, city TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v2: camera model. v3/v4: better GPS reading (HEIC, failed reads not cached). Re-read files, keep the place names already looked up.
        db.execSQL("DROP TABLE IF EXISTS loc")
        db.execSQL(LOC_TABLE)
    }

    fun allLocs(): Map<Long, Loc> {
        val out = HashMap<Long, Loc>()
        readableDatabase.rawQuery("SELECT id, modified, lat, lng, has, camera FROM loc", null).use { c ->
            while (c.moveToNext()) {
                val p = if (c.getInt(4) == 1) GeoPoint(c.getDouble(2), c.getDouble(3)) else null
                out[c.getLong(0)] = Loc(c.getLong(1), p, if (c.isNull(5)) null else c.getString(5))
            }
        }
        return out
    }

    fun putLocs(rows: List<Pair<Long, Loc>>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { (id, loc) ->
                val p = loc.point
                val v = ContentValues().apply {
                    put("id", id); put("modified", loc.modified)
                    put("lat", p?.lat ?: 0.0); put("lng", p?.lng ?: 0.0); put("has", if (p != null) 1 else 0)
                    put("camera", loc.camera)
                }
                db.insertWithOnConflict("loc", null, v, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun allGeo(): Map<String, Place> {
        val out = HashMap<String, Place>()
        readableDatabase.rawQuery("SELECT k, country, region, city FROM geo", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = Place(c.getString(1), c.getString(2), c.getString(3))
        }
        return out
    }

    fun putGeo(key: String, place: Place) {
        val v = ContentValues().apply {
            put("k", key); put("country", place.country); put("region", place.region); put("city", place.city)
        }
        writableDatabase.insertWithOnConflict("geo", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }
}

object PlaceReader {

    /** ~1 km grid key, so nearby photos share one place lookup. */
    fun key(p: GeoPoint): String = "%.2f,%.2f".format(Locale.US, p.lat, p.lng)

    /**
     * Reads the GPS position (and camera model) stored inside the photo/video.
     * Returns null if the file couldn't be read at all (so it is retried later, not cached as "no location").
     */
    fun readMeta(ctx: Context, item: MediaItem): Pair<GeoPoint?, String?>? {
        val original = try { MediaStore.setRequireOriginal(item.uri) } catch (e: Exception) { item.uri }
        return if (item.isVideo) readVideo(ctx, original) ?: readVideo(ctx, item.uri)
        else readPhoto(ctx, original, item) ?: readPhoto(ctx, item.uri, item)
    }

    private fun readPhoto(ctx: Context, uri: android.net.Uri, item: MediaItem): Pair<GeoPoint?, String?>? {
        val resolver = ctx.contentResolver
        // 1) stream (fast, works for JPEG/PNG/WebP), 2) file descriptor (needed for some HEIC/HEIF files)
        var exif: ExifInterface? = try {
            resolver.openInputStream(uri)?.use { ExifInterface(it) }
        } catch (e: Exception) {
            null
        }
        if (exif == null) {
            exif = try {
                resolver.openFileDescriptor(uri, "r")?.use { ExifInterface(it.fileDescriptor) }
            } catch (e: Exception) {
                null
            }
        }
        if (exif == null) return null
        var point = exif.latLong?.let { GeoPoint(it[0], it[1]) }
        if (point == null && item.name.lowercase().let { it.endsWith(".heic") || it.endsWith(".heif") }) {
            point = try {
                resolver.openFileDescriptor(uri, "r")?.use { pfd -> ExifInterface(pfd.fileDescriptor).latLong }
                    ?.let { GeoPoint(it[0], it[1]) }
            } catch (e: Exception) { null }
        }
        val camera = cameraName(exif.getAttribute(ExifInterface.TAG_MAKE), exif.getAttribute(ExifInterface.TAG_MODEL))
        return valid(point) to camera
    }

    private fun readVideo(ctx: Context, uri: android.net.Uri): Pair<GeoPoint?, String?>? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            valid(parseIso6709(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))) to null
        } catch (e: Exception) {
            null
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
    }

    private fun valid(p: GeoPoint?): GeoPoint? = p?.takeIf {
        !it.lat.isNaN() && !it.lng.isNaN() && !(it.lat == 0.0 && it.lng == 0.0) &&
            it.lat in -90.0..90.0 && it.lng in -180.0..180.0
    }

    private fun cameraName(make: String?, model: String?): String? {
        val mk = make?.trim().orEmpty()
        val md = model?.trim().orEmpty()
        if (md.isEmpty()) return mk.ifEmpty { null }
        return if (mk.isEmpty() || md.lowercase().startsWith(mk.lowercase())) md
        else mk.replaceFirstChar { it.uppercase() } + " " + md
    }

    /** Video location looks like "+36.7538+003.0588/" */
    private fun parseIso6709(s: String?): GeoPoint? {
        if (s.isNullOrBlank()) return null
        val m = Regex("([+-]\\d+(?:\\.\\d+)?)([+-]\\d+(?:\\.\\d+)?)").find(s) ?: return null
        return GeoPoint(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
    }

    /**
     * Turns coordinates into country / region / village names (needs internet).
     * Phone's geocoder first; OpenStreetMap as a fallback (works on phones without Google services too).
     */
    suspend fun reverseGeocode(ctx: Context, p: GeoPoint): Place? {
        val fromPhone = phoneGeocode(ctx, p)
        if (fromPhone?.country != null) return fromPhone
        return openStreetMap(p) ?: fromPhone
    }

    private var lastOsmCall = 0L

    /** OpenStreetMap Nominatim (max 1 request per second, as its rules ask). */
    private suspend fun openStreetMap(p: GeoPoint): Place? = withContext(Dispatchers.IO) {
        val wait = 1100 - (System.currentTimeMillis() - lastOsmCall)
        if (wait > 0) delay(wait)
        lastOsmCall = System.currentTimeMillis()
        try {
            val lang = Locale.getDefault().language.ifBlank { "en" }
            val url = URL(
                "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=14&addressdetails=1" +
                    "&lat=" + "%.5f".format(Locale.US, p.lat) + "&lon=" + "%.5f".format(Locale.US, p.lng) +
                    "&accept-language=" + lang
            )
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "SwipeSort/3.2 (Android personal gallery app)")
            try {
                if (conn.responseCode != 200) return@withContext null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val a = JSONObject(body).optJSONObject("address") ?: return@withContext null
                fun field(k: String): String? = a.optString(k, "").takeIf { it.isNotBlank() }
                val city = field("village") ?: field("town") ?: field("city") ?: field("municipality") ?:
                    field("hamlet") ?: field("suburb") ?: field("county")
                val region = field("state") ?: field("region") ?: field("province")
                Place(field("country"), region, city)
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun phoneGeocode(ctx: Context, p: GeoPoint): Place? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(ctx, Locale.getDefault())
        val address: Address? = try {
            if (Build.VERSION.SDK_INT >= 33) {
                withTimeoutOrNull(8000) {
                    suspendCancellableCoroutine<Address?> { cont ->
                        geocoder.getFromLocation(p.lat, p.lng, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) cont.resume(addresses.firstOrNull())
                            }
                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        })
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(p.lat, p.lng, 1)?.firstOrNull()
            }
        } catch (e: Exception) {
            null
        }
        address ?: return null
        val city = address.locality ?: address.subLocality ?: address.subAdminArea
        return Place(address.countryName, address.adminArea, city)
    }
}
