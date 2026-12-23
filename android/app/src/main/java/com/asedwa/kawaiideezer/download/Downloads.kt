package com.asedwa.kawaiideezer.download

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import uniffi.plasmawave_core.FfiDownloadFormat
import uniffi.plasmawave_core.FfiTrack
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class DownloadQuality(val label: String, val format: String, val extension: String, val mime: String) {
    MP3_320("MP3 • 320 kbps", "MP3_320", "mp3", "audio/mpeg"),
    MP3_128("MP3 • 128 kbps", "MP3_128", "mp3", "audio/mpeg"),
    FLAC("FLAC • Kayıpsız", "FLAC", "flac", "audio/flac");

    internal fun toFfi(): FfiDownloadFormat = when (this) {
        MP3_320 -> FfiDownloadFormat.MP3_KBPS320
        MP3_128 -> FfiDownloadFormat.MP3_KBPS128
        FLAC -> FfiDownloadFormat.FLAC
    }

    internal companion object {
        fun fromFfi(format: FfiDownloadFormat): DownloadQuality = when (format) {
            FfiDownloadFormat.MP3_KBPS320 -> MP3_320
            FfiDownloadFormat.MP3_KBPS128 -> MP3_128
            FfiDownloadFormat.FLAC -> FLAC
        }
    }
}

data class SavedDownload(
    val id: String, val track: FfiTrack, val quality: DownloadQuality,
    val state: String = "queued", val progress: Int = 0, val uri: String? = null,
    val error: String? = null, val partialUri: String? = null, val attempts: Int = 0,
    val playlistId: String? = null, val playlistName: String? = null,
    /** Quality of the saved file when it differs from the requested [quality]. */
    val actualQuality: DownloadQuality? = null
) {
    val fileQuality: DownloadQuality get() = actualQuality ?: quality
}

data class EnqueueResult(val added: Int, val skipped: Int)

data class DownloadedPlaylistSummary(
    val key: String,
    val playlistId: String?,
    val name: String,
    val trackCount: Int,
    val completedCount: Int,
    val activeCount: Int,
    val sizeBytes: Long,
    val qualities: Set<DownloadQuality>,
    val taskIds: List<String>
)

/** Returns URIs owned by [deletingIds] that are no longer referenced by any remaining item. */
internal fun selectUrisSafeToDelete(
    deletingIds: Set<String>,
    allItems: List<SavedDownload>
): Set<String> {
    if (deletingIds.isEmpty()) return emptySet()
    val keptUris = allItems.asSequence()
        .filter { it.id !in deletingIds }
        .mapNotNull { it.uri?.takeIf(String::isNotBlank) }
        .toSet()
    return allItems.asSequence()
        .filter { it.id in deletingIds }
        .mapNotNull { it.uri?.takeIf(String::isNotBlank) }
        .filter { it !in keptUris }
        .toSet()
}

internal fun selectTracksToEnqueue(
    tracks: List<FfiTrack>,
    quality: DownloadQuality,
    existing: List<SavedDownload>,
    onDiskIds: Set<String> = emptySet()
): List<FfiTrack> {
    val known = existing.asSequence()
        .filter { it.quality == quality && it.state in listOf("queued", "running", "completed") }
        .map { DownloadStorage.normalizeTrackId(it.track.id) }
        .toMutableSet()
    known.addAll(onDiskIds)
    return tracks.filter { it.provider == "deezer" && DownloadStorage.normalizeTrackId(it.id).let { id -> id.isNotBlank() && id.all(Char::isDigit) } }
        .filter { known.add(DownloadStorage.normalizeTrackId(it.id)) }
}

internal fun mayUseDownloadNetwork(mobileAllowed: Boolean, unmetered: Boolean, wifi: Boolean, ethernet: Boolean, cellular: Boolean): Boolean =
    mobileAllowed || (unmetered && !cellular && (wifi || ethernet))

