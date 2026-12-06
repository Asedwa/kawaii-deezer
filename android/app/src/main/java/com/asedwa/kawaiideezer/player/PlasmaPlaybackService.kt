package com.asedwa.kawaiideezer.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.asedwa.kawaiideezer.MainActivity
import com.asedwa.kawaiideezer.R
import com.asedwa.kawaiideezer.deezer.DeezerDataSource
import com.asedwa.kawaiideezer.deezer.DeezerSession
import java.io.File

@UnstableApi
internal object PlayerMediaCache {
    private const val MAX_CACHE_BYTES = 256L * 1024L * 1024L
    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache? {
        cache?.let { return it }
        return synchronized(this) {
            cache ?: runCatching {
                val appCtx = context.applicationContext
                val dir = File(appCtx.cacheDir, "media_cache").apply { mkdirs() }
                SimpleCache(
                    dir,
                    LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                    StandaloneDatabaseProvider(appCtx)
                ).also { cache = it }
            }.getOrNull()
        }
    }

    fun buildCacheDataSourceFactory(context: Context): CacheDataSource.Factory? {
        val simpleCache = get(context) ?: return null
        val appCtx = context.applicationContext
        val deezerFactory = DataSource.Factory { DeezerDataSource(DeezerSession.get(appCtx)) }
        return CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(deezerFactory)
            .setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(simpleCache))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun createPrefetchWriter(
        context: Context,
        cleanTrackId: String,
        cacheKey: String,
        maxBytes: Long
    ): CacheWriter? {
        val simpleCache = get(context) ?: return null
        if (simpleCache.getCachedBytes(cacheKey, 0L, maxBytes) >= maxBytes) return null
        val dataSource = buildCacheDataSourceFactory(context)?.createDataSource() ?: return null
        val spec = DataSpec.Builder()
            .setUri(Uri.parse("deezer://track/$cleanTrackId"))
            .setKey(cacheKey)
            .setPosition(0L)
            .setLength(maxBytes)
            .build()
        return CacheWriter(dataSource, spec, null, null)
    }
}

@UnstableApi
class PlasmaPlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var playbackManager: PlaybackManager? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_stat_plasmawave)
            }
        )

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val deezerFactory = DataSource.Factory { DeezerDataSource(DeezerSession.get(this)) }
        val networkOrCachedFactory: DataSource.Factory =
            PlayerMediaCache.buildCacheDataSourceFactory(this) ?: deezerFactory
        val sources = DefaultDataSource.Factory(this, networkOrCachedFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 60_000, 350, 1_000)
            .build()

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(sources)
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(5))
            )
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true) // Handles audio focus automatically
            .setHandleAudioBecomingNoisy(true) // Pauses automatically when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val manager = PlaybackManager.getInstance(this)
        playbackManager = manager
        val sessionPlayer = QueueSessionPlayer(
            player!!,
            manager::skipNext,
            manager::skipPrevious,
            manager::resumeCurrentIfIdle
        )
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_full_player", true)
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivity)
            .setCallback(SessionCallback(manager, serviceScope))
            .build()
        manager.attachPlayer(player!!, sessionPlayer::updateQueue)
        observeCustomLayout(manager)
    }

    /** Keeps the Like / Shuffle buttons of the system media controls in sync with app state. */
    private fun observeCustomLayout(manager: PlaybackManager) {
        val shuffleFlow = manager.uiState.map { it.isShuffle }.distinctUntilChanged()
        serviceScope.launch {
            combine(shuffleFlow, manager.currentTrackFavorite) { shuffle, favorite ->
                buildCustomLayout(shuffle, favorite)
            }.collect { layout -> mediaSession?.setCustomLayout(layout) }
        }
    }

    private fun buildCustomLayout(isShuffle: Boolean, isFavorite: Boolean?): List<CommandButton> {
        val buttons = ArrayList<CommandButton>(2)
        if (isFavorite != null) {
            buttons += CommandButton.Builder()
                .setDisplayName(if (isFavorite) "Beğenilerden çıkar" else "Beğen")
                .setIconResId(if (isFavorite) R.drawable.ic_media_favorite else R.drawable.ic_media_favorite_border)
                .setSessionCommand(COMMAND_TOGGLE_FAVORITE)
                .build()
        }
        buttons += CommandButton.Builder()
            .setDisplayName(if (isShuffle) "Karıştırmayı kapat" else "Karıştır")
            .setIconResId(if (isShuffle) R.drawable.ic_media_shuffle_on else R.drawable.ic_media_shuffle)
            .setSessionCommand(COMMAND_TOGGLE_SHUFFLE)
            .build()
        return buttons
    }

    private class SessionCallback(
        private val manager: PlaybackManager,
        private val scope: CoroutineScope
    ) : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val base = super.onConnect(session, controller)
            if (!base.isAccepted) return base
            val sessionCommands = base.availableSessionCommands.buildUpon()
                .add(COMMAND_TOGGLE_FAVORITE)
                .add(COMMAND_TOGGLE_SHUFFLE)
                .build()
            return MediaSession.ConnectionResult.accept(sessionCommands, base.availablePlayerCommands)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            scope.launch {
                val resumed = runCatching {
                    withContext(Dispatchers.IO) { manager.buildPlaybackResumptionItem() }
                }.getOrNull()
                if (resumed != null) {
                    future.set(
                        MediaSession.MediaItemsWithStartPosition(
                            listOf(resumed.first),
                            0,
                            resumed.second
                        )
                    )
                } else {
                    future.setException(UnsupportedOperationException("No persisted playback item"))
                }
            }
            return future
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_TOGGLE_FAVORITE -> manager.toggleCurrentTrackFavorite()
                ACTION_TOGGLE_SHUFFLE -> manager.toggleShuffle()
                else -> return super.onCustomCommand(session, controller, customCommand, args)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private companion object {
        const val ACTION_TOGGLE_FAVORITE = "com.asedwa.kawaiideezer.TOGGLE_FAVORITE"
        const val ACTION_TOGGLE_SHUFFLE = "com.asedwa.kawaiideezer.TOGGLE_SHUFFLE"
        val COMMAND_TOGGLE_FAVORITE = SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY)
        val COMMAND_TOGGLE_SHUFFLE = SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        val callerPkg = controllerInfo.packageName
        val allowed = callerPkg == packageName ||
            callerPkg == "android" ||
            callerPkg == "com.android.systemui" ||
            controllerInfo.isTrusted
        return if (allowed) mediaSession else null
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = player
        if (p == null || (p.mediaItemCount == 0 && !p.playWhenReady)) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        player?.let { playbackManager?.detachPlayer(it) }
        playbackManager = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        player = null
        super.onDestroy()
    }
}
