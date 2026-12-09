package com.awmrich.player

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt

data class PlaylistModel(
    val id: String,
    val name: String,
    val videoUris: List<String>
)

data class MediaStreamInfo(
    val width: Int,
    val height: Int,
    val fps: Float,
    val videoBitrateKbps: Int,
    val audioBitrateKbps: Int,
    val videoCodec: String,
    val audioCodec: String,
    val isHdr: Boolean,
    val hdrLabel: String,
    val decoderName: String
)

data class SubtitleStyleConfig(
    val sizeSp: Float = 18f,
    val colorArgb: Int = 0xFFFFFFFF.toInt(),
    val bottomMarginFraction: Float = 0.08f,
    val delayMs: Long = 0L
)

object RichStore {
    private const val PREFS_NAME = "awm_rich_store"
    private const val KEY_PIN_HASH = "private_pin_hash"
    private const val KEY_FAVS = "favorites"
    private const val KEY_HISTORY = "history"
    private const val KEY_RECENT = "recently_played"
    private const val KEY_PLAYLISTS = "playlists"
    private const val KEY_RES_CAP = "resolution_cap"
    private const val KEY_HW_ACCEL = "hardware_acceleration"
    private const val KEY_BG_AUDIO = "background_audio"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun sha256(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(input.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun hasPin(context: Context): Boolean = !prefs(context).getString(KEY_PIN_HASH, null).isNullOrEmpty()

    fun setPin(context: Context, pin: String) {
        prefs(context).edit().putString(KEY_PIN_HASH, sha256(pin.trim())).apply()
    }

    fun verifyPin(context: Context, pin: String): Boolean {
        val stored = prefs(context).getString(KEY_PIN_HASH, null) ?: return false
        return stored == sha256(pin.trim())
    }

    fun getFavorites(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_FAVS, emptySet())?.toSet() ?: emptySet()

    fun toggleFavorite(context: Context, uri: String): Boolean {
        val current = getFavorites(context).toMutableSet()
        val added = if (current.contains(uri)) {
            current.remove(uri)
            false
        } else {
            current.add(uri)
            true
        }
        prefs(context).edit().putStringSet(KEY_FAVS, current).apply()
        return added
    }

    fun recordPlay(context: Context, uri: String) {
        val p = prefs(context)
        val hist = JSONArray(p.getString(KEY_HISTORY, "[]"))
        hist.put(JSONObject().put("uri", uri).put("ts", System.currentTimeMillis()))

        val recentList = mutableListOf(uri)
        val prevRecent = JSONArray(p.getString(KEY_RECENT, "[]"))
        for (i in 0 until prevRecent.length()) {
            val u = prevRecent.optString(i)
            if (u.isNotEmpty() && u != uri && recentList.size < 30) {
                recentList.add(u)
            }
        }
        p.edit()
            .putString(KEY_HISTORY, hist.toString())
            .putString(KEY_RECENT, JSONArray(recentList).toString())
            .apply()
    }

    fun getHistory(context: Context): List<Pair<String, Long>> {
        val arr = JSONArray(prefs(context).getString(KEY_HISTORY, "[]"))
        val out = mutableListOf<Pair<String, Long>>()
        for (i in arr.length() - 1 downTo 0) {
            val item = arr.optJSONObject(i) ?: continue
            val u = item.optString("uri")
            val ts = item.optLong("ts")
            if (u.isNotEmpty()) out.add(u to ts)
        }
        return out
    }

    fun getRecentlyPlayed(context: Context): List<String> {
        val arr = JSONArray(prefs(context).getString(KEY_RECENT, "[]"))
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val u = arr.optString(i)
            if (u.isNotEmpty()) out.add(u)
        }
        return out
    }

    fun getPlaylists(context: Context): List<PlaylistModel> {
        val arr = JSONArray(prefs(context).getString(KEY_PLAYLISTS, "[]"))
        val out = mutableListOf<PlaylistModel>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            val name = obj.optString("name")
            val uArr = obj.optJSONArray("uris") ?: JSONArray()
            val uris = mutableListOf<String>()
            for (j in 0 until uArr.length()) {
                val u = uArr.optString(j)
                if (u.isNotEmpty()) uris.add(u)
            }
            if (id.isNotEmpty() && name.isNotEmpty()) {
                out.add(PlaylistModel(id, name, uris))
            }
        }
        return out
    }

    fun createPlaylist(context: Context, name: String): List<PlaylistModel> {
        val list = getPlaylists(context).toMutableList()
        list.add(PlaylistModel("pl_${System.currentTimeMillis()}", name.trim(), emptyList()))
        savePlaylists(context, list)
        return list
    }