/** A persistent, ordered queue. A single worker drains it, even for large playlists. */
class Downloads private constructor(private val context: Context) {
    companion object {
        @Volatile private var instance: Downloads? = null
        fun get(context: Context): Downloads = instance ?: synchronized(this) {
            instance ?: Downloads(context.applicationContext).also { instance = it }
        }
    }

    private val prefs = context.getSharedPreferences("full_downloads", Context.MODE_PRIVATE)
    private val database = DownloadDatabase(context).apply { migrateLegacy(context) }
    private val _items = MutableStateFlow(database.load())
    val items = _items.asStateFlow()
    private val _quality = MutableStateFlow(runCatching {
        DownloadQuality.valueOf(prefs.getString("quality", DownloadQuality.MP3_320.name)!!)
    }.getOrDefault(DownloadQuality.MP3_320))
    val quality = _quality.asStateFlow()
    // Mobile downloads require a specific opt-in, even on an unmetered mobile plan.
    private val _mobileAllowed = MutableStateFlow(prefs.getBoolean("mobile_allowed", false))
    val mobileAllowed = _mobileAllowed.asStateFlow()
    private val cancelled = ConcurrentHashMap.newKeySet<String>().apply {
        addAll(_items.value.filter { it.state == "cancelled" }.map { it.id })
    }

    fun setQuality(quality: DownloadQuality) {
        prefs.edit().putString("quality", quality.name).apply()
        _quality.value = quality
    }
    fun setMobileAllowed(allowed: Boolean) {
        prefs.edit().putBoolean("mobile_allowed", allowed).apply()
        _mobileAllowed.value = allowed
    }

    @Synchronized fun enqueueAll(
        tracks: List<FfiTrack>,
        quality: DownloadQuality,
        playlistId: String? = null,
        playlistName: String? = null
    ): EnqueueResult {
        val cleanPlaylistName = playlistName?.trim()?.takeIf { it.isNotBlank() }
        val cleanPlaylistId = playlistId?.trim()?.takeIf { it.isNotBlank() }
        val diskIds = DownloadStorage.scanDownloadedTrackIds(context, quality)
        val toDownload = selectTracksToEnqueue(tracks, quality, _items.value, diskIds)
            .map {
                SavedDownload(
                    id = UUID.randomUUID().toString(),
                    track = it,
                    quality = quality,
                    playlistId = cleanPlaylistId,
                    playlistName = cleanPlaylistName
                )
            }

        // For playlist downloads, also link already-downloaded tracks of the same quality
        // into the playlist group without re-downloading them.
        val linkedExisting = if (cleanPlaylistName != null) {
            val existingInThisPlaylist = _items.value
                .filter {
                    ((cleanPlaylistId != null && it.playlistId == cleanPlaylistId) || it.playlistName == cleanPlaylistName) &&
                        it.quality == quality &&
                        it.state in listOf("queued", "running", "completed")
                }
                .map { DownloadStorage.normalizeTrackId(it.track.id) }
                .toMutableSet()
            toDownload.forEach { existingInThisPlaylist.add(DownloadStorage.normalizeTrackId(it.track.id)) }
            tracks.mapNotNull { track ->
                val cleanId = DownloadStorage.normalizeTrackId(track.id)
                if (cleanId.isBlank() || !existingInThisPlaylist.add(cleanId)) return@mapNotNull null
                val existing = findCompletedTrack(track.id, quality)
                val existingUri = existing?.uri
                    ?: DownloadStorage.findExistingTrack(context, cleanId, quality)?.toString()
                    ?: return@mapNotNull null
                SavedDownload(
                    id = UUID.randomUUID().toString(),
                    track = track,
                    quality = quality,
                    state = "completed",
                    progress = 100,
                    uri = existingUri,
                    playlistId = cleanPlaylistId,
                    playlistName = cleanPlaylistName,
                    actualQuality = existing?.actualQuality
                )
            }
        } else {
            emptyList()
        }

        val allNew = linkedExisting + toDownload
        if (allNew.isEmpty()) return EnqueueResult(0, tracks.size)
        val retriedTrackIds = toDownload.map { DownloadStorage.normalizeTrackId(it.track.id) }.toSet()
        val staleIds = if (retriedTrackIds.isNotEmpty()) {
            _items.value.filter {
                it.state in listOf("failed", "cancelled") &&
                    DownloadStorage.normalizeTrackId(it.track.id) in retriedTrackIds
            }.map { it.id }.toSet()
        } else {
            emptySet()
        }
        staleIds.forEach { database.remove(it) }
        database.insertAll(allNew)
        _items.value = _items.value.filterNot { it.id in staleIds } + allNew
        if (toDownload.isNotEmpty()) {
            try {
                scheduleQueue()
            } catch (e: Exception) {
                toDownload.forEach { update(it.id) { entry -> entry.copy(state = "failed", error = "İndirme başlatılamadı") } }
                throw e
            }
        }
        return EnqueueResult(toDownload.size, tracks.size - toDownload.size)
    }

