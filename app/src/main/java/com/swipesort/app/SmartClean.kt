package com.swipesort.app

import java.util.Calendar

/** Ready-made groups to clean (like Google Photos' "Free up space" suggestions). */
enum class SmartGroup(val title: String, val hint: String) {
    SIMILAR("Similar shots", "Bursts and near-identical photos"),
    SCREENSHOTS("Screenshots", "Usually the first things to go"),
    BIG_VIDEOS("Big videos", "Biggest first: free space fast"),
    WHATSAPP("WhatsApp media", "Received photos and videos"),
    DOWNLOADS("Old downloads", "Downloaded over a month ago"),
    THIS_MONTH("This month, years ago", "A small trip down memory lane"),
}

data class SmartSet(
    val group: SmartGroup,
    val items: List<MediaItem>,
    val labels: Map<Long, String>,
) {
    val bytes: Long get() = items.sumOf { it.sizeBytes }
}

object SmartClean {
    private const val SIMILAR_GAP_MS = 4_000L
    private const val BIG_VIDEO_BYTES = 40L * 1024 * 1024
    private const val MONTH_MS = 30L * 24 * 60 * 60 * 1000

    fun build(all: List<MediaItem>): List<SmartSet> = SmartGroup.entries.map { g -> build(all, g) }

    fun build(all: List<MediaItem>, group: SmartGroup): SmartSet = when (group) {
        SmartGroup.SIMILAR -> similar(all)
        SmartGroup.SCREENSHOTS -> SmartSet(group, all.filter { Meta.source(it) == Source.SCREENSHOTS }, emptyMap())
        SmartGroup.WHATSAPP -> SmartSet(group, all.filter { Meta.source(it) == Source.WHATSAPP }, emptyMap())
        SmartGroup.BIG_VIDEOS -> {
            val list = all.filter { it.isVideo && it.sizeBytes >= BIG_VIDEO_BYTES }.sortedByDescending { it.sizeBytes }
            SmartSet(group, list, list.associate { it.id to MediaRepo.formatSize(it.sizeBytes) })
        }
        SmartGroup.DOWNLOADS -> {
            val cutoff = System.currentTimeMillis() - MONTH_MS
            SmartSet(group, all.filter { Meta.source(it) == Source.DOWNLOADS && it.dateAdded * 1000 < cutoff }, emptyMap())
        }
        SmartGroup.THIS_MONTH -> {
            val now = Calendar.getInstance()
            val month = now.get(Calendar.MONTH) + 1
            val year = now.get(Calendar.YEAR)
            val list = all.filter { Meta.month(it) == month && Meta.year(it) < year }
            SmartSet(group, list, list.associate { it.id to "${Meta.year(it)}" })
        }
    }

    /** Photos in the same album taken a few seconds apart, kept next to each other. */
    private fun similar(all: List<MediaItem>): SmartSet {
        val photos = all.filter { !it.isVideo && Meta.source(it) != Source.SCREENSHOTS }.sortedBy { it.dateTaken }
        val clusters = ArrayList<List<MediaItem>>()
        var current = ArrayList<MediaItem>()
        for (p in photos) {
            val last = current.lastOrNull()
            if (last != null && (p.bucketId != last.bucketId || p.dateTaken - last.dateTaken > SIMILAR_GAP_MS)) {
                if (current.size >= 2) clusters += current
                current = ArrayList()
            }
            current += p
        }
        if (current.size >= 2) clusters += current
        clusters.sortByDescending { it.first().dateTaken }
        val labels = HashMap<Long, String>()
        clusters.forEach { c -> c.forEachIndexed { i, m -> labels[m.id] = "Similar ${i + 1} of ${c.size}" } }
        return SmartSet(SmartGroup.SIMILAR, clusters.flatten(), labels)
    }
}
