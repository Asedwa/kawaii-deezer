package com.asedwa.kawaiideezer.download

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import uniffi.plasmawave_core.FfiDownloadedCopy
import uniffi.plasmawave_core.FfiLocalMediaSource
import uniffi.plasmawave_core.FfiTrack
import uniffi.plasmawave_core.classifyLocalMedia
import uniffi.plasmawave_core.rankDownloadedCopies

object DownloadStorage {

    private val bracketIdRegex = Regex("""\[(\d+)\]""")

    /** MediaStore column holding the file's folder: RELATIVE_PATH on API 29+, the absolute DATA path before. */
    @Suppress("DEPRECATION")
    internal fun pathColumn(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Audio.Media.RELATIVE_PATH
        else MediaStore.Audio.Media.DATA

    /** True when the cursor row is a file downloaded by this app (rule lives in Rust). */
    private fun Cursor.isAppDownload(pathCol: Int, displayName: String?): Boolean {
        val path = if (pathCol >= 0) getString(pathCol) else null
        return classifyLocalMedia(path, displayName) == FfiLocalMediaSource.APP_DOWNLOAD
    }

    fun normalizeTrackId(id: String): String =
        id.removePrefix("deezer:").removePrefix("local:download-").trim()

    private fun isReadable(context: Context, uriStr: String): Boolean = runCatching {
        val uri = Uri.parse(uriStr)
        if (uri.scheme == "file") {
            uri.path?.let { File(it).isFile } == true
        } else {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }
    }.getOrDefault(false)

    /**
     * The best copy in [copies] whose file still exists, with [SavedDownload.actualQuality] set
     * from the file. All entries must be the same track; the ranking rule lives in Rust.
     */
    fun bestReadableCopy(context: Context, copies: List<SavedDownload>): SavedDownload? {
        if (copies.isEmpty()) return null
        val ranked = rankDownloadedCopies(copies.map { copy ->
            val uri = copy.uri.orEmpty()
            val mimeType = runCatching { context.contentResolver.getType(Uri.parse(uri)) }.getOrNull()
            FfiDownloadedCopy(copy.fileQuality.toFfi(), mimeType, uri)
        })
        return ranked.firstNotNullOfOrNull { choice ->
            copies.getOrNull(choice.index.toInt())
                ?.takeIf { copy -> copy.uri?.let { isReadable(context, it) } == true }
                ?.copy(actualQuality = DownloadQuality.fromFfi(choice.format))
        }
    }

    private fun matchesQualityExtension(fileName: String, quality: DownloadQuality?): Boolean {
        if (quality == null) return true
        return when (quality) {
            DownloadQuality.FLAC -> fileName.endsWith(".flac", ignoreCase = true)
            // MP3_128 and MP3_320 share the .mp3 extension, so filenames alone cannot prove bitrate.
            DownloadQuality.MP3_320, DownloadQuality.MP3_128 -> false
        }
    }

    /** Find an existing audio file on disk or in MediaStore for a given Deezer track ID. */
    fun findExistingTrack(context: Context, trackId: String, quality: DownloadQuality? = null): Uri? {
        val cleanId = normalizeTrackId(trackId)
        if (cleanId.isEmpty() || !cleanId.all(Char::isDigit)) return null
        if (quality == DownloadQuality.MP3_320 || quality == DownloadQuality.MP3_128) return null

        // 1. Direct file check in Music/KawaiiDeezer (including playlist subfolders)
        try {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "KawaiiDeezer")
            if (dir.isDirectory) {
                val match = dir.walkTopDown().maxDepth(2).firstOrNull { file ->
                    file.isFile &&
                        file.name.contains("[$cleanId]") &&
                        matchesQualityExtension(file.name, quality) &&
                        file.length() > 0
                }
                if (match != null) return Uri.fromFile(match)
            }
        } catch (_: Exception) {}

        // 2. Query MediaStore
        try {
            val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, pathColumn())
            val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("%[$cleanId].%")
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val pathCol = cursor.getColumnIndex(pathColumn())
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol) ?: continue
                    if (!matchesQualityExtension(name, quality)) continue
                    if (!cursor.isAppDownload(pathCol, name)) continue
                    val id = cursor.getLong(idCol)
                    return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                }
            }
        } catch (_: Exception) {}

        return null
    }

    /** Fast scan of all Deezer track IDs already saved in Music/KawaiiDeezer or MediaStore. */
    fun scanDownloadedTrackIds(context: Context, quality: DownloadQuality? = null): Set<String> {
        if (quality == DownloadQuality.MP3_320 || quality == DownloadQuality.MP3_128) return emptySet()
        val ids = mutableSetOf<String>()

        // 1. Direct directory scan (including playlist subfolders)
        try {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "KawaiiDeezer")
            if (dir.isDirectory) {
                dir.walkTopDown().maxDepth(2).forEach { file ->
                    if (file.isFile && matchesQualityExtension(file.name, quality)) {
                        bracketIdRegex.find(file.name)?.groupValues?.get(1)?.let { ids.add(it) }
                    }
                }
            }
        } catch (_: Exception) {}

        // 2. MediaStore query
        try {
            val projection = arrayOf(MediaStore.Audio.Media.DISPLAY_NAME, pathColumn())
            val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("%[%]%.%")
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val pathCol = cursor.getColumnIndex(pathColumn())
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol) ?: continue
                    if (!matchesQualityExtension(name, quality)) continue
                    if (!cursor.isAppDownload(pathCol, name)) continue
                    bracketIdRegex.find(name)?.groupValues?.get(1)?.let { ids.add(it) }
                }
            }
        } catch (_: Exception) {}

        return ids
    }

    fun resolveUriSizeBytes(context: Context, uriStr: String?): Long {
        if (uriStr.isNullOrBlank()) return 0L
        return runCatching {
            val uri = Uri.parse(uriStr)
            if (uri.scheme == "file") {
                uri.path?.let { File(it).takeIf(File::isFile)?.length() } ?: 0L
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    afd.length.coerceAtLeast(0L)
                } ?: 0L
            }
        }.getOrDefault(0L)
    }

    fun deleteDownloadedUri(context: Context, uriStr: String?): Boolean {
        if (uriStr.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(uriStr)
            if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() } == true
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)
    }

    fun pruneEmptyPlaylistDir(playlistName: String?) {
        if (playlistName.isNullOrBlank()) return
        runCatching {
            @Suppress("DEPRECATION")
            val rootDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "KawaiiDeezer")
            val targetDir = DownloadWorker.resolveSafeDownloadDirectory(rootDir, playlistName)
            if (targetDir != rootDir && targetDir.isDirectory && targetDir.list().isNullOrEmpty()) {
                targetDir.delete()
            }
        }
    }

    /**
     * Collects all downloaded tracks from:
     * 1) Completed entries in [savedDownloads]
     * 2) MediaStore entries in Music/KawaiiDeezer (or matching `[trackId]`)
     * 3) Direct files in `/sdcard/Music/KawaiiDeezer`
     */
    fun loadAllDownloadedTracks(
        context: Context,
        savedDownloads: List<SavedDownload>,
        trackHints: Map<String, FfiTrack> = emptyMap()
    ): List<FfiTrack> {
        val results = mutableListOf<FfiTrack>()
        val seenCleanIds = mutableSetOf<String>()
        val seenUris = mutableSetOf<String>()

        // 1. Completed items from Downloads DB (newest first)
        val completed = savedDownloads.filter { it.state == "completed" }
        val copiesById = completed.filter { !it.uri.isNullOrBlank() }.groupBy { normalizeTrackId(it.track.id) }
        completed
            .asReversed()
            .forEach { item ->
                val cleanId = normalizeTrackId(item.track.id)
                val copies = copiesById[cleanId].orEmpty()
                val bestCopyUri = if (cleanId.isNotBlank() && cleanId !in seenCleanIds && copies.size > 1) {
                    bestReadableCopy(context, copies)?.uri
                } else {
                    null
                }
                val resolvedUri = bestCopyUri
                    ?: item.uri?.takeIf { it.isNotBlank() }
                    ?: findExistingTrack(context, cleanId)?.toString()
                if (resolvedUri != null) {
                    val key = cleanId.ifBlank { item.id }
                    if (seenCleanIds.add(key)) {
                        seenUris.add(resolvedUri)
                        val hint = trackHints[cleanId]
                        results.add(
                            item.track.copy(
                                id = "local:download-$key",
                                provider = "local",
                                title = item.track.title.ifBlank { hint?.title ?: "İndirilen Şarkı" },
                                artist = item.track.artist.ifBlank { hint?.artist ?: "Bilinmeyen Sanatçı" },
                                album = item.track.album.ifBlank { hint?.album ?: "İndirilenler" },
                                durationMs = if (item.track.durationMs > 0uL) item.track.durationMs else (hint?.durationMs ?: 0uL),
                                artworkUrl = item.track.artworkUrl?.takeUnless(com.asedwa.kawaiideezer.ui.components.ArtworkResolver::isPlaceholderOrBlank)
                                    ?: hint?.artworkUrl?.takeUnless(com.asedwa.kawaiideezer.ui.components.ArtworkResolver::isPlaceholderOrBlank)
                                    ?: com.asedwa.kawaiideezer.ui.components.AudioArtFetcher.uriFor(resolvedUri),
                                playbackUri = resolvedUri,
                                isPreview = false,
                                origin = "real"
                            )
                        )
                    }
                }
            }

        // 2. Query MediaStore for files the shared Rust rule classifies as app downloads
        try {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                pathColumn()
            )
            val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("%[%]%.%")
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val pathCol = cursor.getColumnIndex(pathColumn())

                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(nameCol) ?: continue
                    if (!cursor.isAppDownload(pathCol, displayName)) continue
                    val cleanId = bracketIdRegex.find(displayName)?.groupValues?.get(1).orEmpty()
                    val mediaId = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId).toString()
                    val dedupKey = cleanId.ifBlank { displayName }
                    if (!seenCleanIds.add(dedupKey) || !seenUris.add(contentUri)) continue

                    val (parsedArtist, parsedTitle) = parseArtistAndTitle(displayName)
                    val hint = if (cleanId.isNotBlank()) trackHints[cleanId] else null
                    val rawTitle = cursor.getString(titleCol)?.takeIf { it.isNotBlank() && !it.contains("[$cleanId]") }
                    val rawArtist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    val rawAlbum = cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L).toULong()
                    val mediaStoreArt = com.asedwa.kawaiideezer.ui.components.AudioArtFetcher.uriFor(contentUri)

                    results.add(
                        FfiTrack(
                            id = "local:download-$dedupKey",
                            provider = "local",
                            title = hint?.title ?: parsedTitle.ifBlank { rawTitle ?: displayName.substringBeforeLast('.') },
                            artist = hint?.artist ?: parsedArtist.ifBlank { rawArtist ?: "İndirilen" },
                            album = hint?.album ?: (rawAlbum ?: "İndirilen Müzikler"),
                            durationMs = if (durationMs > 0uL) durationMs else (hint?.durationMs ?: 0uL),
                            artworkUrl = hint?.artworkUrl?.takeUnless(com.asedwa.kawaiideezer.ui.components.ArtworkResolver::isPlaceholderOrBlank) ?: mediaStoreArt,
                            playbackUri = contentUri,
                            isPreview = false,
                            origin = "real"
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        // 3. Direct file scan in Music/KawaiiDeezer for any files not yet indexed in MediaStore
        try {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "KawaiiDeezer")
            if (dir.isDirectory) {
                dir.walkTopDown().maxDepth(2).filter { f ->
                    f.isFile && f.length() > 0 && (f.name.endsWith(".flac", true) || f.name.endsWith(".mp3", true) || f.name.endsWith(".m4a", true) || f.name.endsWith(".ogg", true))
                }.sortedByDescending { it.lastModified() }.forEach { file ->
                    val displayName = file.name
                    val cleanId = bracketIdRegex.find(displayName)?.groupValues?.get(1).orEmpty()
                    val fileUri = Uri.fromFile(file).toString()
                    val dedupKey = cleanId.ifBlank { displayName }
                    if (!seenCleanIds.add(dedupKey) || !seenUris.add(fileUri)) return@forEach

                    val (parsedArtist, parsedTitle) = parseArtistAndTitle(displayName)
                    val hint = if (cleanId.isNotBlank()) trackHints[cleanId] else null

                    results.add(
                        FfiTrack(
                            id = "local:download-$dedupKey",
                            provider = "local",
                            title = hint?.title ?: parsedTitle.ifBlank { displayName.substringBeforeLast('.') },
                            artist = hint?.artist ?: parsedArtist.ifBlank { "İndirilen" },
                            album = hint?.album ?: "İndirilen Müzikler",
                            durationMs = hint?.durationMs ?: 0uL,
                            artworkUrl = hint?.artworkUrl?.takeUnless(com.asedwa.kawaiideezer.ui.components.ArtworkResolver::isPlaceholderOrBlank)
                                ?: com.asedwa.kawaiideezer.ui.components.AudioArtFetcher.uriFor(fileUri),
                            playbackUri = fileUri,
                            isPreview = false,
                            origin = "real"
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        return results
    }

    private fun parseArtistAndTitle(fileName: String): Pair<String, String> {
        val withoutExt = fileName.substringBeforeLast('.')
        val withoutId = withoutExt.replace(Regex("""\s*\[\d+\]\s*$"""), "").trim()
        val sepIndex = withoutId.indexOf(" - ")
        return if (sepIndex > 0) {
            val artist = withoutId.substring(0, sepIndex).trim()
            val title = withoutId.substring(sepIndex + 3).trim()
            artist to title
        } else {
            "" to withoutId
        }
    }
}
