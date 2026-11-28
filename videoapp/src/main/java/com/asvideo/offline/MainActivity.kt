package com.asvideo.offline

import android.Manifest
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.ContentUris
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.util.Rational
import android.util.Size
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Ink = Color(0xFFEAF7F7)
private val Muted = Color(0xFF9DB7C0)
private val Aqua = Color(0xFF73D8FF)
private val Violet = Color(0xFF8B7CFF)
private val Pink = Color(0xFFFF7AC6)
private val Card = Color(0x99263F4A)
private val Stroke = Color(0x558CB8BC)
private val Dark = Color(0xFF0D2029)

data class VideoEntry(val uri: Uri, val name: String, val folder: String, val duration: Long, val size: Long, val date: Long, val album: String = "", val artist: String = "")

private data class PlayOption(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val active: Boolean, val action: () -> Unit)

class MainActivity : ComponentActivity() {
    private val Ink get() = if (effectiveTheme == "light") Color(0xFF07111D) else Color(0xFFEAF7F7)
    private val Muted get() = Ink.copy(alpha = .57f)
    private val Card get() = if (effectiveTheme == "light") Color.White.copy(alpha = .62f) else Color.White.copy(alpha = .105f)
    private val library = mutableStateListOf<VideoEntry>()
    private var controller by mutableStateOf<MediaController?>(null)
    private var selected by mutableStateOf<VideoEntry?>(null)
    private var playerOpen by mutableStateOf(false)
    private var controlsVisible by mutableStateOf(true)
    private var locked by mutableStateOf(false)
    private var fullscreen by mutableStateOf(false)
    private var pip by mutableStateOf(false)
    private var playing by mutableStateOf(false)
    private var position by mutableLongStateOf(0L)
    private var duration by mutableLongStateOf(0L)
    private var speed by mutableFloatStateOf(1f)
    private var resizeMode by mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT)
    private var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    private var shuffle by mutableStateOf(false)
    private var dialog by mutableStateOf("")
    private var subtitleUri: Uri? = null
    private var favorites by mutableStateOf<Set<String>>(emptySet())
    private var theme by mutableStateOf("dark")
    private var effectiveTheme by mutableStateOf("dark")
    private var meshAccent by mutableStateOf("aqua")
    private var visualFilter by mutableStateOf("Original")
    private var abA by mutableLongStateOf(-1L)
    private var abB by mutableLongStateOf(-1L)
    private var muted by mutableStateOf(false)
    private var volumeBeforeMute by mutableIntStateOf(-1)
    private var drawerOpen by mutableStateOf(false)
    private val audioLibrary = mutableStateListOf<VideoEntry>()
    private val srtCache = mutableStateMapOf<String, Boolean>()
    private var audioJob: Job? = null

    // "auto" follows the phone's day/night setting; everything else renders
    // the resolved theme so the UI never has to know about "auto".
    private fun resolveTheme(pref: String): String {
        if (pref != "auto") return pref
        val night = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return if (night == android.content.res.Configuration.UI_MODE_NIGHT_YES) "dark" else "light"
    }

    private fun themeName(value: String) = when (value) {
        "auto" -> "Auto mode"
        "light" -> "Liquid glass · light"
        "amoled" -> "AMOLED black"
        else -> "Liquid glass · dark"
    }

    private fun applyTheme(value: String) { theme = value; prefs.edit().putString("theme", value).apply() }

    // Visual Enhancer presets are tint overlays on the video surface: a real
    // visible colour cast (warm / cool / bright), not a DSP filter.
    private fun visualTint(name: String): Color = when (name) {
        "HDR" -> Color(0xFFEAF6FF).copy(.05f)
        "Clear" -> Color.White.copy(.02f)
        "Ultra Clear" -> Color.White.copy(.06f)
        "Arctic Blue" -> Color(0xFF4DA6FF).copy(.10f)
        "Warm Glow" -> Color(0xFFFFB347).copy(.12f)
        else -> Color.Transparent
    }

    private fun isRecent(entry: VideoEntry) = entry.date > 0 && entry.date > System.currentTimeMillis() / 1000 - 7 * 24 * 3600

    private fun cycleAbRepeat() {
        val at = position
        when {
            abA < 0 -> abA = at
            abB < 0 -> if (at > abA) abB = at
            else -> { abA = -1L; abB = -1L }
        }
    }

    private fun abLabel() = when { abA < 0 -> "AB Repeat"; abB < 0 -> "A set · Tap for B"; else -> "AB Repeat On" }

    private fun toggleMute() {
        if (muted) {
            if (volumeBeforeMute >= 0) audio.setStreamVolume(AudioManager.STREAM_MUSIC, volumeBeforeMute, 0)
            muted = false
        } else {
            volumeBeforeMute = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            muted = true
        }
    }

    // SRT badge: probe MediaStore for a same-name .srt/.vtt/.ass sibling file,
    // cached per URI so each row only queries once.
    private fun checkSrt(video: VideoEntry) {
        val key = video.uri.toString()
        if (srtCache.containsKey(key)) return
        srtCache[key] = false
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                try {
                    val stem = video.name.substringBeforeLast('.')
                    val uri = MediaStore.Files.getContentUri("external")
                    val sel = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
                    listOf("srt", "vtt", "ass").any { ext ->
                        contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), sel, arrayOf("$stem.$ext"), null)?.use { it.moveToFirst() } == true
                    }
                } catch (_: Exception) { false }
            }
            srtCache[key] = found
        }
    }

    private fun scanAudio() {
        audioJob?.cancel()
        audioJob = lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                val result = mutableListOf<VideoEntry>()
                val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DATE_ADDED,
                    MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
                try {
                    contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, null, null, MediaStore.Audio.Media.DATE_ADDED + " DESC")?.use { c ->
                        while (c.moveToNext()) {
                            val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                            result.add(VideoEntry(uri, c.getString(1) ?: "Song", c.getString(7) ?: "Music",
                                c.getLong(4), c.getLong(5), c.getLong(6), album = c.getString(2) ?: "Unknown album", artist = c.getString(3) ?: "Unknown artist"))
                        }
                    }
                } catch (e: Exception) { Log.w("ASVideo", "Audio scan", e) }
                result
            }
            audioLibrary.clear(); audioLibrary.addAll(found)
            Log.d("ASVideoTest", "AUDIO_SCAN:" + found.size)
        }
    }
    private var subtitleSize by mutableFloatStateOf(.0533f)
    private var subtitleYellow by mutableStateOf(false)
    private var subtitleDelay by mutableIntStateOf(0)
    private var originalSubtitle: Uri? = null
    private var soundMode by mutableStateOf("Off")
    private var zoom by mutableFloatStateOf(1f)
    private var backgroundAudio by mutableStateOf(true)
    private var playbackError by mutableStateOf("")
    private var loading by mutableStateOf(false)
    private var sleepJob: Job? = null
    private var vaultUnlocked by mutableStateOf(false)
    private var vaultBusy by mutableStateOf(false)
    private var vaultEntries by mutableStateOf<List<PrivateVault.Entry>>(emptyList())
    private var privatePlaying = false
    private var externalPicker = false
    private val vault by lazy { PrivateVault(this) }
    private var lastResumeSave = 0L
    private var scanJob: Job? = null
    private var refreshJob: Job? = null
    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshJob?.cancel()
            refreshJob = lifecycleScope.launch { delay(350); scanVideos() }
        }
    }
    private val unlockVault = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        externalPicker = false
        if (result.resultCode == RESULT_OK) {
            vaultUnlocked = true
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            vaultEntries = vault.entries()
            dialog = "vault"
        }
    }
    private val importPrivate = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        externalPicker = false
        if (uri != null && vaultUnlocked) {
            val name = queryName(uri) ?: "Private video"
            vaultBusy = true
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) { vault.importVideo(uri, name) }
                    vaultEntries = vault.entries()
                } catch (e: Exception) { playbackError = "Could not save private copy. Check available storage." }
                finally { vaultBusy = false }
            }
        }
    }
    private var gestureText by mutableStateOf("")
    private var sleepMinutes by mutableIntStateOf(0)
    private var seekPreview by mutableFloatStateOf(-1f)
    private val prefs by lazy { getSharedPreferences("as_video", MODE_PRIVATE) }
    private var future: ListenableFuture<MediaController>? = null
    private var pendingVideo: VideoEntry? = null
    private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { scanVideos(); scanAudio() }
    private val pickVideo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            val name = queryName(uri) ?: "Selected video"
            val entry = VideoEntry(uri, name, "Opened files", 0, 0, System.currentTimeMillis())
            if (library.none { it.uri == uri }) library.add(0, entry)
            val saved = prefs.getStringSet("opened", emptySet()).orEmpty().toMutableSet()
            saved.add(uri.toString() + "|" + name.replace("|", " "))
            prefs.edit().putStringSet("opened", saved).apply()
            playVideo(entry)
        }
    }
    private val pickSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            originalSubtitle = uri; subtitleDelay = 0
            subtitleUri = uri
            reloadWithSubtitle()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge so the liquid-glass mesh shows behind the system bars.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        favorites = prefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
        theme = prefs.getString("theme", "dark") ?: "dark"
        meshAccent = prefs.getString("meshAccent", "aqua") ?: "aqua"
        visualFilter = prefs.getString("visualFilter", "Original") ?: "Original"
        effectiveTheme = resolveTheme(theme)
        backgroundAudio = prefs.getBoolean("backgroundAudio", true)
        subtitleSize = prefs.getFloat("subtitleSize", .0533f)
        subtitleYellow = prefs.getBoolean("subtitleYellow", false)
        soundMode = prefs.getString("soundMode", "Off") ?: "Off"
        vault.clearCache()
        contentResolver.registerContentObserver(Uri.parse("content://media"), true, mediaObserver)
        connect()
        requestLibraryPermission()
        setContent { MaterialTheme(colorScheme = if (effectiveTheme == "light") lightColorScheme(primary = Color(0xFF168BB5), onSurface = Ink, surface = Color(0xFFF0F8FF)) else darkColorScheme(primary = Aqua, onSurface = Ink, surface = Dark)) { App() } }
        intent?.let(::handleOpenIntent)
        lifecycleScope.launch {
            while (isActive) {
                controller?.let { p ->
                    position = p.currentPosition.coerceAtLeast(0)
                    duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
                    playing = p.isPlaying
                    if (abA >= 0 && abB > abA && p.isPlaying && position >= abB) p.seekTo(abA)
                    if (p.isPlaying && position > 1000 && !privatePlaying && System.currentTimeMillis() - lastResumeSave > 5000) {
                        saveResume(); lastResumeSave = System.currentTimeMillis()
                    }
                }
                val deadline = prefs.getLong("sleepDeadline", 0)
                sleepMinutes = if (deadline > System.currentTimeMillis()) ((deadline - System.currentTimeMillis() + 59999) / 60000).toInt() else 0
                delay(350)
            }
        }
        if (intent.getBooleanExtra("smokeTest", false) && (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            lifecycleScope.launch {
                val readyUntil = System.currentTimeMillis() + 30000
                while ((library.isEmpty() || controller == null) && System.currentTimeMillis() < readyUntil) { delay(500) }
                Log.d("ASVideoTest", "VIDEO_LIBRARY:" + library.size)
                if (library.isNotEmpty()) playVideo(library[0])
                delay(7000)
                Log.d("ASVideoTest", "VIDEO_STATE:controller=" + (controller != null) + ",state=" + controller?.playbackState +
                    ",playWhenReady=" + controller?.playWhenReady + ",index=" + controller?.currentMediaItemIndex +
                    ",buffered=" + controller?.bufferedPosition + ",position=" + controller?.currentPosition)
                Log.d("ASVideoTest", if (controller?.isPlaying == true) "VIDEO_PLAY_PASS" else "VIDEO_PLAY_FAIL")
                Log.d("ASVideoTest", if (playerOpen) "VIDEO_UI_PASS" else "VIDEO_UI_FAIL")
                val p = controller ?: return@launch
                p.pause(); delay(500)
                Log.d("ASVideoTest", if (!p.isPlaying) "VIDEO_PAUSE_PASS" else "VIDEO_PAUSE_FAIL")
                p.seekTo(2000); delay(1000)
                Log.d("ASVideoTest", if (kotlin.math.abs(p.currentPosition - 2000) < 750) "VIDEO_SEEK_PASS" else "VIDEO_SEEK_FAIL")
                p.setPlaybackSpeed(1.5f); delay(300)
                Log.d("ASVideoTest", if (p.playbackParameters.speed == 1.5f) "VIDEO_SPEED_PASS" else "VIDEO_SPEED_FAIL")
                selected?.let { video ->
                    toggleFavorite(video)
                    Log.d("ASVideoTest", if (favorites.contains(video.uri.toString())) "VIDEO_FAVORITE_PASS" else "VIDEO_FAVORITE_FAIL")
                    toggleFavorite(video); saveResume()
                    Log.d("ASVideoTest", if (prefs.getLong("resume_" + video.uri, 0) > 0) "VIDEO_RESUME_PASS" else "VIDEO_RESUME_FAIL")
                    val vaultOk = withContext(Dispatchers.IO) {
                        try {
                            val entry = vault.importVideo(video.uri, video.name)
                            val opened = vault.open(entry)
                            val original = contentResolver.openInputStream(video.uri)!!.use { it.readBytes() }
                            val decoded = java.io.File(opened.path!!).readBytes()
                            vault.clearCache()
                            original.contentEquals(decoded)
                        } catch (e: Exception) { Log.e("ASVideo", "Vault smoke test", e); false }
                    }
                    Log.d("ASVideoTest", if (vaultOk) "VIDEO_VAULT_PASS" else "VIDEO_VAULT_FAIL")
                }
                val subtitleOk = withContext(Dispatchers.IO) {
                    val source = java.io.File(cacheDir, "timing_test.srt").apply { writeText("1\n00:00:01,000 --> 00:00:03,000\nCaption\n") }
                    val adjusted = SubtitleTiming.shift(this@MainActivity, Uri.fromFile(source), "srt", 500)
                    java.io.File(adjusted.path!!).readText().contains("00:00:01,500 --> 00:00:03,500") &&
                        source.readText().contains("00:00:01,000")
                }
                Log.d("ASVideoTest", if (subtitleOk) "VIDEO_SUBTITLE_PASS" else "VIDEO_SUBTITLE_FAIL")
                startSleep(5); startSleep(0)
                Log.d("ASVideoTest", if (prefs.getLong("sleepDeadline", -1) == 0L) "VIDEO_TIMER_PASS" else "VIDEO_TIMER_FAIL")
                val oldVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val testVolume = if (oldVolume > 0) oldVolume - 1 else 1.coerceAtMost(maxVolume)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, testVolume, 0); delay(200)
                Log.d("ASVideoTest", if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == testVolume) "VIDEO_VOLUME_PASS" else "VIDEO_VOLUME_FAIL")
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, oldVolume, 0)
                p.setPlaybackSpeed(1f); p.play(); delay(500)
                val backgroundPosition = p.currentPosition
                moveTaskToBack(true); delay(1200)
                Log.d("ASVideoTest", if (p.isPlaying && p.currentPosition > backgroundPosition) "VIDEO_BACKGROUND_PASS" else "VIDEO_BACKGROUND_FAIL")
                p.pause()
                Log.d("ASVideoTest", "VIDEO_BACKGROUND_DONE")
                theme = "light"; delay(600); theme = "dark"
                toggleFullscreen(); controlsVisible = true; delay(1500)
                Log.d("ASVideoTest", if (fullscreen) "VIDEO_FULLSCREEN_PASS" else "VIDEO_FULLSCREEN_FAIL")
                p.setPlaybackSpeed(1f)
                toggleFullscreen(); controlsVisible = true
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleOpenIntent(intent) }
    private fun handleOpenIntent(intent: Intent) {
        val uri = intent.data ?: return
        if (intent.action != Intent.ACTION_VIEW) return
        val entry = VideoEntry(uri, queryName(uri) ?: "Opened video", "Opened files", 0, 0, System.currentTimeMillis())
        if (library.none { it.uri == uri }) library.add(0, entry)
        playVideo(entry)
    }

    private fun queryName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: Exception) { null }

    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            Log.e("ASVideo", "Playback error " + error.errorCodeName, error)
            playbackError = "This video could not play (" + error.errorCodeName + "). Try another file or check device codec support."
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            selected = library.firstOrNull { it.uri.toString() == mediaItem?.mediaId } ?: selected
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                subtitleUri = null; originalSubtitle = null; subtitleDelay = 0
            }
            zoom = 1f
            if (!privatePlaying && selected != null) {
                prefs.edit().putLong("watched_" + selected!!.uri, System.currentTimeMillis()).apply()
            }
        }
        override fun onPlaybackStateChanged(playbackState: Int) {
            Log.d("ASVideoTest", "VIDEO_STATE_CHANGE:" + playbackState)
            loading = playbackState == Player.STATE_BUFFERING
            if (playbackState == Player.STATE_ENDED && !privatePlaying) selected?.let { prefs.edit().putLong("resume_" + it.uri, 0).apply() }
            if (playbackState == Player.STATE_READY) duration = controller?.duration?.coerceAtLeast(0) ?: 0
        }
    }

    private fun connect() {
        val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, VideoService::class.java))).buildAsync()
        future = f
        f.addListener({
            try {
                controller = f.get().also { it.addListener(playerListener) }
                val p = controller
                playing = p?.isPlaying == true
                selected = library.firstOrNull { it.uri.toString() == p?.currentMediaItem?.mediaId } ?: selected
                pendingVideo?.let { video -> pendingVideo = null; playVideo(video) }
            } catch (e: Exception) { Log.e("ASVideo", "Session connection failed", e) }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun requestLibraryPermission() {
        val required = if (Build.VERSION.SDK_INT >= 34)
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.READ_MEDIA_AUDIO)
        else if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        val fullPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        val partialPermission = Build.VERSION.SDK_INT >= 34 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        if (ContextCompat.checkSelfPermission(this, fullPermission) != PackageManager.PERMISSION_GRANTED && !partialPermission)
            permission.launch(required)
        else { scanVideos(); scanAudio() }
    }

    private fun scanVideos() {
        scanJob?.cancel()
        scanJob = lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                val result = mutableListOf<VideoEntry>()
                val columns = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.BUCKET_DISPLAY_NAME, MediaStore.Video.Media.DURATION,
                    MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED)
                try {
                    contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, columns, null, null, MediaStore.Video.Media.DATE_ADDED + " DESC")?.use { c ->
                        while (c.moveToNext()) {
                            val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                            result.add(VideoEntry(uri, c.getString(1) ?: "Video", c.getString(2) ?: "Videos",
                                c.getLong(3), c.getLong(4), c.getLong(5)))
                        }
                    }
                } catch (e: Exception) { Log.w("ASVideo", "Media scan", e) }
                result
            }
            val opened = prefs.getStringSet("opened", emptySet()).orEmpty().mapNotNull {
                val pair = it.split("|", limit = 2)
                if (pair.size == 2) VideoEntry(Uri.parse(pair[0]), pair[1], "Opened files", 0, 0, 0) else null
            }
            val merged = (opened + found).distinctBy { it.uri }
            library.clear(); library.addAll(merged)
            Log.d("ASVideoTest", "VIDEO_SCAN:" + merged.size)
            controller?.currentMediaItem?.let { item -> selected = library.firstOrNull { it.uri.toString() == item.mediaId } ?: selected }
        }
    }

    private fun item(video: VideoEntry, subtitle: Uri? = null): MediaItem {
        val builder = MediaItem.Builder().setUri(video.uri).setMediaId(video.uri.toString())
            .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(video.name).build())
        if (subtitle != null) {
            val extension = (queryName(subtitle) ?: subtitle.toString()).substringAfterLast('.', "").lowercase()
            val mime = when (extension) { "vtt" -> MimeTypes.TEXT_VTT; "ass", "ssa" -> MimeTypes.TEXT_SSA; else -> MimeTypes.APPLICATION_SUBRIP }
            builder.setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(subtitle).setMimeType(mime)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()))
        }
        return builder.build()
    }

    private fun playVideo(video: VideoEntry) {
        saveResume()
        if (privatePlaying) { controller?.stop(); privatePlaying = false; vault.clearCache(); window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        selected = video; playerOpen = true; controlsVisible = true; locked = false; subtitleUri = null; originalSubtitle = null; subtitleDelay = 0
        playbackError = ""; zoom = 1f; abA = -1L; abB = -1L
        prefs.edit().putLong("watched_" + video.uri, System.currentTimeMillis()).apply()
        val p = controller ?: run { pendingVideo = video; return }
        val list = (library.toList() + video).distinctBy { it.uri }
        val index = list.indexOfFirst { it.uri == video.uri }.coerceAtLeast(0)
        p.setMediaItems(list.map(::item), index, prefs.getLong("resume_" + video.uri, 0L))
        p.setPlaybackSpeed(speed); p.shuffleModeEnabled = shuffle; p.repeatMode = repeatMode
        p.prepare(); p.play()
    }

    private fun reloadWithSubtitle() {
        val p = controller ?: return
        val video = selected ?: return
        val index = p.currentMediaItemIndex
        if (index < 0) return
        val at = p.currentPosition.coerceAtLeast(0)
        val wasPlaying = p.isPlaying
        p.replaceMediaItem(index, item(video, subtitleUri))
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        p.seekTo(index, at)
        p.prepare()
        if (wasPlaying) p.play()
    }

    private fun adjustSubtitle(milliseconds: Int) {
        val source = originalSubtitle
        if (source == null) { playbackError = "Choose an external SRT or VTT subtitle first."; return }
        val extension = (queryName(source) ?: source.toString()).substringAfterLast('.', "").lowercase()
        if (extension != "srt" && extension != "vtt") { playbackError = "Timing adjustment supports external SRT and VTT subtitles."; return }
        subtitleDelay = milliseconds.coerceIn(-10000, 10000)
        lifecycleScope.launch {
            try {
                subtitleUri = withContext(Dispatchers.IO) { SubtitleTiming.shift(this@MainActivity, source, extension, subtitleDelay.toLong()) }
                reloadWithSubtitle()
            } catch (e: Exception) { playbackError = "Could not read this subtitle file." }
        }
    }

    private fun saveResume() {
        if (privatePlaying) return
        val p = controller ?: return
        val uri = p.currentMediaItem?.mediaId ?: return
        val at = if (p.playbackState == Player.STATE_ENDED) 0L else p.currentPosition.coerceAtLeast(0)
        prefs.edit().putLong("resume_" + uri, at).apply()
    }

    private fun openVault() {
        val manager = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        val intent = manager.createConfirmDeviceCredentialIntent("Private videos", "Unlock with your phone PIN, password or pattern")
        if (intent != null) { externalPicker = true; unlockVault.launch(intent) }
        else playbackError = "Set a screen lock on your phone to use Private videos."
    }

    private fun openPrivate(entry: PrivateVault.Entry) {
        if (!vaultUnlocked || vaultBusy) return
        vaultBusy = true
        saveResume(); controller?.stop()
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { vault.open(entry) }
                if (!vaultUnlocked) { vault.clearCache(); return@launch }
                privatePlaying = true; selected = VideoEntry(uri, entry.name, "Private videos", 0, entry.size, 0)
                controller?.setMediaItem(item(selected!!)); controller?.prepare(); controller?.play()
                dialog = ""; playerOpen = true
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } catch (e: Exception) { playbackError = "Could not open this private video. Check available storage." }
            finally { vaultBusy = false }
        }
    }

    private fun closePlayer() {
        saveResume()
        if (privatePlaying) {
            controller?.stop(); privatePlaying = false; vault.clearCache()
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        playerOpen = false
    }

    override fun onStop() {
        saveResume()
        if (externalPicker) { super.onStop(); return }
        vaultUnlocked = false
        if (dialog == "vault") dialog = ""
        if (privatePlaying) closePlayer()
        else if (!pip && !backgroundAudio) controller?.pause()
        super.onStop()
    }

    private fun startSleep(minutes: Int) {
        sleepMinutes = minutes
        prefs.edit().putLong("sleepDeadline", if (minutes > 0) System.currentTimeMillis() + minutes * 60000L else 0).apply()
    }

    private fun toggleFullscreen() {
        fullscreen = !fullscreen
        requestedOrientation = if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val bars = WindowInsetsControllerCompat(window, window.decorView)
        if (fullscreen) bars.hide(WindowInsetsCompat.Type.systemBars())
        else bars.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(controller?.videoSize?.let { size -> if (size.width > 0 && size.height > 0) Rational(size.width, size.height) else Rational(16, 9) } ?: Rational(16, 9)).build())
            } catch (e: Exception) { Log.w("ASVideo", "PiP", e) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pip = isInPictureInPictureMode
    }

    override fun onResume() {
        super.onResume()
        val full = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        val partial = Build.VERSION.SDK_INT >= 34 && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        if (ContextCompat.checkSelfPermission(this, full) == PackageManager.PERMISSION_GRANTED || partial) { scanVideos(); scanAudio() }
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(mediaObserver)
        refreshJob?.cancel(); scanJob?.cancel(); audioJob?.cancel()
        saveResume()
        sleepJob?.cancel()
        controller?.removeListener(playerListener)
        future?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }

    @Composable private fun App() {
        val systemDark = isSystemInDarkTheme()
        LaunchedEffect(theme, systemDark) { effectiveTheme = resolveTheme(theme) }
        BackHandler(playerOpen || dialog.isNotEmpty() || drawerOpen) {
            when {
                drawerOpen -> drawerOpen = false
                dialog.isNotEmpty() -> dialog = ""
                locked -> locked = false
                fullscreen -> toggleFullscreen()
                else -> closePlayer()
            }
        }
        LaunchedEffect(controlsVisible, playing, locked, gestureText) {
            if (controlsVisible && playing && !locked && gestureText.isEmpty()) { delay(4000); controlsVisible = false }
        }
        CompositionLocalProvider(LocalContentColor provides Ink) {
        Box(Modifier.fillMaxSize()) {
            MeshBackground()
            AnimatedContent(targetState = playerOpen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { open ->
                if (open) PlayerScreen() else LibraryScreen()
            }
            androidx.compose.animation.AnimatedVisibility(visible = drawerOpen,
                enter = fadeIn() + slideInHorizontally { it },
                exit = fadeOut() + slideOutHorizontally { it }) {
                GlassDrawer()
            }
            if (dialog.isNotEmpty()) Options()
            if (playbackError.isNotEmpty()) AlertDialog(onDismissRequest = { playbackError = "" },
                title = { Text("A PLAYER") }, text = { Text(playbackError) },
                confirmButton = { TextButton(onClick = { playbackError = "" }) { Text("OK") } })
        }
        }
    }

    @Composable private fun LibraryScreen() {
        var query by remember { mutableStateOf("") }
        var section by remember { mutableStateOf("Video") }
        var videoTab by remember { mutableStateOf("All") }
        var musicTab by remember { mutableStateOf("Songs") }
        var sort by remember { mutableStateOf("Recent") }
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).shadow(12.dp, RoundedCornerShape(16.dp), spotColor = Aqua.copy(alpha = .45f))
                    .background(Brush.linearGradient(listOf(Aqua, Violet)), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.PlayCircle, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text("A PLAYER", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text("YOUR OFFLINE CINEMA", color = Muted, fontSize = 10.sp, letterSpacing = 1.4.sp)
                }
                CircleButton(Icons.Default.Menu, "Menu") { drawerOpen = true }
                Spacer(Modifier.width(6.dp))
                CircleButton(Icons.Default.Settings, "Settings") { dialog = "settings" }
                Spacer(Modifier.width(6.dp))
                CircleButton(Icons.Default.Add, "Open video") { pickVideo.launch(arrayOf("video/*")) }
            }
            Spacer(Modifier.height(33.dp))
            val headline = when (section) {
                "Music" -> "Your music," to "always with you."
                "Playlist" -> "Your playlists," to "saved for later."
                else -> "Your moments," to "beautifully played."
            }
            Text(headline.first, color = Ink, fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
            Text(headline.second, style = TextStyle(brush = Brush.linearGradient(listOf(Aqua, Violet, Pink)),
                fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(20.dp))
            Glass {
                Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(30.dp).background(Brush.linearGradient(listOf(Aqua, Violet)), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Search, null, tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    TextField(value = query, onValueChange = { query = it }, modifier = Modifier.weight(1f),
                        singleLine = true, placeholder = { Text(when (section) {
                            "Music" -> "Search songs, albums, artists"
                            "Playlist" -> "Search favorites & history"
                            else -> "Search videos or folders" }, fontSize = 14.sp, color = Muted) },
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedTextColor = Ink, cursorColor = Aqua))
                }
            }
            Spacer(Modifier.height(22.dp))
            when (section) {
                "Music" -> MusicLibraryContent(query, musicTab) { musicTab = it }
                "Playlist" -> PlaylistContent(query)
                else -> VideoLibraryContent(query, videoTab, { videoTab = it }, sort) { sort = it }
            }
        }
            FloatingTabBar(section) { section = it }
        }
    }

    // Video section: filter chips (Privacy / All Videos / Folders / Downloader),
    // folder count + sort, then videos or expandable glass folder rows.
    @Composable private fun VideoLibraryContent(query: String, videoTab: String, onVideoTab: (String) -> Unit, sort: String, onSort: (String) -> Unit) {
        val filtered = library.filter {
            it.name.contains(query, true) || it.folder.contains(query, true)
        }.let { list ->
            when (sort) {
                "Name" -> list.sortedBy { it.name.lowercase() }
                "Duration" -> list.sortedByDescending { it.duration }
                else -> list.sortedByDescending { it.date }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip("Privacy", Icons.Default.Lock, false) { openVault() }
            FilterChip("All Videos", Icons.Default.VideoLibrary, videoTab == "All") { onVideoTab("All") }
            FilterChip("Folders", Icons.Default.FolderOpen, videoTab == "Folders") { onVideoTab("Folders") }
            FilterChip("Downloader", Icons.Default.Download, false) { pickVideo.launch(arrayOf("video/*")) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (videoTab == "Folders") filtered.groupBy { it.folder }.size.toString() + " FOLDERS" else "Local videos",
                color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { onSort(when (sort) { "Recent" -> "Name"; "Name" -> "Duration"; else -> "Recent" }) }) {
                Icon(Icons.Default.Sort, null, tint = Aqua, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text(sort, color = Aqua, fontSize = 12.sp)
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 118.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (videoTab == "Folders") {
                val groups = filtered.groupBy { it.folder }
                if (groups.isEmpty()) item { EmptyLibrary() }
                groups.forEach { (name, videos) ->
                    item(key = name) {
                        var expanded by remember { mutableStateOf(false) }
                        Glass {
                            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(44.dp).background(Brush.linearGradient(listOf(Aqua, Violet)), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.FolderOpen, null, tint = Color.White, modifier = Modifier.size(23.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(name, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(videos.size.toString() + " videos", color = Muted, fontSize = 11.sp)
                                }
                                if (videos.any { isRecent(it) }) NewBadge()
                                Spacer(Modifier.width(8.dp))
                                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = Muted, modifier = Modifier.size(20.dp))
                            }
                        }
                        if (expanded) videos.forEach { VideoRow(it, favorites.contains(it.uri.toString())) }
                    }
                }
            } else {
                if (filtered.isEmpty()) item { EmptyLibrary() }
                items(filtered, key = { it.uri.toString() }) { item -> VideoRow(item, favorites.contains(item.uri.toString())) }
            }
        }
    }

    @Composable private fun FilterChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, active: Boolean, click: () -> Unit) {
        val shape = RoundedCornerShape(20.dp)
        Box(Modifier.iosGlass(shape, effectiveTheme == "light").clip(shape).clickable(onClick = click)
            .then(if (active) Modifier.background(Brush.linearGradient(listOf(Aqua.copy(.55f), Violet.copy(.55f))), shape) else Modifier)
            .padding(horizontal = 14.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = if (active) Color.White else Aqua, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, color = if (active) Color.White else Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    @Composable private fun NewBadge() {
        Box(Modifier.background(Brush.linearGradient(listOf(Color(0xFFFF5A5A), Color(0xFFFF2E63))), RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 3.dp)) {
            Text("NEW", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }

    @Composable private fun SrtBadge() {
        Box(Modifier.border(1.dp, Color(0xFF7EE787).copy(alpha = .8f), RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 3.dp)) {
            Text("SRT", color = Color(0xFF7EE787), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }

    // Music tab: SONGS / FOLDERS / ALBUMS / ARTISTS over the device audio
    // library, played through the same player as videos.
    @Composable private fun MusicLibraryContent(query: String, musicTab: String, onMusicTab: (String) -> Unit) {
        val filtered = audioLibrary.filter {
            it.name.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) || it.folder.contains(query, true)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Songs", "Folders", "Albums", "Artists").forEach { name ->
                Pill(name, musicTab == name) { onMusicTab(name) }
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 118.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            when (musicTab) {
                "Songs" -> {
                    if (filtered.isEmpty()) item { EmptyMusic() }
                    items(filtered, key = { it.uri.toString() }) { song -> SongRow(song) }
                }
                "Folders" -> {
                    val groups = filtered.groupBy { it.folder }
                    if (groups.isEmpty()) item { EmptyMusic() }
                    groups.forEach { (name, songs) ->
                        item(key = "folder:$name") { MusicGroup(name, songs, listOf(Violet, Pink)) }
                    }
                }
                "Albums" -> {
                    val groups = filtered.groupBy { it.album.ifEmpty { "Unknown album" } }
                    if (groups.isEmpty()) item { EmptyMusic() }
                    groups.forEach { (name, songs) ->
                        item(key = "album:$name") { MusicGroup(name, songs, listOf(Aqua, Violet)) }
                    }
                }
                else -> {
                    val groups = filtered.groupBy { it.artist.ifEmpty { "Unknown artist" } }
                    if (groups.isEmpty()) item { EmptyMusic() }
                    groups.forEach { (name, songs) ->
                        item(key = "artist:$name") { MusicGroup(name, songs, listOf(Pink, Aqua)) }
                    }
                }
            }
        }
    }

    @Composable private fun MusicGroup(name: String, songs: List<VideoEntry>, colors: List<Color>) {
        var expanded by remember { mutableStateOf(false) }
        Glass {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(Brush.linearGradient(colors), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.FolderOpen, null, tint = Color.White, modifier = Modifier.size(23.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(songs.size.toString() + " songs", color = Muted, fontSize = 11.sp)
                }
                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = Muted, modifier = Modifier.size(20.dp))
            }
        }
        if (expanded) songs.forEach { SongRow(it) }
    }

    @Composable private fun SongRow(song: VideoEntry) {
        val isFav = favorites.contains(song.uri.toString())
        Glass {
            Row(Modifier.fillMaxWidth().clickable { playVideo(song) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).background(Brush.linearGradient(listOf(Aqua, Violet)), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.MusicNote, null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.name.substringBeforeLast('.'), color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text((song.artist.ifEmpty { "Unknown artist" }) + " · " + time(song.duration), color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { toggleFavorite(song) }, modifier = Modifier.size(36.dp)) {
                    Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite",
                        tint = if (isFav) Color(0xFFF49C9E) else Muted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    @Composable private fun EmptyMusic() {
        Column(Modifier.fillMaxWidth().padding(top = 55.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.MusicNote, null, tint = Aqua.copy(alpha = .7f), modifier = Modifier.size(46.dp))
            Spacer(Modifier.height(12.dp))
            Text("No music found", color = Ink)
            Spacer(Modifier.height(6.dp))
            Text("Allow audio access or add songs to your device", color = Muted, fontSize = 12.sp)
        }
    }

    // Playlist tab: Favorites and History, videos and songs together.
    @Composable private fun PlaylistContent(query: String) {
        val all = library + audioLibrary
        val favs = all.filter { favorites.contains(it.uri.toString()) }.filter { it.name.contains(query, true) }
        val hist = all.filter { prefs.getLong("watched_" + it.uri, 0) > 0 }
            .sortedByDescending { prefs.getLong("watched_" + it.uri, 0) }
            .filter { it.name.contains(query, true) }
        LazyColumn(contentPadding = PaddingValues(bottom = 118.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item {
                Text("Favorites", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
            }
            if (favs.isEmpty()) item {
                Text("Nothing saved yet — tap the heart on any video or song.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp))
            }
            items(favs, key = { it.uri.toString() }) { entry ->
                if (audioLibrary.any { it.uri == entry.uri }) SongRow(entry) else VideoRow(entry, true)
            }
            item {
                Text("History", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            }
            if (hist.isEmpty()) item {
                Text("Videos and songs you play will show up here.", color = Muted, fontSize = 12.sp)
            }
            items(hist, key = { it.uri.toString() }) { entry ->
                if (audioLibrary.any { it.uri == entry.uri }) SongRow(entry) else VideoRow(entry, favorites.contains(entry.uri.toString()))
            }
        }
    }

    // Floating iOS-style glass tab bar, pinned above the bottom edge:
    // Video / Music / Playlist, active tab a gradient pill.
    @Composable private fun FloatingTabBar(section: String, onSection: (String) -> Unit) {
        val items = listOf(
            "Video" to Icons.Default.Movie,
            "Music" to Icons.Default.MusicNote,
            "Playlist" to Icons.Default.PlaylistPlay
        )
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
            Row(Modifier.iosGlass(RoundedCornerShape(28.dp), effectiveTheme == "light").padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                items.forEach { (name, icon) ->
                    val active = section == name
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable { onSection(name) }
                        .then(if (active) Modifier.background(Brush.linearGradient(listOf(Aqua.copy(.55f), Violet.copy(.55f))), RoundedCornerShape(20.dp)) else Modifier)
                        .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, name, tint = if (active) Color.White else Muted, modifier = Modifier.size(21.dp))
                            Spacer(Modifier.height(2.dp))
                            Text(name, color = if (active) Color.White else Muted, fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    }

    @Composable private fun EmptyLibrary() {
        Column(Modifier.fillMaxWidth().padding(top = 55.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.VideoLibrary, null, tint = Aqua.copy(alpha=.7f), modifier = Modifier.size(46.dp))
            Spacer(Modifier.height(12.dp))
            Text("No videos here yet", color = Ink)
            Spacer(Modifier.height(6.dp))
            Text("Allow access or open a video file", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(13.dp))
            Pill("Open file", true) { pickVideo.launch(arrayOf("video/*")) }
            TextButton(onClick = { requestLibraryPermission() }) { Text("Scan device", color = Aqua) }
        }
    }

    @Composable private fun VideoRow(video: VideoEntry, favorite: Boolean) {
        LaunchedEffect(video.uri) { checkSrt(video) }
        Glass {
            Row(Modifier.fillMaxWidth().clickable { playVideo(video) }.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(92.dp).height(62.dp).clip(RoundedCornerShape(13.dp))
                    .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.5f), Color.White.copy(.08f))), RoundedCornerShape(13.dp))) {
                    VideoThumb(video, Modifier.fillMaxSize())
                    Box(Modifier.align(Alignment.BottomEnd).padding(4.dp)
                        .background(Color.Black.copy(.55f), RoundedCornerShape(7.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                        Text(time(video.duration), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(video.name.substringBeforeLast('.'), color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                    Spacer(Modifier.height(5.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(video.folder, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        if (isRecent(video)) { Spacer(Modifier.width(6.dp)); NewBadge() }
                        if (srtCache[video.uri.toString()] == true) { Spacer(Modifier.width(6.dp)); SrtBadge() }
                    }
                }
                IconButton(onClick = { toggleFavorite(video) }, modifier = Modifier.size(36.dp)) {
                    Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite",
                        tint = if (favorite) Color(0xFFF49C9E) else Muted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    @Composable private fun VideoThumb(video: VideoEntry, modifier: Modifier) {
        val context = LocalContext.current
        var bitmap by remember(video.uri) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(video.uri) {
            bitmap = withContext(Dispatchers.IO) {
                try {
                    if (Build.VERSION.SDK_INT >= 29 && video.uri.scheme == "content") context.contentResolver.loadThumbnail(video.uri, Size(256, 160), null)
                    else {
                        val retriever = android.media.MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, video.uri)
                            retriever.getFrameAtTime(0)?.let { frame ->
                                val scaled = Bitmap.createScaledBitmap(frame, 256, (256f * frame.height / frame.width).toInt().coerceAtLeast(1), true)
                                if (scaled !== frame) frame.recycle()
                                scaled
                            }
                        } finally { retriever.release() }
                    }
                } catch (_: Exception) { null }
            }
        }
        Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF548F9A), Color(0xFF243E56)))), contentAlignment = Alignment.Center) {
            if (bitmap != null) Image(bitmap!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Default.PlayArrow, null, tint = Ink.copy(alpha=.8f), modifier = Modifier.size(29.dp))
        }
    }

    private fun toggleFavorite(video: VideoEntry) {
        val set = prefs.getStringSet("favorites", emptySet()).orEmpty().toMutableSet()
        if (!set.add(video.uri.toString())) set.remove(video.uri.toString())
        prefs.edit().putStringSet("favorites", set).apply()
        favorites = set.toSet()
    }

    @Composable private fun PlayerScreen() {
        val p = controller
        val video = selected
        val topRowScroll = rememberScrollState()
        Column(Modifier.fillMaxSize().then(if (!fullscreen && !pip) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier)) {
            if (!fullscreen && !pip) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircleButton(Icons.Default.KeyboardArrowDown, "Back") { closePlayer() }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("NOW PLAYING", style = TextStyle(brush = Brush.linearGradient(listOf(Aqua, Violet)),
                            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp))
                        Text("A PLAYER", color = Muted, fontSize = 12.sp)
                    }
                    CircleButton(Icons.Default.MoreVert, "More options") { dialog = "more" }
                }
                Spacer(Modifier.height(12.dp))
            }
            Box(Modifier.fillMaxWidth().then(if (fullscreen || pip) Modifier.weight(1f) else Modifier.aspectRatio(16f / 9f)).background(Color.Black)) {
                AndroidView(factory = { context ->
                    (android.view.LayoutInflater.from(context).inflate(R.layout.video_player, null) as PlayerView).apply { useController = false; player = p; resizeMode = this@MainActivity.resizeMode; keepScreenOn = true }
                }, update = {
                    it.player = p; it.resizeMode = resizeMode; it.keepScreenOn = playing
                    it.subtitleView?.apply {
                        setApplyEmbeddedFontSizes(false)
                        setFractionalTextSize(subtitleSize)
                        setStyle(CaptionStyleCompat(if (subtitleYellow) android.graphics.Color.YELLOW else android.graphics.Color.WHITE,
                            android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
                    }
                }, modifier = Modifier.fillMaxSize().clipToBounds().graphicsLayer { scaleX = zoom; scaleY = zoom })
                if (visualFilter != "Original") Box(Modifier.fillMaxSize().background(visualTint(visualFilter)))
                if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(38.dp), color = Aqua)
                if (!pip) {
                    var dragStartX by remember { mutableFloatStateOf(0f) }
                    var dragX by remember { mutableFloatStateOf(0f) }
                    var dragY by remember { mutableFloatStateOf(0f) }
                    var dragAxis by remember { mutableIntStateOf(0) }
                    var dragPosition by remember { mutableLongStateOf(0L) }
                    var dragVolume by remember { mutableIntStateOf(0) }
                    var dragBrightness by remember { mutableFloatStateOf(.5f) }
                    Box(Modifier.fillMaxSize()
                        .pointerInput(p, locked) {
                            detectTapGestures(onTap = { controlsVisible = !controlsVisible }, onDoubleTap = { point ->
                                if (locked) return@detectTapGestures
                                when {
                                    point.x < size.width * .4f -> p?.seekTo((p.currentPosition - 10000).coerceAtLeast(0))
                                    point.x > size.width * .6f -> p?.seekTo((p.currentPosition + 10000).coerceAtMost(duration.coerceAtLeast(0)))
                                    else -> if (p?.isPlaying == true) p.pause() else p?.play()
                                }
                            })
                        }
                        .pointerInput(p, locked) {
                            awaitEachGesture {
                                val first = awaitFirstDown(requireUnconsumed = false)
                                dragStartX = first.position.x; dragX = 0f; dragY = 0f; dragAxis = 0
                                dragPosition = p?.currentPosition ?: 0
                                dragVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                                dragBrightness = window.attributes.screenBrightness.takeIf { b -> b >= 0 } ?: .5f
                                var pinching = false
                                do {
                                    val event = awaitPointerEvent()
                                    if (!locked) {
                                        if (event.changes.count { it.pressed } > 1) {
                                            pinching = true
                                            zoom = (zoom * event.calculateZoom()).coerceIn(1f, 4f)
                                            event.changes.forEach { it.consume() }
                                        } else if (!pinching) {
                                            val change = event.changes.first()
                                            val amount = change.position - change.previousPosition
                                            dragX += amount.x; dragY += amount.y
                                            if (dragAxis == 0 && kotlin.math.abs(dragX) + kotlin.math.abs(dragY) > viewConfiguration.touchSlop) {
                                                dragAxis = if (kotlin.math.abs(dragX) > kotlin.math.abs(dragY)) 1 else 2
                                            }
                                            if (dragAxis != 0) change.consume()
                                            if (dragAxis == 1) {
                                                val next = (dragPosition + (dragX / size.width * 120000).toLong()).coerceIn(0, duration.coerceAtLeast(0))
                                                p?.seekTo(next); gestureText = "Seek  " + time(next)
                                            } else if (dragAxis == 2 && dragStartX < size.width / 2) {
                                                val attrs = window.attributes
                                                attrs.screenBrightness = (dragBrightness - dragY / size.height).coerceIn(.02f, 1f)
                                                window.attributes = attrs
                                                gestureText = "Brightness  " + (attrs.screenBrightness * 100).toInt() + "%"
                                            } else if (dragAxis == 2) {
                                                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                                val level = (dragVolume - dragY / size.height * max).toInt().coerceIn(0, max)
                                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
                                                gestureText = "Volume  " + (level * 100 / max) + "%"
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                                gestureText = ""
                            }
                        })
                    if (gestureText.isNotEmpty()) Box(Modifier.align(Alignment.Center).iosGlass(RoundedCornerShape(20.dp), effectiveTheme == "light").padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(gestureText, color = Ink, fontSize = 13.sp)
                    }
                    Crossfade(targetState = controlsVisible || locked, modifier = Modifier.fillMaxSize(), label = "videoControls") { visible ->
                        if (visible) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha=.52f), Color.Transparent, Color.Black.copy(alpha=.6f))))) {
                            CircleButton(if (locked) Icons.Default.LockOpen else Icons.Default.Lock, if (locked) "Unlock" else "Lock",
                                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) { locked = !locked; controlsVisible = !locked }
                            if (!locked) {
                                if (fullscreen) {
                                    // Floating glass quick row (XPlayer-style player controls):
                                    // Night Mode, AB Repeat, Pop-up Play, Equalizer, Landscape,
                                    // Mute, Background Play, Speed.
                                    Row(Modifier.align(Alignment.TopCenter).padding(top = 10.dp).horizontalScroll(topRowScroll),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        CircleButton(Icons.Default.DarkMode, "Night mode") { theme = if (effectiveTheme == "dark") "light" else "dark"; prefs.edit().putString("theme", theme).apply() }
                                        CircleButton(Icons.Default.Repeat, abLabel(), selected = abA >= 0) { cycleAbRepeat() }
                                        CircleButton(Icons.Default.PictureInPictureAlt, "Pop-up play") { enterPip() }
                                        CircleButton(Icons.Default.Tune, "Equalizer") { dialog = "sound" }
                                        CircleButton(Icons.Default.FullscreenExit, "Exit fullscreen") { toggleFullscreen() }
                                        CircleButton(if (muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, "Mute") { toggleMute() }
                                        CircleButton(Icons.Default.Headphones, "Background play", selected = backgroundAudio) {
                                            backgroundAudio = !backgroundAudio; prefs.edit().putBoolean("backgroundAudio", backgroundAudio).apply()
                                        }
                                        CircleButton(Icons.Default.Speed, "Speed") { dialog = "speed" }
                                    }
                                }
                                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                    CircleButton(Icons.Default.Replay10, "Back ten seconds") { p?.seekTo((p.currentPosition - 10000).coerceAtLeast(0)) }
                                    CircleButton(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", big = true) {
                                        if (p?.isPlaying == true) p.pause() else p?.play()
                                    }
                                    CircleButton(Icons.Default.Forward10, "Forward ten seconds") { p?.seekTo(p.currentPosition + 10000) }
                                }
                                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                                    .iosGlass(RoundedCornerShape(22.dp), effectiveTheme == "light").padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Column(Modifier.fillMaxWidth()) {
                                    if (fullscreen) {
                                        Slider(value = (if (seekPreview >= 0) seekPreview else position.toFloat()).coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
                                            onValueChange = { seekPreview = it },
                                            onValueChangeFinished = { if (seekPreview >= 0) p?.seekTo(seekPreview.toLong()); seekPreview = -1f },
                                            valueRange = 0f..duration.coerceAtLeast(1).toFloat())
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        if (fullscreen) {
                                            Text(time(position) + " / " + time(duration), color = Color.White, fontSize = 11.sp)
                                            CircleButton(Icons.Default.SkipPrevious, "Previous") { p?.seekToPreviousMediaItem() }
                                            CircleButton(Icons.Default.SkipNext, "Next") { p?.seekToNextMediaItem() }
                                        }
                                        Spacer(Modifier.weight(1f))
                                        CircleButton(Icons.Default.MoreVert, "Options") { dialog = "more" }
                                        CircleButton(Icons.Default.Subtitles, "Subtitles") { dialog = "subtitles" }
                                        CircleButton(Icons.Default.AspectRatio, "Aspect ratio") { dialog = "aspect" }
                                        CircleButton(Icons.Default.Speed, "Speed") { dialog = "speed" }
                                        CircleButton(if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, "Fullscreen") { toggleFullscreen() }
                                    }
                                }
                                }
                            }
                        }
                    }
                }
            }
            if (!fullscreen && !pip) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
                    Spacer(Modifier.height(22.dp))
                    Text(video?.name?.substringBeforeLast('.') ?: "Select a video", color = Ink, fontSize = 23.sp, fontWeight = FontWeight.SemiBold,
                        lineHeight = 28.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(video?.folder ?: "", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(25.dp))
                    Slider(value = (if (seekPreview >= 0) seekPreview else position.toFloat()).coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
                        onValueChange = { seekPreview = it }, onValueChangeFinished = { p?.seekTo(seekPreview.toLong()); seekPreview = -1f },
                        valueRange = 0f..duration.coerceAtLeast(1).toFloat(), colors = SliderDefaults.colors(thumbColor = Aqua, activeTrackColor = Aqua))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(time(position), color = Muted, fontSize = 11.sp)
                        Text(time(duration), color = Muted, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        CircleButton(Icons.Default.Shuffle, "Shuffle", selected = shuffle) { shuffle = !shuffle; p?.shuffleModeEnabled = shuffle }
                        CircleButton(Icons.Default.SkipPrevious, "Previous video") { p?.seekToPreviousMediaItem() }
                        CircleButton(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", big = true) {
                            if (p?.isPlaying == true) p.pause() else p?.play()
                        }
                        CircleButton(Icons.Default.SkipNext, "Next video") { p?.seekToNextMediaItem() }
                        CircleButton(Icons.Default.Repeat, "Repeat", selected = repeatMode != Player.REPEAT_MODE_OFF) {
                            repeatMode = when (repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
                            p?.repeatMode = repeatMode
                        }
                    }
                    Spacer(Modifier.height(25.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        ActionChip("Speed " + speed + "×", Icons.Default.Speed, Modifier.weight(1f)) { dialog = "speed" }
                        ActionChip("Tracks", Icons.Default.Tune, Modifier.weight(1f)) { dialog = "tracks" }
                        ActionChip("PiP", Icons.Default.PictureInPictureAlt, Modifier.weight(1f)) { enterPip() }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("UP NEXT", color = Aqua, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(10.dp))
                    val currentIndex = p?.currentMediaItemIndex ?: -1
                    val queue = (0 until (p?.mediaItemCount ?: 0)).mapNotNull { index ->
                        val id = p?.getMediaItemAt(index)?.mediaId
                        library.firstOrNull { it.uri.toString() == id }?.let { index to it }
                    }
                    queue.filter { it.first > currentIndex }.take(8).forEach { (queueIndex, next) ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { p?.seekTo(queueIndex, 0); p?.play() }
                            .padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            VideoThumb(next, Modifier.width(65.dp).height(43.dp).clip(RoundedCornerShape(10.dp)))
                            Spacer(Modifier.width(10.dp))
                            Text(next.name.substringBeforeLast('.'), color = Ink, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(time(next.duration), color = Muted, fontSize = 10.sp)
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }

    @Composable private fun Options() {
        val type = dialog
        androidx.compose.ui.window.Dialog(onDismissRequest = { dialog = "" }) {
            Column(Modifier.fillMaxWidth().iosGlass(RoundedCornerShape(28.dp), effectiveTheme == "light")
                .verticalScroll(rememberScrollState()).padding(20.dp)) {
                // iOS sheet handle
                Box(Modifier.align(Alignment.CenterHorizontally).width(44.dp).height(5.dp)
                    .background(Brush.linearGradient(listOf(Aqua, Violet, Pink)), RoundedCornerShape(3.dp)))
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(when (type) { "speed" -> "Playback speed"; "aspect" -> "Video fit"; "tracks" -> "Audio tracks"; "subtitles" -> "Subtitles"; "settings" -> "Settings"; "sound" -> "Sound"; "timer" -> "Sleep timer"; "vault" -> "Private videos"; "theme" -> "Theme"; "visual" -> "Visual Enhancer"; "stream" -> "Network Stream"; else -> "Play option" },
                        color = Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { dialog = "" }) { Icon(Icons.Default.Close, "Close", tint = Muted) }
                }
                Spacer(Modifier.height(8.dp))
                when (type) {
                    "speed" -> listOf(.25f,.5f,.75f,1f,1.25f,1.5f,1.75f,2f,3f,4f).forEach { v ->
                        OptionRow(v.toString() + "×", speed == v) { speed = v; controller?.setPlaybackSpeed(v); dialog = "" }
                    }
                    "aspect" -> listOf("Fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT, "Fill" to AspectRatioFrameLayout.RESIZE_MODE_FILL,
                        "Crop" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM).forEach { (label, value) ->
                        OptionRow(label, resizeMode == value) { resizeMode = value; dialog = "" }
                    }
                    "sound" -> {
                        Text("Equalizer presets use your device audio effects.", color = Muted, fontSize = 12.sp)
                        if (!prefs.getBoolean("equalizerAvailable", false)) Text("Audio effects are unavailable for the current audio session.", color = Muted, fontSize = 12.sp)
                        listOf("Off", "Bass", "Voice", "Movie").forEach { mode ->
                            OptionRow(mode, soundMode == mode) { soundMode = mode; prefs.edit().putString("soundMode", mode).apply() }
                        }
                    }
                    "settings" -> {
                        Text("Appearance", color = Muted, fontSize = 12.sp)
                        OptionRow("Theme · " + themeName(theme), false) { dialog = "theme" }
                        OptionRow("Background audio", backgroundAudio) {
                            backgroundAudio = !backgroundAudio; prefs.edit().putBoolean("backgroundAudio", backgroundAudio).apply()
                        }
                        OptionRow("Private videos", false) { dialog = ""; openVault() }
                        OptionRow("Scan videos again", false) { dialog = ""; requestLibraryPermission() }
                        Text("Developer: Mohammed Ashik", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 16.dp))
                    }
                    "vault" -> {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(72.dp).background(Brush.linearGradient(listOf(Aqua, Violet)), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Fingerprint, null, tint = Color.White, modifier = Modifier.size(36.dp))
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Private videos", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                                repeat(4) { Box(Modifier.size(11.dp).background(Color.White.copy(.35f), CircleShape)) }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Unlocked with your phone PIN, password or pattern.", color = Muted, fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Encrypted copies protected by your phone screen lock. Import keeps the original video in its current folder.", color = Muted, fontSize = 12.sp)
                        if (vaultBusy) { CircularProgressIndicator(color = Aqua); Text("Please wait…", color = Muted) }
                        else {
                            OptionRow("Import a private copy", false) { externalPicker = true; importPrivate.launch(arrayOf("video/*")) }
                            vaultEntries.forEach { entry -> OptionRow(entry.name, false) { openPrivate(entry) } }
                            OptionRow("Lock private folder", false) { vaultUnlocked = false; dialog = "" }
                        }
                    }
                    "timer" -> {
                        OptionRow("Off", sleepMinutes == 0) { startSleep(0); dialog = "" }
                        listOf(5, 15, 30, 45, 60, 90).forEach { minutes ->
                            OptionRow("$minutes minutes", sleepMinutes == minutes) { startSleep(minutes); dialog = "" }
                        }
                    }
                    "subtitles" -> {
                        Text("Subtitle size", color = Muted, fontSize = 12.sp)
                        Slider(value = subtitleSize, onValueChange = { subtitleSize = it }, valueRange = .025f.. .09f,
                            onValueChangeFinished = { prefs.edit().putFloat("subtitleSize", subtitleSize).apply() })
                        OptionRow("Yellow subtitles", subtitleYellow) {
                            subtitleYellow = !subtitleYellow; prefs.edit().putBoolean("subtitleYellow", subtitleYellow).apply()
                        }
                        Text("External subtitle delay: " + subtitleDelay + " ms", color = Muted, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { adjustSubtitle(subtitleDelay - 500) }) { Text("−0.5s") }
                            TextButton(onClick = { adjustSubtitle(0) }) { Text("Reset") }
                            TextButton(onClick = { adjustSubtitle(subtitleDelay + 500) }) { Text("+0.5s") }
                        }
                        OptionRow("Embedded subtitle tracks", false) { dialog = "tracks" }
                        OptionRow("Choose .srt / .vtt / .ass file", false) { dialog = ""; pickSubtitle.launch(arrayOf("*/*")) }
                        OptionRow("Subtitles off", false) {
                            controller?.let { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() }
                            dialog = ""
                        }
                        OptionRow("Subtitles on", true) {
                            controller?.let { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build() }
                            dialog = ""
                        }
                    }
                    "tracks" -> {
                        val groups = controller?.currentTracks?.groups.orEmpty().filter { it.type == C.TRACK_TYPE_AUDIO || it.type == C.TRACK_TYPE_TEXT }
                        if (groups.isEmpty()) Text("No alternate tracks in this video", color = Muted, fontSize = 13.sp)
                        groups.forEach { group ->
                            for (i in 0 until group.length) {
                                if (!group.isTrackSupported(i)) continue
                                val format = group.getTrackFormat(i)
                                OptionRow((if (group.type == C.TRACK_TYPE_AUDIO) "Audio" else "Subtitle") + " · " +
                                    (format.label ?: format.language ?: "Track " + (i + 1)), group.isTrackSelected(i)) {
                                    controller?.let { p ->
                                        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                                            .setTrackTypeDisabled(group.type, false)
                                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(i))).build()
                                    }
                                    dialog = ""
                                }
                            }
                        }
                    }
                    "theme" -> {
                        // Theme picker (XPlayer-style): big preview card, theme
                        // swatches, wallpaper accents, glass "In use" pill.
                        Glass {
                            Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(84.dp).background(Brush.linearGradient(listOf(Aqua, Violet)), CircleShape), contentAlignment = Alignment.Center) {
                                    Icon(when (theme) { "auto" -> Icons.Default.BrightnessAuto; "light" -> Icons.Default.LightMode; "amoled" -> Icons.Default.Bedtime; else -> Icons.Default.DarkMode }, null, tint = Color.White, modifier = Modifier.size(40.dp))
                                }
                                Spacer(Modifier.height(12.dp))
                                Text(themeName(theme), color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                Text(if (theme == "auto") "Follows your phone's day / night setting" else "Liquid glass, everywhere", color = Muted, fontSize = 12.sp)
                                Spacer(Modifier.height(14.dp))
                                Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp))
                                    .background(Brush.linearGradient(listOf(Aqua, Violet, Pink)))) {
                                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.White.copy(.25f), Color.Transparent))))
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("Theme", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ThemeSwatch("Auto", "auto")
                            ThemeSwatch("Dark", "dark")
                            ThemeSwatch("Light", "light")
                            ThemeSwatch("AMOLED", "amoled")
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("Wallpaper", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AccentSwatch("Aqua", Color(0xFF2E9BD6), Color(0xFF6D4BD8), "aqua")
                            AccentSwatch("Aurora", Color(0xFF8B5CF6), Color(0xFFD946EF), "aurora")
                            AccentSwatch("Sunset", Color(0xFFF97316), Color(0xFFEF4444), "sunset")
                            AccentSwatch("Forest", Color(0xFF10B981), Color(0xFF14B8A6), "forest")
                        }
                        Spacer(Modifier.height(18.dp))
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable { dialog = "" }
                            .background(Brush.linearGradient(listOf(Aqua.copy(.75f), Violet.copy(.75f))), RoundedCornerShape(24.dp))
                            .padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                            Text("✓ In use · " + themeName(theme), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                    }
                    "visual" -> {
                        Text("Filter presets tint the video while it plays.", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(12.dp))
                        val filters = listOf(
                            "Original" to listOf(Color(0xFF8A9BA8), Color(0xFF3A4A56)),
                            "HDR" to listOf(Color(0xFFBFE9FF), Color(0xFF3D7BFF)),
                            "Clear" to listOf(Color(0xFFBFF5D6), Color(0xFF1E9E6A)),
                            "Ultra Clear" to listOf(Color(0xFFBFF5E6), Color(0xFF00B4A2)),
                            "Arctic Blue" to listOf(Color(0xFFBFE0FF), Color(0xFF1E5BFF)),
                            "Warm Glow" to listOf(Color(0xFFFFE3B3), Color(0xFFFF7A1A))
                        )
                        filters.chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { (name, colors) ->
                                    val selected = visualFilter == name
                                    Box(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable {
                                        visualFilter = name; prefs.edit().putString("visualFilter", name).apply()
                                    }
                                        .then(if (selected) Modifier.border(2.dp, Brush.linearGradient(listOf(Aqua, Violet, Pink)), RoundedCornerShape(20.dp)) else Modifier)
                                        .background(Brush.linearGradient(colors), RoundedCornerShape(20.dp))
                                        .padding(12.dp)) {
                                        Column {
                                            Box(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp))
                                                .background(Brush.linearGradient(listOf(Color.White.copy(.45f), Color.White.copy(.05f)))))
                                            Spacer(Modifier.height(8.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                                if (selected) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    "stream" -> {
                        var streamUrl by remember { mutableStateOf("") }
                        Text("Play a video from a link (http, https, rtsp).", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(12.dp))
                        Glass {
                            TextField(value = streamUrl, onValueChange = { streamUrl = it }, modifier = Modifier.fillMaxWidth(),
                                singleLine = true, placeholder = { Text("https://…", fontSize = 14.sp, color = Muted) },
                                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedTextColor = Ink, cursorColor = Aqua))
                        }
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable {
                            val url = streamUrl.trim()
                            if (url.isNotEmpty()) {
                                val entry = VideoEntry(Uri.parse(url), url.substringAfterLast('/').ifEmpty { "Network stream" }, "Network stream", 0, 0, System.currentTimeMillis())
                                if (library.none { it.uri == entry.uri }) library.add(0, entry)
                                dialog = ""
                                playVideo(entry)
                            }
                        }.background(Brush.linearGradient(listOf(Aqua.copy(.75f), Violet.copy(.75f))), RoundedCornerShape(24.dp)).padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                            Text("Play stream", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                    }
                    else -> {
                        // Play option sheet (XPlayer-style): round glass buttons in a grid.
                        val options = listOf(
                            PlayOption("Audio Track", Icons.Default.MusicNote, false) { dialog = "tracks" },
                            PlayOption("Subtitle", Icons.Default.Subtitles, false) { dialog = "subtitles" },
                            PlayOption("Background", Icons.Default.Headphones, backgroundAudio) {
                                backgroundAudio = !backgroundAudio; prefs.edit().putBoolean("backgroundAudio", backgroundAudio).apply()
                            },
                            PlayOption("Pop-up", Icons.Default.PictureInPictureAlt, false) { dialog = ""; enterPip() },
                            PlayOption("Favorites", Icons.Default.Favorite, selected?.let { favorites.contains(it.uri.toString()) } == true) { selected?.let { toggleFavorite(it) } },
                            PlayOption(abLabel(), Icons.Default.Repeat, abA >= 0) { cycleAbRepeat() },
                            PlayOption("Equalizer", Icons.Default.Tune, false) { dialog = "sound" },
                            PlayOption("Timer", Icons.Default.Timer, sleepMinutes > 0) { dialog = "timer" },
                            PlayOption("Visual", Icons.Default.AutoFixHigh, visualFilter != "Original") { dialog = "visual" },
                            PlayOption("Speed", Icons.Default.Speed, false) { dialog = "speed" },
                            PlayOption("Video Fit", Icons.Default.AspectRatio, false) { dialog = "aspect" },
                            PlayOption("Night Mode", Icons.Default.DarkMode, effectiveTheme == "dark") {
                                theme = if (effectiveTheme == "dark") "light" else "dark"; prefs.edit().putString("theme", theme).apply()
                            },
                            PlayOption("Open Video", Icons.Default.FolderOpen, false) { dialog = ""; pickVideo.launch(arrayOf("video/*")) },
                            PlayOption("Reset Zoom", Icons.Default.ZoomOutMap, zoom != 1f) { zoom = 1f; dialog = "" },
                            PlayOption("Settings", Icons.Default.Settings, false) { dialog = "settings" }
                        )
                        options.chunked(4).forEach { row ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                                row.forEach { opt ->
                                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                        OptionCircle(opt.label, opt.icon, opt.active, opt.action)
                                    }
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable private fun OptionRow(label: String, active: Boolean, click: () -> Unit) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = click).padding(vertical = 12.dp, horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = if (active) Aqua else Ink, modifier = Modifier.weight(1f), fontSize = 13.sp)
            if (active) Icon(Icons.Default.Check, null, tint = Aqua, modifier = Modifier.size(18.dp))
        }
    }

    // Theme picker swatch: frosted preview tile, glowing gradient border +
    // green check when selected.
    @Composable private fun ThemeSwatch(label: String, value: String) {
        val selected = theme == value
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(62.dp).clip(RoundedCornerShape(18.dp)).clickable { applyTheme(value) }
                .then(if (selected) Modifier.border(2.dp, Brush.linearGradient(listOf(Aqua, Violet, Pink)), RoundedCornerShape(18.dp)) else Modifier),
                contentAlignment = Alignment.Center) {
                if (value == "auto") Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF0D2029)))
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color.White))
                } else Box(Modifier.fillMaxSize().background(when (value) {
                    "light" -> Brush.linearGradient(listOf(Color.White, Color(0xFFDCE9F5)))
                    "amoled" -> Brush.linearGradient(listOf(Color.Black, Color(0xFF2A2A2A)))
                    else -> Brush.linearGradient(listOf(Color(0xFF0D2029), Color(0xFF274B8F)))
                }))
                if (selected) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp).background(Color(0xFF34C759), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(label, color = if (selected) Ink else Muted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
    }

    // Wallpaper accent swatch: changes the mesh background colours.
    @Composable private fun AccentSwatch(label: String, c1: Color, c2: Color, value: String) {
        val selected = meshAccent == value
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(62.dp).clip(RoundedCornerShape(18.dp)).clickable {
                meshAccent = value; prefs.edit().putString("meshAccent", value).apply()
            }
                .then(if (selected) Modifier.border(2.dp, Brush.linearGradient(listOf(Aqua, Violet, Pink)), RoundedCornerShape(18.dp)) else Modifier)
                .background(Brush.linearGradient(listOf(c1, c2)), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                if (selected) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp).background(Color(0xFF34C759), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(label, color = if (selected) Ink else Muted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
    }

    // Round glass button for the Play option sheet.
    @Composable private fun OptionCircle(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, active: Boolean, action: () -> Unit) {
        Column(Modifier.width(72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(58.dp).iosGlass(CircleShape, effectiveTheme == "light").clip(CircleShape).clickable(onClick = action)
                .background(if (active) Aqua.copy(alpha = .28f) else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, label, tint = if (active) Aqua else Ink, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.height(5.dp))
            Text(label, color = if (active) Aqua else Ink, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    // Glass side menu (XPlayer-style drawer), sliding in from the right.
    @Composable private fun GlassDrawer() {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(.45f)).clickable { drawerOpen = false })
            Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(300.dp)
                .iosGlass(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp), effectiveTheme == "light")) {
                Box(Modifier.matchParentSize().background(Brush.linearGradient(
                    listOf(Color.White.copy(.18f), Color.Transparent),
                    start = Offset.Zero, end = Offset(600f, 600f))))
                Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 28.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).background(Brush.linearGradient(listOf(Aqua, Violet)), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.PlayCircle, null, tint = Color.White, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("A PLAYER", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Text("Your offline cinema", color = Muted, fontSize = 11.sp)
                        }
                        IconButton(onClick = { drawerOpen = false }) { Icon(Icons.Default.Close, "Close", tint = Muted) }
                    }
                    Spacer(Modifier.height(22.dp))
                    DrawerItem(Icons.Default.RssFeed, "Network Stream") { drawerOpen = false; dialog = "stream" }
                    DrawerItem(Icons.Default.Palette, "Theme") { drawerOpen = false; dialog = "theme" }
                    DrawerItem(Icons.Default.Tune, "Equalizer") { drawerOpen = false; dialog = "sound" }
                    DrawerItem(Icons.Default.Lock, "Private videos") { drawerOpen = false; openVault() }
                    DrawerItem(Icons.Default.Refresh, "Refresh") { drawerOpen = false; requestLibraryPermission() }
                    DrawerItem(Icons.Default.Settings, "Settings") { drawerOpen = false; dialog = "settings" }
                    Spacer(Modifier.weight(1f))
                    Text("A PLAYER 2.2 · Liquid glass", color = Muted, fontSize = 11.sp)
                }
            }
        }
    }

    @Composable private fun DrawerItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, click: () -> Unit) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = click).padding(vertical = 13.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Aqua, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(14.dp))
            Text(label, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }

    // iOS-wallpaper gradient mesh: large soft colour blobs over a deep base,
    // genuinely blurred, so the frosted-glass panels above it have something
    // colourful to show through. This is what makes the glass read as glass —
    // on the old flat navy gradient the translucent panels were invisible.
    @Composable private fun MeshBackground() {
        val light = effectiveTheme == "light"
        val amoled = effectiveTheme == "amoled"
        Box(Modifier.fillMaxSize().background(if (light) Color(0xFFF4F8FF) else if (amoled) Color.Black else Color(0xFF05070F))) {
            Canvas(Modifier.fillMaxSize().blur(26.dp)) {
                val w = size.width; val h = size.height
                fun blob(cx: Float, cy: Float, r: Float, color: Color, alpha: Float) {
                    drawCircle(
                        brush = Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), center = Offset(cx, cy), radius = r),
                        radius = r, center = Offset(cx, cy))
                }
                if (light) {
                    blob(w * .85f, h * .06f, w * .75f, Color(0xFF7ED4FF), .55f)
                    blob(w * .05f, h * .28f, w * .65f, Color(0xFFC9A7FF), .50f)
                    blob(w * .90f, h * .55f, w * .70f, Color(0xFFFFB3D9), .45f)
                    blob(w * .15f, h * .85f, w * .70f, Color(0xFF8FF5D2), .45f)
                } else if (amoled) {
                    blob(w * .85f, h * .08f, w * .70f, Aqua, .10f)
                    blob(w * .10f, h * .75f, w * .65f, Violet, .10f)
                } else {
                    val palette = when (meshAccent) {
                        "aurora" -> listOf(Color(0xFF8B5CF6), Color(0xFFD946EF), Color(0xFF22D3EE), Color(0xFF6366F1))
                        "sunset" -> listOf(Color(0xFFF97316), Color(0xFFEF4444), Color(0xFF8B5CF6), Color(0xFFF59E0B))
                        "forest" -> listOf(Color(0xFF10B981), Color(0xFF14B8A6), Color(0xFF84CC16), Color(0xFF0EA5E9))
                        else -> listOf(Color(0xFF2E9BD6), Color(0xFF6D4BD8), Color(0xFFC24B8A), Color(0xFF0E7C86))
                    }
                    blob(w * .85f, h * .05f, w * .80f, palette[0], .55f)
                    blob(w * .02f, h * .30f, w * .70f, palette[1], .50f)
                    blob(w * .95f, h * .55f, w * .75f, palette[2], .42f)
                    blob(w * .10f, h * .88f, w * .75f, palette[3], .50f)
                    blob(w * .55f, h * .45f, w * .55f, Color(0xFF274B8F), .35f)
                }
            }
            // soft vignette so cards and text stay readable
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                listOf(Color.Transparent, Color.Black.copy(alpha = if (light) .05f else .18f)))))
        }
    }

    // iPhone-style liquid glass (v2.2): much more luminous translucent fill,
    // specular radial highlight, bright gradient hairline border and a soft
    // aqua glow shadow. Every card, pill, button and dialog in A PLAYER goes
    // through here so the whole app feels like one piece of frosted glass.
    private fun Modifier.iosGlass(shape: Shape, light: Boolean) =
        this.shadow(20.dp, shape, ambientColor = Color.Black.copy(alpha = .32f), spotColor = Aqua.copy(alpha = .20f))
            .clip(shape)
            .background(Brush.verticalGradient(
                if (light) listOf(Color.White.copy(.92f), Color.White.copy(.72f), Color.White.copy(.58f))
                else listOf(Color.White.copy(.34f), Color.White.copy(.22f), Color.White.copy(.13f))))
            .background(Brush.radialGradient(
                listOf(Color.White.copy(if (light) .35f else .22f), Color.Transparent),
                center = Offset.Zero, radius = 900f), shape)
            .border(1.5.dp, Brush.linearGradient(
                listOf(Color.White.copy(if (light) 1f else .75f), Color.White.copy(if (light) .60f else .22f),
                    Color.White.copy(if (light) .85f else .45f)),
                start = Offset.Zero, end = Offset(900f, 900f)), shape)

    @Composable private fun Glass(content: @Composable () -> Unit) {
        val shape = RoundedCornerShape(28.dp)
        val light = effectiveTheme == "light"
        Box(Modifier.iosGlass(shape, light)) {
            // diagonal sheen, brightest at the top-left, like light on glass
            Box(Modifier.matchParentSize().background(Brush.linearGradient(
                listOf(Color.White.copy(if (light) .38f else .22f), Color.Transparent),
                start = Offset.Zero, end = Offset(700f, 700f))))
            // hairline highlight along the top edge
            Box(Modifier.fillMaxWidth().height(1.dp).padding(horizontal = 24.dp)
                .background(Color.White.copy(if (light) .80f else .55f)).align(Alignment.TopCenter))
            content()
        }
    }

    @Composable private fun Pill(text: String, active: Boolean, click: () -> Unit) {
        val shape = RoundedCornerShape(15.dp)
        Box(Modifier.iosGlass(shape, effectiveTheme == "light").clip(shape).clickable(onClick = click)
            .then(if (active) Modifier.background(Brush.linearGradient(listOf(Aqua.copy(.6f), Violet.copy(.6f))), shape) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(text, color = if (active) Color.White else Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }

    @Composable private fun CircleButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
        modifier: Modifier = Modifier, big: Boolean = false, selected: Boolean = false, click: () -> Unit) {
        Box(Modifier.then(modifier).size(if (big) 66.dp else 42.dp), contentAlignment = Alignment.Center) {
            // aqua glow ring behind the big play button
            if (big) Box(Modifier.matchParentSize().background(Brush.radialGradient(
                listOf(Aqua.copy(.55f), Aqua.copy(.10f), Color.Transparent)), CircleShape))
            Box(Modifier.matchParentSize().iosGlass(CircleShape, effectiveTheme == "light")
                .clip(CircleShape).clickable(onClick = click)
                .background(if (big || selected) Aqua.copy(alpha = .28f) else Color.Transparent, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(icon, label, tint = if (big || selected) Aqua else Ink, modifier = Modifier.size(if (big) 31.dp else 22.dp))
            }
        }
    }

    @Composable private fun ActionChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, click: () -> Unit) {
        val shape = RoundedCornerShape(15.dp)
        Box(Modifier.then(modifier).iosGlass(shape, effectiveTheme == "light").clip(shape).clickable(onClick = click)) {
            Row(Modifier.padding(vertical = 11.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = Aqua, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, color = Ink, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

private fun time(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, (seconds / 60) % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}