    fun addToPlaylist(context: Context, playlistId: String, videoUri: String): List<PlaylistModel> {
        val list = getPlaylists(context).map { pl ->
            if (pl.id == playlistId && !pl.videoUris.contains(videoUri)) {
                pl.copy(videoUris = pl.videoUris + videoUri)
            } else pl
        }
        savePlaylists(context, list)
        return list
    }

    fun removeFromPlaylist(context: Context, playlistId: String, videoUri: String): List<PlaylistModel> {
        val list = getPlaylists(context).map { pl ->
            if (pl.id == playlistId) pl.copy(videoUris = pl.videoUris.filterNot { it == videoUri }) else pl
        }
        savePlaylists(context, list)
        return list
    }

    private fun savePlaylists(context: Context, list: List<PlaylistModel>) {
        val arr = JSONArray()
        list.forEach { pl ->
            arr.put(
                JSONObject()
                    .put("id", pl.id)
                    .put("name", pl.name)
                    .put("uris", JSONArray(pl.videoUris))
            )
        }
        prefs(context).edit().putString(KEY_PLAYLISTS, arr.toString()).apply()
    }

    fun privateVaultDir(context: Context): File {
        val dir = File(context.filesDir, "private_vault")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun moveToPrivateVault(context: Context, video: VideoItem): Boolean {
        return try {
            val safeName = "${video.id}_${video.title.replace(Regex("[^a-zA-Z0-9._-]"), "_")}"
            val dest = File(privateVaultDir(context), safeName)
            context.contentResolver.openInputStream(video.uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            } ?: return false
            try {
                context.contentResolver.delete(video.uri, null, null)
            } catch (_: Exception) {
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun restoreFromPrivateVault(context: Context, vaultFile: File): Boolean {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, vaultFile.name.substringAfter("_", vaultFile.name))
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/AWMRichPlayer")
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(vaultFile).use { inp -> inp.copyTo(out) }
            } ?: return false
            vaultFile.delete()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getResolutionCap(context: Context): Int = prefs(context).getInt(KEY_RES_CAP, 0)
    fun setResolutionCap(context: Context, cap: Int) = prefs(context).edit().putInt(KEY_RES_CAP, cap).apply()

    fun getHardwareAcceleration(context: Context): Boolean = prefs(context).getBoolean(KEY_HW_ACCEL, true)
    fun setHardwareAcceleration(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_HW_ACCEL, enabled).apply()

    fun getBackgroundAudio(context: Context): Boolean = prefs(context).getBoolean(KEY_BG_AUDIO, true)
    fun setBackgroundAudio(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_BG_AUDIO, enabled).apply()
}

class AudioEffectsController(audioSessionId: Int) {
    val equalizer: Equalizer? = try {
        if (audioSessionId != 0) Equalizer(0, audioSessionId).apply { enabled = true } else null
    } catch (_: Exception) { null }

    val bassBoost: BassBoost? = try {
        if (audioSessionId != 0) BassBoost(0, audioSessionId).apply { enabled = true } else null
    } catch (_: Exception) { null }

    val loudnessEnhancer: LoudnessEnhancer? = try {
        if (audioSessionId != 0) LoudnessEnhancer(audioSessionId).apply { enabled = true } else null
    } catch (_: Exception) { null }

    fun setBassStrength(percent: Int) {
        val bb = bassBoost ?: return
        try {
            val strength = ((percent.coerceIn(0, 100) / 100f) * 1000).toInt().toShort()
            bb.enabled = strength > 0
            bb.setStrength(strength)
        } catch (_: Exception) {}
    }

    fun setVolumeBoostDb(boostPercent: Int) {
        val le = loudnessEnhancer ?: return
        try {
            val gainMb = boostPercent.coerceIn(0, 200) * 15
            le.enabled = gainMb > 0
            le.setTargetGain(gainMb)
        } catch (_: Exception) {}
    }

    fun release() {
        try { equalizer?.release() } catch (_: Exception) {}
        try { bassBoost?.release() } catch (_: Exception) {}
        try { loudnessEnhancer?.release() } catch (_: Exception) {}
    }
}

object MediaInspector {
    @OptIn(UnstableApi::class)
    fun inspect(context: Context, uri: Uri, player: ExoPlayer): MediaStreamInfo {
        var width = player.videoFormat?.width ?: 0
        var height = player.videoFormat?.height ?: 0
        var fps = player.videoFormat?.frameRate ?: 0f
        var vBitrate = (player.videoFormat?.bitrate ?: 0) / 1000
        var aBitrate = (player.audioFormat?.bitrate ?: 0) / 1000
        var vCodec = player.videoFormat?.sampleMimeType ?: "Unknown"
        var aCodec = player.audioFormat?.sampleMimeType ?: "Unknown"
        var colorTransfer = player.videoFormat?.colorInfo?.colorTransfer ?: Format.NO_VALUE

        try {
            val extractor = MediaExtractor()
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    if (width == 0 && fmt.containsKey(MediaFormat.KEY_WIDTH)) width = fmt.getInteger(MediaFormat.KEY_WIDTH)
                    if (height == 0 && fmt.containsKey(MediaFormat.KEY_HEIGHT)) height = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                    if (fps <= 0f && fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        fps = fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                    }
                    if (vBitrate <= 0 && fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        vBitrate = fmt.getInteger(MediaFormat.KEY_BIT_RATE) / 1000
                    }
                    if (fmt.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                        colorTransfer = fmt.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                    }
                    vCodec = mime
                } else if (mime.startsWith("audio/")) {
                    if (aBitrate <= 0 && fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        aBitrate = fmt.getInteger(MediaFormat.KEY_BIT_RATE) / 1000
                    }
                    aCodec = mime
                }
            }
            extractor.release()
        } catch (_: Exception) {}

        val isHdr = colorTransfer == MediaFormat.COLOR_TRANSFER_ST2084 ||
            colorTransfer == MediaFormat.COLOR_TRANSFER_HLG ||
            colorTransfer == 6 || colorTransfer == 7
        val hdrLabel = when (colorTransfer) {
            MediaFormat.COLOR_TRANSFER_ST2084, 6 -> "HDR10 / PQ"
            MediaFormat.COLOR_TRANSFER_HLG, 7 -> "HLG HDR"
            else -> "SDR"
        }
        val decoder = if (RichStore.getHardwareAcceleration(context)) "MediaCodec HW / ExoPlayer" else "Software / ExoPlayer"

        return MediaStreamInfo(
            width = width,
            height = height,
            fps = fps,
            videoBitrateKbps = vBitrate,
            audioBitrateKbps = aBitrate,
            videoCodec = vCodec,
            audioCodec = aCodec,
            isHdr = isHdr,
            hdrLabel = hdrLabel,
            decoderName = decoder
        )
    }

    @OptIn(UnstableApi::class)
    fun applyResolutionCap(player: ExoPlayer, capHeight: Int) {
        val tracks: Tracks = player.currentTracks
        val overrides = mutableListOf<TrackSelectionOverride>()
        if (capHeight > 0) {
            for (group in tracks.groups) {
                if (group.type == C.TRACK_TYPE_VIDEO && group.isSupported) {
                    val eligibleIndices = mutableListOf<Int>()
                    for (i in 0 until group.length) {
                        val fmt = group.getTrackFormat(i)
                        if (fmt.height in 1..capHeight) {
                            eligibleIndices.add(i)
                        }
                    }
                    if (eligibleIndices.isNotEmpty()) {
                        overrides.add(TrackSelectionOverride(group.mediaTrackGroup, eligibleIndices))
                    }
                }
            }
        }
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .apply { overrides.forEach { addOverride(it) } }
            .build()
    }
}

object VideoTools {
    fun captureViewBitmap(view: View): Bitmap? {
        if (view.width <= 0 || view.height <= 0) return null
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        view.draw(canvas)
        return bmp
    }

