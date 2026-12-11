package com.laughing.musicplayer

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.laughing.musicplayer.BackgroundPlaybackDiagnosticsRobolectricTest.Companion.createTestWavBytes
import com.laughing.musicplayer.audio.DualPlayerCrossfadeController
import com.laughing.musicplayer.audio.MusicLibraryService
import com.laughing.musicplayer.audio.PermanentYouTubeTrackException
import com.laughing.musicplayer.audio.PlaybackErrorKind
import com.laughing.musicplayer.core.model.AudioFormat
import com.laughing.musicplayer.core.model.CrossfadeOption
import com.laughing.musicplayer.core.model.MusicSource
import com.laughing.musicplayer.core.model.Track
import com.laughing.musicplayer.core.util.ActivityLogger
import com.laughing.musicplayer.core.util.SecureCredentialStore
import com.laughing.musicplayer.data.local.MusicPlayerDatabase
import com.laughing.musicplayer.data.local.SettingsDataStore
import com.laughing.musicplayer.data.storage.CacheManager
import com.laughing.musicplayer.data.storage.UnifiedStorageManager
import com.laughing.musicplayer.data.telegram.TelegramCore
import com.laughing.musicplayer.data.telegram.TelegramFileResolver
import com.laughing.musicplayer.data.youtube.ResolvedYouTubeStream
import com.laughing.musicplayer.data.youtube.YouTubeAudioCandidate
import com.laughing.musicplayer.data.youtube.YouTubeAudioStreamResolver
import com.laughing.musicplayer.data.youtube.YouTubeMusicRepository
import com.laughing.musicplayer.data.youtube.YouTubeSessionCookieManager
import com.laughing.musicplayer.integrations.NetworkConnectivityMonitor
import com.laughing.musicplayer.integrations.NetworkProxyManager
import com.laughing.musicplayer.integrations.NetworkStatus
import com.laughing.musicplayer.integrations.NetworkTransport
import com.laughing.musicplayer.integrations.PlaylistAndSmartMixManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@androidx.annotation.OptIn(UnstableApi::class)
class BackgroundPlaybackRecoveryAndCrossfadeRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: MusicPlayerDatabase
    private lateinit var logger: ActivityLogger
    private lateinit var credentialStore: SecureCredentialStore
    private lateinit var settingsDataStore: SettingsDataStore
    private lateinit var proxyManager: NetworkProxyManager
    private lateinit var cacheManager: CacheManager
    private lateinit var playlistManager: PlaylistAndSmartMixManager
    private lateinit var telegramCore: TelegramCore
    private lateinit var telegramResolver: TelegramFileResolver
    private lateinit var fakeNetworkMonitor: MutableFakeNetworkMonitor

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>().applicationContext
        db = Room.inMemoryDatabaseBuilder(context, MusicPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        logger = ActivityLogger(db.activityLogDao())
        val aesKey = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        credentialStore = SecureCredentialStore(context, aesKey)
        settingsDataStore = SettingsDataStore(context, credentialStore)
        val cookieMgr = YouTubeSessionCookieManager(context, credentialStore, settingsDataStore, logger)
        proxyManager = NetworkProxyManager(settingsDataStore, cookieMgr, logger)
        cacheManager = CacheManager(context, db.downloadCacheDao(), settingsDataStore, logger)
        playlistManager = PlaylistAndSmartMixManager(db.playlistDao(), db.trackDao(), logger)
        telegramCore = TelegramCore(context, credentialStore, logger)
        val storage = UnifiedStorageManager(context, settingsDataStore, logger)
        telegramResolver = TelegramFileResolver(telegramCore, db.trackDao(), storage, logger)
        fakeNetworkMonitor = MutableFakeNetworkMonitor()
    }

    @After
    fun tearDown() {
        proxyManager.streamHttpClientForTesting = null
        runCatching { db.close() }
    }

    @Test
    fun group4Http403RefreshesExpiredUrlAnd404FallsBackFromOpusToM4a() = runBlocking {
        val wavBytes = createTestWavBytes(durationMs = 2200)
        val forceRefreshCalls = ConcurrentHashMap<String, AtomicInteger>()

        proxyManager.streamHttpClientForTesting = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("expired_opus_1") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                    url.contains("missing_opus_404") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "audio/wav")
                        .header("Content-Length", wavBytes.size.toString())
                        .body(wavBytes.toResponseBody("audio/wav".toMediaType()))
                        .build()
                }
            }
            .build()

        val fakeResolver = object : YouTubeAudioStreamResolver {
            override suspend fun resolveAudioStream(
                videoUrlOrId: String,
                allowRetry: Boolean,
                forceRefresh: Boolean
            ): Result<ResolvedYouTubeStream> {
                val refreshCount = forceRefreshCalls.getOrPut(videoUrlOrId) { AtomicInteger(0) }
                if (forceRefresh) refreshCount.incrementAndGet()
                return when (videoUrlOrId) {
                    "vid_403" -> {
                        val url = if (forceRefresh || refreshCount.get() > 0) {
                            "https://mock.yt.test/fresh_opus_1.wav"
                        } else {
                            "https://mock.yt.test/expired_opus_1.wav"
                        }
                        Result.success(
                            ResolvedYouTubeStream(
                                streamUrl = url,
                                format = AudioFormat.OPUS,
                                bitrateKbps = 160,
                                sampleRateHz = 48000,
                                mimeType = "audio/wav",
                                durationMs = 2200L,
                                artworkUrl = null
                            )
                        )
                    }
                    "vid_404_fallback" -> Result.success(
                        ResolvedYouTubeStream(
                            streamUrl = "https://mock.yt.test/missing_opus_404.wav",
                            format = AudioFormat.OPUS,
                            bitrateKbps = 160,
                            sampleRateHz = 48000,
                            mimeType = "audio/wav",
                            durationMs = 2200L,
                            artworkUrl = null,
                            fallbackCandidates = listOf(
                                YouTubeAudioCandidate(
                                    streamUrl = "https://mock.yt.test/fallback_m4a.wav",
                                    format = AudioFormat.M4A,
                                    bitrateKbps = 128,
                                    sampleRateHz = 44100,
                                    mimeType = "audio/wav"
                                )
                            )
                        )
                    )
                    else -> Result.failure(IllegalStateException("Unexpected id $videoUrlOrId"))
                }
            }
        }

        val controller = createController(fakeResolver)
        try {
            val t403 = ytTrack("yt_vid_403", "Expired 403 Track")
            val t404 = ytTrack("yt_vid_404_fallback", "Fallback 404 Track")
            controller.playQueue(listOf(t403, t404), startIndex = 0)

            // Track 1: 403 -> forceRefresh=true -> fresh URL -> plays
            waitUntil(5_000L) {
                controller.playbackState.value.currentTrack?.id == t403.id &&
                    controller.playbackState.value.isPlaying
            }
            assertTrue("HTTP 403 must trigger forceRefresh re-extraction", (forceRefreshCalls["vid_403"]?.get() ?: 0) >= 1)

            // Track 2: OPUS 404 -> falls back cleanly to M4A candidate and plays
            controller.skipToNext()
            waitUntil(5_000L) {
                controller.playbackState.value.currentTrack?.id == t404.id &&
                    controller.playbackState.value.isPlaying
            }
            assertEquals(
                "Track should switch to fallback M4A format after OPUS 404",
                AudioFormat.M4A,
                controller.playbackState.value.currentTrack?.format
            )
            controller.stopPlayback()
        } finally {
            controller.release()
        }
    }

    @Test
    fun group4PermanentFailureAdvancesToNextPlayableAndConsecutiveCapPreventsInfiniteLoop() = runBlocking {
        val wavBytes = createTestWavBytes(durationMs = 2000)
        proxyManager.streamHttpClientForTesting = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                if (url.contains("rate429_then_ok") && rateLimitAttempts.incrementAndGet() == 1) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "audio/wav")
                        .header("Content-Length", wavBytes.size.toString())
                        .body(wavBytes.toResponseBody("audio/wav".toMediaType()))
                        .build()
                }
            }
            .build()

        val extractionCounts = ConcurrentHashMap<String, AtomicInteger>()
        val fakeResolver = object : YouTubeAudioStreamResolver {
            override suspend fun resolveAudioStream(
                videoUrlOrId: String,
                allowRetry: Boolean,
                forceRefresh: Boolean
            ): Result<ResolvedYouTubeStream> {
                extractionCounts.getOrPut(videoUrlOrId) { AtomicInteger(0) }.incrementAndGet()
                return when (videoUrlOrId) {
                    "perm_age" -> Result.failure(
                        PermanentYouTubeTrackException(PlaybackErrorKind.UNAVAILABLE_PERMANENT, "Video giới hạn độ tuổi")
                    )
                    "timeout_track" -> Result.failure(SocketTimeoutException("Connect timeout"))
                    "rate429_ok" -> Result.success(
                        ResolvedYouTubeStream(
                            streamUrl = "https://mock.yt.test/rate429_then_ok.wav",
                            format = AudioFormat.OPUS,
                            bitrateKbps = 160,
                            sampleRateHz = 48000,
                            mimeType = "audio/wav",
                            durationMs = 2000L,
                            artworkUrl = null
                        )
                    )
                    else -> Result.failure(
                        PermanentYouTubeTrackException(PlaybackErrorKind.UNAVAILABLE_PERMANENT, "Video riêng tư")
                    )
                }
            }
        }

        val controller = createController(fakeResolver)
        try {
            // Queue: permanent error -> 429 retry -> succeeds
            val badPerm = ytTrack("yt_perm_age", "Age Restricted Song")
            val retry429Ok = ytTrack("yt_rate429_ok", "Rate Limited Then Ok")
            controller.playQueue(listOf(badPerm, retry429Ok), startIndex = 0)

            waitUntil(5_000L) {
                controller.playbackState.value.currentTrack?.id == retry429Ok.id &&
                    controller.playbackState.value.isPlaying
            }
            assertEquals(
                "Permanent unavailable track must NOT waste retry calls",
                1,
                extractionCounts["perm_age"]?.get()
            )
            assertTrue("HTTP 429 should recover after retry", rateLimitAttempts.get() >= 2)

            // Queue of 4 unplayable timeout tracks must stop at consecutive cap (3) instead of looping forever
            val brokenQueue = listOf(
                ytTrack("yt_timeout_track", "Timeout 1"),
                ytTrack("yt_perm_1", "Broken 2"),
                ytTrack("yt_perm_2", "Broken 3"),
                ytTrack("yt_perm_3", "Broken 4")
            )
            controller.playQueue(brokenQueue, startIndex = 0)
            waitUntil(5_000L) {
                !controller.playbackState.value.isBuffering &&
                    !controller.playbackState.value.isPlaying &&
                    !controller.playbackState.value.errorMessage.isNullOrBlank()
            }
            assertTrue(
                "Timeout track must cap retries at <= 1 + MAX_RETRY_ATTEMPTS",
                (extractionCounts["timeout_track"]?.get() ?: 0) <= DualPlayerCrossfadeController.MAX_RETRY_ATTEMPTS + 1
            )
            assertEquals("Should halt on 3rd failure without advancing to 4th broken item", 2, controller.playbackState.value.currentIndex)
            controller.stopPlayback()
        } finally {
            controller.release()
        }
    }

    @Test
    fun group5NetworkOutageSuspendsCleanlyAndWifiToCellularHandoffResumesWithoutDuplicates() = runBlocking {
        val wavBytes = createTestWavBytes(durationMs = 2500)
        proxyManager.streamHttpClientForTesting = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (!fakeNetworkMonitor.isConnected()) {
                    throw java.net.UnknownHostException("offline")
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "audio/wav")
                    .header("Content-Length", wavBytes.size.toString())
                    .body(wavBytes.toResponseBody("audio/wav".toMediaType()))
                    .build()
            }
            .build()

        val resolveCalls = AtomicInteger(0)
        val fakeResolver = object : YouTubeAudioStreamResolver {
            override suspend fun resolveAudioStream(
                videoUrlOrId: String,
                allowRetry: Boolean,
                forceRefresh: Boolean
            ): Result<ResolvedYouTubeStream> {
                if (!fakeNetworkMonitor.isConnected()) {
                    return Result.failure(java.net.UnknownHostException("offline during extract"))
                }
                resolveCalls.incrementAndGet()
                return Result.success(
                    ResolvedYouTubeStream(
                        streamUrl = "https://mock.yt.test/network_resume_${videoUrlOrId}.wav",
                        format = AudioFormat.OPUS,
                        bitrateKbps = 160,
                        sampleRateHz = 48000,
                        mimeType = "audio/wav",
                        durationMs = 2500L,
                        artworkUrl = null
                    )
                )
            }
        }

        val controller = createController(fakeResolver)
        try {
            // 1. Start offline -> waits cleanly -> restore on Cellular -> loads once and plays
            fakeNetworkMonitor.setStatus(connected = false, transport = NetworkTransport.NONE)
            val track1 = ytTrack("yt_net_1", "Offline Recover Track")
            val track2 = ytTrack("yt_net_2", "Next Queue Track")
            controller.playQueue(listOf(track1, track2), startIndex = 0)

            waitUntil(1_500L) {
                controller.playbackState.value.isBuffering &&
                    controller.playbackState.value.errorMessage?.contains("Mất kết nối mạng") == true
            }
            assertEquals("Must not hit extractor while offline", 0, resolveCalls.get())

            // Simulate Wi-Fi lost -> Cellular connected
            fakeNetworkMonitor.setStatus(connected = true, transport = NetworkTransport.CELLULAR)
            waitUntil(4_000L) {
                controller.playbackState.value.isPlaying && !controller.playbackState.value.isBuffering
            }
            assertEquals("Restoring network must trigger exactly 1 extraction without duplicate jobs", 1, resolveCalls.get())
            assertEquals(listOf(track1.id, track2.id), controller.playbackState.value.queue.map { it.id })

            // 2. Simulate mid-playback drop while skipping to Track 2, then Cellular restore
            fakeNetworkMonitor.setStatus(connected = false, transport = NetworkTransport.NONE)
            controller.skipToNext()
            waitUntil(2_000L) {
                controller.playbackState.value.currentTrack?.id == track2.id &&
                    controller.playbackState.value.isBuffering &&
                    controller.playbackState.value.errorMessage?.contains("Mất kết nối mạng") == true
            }
            assertEquals("Must not hit extractor while offline on track 2", 1, resolveCalls.get())

            fakeNetworkMonitor.setStatus(connected = true, transport = NetworkTransport.CELLULAR)
            waitUntil(4_000L) {
                controller.playbackState.value.currentTrack?.id == track2.id &&
                    controller.playbackState.value.isPlaying &&
                    !controller.playbackState.value.isBuffering
            }
            assertEquals("Cellular handoff must resolve track 2 exactly once", 2, resolveCalls.get())
            controller.stopPlayback()
        } finally {
            controller.release()
        }
    }

    @Test
    fun group6CrossfadeAbortsCleanlyWhenStandbyFailsAndSwapsSessionCleanlyOnSuccess() = runBlocking {
        settingsDataStore.setCrossfade(CrossfadeOption.TWO_SECONDS)
        val wavLongBytes = createTestWavBytes(durationMs = 4500)
        val wavNextBytes = createTestWavBytes(durationMs = 3000)

        proxyManager.streamHttpClientForTesting = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                if (url.contains("standby_404")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    val bytes = if (url.contains("next")) wavNextBytes else wavLongBytes
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "audio/wav")
                        .header("Content-Length", bytes.size.toString())
                        .body(bytes.toResponseBody("audio/wav".toMediaType()))
                        .build()
                }
            }
            .build()

        var failIncomingCompletely = true
        val fakeResolver = object : YouTubeAudioStreamResolver {
            override suspend fun resolveAudioStream(
                videoUrlOrId: String,
                allowRetry: Boolean,
                forceRefresh: Boolean
            ): Result<ResolvedYouTubeStream> {
                val url = when {
                    videoUrlOrId == "cf_incoming_fail" && failIncomingCompletely -> "https://mock.yt.test/standby_404.wav"
                    videoUrlOrId == "cf_incoming_ok" -> "https://mock.yt.test/next_ok.wav"
                    else -> "https://mock.yt.test/outgoing_ok.wav"
                }
                return Result.success(
                    ResolvedYouTubeStream(
                        streamUrl = url,
                        format = AudioFormat.OPUS,
                        bitrateKbps = 160,
                        sampleRateHz = 48000,
                        mimeType = "audio/wav",
                        durationMs = if (videoUrlOrId.contains("incoming")) 3000L else 4500L,
                        artworkUrl = null
                    )
                )
            }
        }

        val controller = createController(fakeResolver)
        val sessionSwappedCount = AtomicInteger(0)
        var lastSwappedPlayer: Player? = null
        controller.onActivePlayerChanged = { newPlayer ->
            sessionSwappedCount.incrementAndGet()
            lastSwappedPlayer = newPlayer
        }

        try {
            // Case A: Incoming standby track fails with HTTP 404 -> crossfade aborts, outgoing keeps playing cleanly
            val outA = ytTrack("yt_cf_out_1", "Outgoing A").copy(durationMs = 4500L)
            val inFail = ytTrack("yt_cf_incoming_fail", "Failing Standby").copy(durationMs = 3000L)
            controller.playQueue(listOf(outA, inFail), startIndex = 0)
            waitUntil(4_000L) { controller.playbackState.value.isPlaying }

            val initialActive = controller.activePlayer
            // Seek near end of 4.5s track to trigger 2s crossfade window
            controller.seekTo(2_600L)
            advanceLooperMs(900L)

            assertSame("Failed standby must NOT swap active player slot", initialActive, controller.activePlayer)
            assertEquals(1f, controller.activePlayer.volume, 0.01f)
            assertFalse("crossfadeActive must reset cleanly on standby abort", controller.playbackState.value.crossfadeActive)
            assertEquals(0, sessionSwappedCount.get())

            // Case B: Valid standby track completes 2s crossfade & swaps active player slot cleanly
            failIncomingCompletely = false
            val outB = ytTrack("yt_cf_out_2", "Outgoing B").copy(durationMs = 4500L)
            val inOk = ytTrack("yt_cf_incoming_ok", "Healthy Incoming").copy(durationMs = 3000L)
            controller.playQueue(listOf(outB, inOk), startIndex = 0)
            waitUntil(4_000L) { controller.playbackState.value.isPlaying }
            val slotBeforeSwap = controller.activePlayer
            controller.seekTo(2_600L)

            waitUntil(4_000L) {
                controller.playbackState.value.currentTrack?.id == inOk.id &&
                    sessionSwappedCount.get() >= 1
            }
            assertNotSame("Completed crossfade must swap active player slot", slotBeforeSwap, controller.activePlayer)
            assertSame(controller.activePlayer, lastSwappedPlayer)
            assertEquals(1f, controller.activePlayer.volume, 0.01f)
            assertFalse(controller.playbackState.value.crossfadeActive)
            controller.stopPlayback()
        } finally {
            controller.release()
        }
    }

    @Test
    fun reviewRegressionPauseMidCrossfadeAndPendingServiceConnection() = runBlocking {
        settingsDataStore.setCrossfade(CrossfadeOption.TWO_SECONDS)
        val wavLongBytes = createTestWavBytes(durationMs = 5000)
        val wavNextBytes = createTestWavBytes(durationMs = 4000)
        proxyManager.streamHttpClientForTesting = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val bytes = if (url.contains("next")) wavNextBytes else wavLongBytes
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "audio/wav")
                    .header("Content-Length", bytes.size.toString())
                    .body(bytes.toResponseBody("audio/wav".toMediaType()))
                    .build()
            }
            .build()

        val resolveLatch = kotlinx.coroutines.CompletableDeferred<Unit>()
        val fakeResolver = object : YouTubeAudioStreamResolver {
            override suspend fun resolveAudioStream(
                videoUrlOrId: String,
                allowRetry: Boolean,
                forceRefresh: Boolean
            ): Result<ResolvedYouTubeStream> {
                if (videoUrlOrId == "cf_pause_out") {
                    resolveLatch.await()
                }
                val isNext = videoUrlOrId.contains("in")
                return Result.success(
                    ResolvedYouTubeStream(
                        streamUrl = if (isNext) "https://mock.yt.test/next_cf.wav" else "https://mock.yt.test/out_cf.wav",
                        format = AudioFormat.OPUS,
                        bitrateKbps = 160,
                        sampleRateHz = 48000,
                        mimeType = "audio/wav",
                        durationMs = if (isNext) 4000L else 5000L,
                        artworkUrl = null
                    )
                )
            }
        }

        val controller = createController(fakeResolver)
        val sessionConnectCalls = AtomicInteger(0)
        controller.onEnsureMediaSessionConnected = { sessionConnectCalls.incrementAndGet() }

        try {
            val outTrack = ytTrack("yt_cf_pause_out", "Outgoing Crossfade Pause").copy(durationMs = 5000L)
            val inTrack = ytTrack("yt_cf_pause_in", "Incoming Crossfade").copy(durationMs = 4000L)
            controller.playQueue(listOf(outTrack, inTrack), startIndex = 0)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

            // Must connect MediaLibrarySession immediately while stream extraction is still pending
            assertTrue("MediaSession connection must start during pending extraction", sessionConnectCalls.get() >= 1)
            resolveLatch.complete(Unit)

            waitUntil(4_000L) { controller.playbackState.value.isPlaying }
            val slotBefore = controller.activePlayer

            // Enter 2s crossfade window and wait until crossfadeActive becomes true
            controller.seekTo(3_100L)
            waitUntil(4_000L) { controller.playbackState.value.crossfadeActive }

            // User taps pause mid-crossfade -> must abort crossfade immediately, keep outgoing active, release locks, stay paused
            controller.togglePlayPause()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

            assertSame("Aborted crossfade on pause must keep outgoing active", slotBefore, controller.activePlayer)
            assertFalse("crossfadeActive must clear immediately on pause", controller.playbackState.value.crossfadeActive)
            assertFalse("isPlaying must be false after mid-crossfade pause", controller.playbackState.value.isPlaying)
            assertTrue("userPaused must stay true", controller.isUserPausedForTest())
            assertEquals(1f, controller.activePlayer.volume, 0.01f)
            assertFalse("WakeLock must release on mid-crossfade pause", controller.isWakeLockActiveForTest())
            assertFalse("WifiLock must release on mid-crossfade pause", controller.isWifiLockActiveForTest())

            advanceLooperMs(350L)
            assertFalse("Mid-crossfade pause must never auto-resume", controller.playbackState.value.isPlaying)
            assertSame(slotBefore, controller.activePlayer)
            controller.stopPlayback()
        } finally {
            controller.release()
        }
    }

    private val rateLimitAttempts = AtomicInteger(0)

    private suspend fun advanceLooperMs(totalMs: Long) {
        var remaining = totalMs
        while (remaining > 0L) {
            val step = minOf(25L, remaining)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(step, TimeUnit.MILLISECONDS)
            delay(10L)
            remaining -= step
        }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private suspend fun waitUntil(timeoutMs: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(25, TimeUnit.MILLISECONDS)
            if (condition()) return
            delay(15L)
        }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        if (!condition()) {
            val logs = logger.exportFormattedLogs()
            org.junit.Assert.fail("Condition timed out after ${timeoutMs}ms. Logs:\n$logs")
        }
    }

    private fun createController(fakeResolver: YouTubeAudioStreamResolver): DualPlayerCrossfadeController {
        val ytRepo = YouTubeMusicRepository(proxyManager, db.trackDao(), logger)
        return DualPlayerCrossfadeController(
            context = context,
            telegramCore = telegramCore,
            telegramFileResolver = telegramResolver,
            cacheManager = cacheManager,
            youTubeRepository = ytRepo,
            trackDao = db.trackDao(),
            settingsDataStore = settingsDataStore,
            playlistManager = playlistManager,
            proxyManager = proxyManager,
            logger = logger,
            networkMonitor = fakeNetworkMonitor,
            streamResolverOverride = fakeResolver,
            resolveTimeoutMs = 2_000L,
            bufferingStallTimeoutMs = 600L,
            retryBaseDelayMs = 25L,
            networkRestoreWaitTimeoutMs = 3_000L,
            crossfadeReadyTimeoutMs = 1_500L
        )
    }

    private fun ytTrack(id: String, title: String): Track = Track(
        id = id,
        title = title,
        artist = "Artist",
        album = "YouTube",
        source = MusicSource.YOUTUBE_MUSIC,
        durationMs = 2_200L,
        format = AudioFormat.OPUS,
        youtubeVideoId = id.removePrefix("yt_"),
        streamUri = "https://www.youtube.com/watch?v=${id.removePrefix("yt_")}"
    )

    private class MutableFakeNetworkMonitor : NetworkConnectivityMonitor {
        private val gen = AtomicInteger(0)
        private val _status = MutableStateFlow(NetworkStatus(isConnected = true, transport = NetworkTransport.WIFI, generation = 0L))
        override val status: StateFlow<NetworkStatus> = _status.asStateFlow()
        override fun isConnected(): Boolean = _status.value.isConnected
        override fun refreshCurrentStatus(): NetworkStatus = _status.value
        override fun release() = Unit

        fun setStatus(connected: Boolean, transport: NetworkTransport) {
            _status.value = NetworkStatus(
                isConnected = connected,
                transport = transport,
                generation = gen.incrementAndGet().toLong()
            )
        }
    }
}
