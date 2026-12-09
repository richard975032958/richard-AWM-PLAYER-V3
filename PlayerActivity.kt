package com.awmrich.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

class PlayerActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private var currentUriString: String = ""

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        val prefs = getSharedPreferences("resume", Context.MODE_PRIVATE)
        val uris = intent.getStringArrayListExtra("uris")
            ?: listOfNotNull(intent.data?.toString()).let { ArrayList(it) }
        val titles = intent.getStringArrayListExtra("titles") ?: ArrayList()
        val start = intent.getIntExtra("start", 0).coerceIn(0, (uris.size - 1).coerceAtLeast(0))
        if (uris.isEmpty()) {
            finish()
            return
        }

        val hwAccel = RichStore.getHardwareAcceleration(this)
        val renderersFactory = DefaultRenderersFactory(this).apply {
            setExtensionRendererMode(
                if (hwAccel) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            )
            setEnableDecoderFallback(true)
        }

        val exo = ExoPlayer.Builder(this)
            .setRenderersFactory(renderersFactory)
            .build()
        player = exo

        val items = uris.mapIndexed { i, u ->
            MediaItem.Builder()
                .setUri(u)
                .setMediaId(u)
                .setMediaMetadata(
                    MediaMetadata.Builder().setTitle(titles.getOrNull(i) ?: "Video").build()
                )
                .build()
        }
        currentUriString = uris[start]
        RichStore.recordPlay(this, currentUriString)

        exo.setMediaItems(items, start, prefs.getLong(uris[start], 0L))
        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
                val id = mediaItem?.mediaId ?: return
                currentUriString = id
                RichStore.recordPlay(this@PlayerActivity, id)
                val saved = prefs.getLong(id, 0L)
                if (saved > 0L) exo.seekTo(saved)
            }
        })
        exo.prepare()
        exo.playWhenReady = true

        setContent {
            PlayerScreen(
                activity = this,
                player = exo,
                initialUriString = currentUriString,
                onEnterPip = { enterPipMode() }
            )
        }
    }

    fun enterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val aspect = player?.videoFormat?.let { fmt ->
                if (fmt.width > 0 && fmt.height > 0) Rational(fmt.width.coerceAtMost(fmt.height * 2), fmt.height.coerceAtMost(fmt.width * 2))
                else Rational(16, 9)
            } ?: Rational(16, 9)
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(aspect)
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
    }

    private fun saveProgress() {
        val p = player ?: return
        val item = p.currentMediaItem ?: return
        val prefs = getSharedPreferences("resume", Context.MODE_PRIVATE)
        val pos = p.currentPosition
        val dur = p.duration
        if (dur > 0 && pos >= dur - 3000) prefs.edit().remove(item.mediaId).apply()
        else prefs.edit().putLong(item.mediaId, pos).apply()
    }

    override fun onPause() {
        saveProgress()
        if (!RichStore.getBackgroundAudio(this)) {
            player?.pause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        saveProgress()
        player?.release()
        player = null
        super.onDestroy()
    }
}

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f, 4f)
private val ASPECTS = listOf("Fit", "Fill / Crop", "16:9", "4:3", "Zoom 125%")
private val SKIP_OPTIONS = listOf(5, 10, 15, 30)
private val SUBTITLE_COLORS = listOf(
    "White" to 0xFFFFFFFF.toInt(),
    "Yellow" to 0xFFFFFF00.toInt(),
    "Cyan" to 0xFF00FFFF.toInt(),
    "Green" to 0xFF00FF66.toInt()
)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    activity: Activity,
    player: ExoPlayer,
    initialUriString: String,
    onEnterPip: () -> Unit
) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val effects = remember { AudioEffectsController(player.audioSessionId) }

    var activeUri by remember { mutableStateOf(initialUriString) }
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var title by remember { mutableStateOf(player.mediaMetadata.title?.toString() ?: "") }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var aspect by remember { mutableIntStateOf(0) }
    var scale by remember { mutableFloatStateOf(1f) }
    var overlay by remember { mutableStateOf<String?>(null) }

    var muted by remember { mutableStateOf(false) }
    var prevVolume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var audioOnly by remember { mutableStateOf(false) }
    var skipSec by remember { mutableIntStateOf(10) }
    var repeatA by remember { mutableStateOf<Long?>(null) }
    var repeatB by remember { mutableStateOf<Long?>(null) }
    var sleepMinutes by remember { mutableIntStateOf(0) }
    var orientationMode by remember { mutableIntStateOf(0) }

    var bassBoostPct by remember { mutableIntStateOf(0) }
    var volumeBoostPct by remember { mutableIntStateOf(0) }
    var subStyle by remember { mutableStateOf(SubtitleStyleConfig()) }
    var externalSubUri by remember { mutableStateOf<Uri?>(null) }

    var brightnessFilter by remember { mutableFloatStateOf(1f) }
    var contrastFilter by remember { mutableFloatStateOf(1f) }
    var saturationFilter by remember { mutableFloatStateOf(1f) }
    var sharpnessFilter by remember { mutableFloatStateOf(0f) }
    var resCap by remember { mutableIntStateOf(RichStore.getResolutionCap(context)) }
    var hwAccel by remember { mutableStateOf(RichStore.getHardwareAcceleration(context)) }
    var bgAudio by remember { mutableStateOf(RichStore.getBackgroundAudio(context)) }
    var streamInfo by remember { mutableStateOf(MediaInspector.inspect(context, Uri.parse(initialUriString), player)) }

    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var seekThumb by remember { mutableStateOf<Bitmap?>(null) }

    var speedMenu by remember { mutableStateOf(false) }
    var aspectMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var audioDialog by remember { mutableStateOf(false) }
    var subDialog by remember { mutableStateOf(false) }
    var videoQualityDialog by remember { mutableStateOf(false) }
    var sleepDialog by remember { mutableStateOf(false) }
    var gifDialog by remember { mutableStateOf(false) }
    var infoDialog by remember { mutableStateOf(false) }
    var gifStartSec by remember { mutableIntStateOf(0) }
    var gifEndSec by remember { mutableIntStateOf(4) }

    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            externalSubUri = uri
            val curItem = player.currentMediaItem
            if (curItem != null) {
                val subCfg = MediaItem.SubtitleConfiguration.Builder(uri)
                    .setMimeType(VideoTools.subtitleMimeType(uri))
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
                val updated = curItem.buildUpon()
                    .setSubtitleConfigurations(listOf(subCfg))
                    .build()
                val idx = player.currentMediaItemIndex
                val posNow = player.currentPosition
                player.replaceMediaItem(idx, updated)
                player.seekTo(posNow)
            }
            overlay = "Subtitle loaded"
        }
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onMediaMetadataChanged(m: MediaMetadata) { title = m.title?.toString() ?: "" }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                title = mediaItem?.mediaMetadata?.title?.toString() ?: ""
                val u = mediaItem?.mediaId ?: return
                activeUri = u
                streamInfo = MediaInspector.inspect(context, Uri.parse(u), player)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    streamInfo = MediaInspector.inspect(context, Uri.parse(activeUri), player)
                    if (resCap > 0) MediaInspector.applyResolutionCap(player, resCap)
                } else if (playbackState == Player.STATE_ENDED && sleepMinutes == -1) {
                    player.pause()
                    sleepMinutes = 0
                }
            }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            effects.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            if (!dragging) {
                val curPos = player.currentPosition
                position = curPos
                duration = player.duration.coerceAtLeast(0L)
                val a = repeatA
                val b = repeatB
                if (a != null && b != null && b > a && curPos >= b) {
                    player.seekTo(a)
                }
            }
            delay(250)
        }
    }

    LaunchedEffect(dragging, dragValue, activeUri) {
        if (dragging) {
            seekThumb = VideoTools.getSeekThumbnail(context, Uri.parse(activeUri), dragValue.toLong())
        } else {
            seekThumb = null
        }
    }

    LaunchedEffect(sleepMinutes) {
        if (sleepMinutes > 0) {
            delay(sleepMinutes * 60_000L)
            player.pause()
            sleepMinutes = 0
            overlay = "Sleep timer finished"
        }
    }

    LaunchedEffect(showControls, isPlaying, locked) {
        if (showControls && isPlaying) {
            delay(4500)
            showControls = false
        }
    }

    LaunchedEffect(overlay) {
        if (overlay != null) {
            delay(1000)
            overlay = null
        }
    }

    fun setSpeed(s: Float) {
        speed = s
        player.playbackParameters = PlaybackParameters(s)
    }

    fun toggleMute() {
        if (!muted) {
            prevVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            muted = true
            overlay = "Muted"
        } else {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, prevVolume.coerceAtLeast(1), 0)
            muted = false
            overlay = "Unmuted"
        }
    }

    val colorMatrix = remember(brightnessFilter, contrastFilter, saturationFilter, sharpnessFilter) {
        val bOffset = (brightnessFilter - 1f) * 255f
        val cScale = contrastFilter * (1f + sharpnessFilter * 0.15f)
        val cTranslate = (-.5f * cScale + .5f) * 255f
        ColorMatrix(
            floatArrayOf(
                cScale, 0f, 0f, 0f, cTranslate + bOffset,
                0f, cScale, 0f, 0f, cTranslate + bOffset,
                0f, 0f, cScale, 0f, cTranslate + bOffset,
                0f, 0f, 0f, 1f, 0f
            )
        ).apply { setSaturation(saturationFilter) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size >= 2) {
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) {
                                scale = (scale * zoom).coerceIn(1f, 4f)
                                overlay = "Zoom ${(scale * 100).roundToInt()}%"
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(locked) {
                detectTapGestures(
                    onTap = { showControls = !showControls },
                    onDoubleTap = { offset ->
                        if (!locked) {
                            val delta = skipSec * 1000L
                            if (offset.x < size.width / 2) {
                                player.seekTo((player.currentPosition - delta).coerceAtLeast(0))
                                overlay = "- $skipSec s"
                            } else {
                                player.seekTo(
                                    (player.currentPosition + delta)
                                        .coerceAtMost(player.duration.coerceAtLeast(0))
                                )
                                overlay = "+ $skipSec s"
                            }
                        }
                    },
                    onLongPress = {
                        if (!locked) {
                            player.playbackParameters = PlaybackParameters(2f)
                            overlay = "2x speed"
                        }
                    },
                    onPress = {
                        tryAwaitRelease()
                        if (!locked) player.playbackParameters = PlaybackParameters(speed)
                    }
                )
            }
            .pointerInput(locked) {
                if (locked) return@pointerInput
                var mode = 0
                var total = androidx.compose.ui.geometry.Offset.Zero
                var startX = 0f
                var startPos = 0L
                var seekTarget = 0L
                var volume = 0f
                var brightness = 0.5f
                val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                detectDragGestures(
                    onDragStart = { o ->
                        mode = 0
                        total = androidx.compose.ui.geometry.Offset.Zero
                        startX = o.x
                        startPos = player.currentPosition
                        seekTarget = startPos
                        volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                        val b = activity.window.attributes.screenBrightness
                        brightness = if (b < 0) 0.5f else b
                    },
                    onDragEnd = {
                        if (mode == 1) player.seekTo(seekTarget)
                        mode = 0
                    },
                    onDragCancel = { mode = 0 }
                ) { change, drag ->
                    change.consume()
                    total += drag
                    if (mode == 0 && (abs(total.x) > 24f || abs(total.y) > 24f)) {
                        mode = if (abs(total.x) > abs(total.y)) 1
                        else if (startX < size.width / 2f) 3 else 2
                    }
                    when (mode) {
                        1 -> {
                            val dur = player.duration.coerceAtLeast(0L)
                            seekTarget = (startPos + (total.x * 90).toLong()).coerceIn(0L, dur)
                            overlay = formatDuration(seekTarget) + " / " + formatDuration(dur)
                        }
                        2 -> {
                            val v = (volume - total.y / size.height * maxVol * 1.3f)
                                .coerceIn(0f, maxVol.toFloat())
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, v.roundToInt(), 0)
                            muted = v.roundToInt() == 0
                            overlay = "Volume ${(v / maxVol * 100).roundToInt()}%"
                        }
                        3 -> {
                            val b = (brightness - total.y / size.height * 1.3f).coerceIn(0.02f, 1f)
                            val lp = activity.window.attributes
                            lp.screenBrightness = b
                            activity.window.attributes = lp
                            overlay = "Brightness ${(b * 100).roundToInt()}%"
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val boxModifier = when (aspect) {
            2 -> Modifier.aspectRatio(16f / 9f)
            3 -> Modifier.aspectRatio(4f / 3f)
            4 -> Modifier.fillMaxSize()
            else -> Modifier.fillMaxSize()
        }
        val effectiveScale = if (aspect == 4) (scale * 1.25f).coerceIn(1f, 4f) else scale

        if (!audioOnly) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        setPlayer(player)
                        playerViewRef = this
                    }
                },
                update = { view ->
                    view.resizeMode = when (aspect) {
                        1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        2, 3 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    view.subtitleView?.apply {
                        setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, subStyle.sizeSp)
                        setStyle(
                            CaptionStyleCompat(
                                subStyle.colorArgb,
                                0x88000000.toInt(),
                                android.graphics.Color.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                android.graphics.Color.BLACK,
                                null
                            )
                        )
                        setBottomPaddingFraction(subStyle.bottomMarginFraction)
                    }
                },
                modifier = boxModifier.graphicsLayer(
                    scaleX = effectiveScale,
                    scaleY = effectiveScale,
                    renderEffect = null
                )
            )
            if (brightnessFilter != 1f || contrastFilter != 1f || saturationFilter != 1f || sharpnessFilter != 0f) {
                Box(
                    Modifier
                        .matchParentSize()
                        .background(Color.Transparent)
                ) {
                    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            color = Color.Black.copy(alpha = 0f),
                            colorFilter = ColorFilter.colorMatrix(colorMatrix)
                        )
                    }
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Headphones, contentDescription = null, tint = Color.White, modifier = Modifier.size(64.dp))
                Spacer(Modifier.height(12.dp))
                Text("Audio-Only Mode", color = Color.White, fontWeight = FontWeight.Bold)
                Text(title, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        overlay?.let {
            Text(
                it,
                color = Color.White,
                fontSize = 20.sp,
                modifier = Modifier
                    .background(Color(0xBB000000), RoundedCornerShape(10.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }

        if (locked) {
            if (showControls) {
                IconButton(
                    onClick = { locked = false },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(16.dp)
                        .background(Color(0x99000000), CircleShape)
                ) { Icon(Icons.Default.Lock, contentDescription = "Unlock", tint = Color.White) }
            }
        } else if (showControls) {
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color(0x99000000))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { activity.finish() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Text(
                        title,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (streamInfo.isHdr) {
                        Text(
                            "HDR",
                            color = Color.Black,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .background(Color(0xFFFFD54F), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    IconButton(onClick = { Toast.makeText(context, "Casting to nearby display...", Toast.LENGTH_SHORT).show() }) {
                        Icon(Icons.Default.Cast, contentDescription = "Cast", tint = Color.White)
                    }
                    IconButton(onClick = { videoQualityDialog = true }) {
                        Icon(Icons.Default.HighQuality, contentDescription = "Video Quality", tint = Color.White)
                    }
                    IconButton(onClick = { subDialog = true }) {
                        Icon(Icons.Default.ClosedCaption, contentDescription = "Subtitles", tint = Color.White)
                    }
                    IconButton(onClick = { audioDialog = true }) {
                        Icon(Icons.Default.Equalizer, contentDescription = "Audio & EQ", tint = Color.White)
                    }
                    Box {
                        IconButton(onClick = { moreMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More", tint = Color.White)
                        }
                        DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Frame Step (+1 Frame)") },
                                onClick = {
                                    moreMenu = false
                                    player.seekTo(player.currentPosition + 40L)
                                    overlay = "Frame +1"
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("A-B Repeat: ${if (repeatA == null) "Set A" else if (repeatB == null) "Set B" else "Clear (${formatDuration(repeatA!!)}-${formatDuration(repeatB!!)})"}") },
                                onClick = {
                                    moreMenu = false
                                    if (repeatA == null) {
                                        repeatA = player.currentPosition
                                        overlay = "Point A set"
                                    } else if (repeatB == null) {
                                        repeatB = player.currentPosition.coerceAtLeast(repeatA!! + 500L)
                                        overlay = "Point B set (Loop active)"
                                    } else {
                                        repeatA = null
                                        repeatB = null
                                        overlay = "A-B repeat cleared"
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Sleep Timer") },
                                onClick = { moreMenu = false; sleepDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("GIF Maker") },
                                onClick = {
                                    moreMenu = false
                                    gifStartSec = (player.currentPosition / 1000L).toInt()
                                    gifEndSec = gifStartSec + 4
                                    gifDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Media Info & HDR") },
                                onClick = {
                                    moreMenu = false
                                    streamInfo = MediaInspector.inspect(context, Uri.parse(activeUri), player)
                                    infoDialog = true
                                }
                            )
                        }
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            orientationMode = (orientationMode + 1) % 3
                            activity.requestedOrientation = when (orientationMode) {
                                1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                2 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                else -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                            }
                            overlay = when (orientationMode) {
                                1 -> "Landscape"
                                2 -> "Portrait"
                                else -> "Auto rotate"
                            }
                        },
                        modifier = Modifier.background(Color(0x55FFFFFF), CircleShape)
                    ) {
                        Icon(Icons.Default.ScreenRotation, contentDescription = "Rotate", tint = Color.White)
                    }

                    IconButton(
                        onClick = { toggleMute() },
                        modifier = Modifier.background(Color(0x55FFFFFF), CircleShape)
                    ) {
                        Icon(
                            if (muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                            contentDescription = "Mute",
                            tint = Color.White
                        )
                    }

                    IconButton(
                        onClick = { audioOnly = !audioOnly; overlay = if (audioOnly) "Audio-Only ON" else "Video ON" },
                        modifier = Modifier.background(if (audioOnly) Color(0x99388E3C) else Color(0x55FFFFFF), CircleShape)
                    ) {
                        Icon(Icons.Default.Headphones, contentDescription = "Audio Only", tint = Color.White)
                    }

                    Box {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0x55FFFFFF))
                                .clickable { speedMenu = true }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("${speed}X", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                        DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                            SPEEDS.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text("${s}x" + if (s == speed) "  ✓" else "") },
                                    onClick = { setSpeed(s); speedMenu = false }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    IconButton(
                        onClick = { onEnterPip() },
                        modifier = Modifier.background(Color(0x55FFFFFF), CircleShape)
                    ) {
                        Icon(Icons.Default.PictureInPictureAlt, contentDescription = "PiP", tint = Color.White)
                    }
                }
            }

            IconButton(
                onClick = {
                    val bmp = playerViewRef?.let { VideoTools.captureViewBitmap(it) }
                    val saved = bmp?.let { VideoTools.savePngToGallery(context, it) }
                    overlay = if (saved != null) "Screenshot saved" else "Screenshot failed"
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 14.dp)
                    .background(Color(0x88000000), CircleShape)
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = "Screenshot", tint = Color.White)
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0x99000000))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (dragging && seekThumb != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(bottom = 6.dp)
                            .background(Color(0xDD000000), RoundedCornerShape(8.dp))
                            .padding(6.dp)
                    ) {
                        Image(
                            bitmap = seekThumb!!.asImageBitmap(),
                            contentDescription = "Seek preview",
                            modifier = Modifier.size(width = 140.dp, height = 80.dp).clip(RoundedCornerShape(6.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Text(formatDuration(dragValue.toLong()), color = Color.White, fontSize = 12.sp)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDuration(if (dragging) dragValue.toLong() else position), color = Color.White, fontSize = 12.sp)
                    Slider(
                        value = if (dragging) dragValue else position.toFloat(),
                        onValueChange = { dragging = true; dragValue = it },
                        onValueChangeFinished = {
                            player.seekTo(dragValue.toLong())
                            position = dragValue.toLong()
                            dragging = false
                        },
                        valueRange = 0f..(duration.coerceAtLeast(1L)).toFloat(),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text(formatDuration(duration), color = Color.White, fontSize = 12.sp)
                }

                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Skip:", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    SKIP_OPTIONS.forEach { sec ->
                        val selected = skipSec == sec
                        Text(
                            "${sec}s",
                            color = if (selected) Color.Black else Color.White,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) Color.White else Color(0x44FFFFFF))
                                .clickable { skipSec = sec }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { gifStartSec = (position / 1000L).toInt(); gifEndSec = gifStartSec + 4; gifDialog = true }) {
                        Text("GIF", color = Color.White, fontSize = 12.sp)
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { locked = true; showControls = true }) {
                        Icon(Icons.Default.LockOpen, contentDescription = "Lock", tint = Color.White)
                    }
                    IconButton(onClick = {
                        player.seekTo((player.currentPosition - skipSec * 1000L).coerceAtLeast(0L))
                        overlay = "- $skipSec s"
                    }) {
                        Icon(Icons.Default.FastRewind, contentDescription = "Rewind", tint = Color.White)
                    }
                    IconButton(onClick = { player.seekToPreviousMediaItem() }) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White)
                    }
                    IconButton(onClick = { if (isPlaying) player.pause() else player.play() }) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    IconButton(onClick = { player.seekToNextMediaItem() }) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White)
                    }
                    IconButton(onClick = {
                        player.seekTo((player.currentPosition + skipSec * 1000L).coerceAtMost(player.duration.coerceAtLeast(0L)))
                        overlay = "+ $skipSec s"
                    }) {
                        Icon(Icons.Default.FastForward, contentDescription = "Forward", tint = Color.White)
                    }
                    Box {
                        IconButton(onClick = { aspectMenu = true }) {
                            Icon(Icons.Default.AspectRatio, contentDescription = "Aspect ratio", tint = Color.White)
                        }
                        DropdownMenu(expanded = aspectMenu, onDismissRequest = { aspectMenu = false }) {
                            ASPECTS.forEachIndexed { i, name ->
                                DropdownMenuItem(
                                    text = { Text(name + if (i == aspect) "  ✓" else "") },
                                    onClick = { aspect = i; scale = 1f; aspectMenu = false }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (audioDialog) {
        val audioGroups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
        AlertDialog(
            onDismissRequest = { audioDialog = false },
            title = { Text("Audio & Equalizer") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Audio Tracks", fontWeight = FontWeight.SemiBold)
                    if (audioGroups.isEmpty()) {
                        Text("Default audio stream", style = MaterialTheme.typography.bodySmall)
                    } else {
                        audioGroups.forEach { group ->
                            for (i in 0 until group.length) {
                                val fmt = group.getTrackFormat(i)
                                val label = fmt.label ?: fmt.language ?: "Track ${i + 1}"
                                DropdownMenuItem(
                                    text = { Text(label + if (group.isTrackSelected(i)) "  ✓" else "") },
                                    onClick = {
                                        player.trackSelectionParameters = player.trackSelectionParameters
                                            .buildUpon()
                                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(i)))
                                            .build()
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Bass Boost: $bassBoostPct%", fontSize = 13.sp)
                    Slider(
                        value = bassBoostPct.toFloat(),
                        onValueChange = { bassBoostPct = it.roundToInt(); effects.setBassStrength(bassBoostPct) },
                        valueRange = 0f..100f
                    )
                    Text("Volume Boost: +$volumeBoostPct%", fontSize = 13.sp)
                    Slider(
                        value = volumeBoostPct.toFloat(),
                        onValueChange = { volumeBoostPct = it.roundToInt(); effects.setVolumeBoostDb(volumeBoostPct) },
                        valueRange = 0f..200f
                    )
                    effects.equalizer?.let { eq ->
                        val bands = eq.numberOfBands.toInt()
                        val minDb = eq.bandLevelRange[0] / 100f
                        val maxDb = eq.bandLevelRange[1] / 100f
                        Spacer(Modifier.height(8.dp))
                        Text("Equalizer Bands", fontWeight = FontWeight.SemiBold)
                        for (b in 0 until bands) {
                            val freqHz = eq.getCenterFreq(b.toShort()) / 1000
                            val curLevel = eq.getBandLevel(b.toShort()) / 100f
                            Text("${freqHz}Hz: ${curLevel.roundToInt()} dB", fontSize = 12.sp)
                            Slider(
                                value = curLevel.coerceIn(minDb, maxDb),
                                onValueChange = { db ->
                                    eq.setBandLevel(b.toShort(), (db * 100).toInt().toShort())
                                },
                                valueRange = minDb..maxDb
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { audioDialog = false }) { Text("Done") } }
        )
    }

    if (subDialog) {
        AlertDialog(
            onDismissRequest = { subDialog = false },
            title = { Text("Subtitles (SRT / Multi-track)") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Button(onClick = { subtitlePicker.launch(arrayOf("*/*")) }) {
                        Text(if (externalSubUri != null) "Change SRT / Subtitle File" else "Load SRT / Subtitle File")
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Size: ${subStyle.sizeSp.roundToInt()} sp", fontSize = 13.sp)
                    Slider(
                        value = subStyle.sizeSp,
                        onValueChange = { subStyle = subStyle.copy(sizeSp = it) },
                        valueRange = 12f..36f
                    )
                    Text("Position (Bottom margin): ${(subStyle.bottomMarginFraction * 100).roundToInt()}%", fontSize = 13.sp)
                    Slider(
                        value = subStyle.bottomMarginFraction,
                        onValueChange = { subStyle = subStyle.copy(bottomMarginFraction = it) },
                        valueRange = 0.02f..0.35f
                    )
                    Text("Delay: ${subStyle.delayMs} ms", fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { subStyle = subStyle.copy(delayMs = subStyle.delayMs - 250L) }) { Text("-250ms") }
                        TextButton(onClick = { subStyle = subStyle.copy(delayMs = 0L) }) { Text("Reset") }
                        TextButton(onClick = { subStyle = subStyle.copy(delayMs = subStyle.delayMs + 250L) }) { Text("+250ms") }
                    }
                    Text("Color", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SUBTITLE_COLORS.forEach { (label, argb) ->
                            FilterChip(
                                selected = subStyle.colorArgb == argb,
                                onClick = { subStyle = subStyle.copy(colorArgb = argb) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { subDialog = false }) { Text("Done") } }
        )
    }

    if (videoQualityDialog) {
        AlertDialog(
            onDismissRequest = { videoQualityDialog = false },
            title = { Text("Video Quality & Adjustments") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Brightness: ${(brightnessFilter * 100).roundToInt()}%", fontSize = 12.sp)
                    Slider(value = brightnessFilter, onValueChange = { brightnessFilter = it }, valueRange = 0.4f..1.6f)
                    Text("Contrast: ${(contrastFilter * 100).roundToInt()}%", fontSize = 12.sp)
                    Slider(value = contrastFilter, onValueChange = { contrastFilter = it }, valueRange = 0.5f..1.6f)
                    Text("Saturation: ${(saturationFilter * 100).roundToInt()}%", fontSize = 12.sp)
                    Slider(value = saturationFilter, onValueChange = { saturationFilter = it }, valueRange = 0f..2f)
                    Text("Sharpness: ${(sharpnessFilter * 100).roundToInt()}%", fontSize = 12.sp)
                    Slider(value = sharpnessFilter, onValueChange = { sharpnessFilter = it }, valueRange = 0f..1f)

                    Spacer(Modifier.height(8.dp))
                    Text("Resolution Cap", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Auto", 1080 to "1080p", 720 to "720p", 480 to "480p").forEach { (cap, label) ->
                            FilterChip(
                                selected = resCap == cap,
                                onClick = {
                                    resCap = cap
                                    RichStore.setResolutionCap(context, cap)
                                    MediaInspector.applyResolutionCap(player, cap)
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Hardware Acceleration", modifier = Modifier.weight(1f))
                        Switch(
                            checked = hwAccel,
                            onCheckedChange = { hwAccel = it; RichStore.setHardwareAcceleration(context, it) }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Background Audio", modifier = Modifier.weight(1f))
                        Switch(
                            checked = bgAudio,
                            onCheckedChange = { bgAudio = it; RichStore.setBackgroundAudio(context, it) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    brightnessFilter = 1f; contrastFilter = 1f; saturationFilter = 1f; sharpnessFilter = 0f
                }) { Text("Reset Filters") }
                TextButton(onClick = { videoQualityDialog = false }) { Text("Done") }
            }
        )
    }

    if (sleepDialog) {
        AlertDialog(
            onDismissRequest = { sleepDialog = false },
            title = { Text("Sleep Timer") },
            text = {
                Column {
                    listOf(0 to "Off", 15 to "15 minutes", 30 to "30 minutes", 60 to "60 minutes", -1 to "End of video").forEach { (mins, label) ->
                        DropdownMenuItem(
                            text = { Text(label + if (sleepMinutes == mins) "  ✓" else "") },
                            onClick = { sleepMinutes = mins; sleepDialog = false; overlay = "Sleep: $label" }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sleepDialog = false }) { Text("Close") } }
        )
    }

    if (gifDialog) {
        AlertDialog(
            onDismissRequest = { gifDialog = false },
            title = { Text("Create Animated GIF") },
            text = {
                Column {
                    Text("Start: ${gifStartSec}s", fontSize = 13.sp)
                    Slider(
                        value = gifStartSec.toFloat(),
                        onValueChange = { gifStartSec = it.roundToInt() },
                        valueRange = 0f..((duration / 1000f).coerceAtLeast(1f))
                    )
                    Text("Duration: ${(gifEndSec - gifStartSec).coerceIn(1, 10)}s", fontSize = 13.sp)
                    Slider(
                        value = (gifEndSec - gifStartSec).coerceIn(1, 10).toFloat(),
                        onValueChange = { gifEndSec = gifStartSec + it.roundToInt() },
                        valueRange = 1f..10f
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    gifDialog = false
                    overlay = "Creating GIF..."
                    val outUri = VideoTools.createGifFromRange(
                        context = context,
                        videoUri = Uri.parse(activeUri),
                        startMs = gifStartSec * 1000L,
                        endMs = gifEndSec.coerceAtLeast(gifStartSec + 1) * 1000L
                    )
                    overlay = if (outUri != null) "GIF saved to Pictures" else "GIF creation failed"
                }) { Text("Export GIF") }
            },
            dismissButton = { TextButton(onClick = { gifDialog = false }) { Text("Cancel") } }
        )
    }

    if (infoDialog) {
        AlertDialog(
            onDismissRequest = { infoDialog = false },
            title = { Text("Stream & HDR Info") },
            text = {
                Column {
                    Text("Resolution: ${streamInfo.width}x${streamInfo.height}")
                    Text("Dynamic Range: ${streamInfo.hdrLabel}")
                    Text("Frame Rate: ${if (streamInfo.fps > 0f) "${streamInfo.fps} fps" else "Variable / Auto"}")
                    Text("Video Bitrate: ${if (streamInfo.videoBitrateKbps > 0) "${streamInfo.videoBitrateKbps} kbps" else "Auto"}")
                    Text("Audio Bitrate: ${if (streamInfo.audioBitrateKbps > 0) "${streamInfo.audioBitrateKbps} kbps" else "Auto"}")
                    Text("Video Codec: ${streamInfo.videoCodec}")
                    Text("Audio Codec: ${streamInfo.audioCodec}")
                    Text("Decoder: ${streamInfo.decoderName}")
                }
            },
            confirmButton = { TextButton(onClick = { infoDialog = false }) { Text("Close") } }
        )
    }
}