    fun recover() {
        if (_items.value.any { it.state == "queued" || it.state == "running" }) scheduleQueue()
    }

    private fun scheduleQueue() {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .addTag("kawaiideezer-download-queue")
            .build()
        // Appending a wake-up worker closes the race between a running worker
        // finishing and a new playlist being added. Expected errors return success
        // after updating the affected entry, so they never cancel later entries.
        WorkManager.getInstance(context).enqueueUniqueWork("kawaiideezer-download-queue", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    @Synchronized fun find(id: String): SavedDownload? = _items.value.firstOrNull { it.id == id }
    /** The best readable copy of a track, whichever playlist it was downloaded from. */
    fun findCompletedTrack(trackId: String, quality: DownloadQuality? = null): SavedDownload? {
        val cleanId = DownloadStorage.normalizeTrackId(trackId)
        if (cleanId.isBlank()) return null
        val copies = _items.value.filter {
            it.state == "completed" &&
                !it.uri.isNullOrBlank() &&
                (quality == null || it.quality == quality) &&
                DownloadStorage.normalizeTrackId(it.track.id) == cleanId
        }
        return DownloadStorage.bestReadableCopy(context, copies)
    }
    @Synchronized fun firstPending(): SavedDownload? = _items.value.firstOrNull { it.state == "running" || it.state == "queued" }
    @Synchronized fun nextPending(excludeId: String): SavedDownload? =
        _items.value.firstOrNull { it.id != excludeId && it.state == "queued" }
    fun isCancelled(id: String): Boolean = cancelled.contains(id)

    @Synchronized fun update(id: String, change: (SavedDownload) -> SavedDownload) {
        val current = _items.value.firstOrNull { it.id == id } ?: return
        val next = change(current)
        database.update(next)
        _items.value = _items.value.map { if (it.id == id) next else it }
    }

    @Synchronized fun updateActive(id: String, change: (SavedDownload) -> SavedDownload) {
        update(id) { if (it.state == "cancelled") it else change(it) }
    }

    @Synchronized fun updateProgress(id: String, progress: Int) {
        _items.value = _items.value.map { if (it.id == id && it.state == "running") it.copy(progress = progress) else it }
    }

    /** [fileQuality] is the quality actually saved, which a fallback can make lower than requested. */
    @Synchronized fun complete(id: String, uri: String, fileQuality: DownloadQuality): Boolean {
        val item = find(id) ?: return false
        if (item.state == "cancelled") return false
        update(id) { it.copy(state = "completed", progress = 100, uri = uri, partialUri = null, error = null,
            actualQuality = fileQuality.takeIf { saved -> saved != it.quality }) }
        return true
    }

    @Synchronized fun cancel(id: String) {
        val item = find(id) ?: return
        if (item.state !in listOf("queued", "running")) return
        cancelled.add(id)
        update(id) { it.copy(state = "cancelled", error = null, partialUri = null) }
        item.partialUri?.let {
            try {
                val uri = Uri.parse(it)
                if (uri.scheme == "file") uri.path?.let { path -> File(path).delete() }
                else context.contentResolver.delete(uri, null, null)
            } catch (_: Exception) { }
        }
    }

    @Synchronized fun cancelAll() {
        val targets = _items.value.filter { it.state == "queued" || it.state == "running" }
        if (targets.isEmpty()) return
        val ids = targets.map { it.id }.toSet()
        cancelled.addAll(ids)
        database.cancelAll(ids.toList())
        _items.value = _items.value.map { if (it.id in ids) it.copy(state = "cancelled", error = null, partialUri = null) else it }
        targets.mapNotNull { it.partialUri }.forEach {
            try {
                val uri = Uri.parse(it)
                if (uri.scheme == "file") uri.path?.let { path -> File(path).delete() }
                else context.contentResolver.delete(uri, null, null)
            } catch (_: Exception) { }
        }
    }

    @Synchronized fun cancelGroup(ids: List<String>) {
        val targetSet = ids.toSet()
        val targets = _items.value.filter { it.id in targetSet && (it.state == "queued" || it.state == "running") }
        if (targets.isEmpty()) return
        val activeIds = targets.map { it.id }.toSet()
        cancelled.addAll(activeIds)
        database.cancelAll(activeIds.toList())
        _items.value = _items.value.map { if (it.id in activeIds) it.copy(state = "cancelled", error = null, partialUri = null) else it }
        targets.mapNotNull { it.partialUri }.forEach {
            try {
                val uri = Uri.parse(it)
                if (uri.scheme == "file") uri.path?.let { path -> File(path).delete() }
                else context.contentResolver.delete(uri, null, null)
            } catch (_: Exception) { }
        }
    }

    @Synchronized fun forget(id: String) {
        if (find(id)?.state in listOf("queued", "running")) return
        database.remove(id)
        _items.value = _items.value.filterNot { it.id == id }
    }

    @Synchronized fun forgetGroup(ids: List<String>) {
        val removable = ids.filter { find(it)?.state !in listOf("queued", "running") }.toSet()
        if (removable.isEmpty()) return
        removable.forEach { database.remove(it) }
        _items.value = _items.value.filterNot { it.id in removable }
    }

    /** Cancels if active, deletes the physical file when no other entry references it, and removes the DB row. */
    @Synchronized fun deleteSingle(id: String): Int = deleteGroup(listOf(id), playlistName = null)

    /**
     * Cancels active items in [ids], deletes unshared downloaded files from disk/MediaStore,
     * removes DB rows, and prunes the empty playlist folder if applicable.
     */
    @Synchronized fun deleteGroup(ids: List<String>, playlistName: String? = null): Int {
        val targetSet = ids.toSet()
        if (targetSet.isEmpty()) return 0
        val currentItems = _items.value
        val targets = currentItems.filter { it.id in targetSet }
        if (targets.isEmpty()) return 0

        val activeIds = targets.filter { it.state == "queued" || it.state == "running" }.map { it.id }
        if (activeIds.isNotEmpty()) {
            cancelGroup(activeIds)
        }

        val urisToDelete = selectUrisSafeToDelete(targetSet, _items.value)
        val partialUris = targets.mapNotNull { it.partialUri?.takeIf(String::isNotBlank) }.toSet()
        var deletedFiles = 0
        (urisToDelete + partialUris).forEach { uriStr ->
            if (DownloadStorage.deleteDownloadedUri(context, uriStr)) {
                deletedFiles++
            }
        }

        targetSet.forEach { database.remove(it) }
        _items.value = _items.value.filterNot { it.id in targetSet }
        val effectivePlaylistName = playlistName ?: targets.firstNotNullOfOrNull { it.playlistName }
        DownloadStorage.pruneEmptyPlaylistDir(effectivePlaylistName)
        return deletedFiles
    }

    /** Cancels all active downloads and removes every tracked downloaded file and DB entry. */
    @Synchronized fun deleteAllDownloaded(): Int {
        val allIds = _items.value.map { it.id }
        val playlistNames = _items.value.mapNotNull { it.playlistName }.distinct()
        val deleted = deleteGroup(allIds, playlistName = null)
        playlistNames.forEach { DownloadStorage.pruneEmptyPlaylistDir(it) }
        return deleted
    }
}
