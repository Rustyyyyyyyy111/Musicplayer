package com.laughing.musicplayer.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.laughing.musicplayer.MainActivity
import com.laughing.musicplayer.MusicPlayerApplication
import com.laughing.musicplayer.core.model.LyricLine
import com.laughing.musicplayer.core.model.MusicSource
import com.laughing.musicplayer.core.model.PlaylistItem
import com.laughing.musicplayer.core.model.Track
import com.laughing.musicplayer.core.util.VietnameseTextNormalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@UnstableApi
class MusicLibraryService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var currentLyricLine: String? = null

    @Volatile
    private var showLyricsOnLockScreen: Boolean = true

    private var cachedLyricsTrackId: String? = null
    private var cachedLyricsLines: List<LyricLine> = emptyList()
    private var lyricsLoadJob: Job? = null

    internal fun getLibraryCallbackForTesting(): MediaLibrarySession.Callback = LibraryCallback()

    companion object {
        internal const val ROOT_ID = "root"
        internal const val NODE_LIBRARY = "node_library"
        internal const val NODE_ARTISTS = "node_artists"
        internal const val NODE_ALBUMS = "node_albums"
        internal const val NODE_PLAYLISTS = "node_playlists"
        internal const val NODE_FAVORITES = "node_favorites"
        internal const val NODE_QUEUE = "node_queue"
        internal const val PLAYLIST_PREFIX = "playlist:"
        private const val ARTIST_PREFIX = "artist:"
        private const val ALBUM_PREFIX = "album:"
        private const val EXTERNAL_RESOLVE_TIMEOUT_MS = 6_500L
        private const val MAX_LIVE_YOUTUBE_RESOLUTIONS_PER_BATCH = 3

        internal val ALWAYS_ENABLED_TRANSPORT_COMMANDS = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            )
            .build()

        internal fun augmentAvailableCommands(base: Player.Commands): Player.Commands {
            return base.buildUpon()
                .addAll(ALWAYS_ENABLED_TRANSPORT_COMMANDS)
                .build()
        }

        internal fun <T> paginate(items: List<T>, page: Int, pageSize: Int): List<T> {
            if (page < 0 || pageSize <= 0 || pageSize == Int.MAX_VALUE) {
                return items
            }
            val start = (page.toLong() * pageSize.toLong()).coerceAtMost(items.size.toLong()).toInt()
            if (start >= items.size) return emptyList()
            val end = ((page.toLong() + 1L) * pageSize.toLong()).coerceAtMost(items.size.toLong()).toInt()
            return items.subList(start, end)
        }

        internal fun buildCompactTransportButtons(showPauseButton: Boolean): ImmutableList<CommandButton> {
            val prevExtras = Bundle().apply {
                putInt(DefaultMediaNotificationProvider.COMMAND_KEY_COMPACT_VIEW_INDEX, 0)
            }
            val playPauseExtras = Bundle().apply {
                putInt(DefaultMediaNotificationProvider.COMMAND_KEY_COMPACT_VIEW_INDEX, 1)
            }
            val nextExtras = Bundle().apply {
                putInt(DefaultMediaNotificationProvider.COMMAND_KEY_COMPACT_VIEW_INDEX, 2)
            }

            val prevButton = CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS)
                .setDisplayName("Bài trước")
                .setEnabled(true)
                .setExtras(prevExtras)
                .build()

            val playPauseButton = CommandButton.Builder(
                if (showPauseButton) CommandButton.ICON_PAUSE else CommandButton.ICON_PLAY
            )
                .setPlayerCommand(Player.COMMAND_PLAY_PAUSE)
                .setDisplayName(if (showPauseButton) "Tạm dừng" else "Phát")
                .setEnabled(true)
                .setExtras(playPauseExtras)
                .build()

            val nextButton = CommandButton.Builder(CommandButton.ICON_NEXT)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
                .setDisplayName("Bài tiếp theo")
                .setEnabled(true)
                .setExtras(nextExtras)
                .build()

            return ImmutableList.of(prevButton, playPauseButton, nextButton)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as MusicPlayerApplication
        val controller = app.container.playerController

        setMediaNotificationProvider(LyricsMediaNotificationProvider(this))

        val launchIntent = Intent(this, MainActivity::class.java)
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val forwardingPlayer = LyricsForwardingPlayer(controller.activePlayer, controller)
        mediaLibrarySession = MediaLibrarySession.Builder(
            this,
            forwardingPlayer,
            LibraryCallback()
        )
            .setSessionActivity(sessionActivityPendingIntent)
            .build()

        controller.onActivePlayerChanged = { newPlayer ->
            mediaLibrarySession?.player = LyricsForwardingPlayer(newPlayer, controller)
        }

        observeLockScreenLyricPreferences(app)
        observePlaybackForSyncedLyrics(app)
    }

    private fun observeLockScreenLyricPreferences(app: MusicPlayerApplication) {
        serviceScope.launch {
            app.container.settingsDataStore.preferencesFlow
                .map { it.showLyricsOnLockScreen }
                .distinctUntilChanged()
                .collect { enabled ->
                    showLyricsOnLockScreen = enabled
                    if (!enabled) {
                        currentLyricLine = null
                    }
                    triggerNotificationUpdate()
                }
        }
    }

    private fun observePlaybackForSyncedLyrics(app: MusicPlayerApplication) {
        serviceScope.launch {
            val controller = app.container.playerController
            combine(
                controller.playbackState
                    .map { it.currentTrack }
                    .distinctUntilChanged { a, b -> a?.id == b?.id },
                controller.playbackProgress
            ) { track, progress -> track to progress.positionMs }
                .collect { (track, positionMs) ->
                    if (track == null) {
                        if (currentLyricLine != null) {
                            currentLyricLine = null
                            triggerNotificationUpdate()
                        }
                        return@collect
                    }

                    if (cachedLyricsTrackId != track.id) {
                        cachedLyricsTrackId = track.id
                        cachedLyricsLines = emptyList()
                        if (currentLyricLine != null) {
                            currentLyricLine = null
                            triggerNotificationUpdate()
                        }
                        lyricsLoadJob?.cancel()
                        lyricsLoadJob = launch(Dispatchers.IO) {
                            val res = app.container.lyricsEngine.loadLyricsForTrack(track)
                            cachedLyricsLines = res?.lines.orEmpty()
                        }
                    }

                    if (!showLyricsOnLockScreen || cachedLyricsLines.isEmpty()) {
                        if (currentLyricLine != null) {
                            currentLyricLine = null
                            triggerNotificationUpdate()
                        }
                        return@collect
                    }

                    val activeText = cachedLyricsLines
                        .lastOrNull { it.timestampMs <= positionMs }
                        ?.text
                        ?.takeIf { it.isNotBlank() }

                    if (activeText != currentLyricLine) {
                        currentLyricLine = activeText
                        triggerNotificationUpdate()
                    }
                }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        val app = application as? MusicPlayerApplication
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            app?.container?.playerController?.stopPlayback()
            stopSelf()
        }
    }

    override fun onDestroy() {
        val app = application as? MusicPlayerApplication
        app?.container?.playerController?.let { controller ->
            controller.onActivePlayerChanged = null
            controller.clearStandbyIfIdle()
        }
        lyricsLoadJob?.cancel()
        serviceScope.cancel()
        mediaLibrarySession?.run {
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }

    /**
     * Custom MediaNotification.Provider that projects the live synchronized `.lrc` line
     * and enforces 3-button compact transport controls: [Previous, Play/Pause, Next].
     */
    private inner class LyricsMediaNotificationProvider(context: Context) :
        DefaultMediaNotificationProvider(context) {

        override fun getMediaButtons(
            session: MediaSession,
            playerCommands: Player.Commands,
            mediaButtonPreferences: ImmutableList<CommandButton>,
            showPauseButton: Boolean
        ): ImmutableList<CommandButton> {
            return buildCompactTransportButtons(showPauseButton)
        }

        override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence? {
            return super.getNotificationContentTitle(metadata)
        }

        override fun getNotificationContentText(metadata: MediaMetadata): CharSequence? {
            val lyric = currentLyricLine
            return if (showLyricsOnLockScreen && !lyric.isNullOrBlank()) {
                "♪ $lyric"
            } else {
                super.getNotificationContentText(metadata)
            }
        }
    }

    /**
     * Non-destructive ForwardingPlayer that enriches MediaSession metadata with the active
     * synced lyric subtitle, exposes Next/Previous commands even on single-track queues,
     * and routes lock-screen Next/Previous taps into DualPlayerCrossfadeController.
     */
    internal inner class LyricsForwardingPlayer(
        player: Player,
        private val controller: DualPlayerCrossfadeController
    ) : ForwardingPlayer(player) {

        private val listenerWrappers = ConcurrentHashMap<Player.Listener, Player.Listener>()

        override fun getAvailableCommands(): Player.Commands {
            return augmentAvailableCommands(super.getAvailableCommands())
        }

        override fun isCommandAvailable(command: Int): Boolean {
            return when (command) {
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> true
                else -> super.isCommandAvailable(command)
            }
        }

        override fun hasNextMediaItem(): Boolean = true

        override fun hasPreviousMediaItem(): Boolean = true

        override fun seekToNext() {
            controller.skipToNext()
        }

        override fun seekToNextMediaItem() {
            controller.skipToNext()
        }

        override fun seekToPrevious() {
            controller.skipToPrevious()
        }

        override fun seekToPreviousMediaItem() {
            controller.skipToPrevious()
        }

        override fun stop() {
            controller.stopPlayback()
        }

        override fun addListener(listener: Player.Listener) {
            val wrapper = object : Player.Listener {
                override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                    listener.onAvailableCommandsChanged(augmentAvailableCommands(availableCommands))
                }

                override fun onEvents(player: Player, events: Player.Events) {
                    listener.onEvents(this@LyricsForwardingPlayer, events)
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    listener.onIsPlayingChanged(isPlaying)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    listener.onPlaybackStateChanged(playbackState)
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    listener.onPlayWhenReadyChanged(playWhenReady, reason)
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    listener.onMediaItemTransition(mediaItem, reason)
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    listener.onMediaMetadataChanged(this@LyricsForwardingPlayer.mediaMetadata)
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int
                ) {
                    listener.onPositionDiscontinuity(oldPosition, newPosition, reason)
                }
            }
            listenerWrappers[listener] = wrapper
            super.addListener(wrapper)
        }

        override fun removeListener(listener: Player.Listener) {
            val wrapper = listenerWrappers.remove(listener)
            super.removeListener(wrapper ?: listener)
        }

        override fun getMediaMetadata(): MediaMetadata {
            val base = super.getMediaMetadata()
            val lyric = currentLyricLine
            return if (showLyricsOnLockScreen && !lyric.isNullOrBlank()) {
                base.buildUpon()
                    .setSubtitle("♪ $lyric")
                    .build()
            } else {
                base
            }
        }
    }

    private data class ResolvedExternalBatch(
        val mediaItems: List<MediaItem>,
        val startIndex: Int,
        val startPositionMs: Long
    )

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        private fun rootFolders(): List<MediaItem> = listOf(
            browsableItem(NODE_LIBRARY, "Thư viện nhạc", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
            browsableItem(NODE_ARTISTS, "Nghệ sĩ", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
            browsableItem(NODE_ALBUMS, "Album", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
            browsableItem(NODE_PLAYLISTS, "Playlist", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            browsableItem(NODE_FAVORITES, "Yêu thích", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            browsableItem(NODE_QUEUE, "Hàng đợi", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
        )

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val playerCommands = augmentAvailableCommands(
                MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
            )
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailablePlayerCommands(playerCommands)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS)
                .build()
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = browsableItem(ROOT_ID, "Music Player", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            when (mediaId) {
                ROOT_ID -> return Futures.immediateFuture(
                    LibraryResult.ofItem(
                        browsableItem(ROOT_ID, "Music Player", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                        null
                    )
                )
                NODE_LIBRARY, NODE_ARTISTS, NODE_ALBUMS, NODE_PLAYLISTS, NODE_FAVORITES, NODE_QUEUE -> {
                    val match = rootFolders().first { it.mediaId == mediaId }
                    return Futures.immediateFuture(LibraryResult.ofItem(match, null))
                }
            }
            if (mediaId.startsWith(ARTIST_PREFIX)) {
                val artist = mediaId.removePrefix(ARTIST_PREFIX)
                return Futures.immediateFuture(
                    LibraryResult.ofItem(browsableItem(mediaId, artist, MediaMetadata.MEDIA_TYPE_ARTIST), null)
                )
            }
            if (mediaId.startsWith(ALBUM_PREFIX)) {
                val album = mediaId.removePrefix(ALBUM_PREFIX)
                return Futures.immediateFuture(
                    LibraryResult.ofItem(browsableItem(mediaId, album, MediaMetadata.MEDIA_TYPE_ALBUM), null)
                )
            }

            val app = application as MusicPlayerApplication
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch(Dispatchers.IO) {
                try {
                    if (mediaId.startsWith(PLAYLIST_PREFIX)) {
                        val playlistId = mediaId.removePrefix(PLAYLIST_PREFIX)
                        val entity = app.container.database.playlistDao().getPlaylistById(playlistId)
                        if (entity == null) {
                            future.set(
                                LibraryResult.ofError(
                                    SessionError(SessionError.ERROR_BAD_VALUE, "Không tìm thấy playlist")
                                )
                            )
                        } else {
                            val count = app.container.database.playlistDao().countTracksInPlaylist(playlistId)
                            future.set(LibraryResult.ofItem(entity.toDomain(count).toBrowseMediaItem(), null))
                        }
                        return@launch
                    }

                    val track = app.container.database.trackDao().getTrackById(mediaId)?.toDomain()
                    if (track != null) {
                        future.set(LibraryResult.ofItem(track.toBrowseMediaItem(), null))
                    } else {
                        future.set(
                            LibraryResult.ofError(
                                SessionError(SessionError.ERROR_BAD_VALUE, "Không tìm thấy bài hát")
                            )
                        )
                    }
                } catch (t: Throwable) {
                    future.set(
                        LibraryResult.ofError(
                            SessionError(SessionError.ERROR_IO, t.message ?: "Lỗi đọc thư viện")
                        )
                    )
                }
            }
            return future
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (parentId == ROOT_ID) {
                val paged = paginate(rootFolders(), page, pageSize)
                return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
            }
            val app = application as MusicPlayerApplication
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                try {
                    val items: List<MediaItem> = when {
                        parentId == NODE_QUEUE -> {
                            app.container.playerController.playbackState.value.queue
                                .map { it.toBrowseMediaItem() }
                        }
                        parentId == NODE_PLAYLISTS -> {
                            app.container.playlistAndSmartMixManager.playlists.first()
                                .map { it.toBrowseMediaItem() }
                        }
                        parentId.startsWith(PLAYLIST_PREFIX) -> {
                            val playlistId = parentId.removePrefix(PLAYLIST_PREFIX)
                            app.container.database.playlistDao()
                                .getTracksForPlaylistOnce(playlistId)
                                .map { it.toDomain().toBrowseMediaItem() }
                        }
                        parentId == NODE_FAVORITES -> {
                            app.container.database.trackDao()
                                .observeFavorites()
                                .first()
                                .map { it.toDomain().toBrowseMediaItem() }
                        }
                        else -> {
                            val allTracks = app.container.database.trackDao()
                                .getAllTracksOnce()
                                .map { it.toDomain() }
                            when {
                                parentId == NODE_LIBRARY -> allTracks.map { it.toBrowseMediaItem() }
                                parentId == NODE_ARTISTS -> allTracks
                                    .groupBy { it.telegramTopicName ?: it.artist }
                                    .keys
                                    .map { artist ->
                                        browsableItem(
                                            "$ARTIST_PREFIX$artist",
                                            artist,
                                            MediaMetadata.MEDIA_TYPE_ARTIST
                                        )
                                    }
                                parentId == NODE_ALBUMS -> allTracks
                                    .groupBy { it.album }
                                    .keys
                                    .map { album ->
                                        browsableItem(
                                            "$ALBUM_PREFIX$album",
                                            album,
                                            MediaMetadata.MEDIA_TYPE_ALBUM
                                        )
                                    }
                                parentId.startsWith(ARTIST_PREFIX) -> {
                                    val target = parentId.removePrefix(ARTIST_PREFIX)
                                    allTracks
                                        .filter { (it.telegramTopicName ?: it.artist) == target }
                                        .map { it.toBrowseMediaItem() }
                                }
                                parentId.startsWith(ALBUM_PREFIX) -> {
                                    val target = parentId.removePrefix(ALBUM_PREFIX)
                                    allTracks
                                        .filter { it.album == target }
                                        .map { it.toBrowseMediaItem() }
                                }
                                else -> emptyList()
                            }
                        }
                    }
                    val paged = paginate(items, page, pageSize)
                    future.set(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
                } catch (t: Throwable) {
                    future.set(errorResult(SessionError(SessionError.ERROR_IO, t.message ?: "Lỗi tải danh mục"), params))
                }
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val app = application as MusicPlayerApplication
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch(Dispatchers.IO) {
                try {
                    val count = findMatchingTracks(app, query).size
                    session.notifySearchResultChanged(browser, query, count, params)
                    future.set(LibraryResult.ofVoid(params))
                } catch (t: Throwable) {
                    future.set(errorResult(SessionError(SessionError.ERROR_IO, t.message ?: "Lỗi tìm kiếm"), params))
                }
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val app = application as MusicPlayerApplication
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                try {
                    val matched = findMatchingTracks(app, query).map { it.toBrowseMediaItem() }
                    val paged = paginate(matched, page, pageSize)
                    future.set(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
                } catch (t: Throwable) {
                    future.set(errorResult(SessionError(SessionError.ERROR_IO, t.message ?: "Lỗi lấy kết quả tìm kiếm"), params))
                }
            }
            return future
        }

        private fun <V : Any> errorResult(error: SessionError, params: LibraryParams?): LibraryResult<V> {
            return if (params != null) {
                LibraryResult.ofError<V>(error, params)
            } else {
                LibraryResult.ofError<V>(error)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val future = SettableFuture.create<MutableList<MediaItem>>()
            resolveMediaItemsAsync(
                mediaItemsSnapshot = mediaItems.toList(),
                startIndex = 0,
                startPositionMs = 0L,
                isReplacingQueue = false
            ) { result ->
                result.onSuccess { batch ->
                    future.set(batch.mediaItems.toMutableList())
                }.onFailure { err ->
                    future.setException(err)
                }
            }
            return future
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            resolveMediaItemsAsync(
                mediaItemsSnapshot = mediaItems.toList(),
                startIndex = startIndex,
                startPositionMs = startPositionMs,
                isReplacingQueue = true
            ) { result ->
                result.onSuccess { batch ->
                    future.set(
                        MediaSession.MediaItemsWithStartPosition(
                            batch.mediaItems,
                            batch.startIndex,
                            batch.startPositionMs
                        )
                    )
                }.onFailure { err ->
                    future.setException(err)
                }
            }
            return future
        }

        private suspend fun findMatchingTracks(app: MusicPlayerApplication, query: String): List<Track> {
            if (query.isBlank()) return emptyList()
            return app.container.database.trackDao().getAllTracksOnce()
                .map { it.toDomain() }
                .filter {
                    VietnameseTextNormalizer.matches("${it.title} ${it.artist} ${it.album}", query)
                }
        }

        private fun resolveMediaItemsAsync(
            mediaItemsSnapshot: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
            isReplacingQueue: Boolean,
            onComplete: (Result<ResolvedExternalBatch>) -> Unit
        ) {
            val app = application as MusicPlayerApplication
            val db = app.container.database
            val trackDao = db.trackDao()
            val playlistDao = db.playlistDao()
            val playerController = app.container.playerController
            val logger = app.container.activityLogger

            serviceScope.launch(Dispatchers.IO) {
                try {
                    if (mediaItemsSnapshot.isEmpty()) {
                        onComplete(Result.success(ResolvedExternalBatch(emptyList(), 0, 0L)))
                        return@launch
                    }

                    val directIds = mediaItemsSnapshot
                        .map { it.mediaId }
                        .filter { it.isNotBlank() && !it.startsWith(PLAYLIST_PREFIX) && it != NODE_FAVORITES && it != NODE_QUEUE }
                        .distinct()
                    val byId = if (directIds.isEmpty()) {
                        emptyMap()
                    } else {
                        trackDao.getTracksByIds(directIds).associate { it.id to it.toDomain() }
                    }

                    val candidates = mutableListOf<Pair<MediaItem, Track?>>()
                    var expandedStartIdx = if (startIndex == C.INDEX_UNSET || startIndex < 0) 0 else startIndex

                    mediaItemsSnapshot.forEachIndexed { originalIdx, item ->
                        if (originalIdx == expandedStartIdx) {
                            expandedStartIdx = candidates.size
                        }
                        val track = byId[item.mediaId]
                        when {
                            track != null -> candidates += item to track
                            item.mediaId.startsWith(PLAYLIST_PREFIX) -> {
                                val playlistTracks = playlistDao
                                    .getTracksForPlaylistOnce(item.mediaId.removePrefix(PLAYLIST_PREFIX))
                                    .map { it.toDomain() }
                                playlistTracks.forEach { t -> candidates += t.toBrowseMediaItem() to t }
                            }
                            item.mediaId == NODE_FAVORITES -> {
                                trackDao.observeFavorites().first()
                                    .map { it.toDomain() }
                                    .forEach { t -> candidates += t.toBrowseMediaItem() to t }
                            }
                            item.mediaId == NODE_QUEUE -> {
                                playerController.playbackState.value.queue
                                    .forEach { t -> candidates += t.toBrowseMediaItem() to t }
                            }
                            item.mediaId.isBlank() && !item.requestMetadata.searchQuery.isNullOrBlank() -> {
                                val voiceMatches = trackDao.getAllTracksOnce()
                                    .map { it.toDomain() }
                                    .filter {
                                        VietnameseTextNormalizer.matches(
                                            "${it.title} ${it.artist} ${it.album}",
                                            item.requestMetadata.searchQuery.orEmpty()
                                        )
                                    }
                                    .take(20)
                                voiceMatches.forEach { t -> candidates += t.toBrowseMediaItem() to t }
                            }
                            else -> candidates += item to null
                        }
                    }

                    if (candidates.isEmpty()) {
                        onComplete(Result.failure(IllegalStateException("Không tìm thấy bài hát phù hợp để phát")))
                        return@launch
                    }

                    val priorityIdx = expandedStartIdx.coerceIn(0, candidates.lastIndex)
                    val orderedIndices = buildList {
                        add(priorityIdx)
                        for (i in candidates.indices) {
                            if (i != priorityIdx) add(i)
                        }
                    }

                    val resolvedItemsByPos = arrayOfNulls<MediaItem>(candidates.size)
                    val resolvedTracksByPos = arrayOfNulls<Track>(candidates.size)
                    var liveYouTubeCount = 0

                    for (idx in orderedIndices) {
                        val (rawItem, track) = candidates[idx]
                        if (track == null) {
                            val rawUri = rawItem.localConfiguration?.uri?.toString()
                            if (!rawUri.isNullOrBlank() && !isUnplayableWatchUrl(rawUri)) {
                                resolvedItemsByPos[idx] = rawItem
                            }
                            continue
                        }

                        val needsLiveYouTube = track.source == MusicSource.YOUTUBE_MUSIC &&
                            !hasLocalOrCachedFile(app, track)
                        if (needsLiveYouTube && liveYouTubeCount >= MAX_LIVE_YOUTUBE_RESOLUTIONS_PER_BATCH) {
                            continue
                        }
                        if (needsLiveYouTube) {
                            liveYouTubeCount++
                        }

                        val timeoutMs = if (needsLiveYouTube) EXTERNAL_RESOLVE_TIMEOUT_MS else 15_000L
                        val resolution = withTimeoutOrNull(timeoutMs) {
                            playerController.resolvePlayableMediaForExternal(track)
                        }
                        val resolvedMedia = resolution?.getOrNull()
                        if (resolvedMedia == null) {
                            val errMsg = resolution?.exceptionOrNull()?.message ?: "Hết thời gian hoặc lỗi nguồn phát"
                            logger.log(
                                "AUTO",
                                "WARN",
                                "Android Auto bỏ qua '${track.title}' (${track.source.labelVi}): $errMsg"
                            )
                            continue
                        }
                        if (isUnplayableWatchUrl(resolvedMedia.uri)) {
                            logger.log(
                                "AUTO",
                                "WARN",
                                "Android Auto bỏ qua '${track.title}' vì URL chưa phân giải thành luồng âm thanh"
                            )
                            continue
                        }

                        resolvedTracksByPos[idx] = resolvedMedia.updatedTrack
                        resolvedItemsByPos[idx] = playerController.buildMediaItem(
                            resolvedMedia.updatedTrack,
                            resolvedMedia.uri,
                            resolvedMedia.mimeType
                        )
                    }

                    val finalMediaItems = mutableListOf<MediaItem>()
                    val finalTracks = mutableListOf<Track>()
                    var resolvedStartIndex = 0
                    for (idx in candidates.indices) {
                        val built = resolvedItemsByPos[idx] ?: continue
                        if (idx == priorityIdx) {
                            resolvedStartIndex = finalMediaItems.size
                        }
                        finalMediaItems += built
                        resolvedTracksByPos[idx]?.let { finalTracks += it }
                    }

                    if (finalMediaItems.isEmpty()) {
                        onComplete(
                            Result.failure(
                                IllegalStateException("Không thể phát bài hát đã chọn (cần đăng nhập hoặc kiểm tra mạng)")
                            )
                        )
                        return@launch
                    }

                    val safeStartPos = if (startPositionMs == C.TIME_UNSET || startPositionMs < 0L) 0L else startPositionMs
                    if (finalTracks.isNotEmpty()) {
                        playerController.syncExternalPlaybackSelection(
                            tracks = finalTracks,
                            startIndex = resolvedStartIndex.coerceIn(0, finalTracks.lastIndex),
                            startPositionMs = safeStartPos,
                            append = !isReplacingQueue
                        )
                    }

                    onComplete(
                        Result.success(
                            ResolvedExternalBatch(
                                mediaItems = finalMediaItems,
                                startIndex = resolvedStartIndex.coerceIn(0, finalMediaItems.lastIndex),
                                startPositionMs = safeStartPos
                            )
                        )
                    )
                } catch (t: Throwable) {
                    onComplete(Result.failure(t))
                }
            }
        }

        private suspend fun hasLocalOrCachedFile(app: MusicPlayerApplication, track: Track): Boolean {
            val local = track.localPath
            if (!local.isNullOrBlank()) {
                if (local.startsWith("content://")) return true
                val file = if (local.startsWith("file://")) Uri.parse(local).path?.let(::File) else File(local)
                if (file != null && file.exists() && file.length() > 1024L) return true
            }
            val videoId = track.youtubeVideoId ?: track.streamUri ?: return false
            return app.container.cacheManager.findValidCachedYouTubeFile(videoId) != null
        }

        private fun isUnplayableWatchUrl(uri: String): Boolean {
            val lower = uri.lowercase()
            return (lower.startsWith("http://") || lower.startsWith("https://")) &&
                (lower.contains("youtube.com/watch") || lower.contains("music.youtube.com/watch") || lower.contains("youtu.be/"))
        }
    }

    private fun browsableItem(
        id: String,
        title: String,
        type: Int,
        subtitle: String? = null,
        artworkUri: Uri? = null
    ): MediaItem {
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .apply {
                        if (!subtitle.isNullOrBlank()) setSubtitle(subtitle)
                        if (artworkUri != null) setArtworkUri(artworkUri)
                    }
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(type)
                    .build()
            )
            .build()
    }

    private fun PlaylistItem.toBrowseMediaItem(): MediaItem {
        val artUri = artworkUri?.takeIf { it.isNotBlank() }?.let { raw ->
            if (raw.startsWith("/")) Uri.fromFile(File(raw)) else Uri.parse(raw)
        }
        return browsableItem(
            id = "$PLAYLIST_PREFIX$id",
            title = name,
            type = MediaMetadata.MEDIA_TYPE_PLAYLIST,
            subtitle = "$trackCount bài hát",
            artworkUri = artUri
        )
    }

    private fun Track.toBrowseMediaItem(): MediaItem {
        val artUri = artworkUri?.takeIf { it.isNotBlank() }?.let { raw ->
            if (raw.startsWith("/")) Uri.fromFile(File(raw)) else Uri.parse(raw)
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setArtworkUri(artUri)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build()
            )
            .build()
    }
}