    fun savePngToGallery(context: Context, bitmap: Bitmap, prefix: String = "AWM_Shot"): Uri? {
        val name = "${prefix}_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AWMRichPlayer")
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        context.contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return uri
    }

    fun createGifFromRange(
        context: Context,
        videoUri: Uri,
        startMs: Long,
        endMs: Long,
        fps: Int = 8,
        maxWidth: Int = 480
    ): Uri? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, videoUri)
            val safeStart = startMs.coerceAtLeast(0L)
            val safeEnd = endMs.coerceAtLeast(safeStart + 500L).coerceAtMost(safeStart + 10_000L)
            val stepUs = 1_000_000L / fps.coerceIn(3, 15)
            val frames = mutableListOf<Bitmap>()
            var tUs = safeStart * 1000L
            val endUs = safeEnd * 1000L
            while (tUs <= endUs && frames.size < 45) {
                val frame = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST)
                if (frame != null) {
                    val ratio = frame.width.toFloat().coerceAtLeast(1f)
                    val targetW = maxWidth.coerceAtMost(frame.width)
                    val targetH = ((frame.height.toFloat() / ratio) * targetW).roundToInt().coerceAtLeast(1)
                    frames.add(Bitmap.createScaledBitmap(frame, targetW, targetH, true))
                }
                tUs += stepUs
            }
            if (frames.isEmpty()) return null

            val gifBytes = encodeAnimatedGif(frames, delayMs = 1000 / fps.coerceIn(3, 15))
            val name = "AWM_Clip_${System.currentTimeMillis()}.gif"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/gif")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AWMRichPlayer")
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { it.write(gifBytes) }
            uri
        } catch (_: Exception) {
            null
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun encodeAnimatedGif(frames: List<Bitmap>, delayMs: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val width = frames.first().width
        val height = frames.first().height
        val delayCentis = (delayMs / 10).coerceAtLeast(2)

        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShortLe(out, width)
        writeShortLe(out, height)
        out.write(0x70)
        out.write(0x00)
        out.write(0x00)

        out.write(0x21)
        out.write(0xFF)
        out.write(11)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(3)
        out.write(1)
        writeShortLe(out, 0)
        out.write(0)

        for (bmp in frames) {
            val pixels = IntArray(width * height)
            bmp.getPixels(pixels, 0, width, 0, 0, width, height)
            val palette = buildPalette()
            val indexed = ByteArray(pixels.size)
            for (i in pixels.indices) {
                indexed[i] = nearestColorIndex(pixels[i]).toByte()
            }

            out.write(0x21)
            out.write(0xF9)
            out.write(4)
            out.write(0x04)
            writeShortLe(out, delayCentis)
            out.write(0x00)
            out.write(0x00)

            out.write(0x2C)
            writeShortLe(out, 0)
            writeShortLe(out, 0)
            writeShortLe(out, width)
            writeShortLe(out, height)
            out.write(0x87)

            for (c in palette) {
                out.write((c ushr 16) and 0xFF)
                out.write((c ushr 8) and 0xFF)
                out.write(c and 0xFF)
            }

            val lzw = lzwEncode(8, indexed)
            out.write(8)
            var offset = 0
            while (offset < lzw.size) {
                val chunk = minOf(255, lzw.size - offset)
                out.write(chunk)
                out.write(lzw, offset, chunk)
                offset += chunk
            }
            out.write(0)
        }

        out.write(0x3B)
        return out.toByteArray()
    }

    private fun buildPalette(): IntArray {
        val pal = IntArray(256)
        val levels = intArrayOf(0, 51, 102, 153, 204, 255)
        var idx = 0
        for (r in levels) {
            for (g in levels) {
                for (b in levels) {
                    if (idx < 216) {
                        pal[idx++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }
        while (idx < 256) {
            val v = ((idx - 216) * 255) / 39
            pal[idx++] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return pal
    }

    private fun nearestColorIndex(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val ri = ((r / 51f).roundToInt()).coerceIn(0, 5)
        val gi = ((g / 51f).roundToInt()).coerceIn(0, 5)
        val bi = ((b / 51f).roundToInt()).coerceIn(0, 5)
        return ri * 36 + gi * 6 + bi
    }

    private fun lzwEncode(minCodeSize: Int, data: ByteArray): ByteArray {
        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        var codeSize = minCodeSize + 1
        var nextCode = eoiCode + 1
        val maxCode = 4096

        val table = HashMap<Long, Int>(4096)
        fun resetTable() {
            table.clear()
            codeSize = minCodeSize + 1
            nextCode = eoiCode + 1
        }
        resetTable()

        val bitBuf = ByteArrayOutputStream()
        var currentBits = 0
        var bitCount = 0

        fun writeCode(code: Int) {
            currentBits = currentBits or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                bitBuf.write(currentBits and 0xFF)
                currentBits = currentBits ushr 8
                bitCount -= 8
            }
        }

        writeCode(clearCode)
        var prefix = data[0].toInt() and 0xFF
        for (i in 1 until data.size) {
            val k = data[i].toInt() and 0xFF
            val key = (prefix.toLong() shl 8) or k.toLong()
            val existing = table[key]
            if (existing != null) {
                prefix = existing
            } else {
                writeCode(prefix)
                if (nextCode < maxCode) {
                    table[key] = nextCode++
                    if (nextCode > (1 shl codeSize) && codeSize < 12) {
                        codeSize++
                    }
                } else {
                    writeCode(clearCode)
                    resetTable()
                }
                prefix = k
            }
        }
        writeCode(prefix)
        writeCode(eoiCode)
        if (bitCount > 0) {
            bitBuf.write(currentBits and 0xFF)
        }
        return bitBuf.toByteArray()
    }

    private fun writeShortLe(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    fun getSeekThumbnail(context: Context, uri: Uri, positionMs: Long): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val raw = retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            raw?.let {
                val w = 220
                val h = ((it.height.toFloat() / it.width.coerceAtLeast(1)) * w).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(it, w, h, true)
            }
        } catch (_: Exception) {
            null
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    fun subtitleMimeType(uri: Uri): String {
        val s = uri.toString().lowercase(Locale.US)
        return when {
            s.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            s.endsWith(".ass") || s.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            s.endsWith(".ttml") || s.endsWith(".xml") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }
}
