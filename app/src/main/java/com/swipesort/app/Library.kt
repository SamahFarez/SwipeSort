package com.swipesort.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The whole photo/video library, shared by every screen. */
object Library {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var refreshJob: Job? = null
    private var indexJob: Job? = null
    private var db: PlaceDb? = null

    var items by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var byId by mutableStateOf<Map<Long, MediaItem>>(emptyMap())
        private set
    var albums by mutableStateOf<List<Album>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var loadedOnce by mutableStateOf(false)
        private set

    /** item id -> where it was taken (only items that have a location). */
    var places by mutableStateOf<Map<Long, Place>>(emptyMap())
        private set
    var indexing by mutableStateOf(false)
        private set
    var indexDone by mutableIntStateOf(0)
        private set
    var indexTotal by mutableIntStateOf(0)
        private set
    /** Places that have GPS but couldn't be named yet (usually: no internet). */
    var unnamedSpots by mutableIntStateOf(0)
        private set

    var favorites by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** Items whose place is estimated from nearby photos (no GPS of their own), like Google Photos. */
    var estimated by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** item id -> camera / phone model (from EXIF). */
    var cameras by mutableStateOf<Map<Long, String>>(emptyMap())
        private set

    fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        if (favorites.isEmpty()) loadFavorites(app)
        Presets.load(app)
        refreshJob?.cancel()
        refreshJob = scope.launch {
            loading = !loadedOnce
            val list = withContext(Dispatchers.IO) { runCatching { MediaRepo.loadAll(app) }.getOrDefault(emptyList()) }
            items = list
            byId = list.associateBy { it.id }
            albums = MediaRepo.albumsFrom(list)
            loading = false
            loadedOnce = true
            indexPlaces(app)
        }
    }

    fun placeOf(item: MediaItem): Place? = places[item.id]

    // ---------- favourites (stored in the app) ----------

    private fun loadFavorites(ctx: Context) {
        val prefs = ctx.getSharedPreferences("swipesort", Context.MODE_PRIVATE)
        favorites = prefs.getStringSet("favorites", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun toggleFavorite(ctx: Context, id: Long) {
        favorites = if (id in favorites) favorites - id else favorites + id
        ctx.getSharedPreferences("swipesort", Context.MODE_PRIVATE).edit()
            .putStringSet("favorites", favorites.map { it.toString() }.toSet()).apply()
    }

    // ---------- places ----------

    private const val ESTIMATE_WINDOW_MS = 3 * 60 * 60 * 1000L

    /**
     * Photos/videos taken with your own camera but without GPS get the place of the
     * closest-in-time item that has one (within 3 hours). Adds them to [map]; returns their ids.
     */
    private fun estimatePlaces(items: List<MediaItem>, map: HashMap<Long, Place>): Set<Long> {
        val known = items.mapNotNull { m -> map[m.id]?.let { m.dateTaken to it } }.sortedBy { it.first }
        if (known.isEmpty()) return emptySet()
        val times = LongArray(known.size) { known[it].first }
        val out = HashSet<Long>()
        for (item in items) {
            if (map.containsKey(item.id)) continue
            val src = Meta.source(item)
            if (src != Source.CAMERA && src != Source.EDITS && src != Source.SNAPCHAT) continue
            var i = java.util.Arrays.binarySearch(times, item.dateTaken)
            if (i < 0) i = -i - 1
            var best: Place? = null
            var bestGap = Long.MAX_VALUE
            for (j in intArrayOf(i - 1, i)) {
                if (j < 0 || j >= times.size) continue
                val gap = kotlin.math.abs(times[j] - item.dateTaken)
                if (gap < bestGap) { bestGap = gap; best = known[j].second }
            }
            if (best != null && bestGap <= ESTIMATE_WINDOW_MS) {
                map[item.id] = best
                out += item.id
            }
        }
        return out
    }

    /** Set when a refresh happens while a scan is running: scan once more at the end. */
    @Volatile private var rescanRequested = false
    var indexPhase by mutableStateOf("")
        private set

    private fun indexPlaces(ctx: Context) {
        // Never cancel a running scan (that used to restart it on every app resume and places were never named)
        if (indexJob?.isActive == true) { rescanRequested = true; return }
        rescanRequested = false
        val snapshot = items
        indexJob = scope.launch(Dispatchers.IO) {
            val database = db ?: PlaceDb(ctx).also { db = it }
            val canRead = MediaRepo.hasLocationPermission(ctx)
            val locs = HashMap(database.allLocs())
            val geo = HashMap(database.allGeo())
            var failuresInARow = 0
            var namingPaused = false

            fun publish() {
                val map = HashMap<Long, Place>()
                val cams = HashMap<Long, String>()
                var unnamed = 0
                val unnamedKeys = HashSet<String>()
                for (item in snapshot) {
                    val loc = locs[item.id] ?: continue
                    loc.camera?.let { cams[item.id] = it }
                    val p = loc.point ?: continue
                    val k = PlaceReader.key(p)
                    val place = geo[k]
                    if (place != null) map[item.id] = place
                    else if (unnamedKeys.add(k)) unnamed++
                }
                val est = estimatePlaces(snapshot, map)
                scope.launch { places = map; cameras = cams; estimated = est; unnamedSpots = unnamed }
            }

            /** Names every spot we know about that has no name yet. */
            suspend fun nameSpots(points: Collection<GeoPoint>) {
                if (namingPaused) return
                val missing = points.associateBy { PlaceReader.key(it) }.filterKeys { it !in geo }
                for ((k, point) in missing) {
                    if (!isActive || namingPaused) return
                    val place = PlaceReader.reverseGeocode(ctx, point)
                    if (place?.country != null) {
                        geo[k] = place
                        database.putGeo(k, place)
                        failuresInARow = 0
                    } else if (++failuresInARow >= 6) {
                        namingPaused = true // probably offline: keep reading GPS, name the rest next time
                    }
                }
            }

            publish()

            // Read GPS + camera from new/changed files, naming places as we go so they appear quickly
            val todo = if (canRead) snapshot.filter { locs[it.id]?.modified != it.dateModified } else emptyList()
            withContext(Dispatchers.Main) {
                indexing = true; indexDone = 0; indexTotal = todo.size; indexPhase = "Reading photo locations"
            }
            val batch = ArrayList<Pair<Long, PlaceDb.Loc>>()
            val newPoints = ArrayList<GeoPoint>()
            for ((i, item) in todo.withIndex()) {
                if (!isActive) return@launch
                val meta = PlaceReader.readMeta(ctx, item)
                if (meta != null) { // null = file couldn't be read: don't cache, try again next time
                    val loc = PlaceDb.Loc(item.dateModified, meta.first, meta.second)
                    locs[item.id] = loc
                    batch += item.id to loc
                    meta.first?.let { newPoints += it }
                }
                if (batch.size >= 60 || i == todo.lastIndex) {
                    if (batch.isNotEmpty()) database.putLocs(batch)
                    batch.clear()
                    nameSpots(newPoints)
                    newPoints.clear()
                    publish()
                    val done = i + 1
                    withContext(Dispatchers.Main) { indexDone = done }
                }
            }

            // Name any spots still without a name (from earlier scans)
            withContext(Dispatchers.Main) { indexPhase = "Naming places" }
            nameSpots(locs.values.mapNotNull { it.point })
            publish()
            withContext(Dispatchers.Main) { indexing = false; indexPhase = "" }
            if (rescanRequested) withContext(Dispatchers.Main) { indexJob = null; indexPlaces(ctx) }
        }
    }
}
