package tw.vic.audiocutter

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.max

data class SourceInfo(
    val uri: Uri,
    val displayName: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val codecLabel: String,
    val sampleRate: Int,
    val channels: Int,
)

object MediaTools {

    const val SAVE_FOLDER = "Music/音軌擷取"

    fun probe(context: Context, uri: Uri): SourceInfo {
        val name = queryDisplayName(context, uri) ?: "未命名"
        val mimeFromResolver = context.contentResolver.getType(uri) ?: ""
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            var hasVideo = mimeFromResolver.startsWith("video/")
            for (i in 0 until ex.trackCount) {
                val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
                if (m.startsWith("video/")) hasVideo = true
            }
            val track = PcmDecoder.findAudioTrack(ex)
            if (track < 0) {
                throw IllegalStateException(
                    if (hasVideo) "這部影片沒有音軌（可能是靜音影片）" else "無法辨識這個檔案的音訊"
                )
            }
            val f = ex.getTrackFormat(track)
            var durUs = f.safeLong(MediaFormat.KEY_DURATION, 0L)
            if (durUs <= 0) durUs = retrieverDurationMs(context, uri) * 1000L
            if (durUs <= 0) throw IllegalStateException("讀不到這個檔案的長度")
            return SourceInfo(
                uri = uri,
                displayName = name,
                isVideo = hasVideo,
                durationMs = durUs / 1000L,
                codecLabel = codecLabel(f.getString(MediaFormat.KEY_MIME) ?: ""),
                sampleRate = f.safeInt(MediaFormat.KEY_SAMPLE_RATE, 0),
                channels = f.safeInt(MediaFormat.KEY_CHANNEL_COUNT, 0),
            )
        } finally {
            ex.release()
        }
    }

    private fun retrieverDurationMs(context: Context, uri: Uri): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) { 0L } finally { r.release() }
    }

    private fun codecLabel(mime: String): String = when (mime.lowercase()) {
        "audio/mp4a-latm" -> "AAC"
        "audio/mpeg" -> "MP3"
        "audio/opus" -> "Opus"
        "audio/vorbis" -> "Vorbis"
        "audio/flac" -> "FLAC"
        "audio/raw" -> "PCM"
        "audio/3gpp" -> "AMR-NB"
        "audio/amr-wb" -> "AMR-WB"
        "audio/ac3" -> "AC-3"
        "audio/eac3" -> "E-AC-3"
        else -> mime.removePrefix("audio/").uppercase()
    }

    fun queryDisplayName(context: Context, uri: Uri): String? {
        val name: String? = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Exception) {
            null
        }
        return name ?: uri.lastPathSegment
    }

    /** Decode [startMs, endMs) and write it as MP3 to [out]. */
    fun exportMp3(
        context: Context, uri: Uri, startMs: Long, endMs: Long,
        bitrateKbps: Int, title: String, out: OutputStream,
        isActive: () -> Boolean, onProgress: (Float) -> Unit,
    ) {
        val startUs = startMs * 1000L
        val endUs = endMs * 1000L
        val span = (endUs - startUs).coerceAtLeast(1L).toFloat()
        var handle = 0L
        var mp3 = ByteArray(0)
        var lastReport = 0L
        try {
            PcmDecoder.decode(context, uri, startUs, endUs) { pcm, frames, ch, sr, pts ->
                if (!isActive()) return@decode false
                if (handle == 0L) {
                    handle = Mp3Encoder.nativeInit(sr, ch, bitrateKbps, 2, title)
                    if (handle == 0L) throw IllegalStateException("MP3 編碼器無法啟動（取樣率 $sr Hz）")
                }
                val need = (frames * 1.25).toInt() + 7200
                if (mp3.size < need) mp3 = ByteArray(need)
                val n = Mp3Encoder.nativeEncode(handle, pcm, frames, ch, mp3)
                if (n < 0) throw IllegalStateException("MP3 編碼失敗（代碼 $n）")
                if (n > 0) out.write(mp3, 0, n)
                val now = System.currentTimeMillis()
                if (now - lastReport > 100) {
                    lastReport = now
                    onProgress(((pts - startUs) / span).coerceIn(0f, 1f))
                }
                true
            }
            if (!isActive()) return
            if (handle == 0L) throw IllegalStateException("選取的範圍內沒有可用的聲音")
            if (mp3.size < 7200) mp3 = ByteArray(7200)
            val n = Mp3Encoder.nativeFlush(handle, mp3)
            if (n > 0) out.write(mp3, 0, n)
            out.flush()
            onProgress(1f)
        } finally {
            if (handle != 0L) Mp3Encoder.nativeClose(handle)
        }
    }

    /** Peak envelope of the whole track in [buckets] columns (0..1). Calls back progressively. */
    fun waveform(
        context: Context, uri: Uri, durationMs: Long, buckets: Int,
        isActive: () -> Boolean, onUpdate: (FloatArray, Float) -> Unit,
    ) {
        val peaks = FloatArray(buckets)
        val durUs = (durationMs * 1000L).coerceAtLeast(1L)
        var lastEmit = 0L
        PcmDecoder.decode(context, uri, 0L, durUs + 10_000_000L) { pcm, frames, ch, sr, pts ->
            if (!isActive()) return@decode false
            val stride = 8
            var i = 0
            while (i < frames) {
                val tUs = pts + i * 1_000_000L / sr
                val b = ((tUs * buckets) / durUs).toInt()
                if (b in 0 until buckets) {
                    var v = abs(pcm[i * ch].toInt())
                    if (ch == 2) v = max(v, abs(pcm[i * ch + 1].toInt()))
                    val f = v / 32768f
                    if (f > peaks[b]) peaks[b] = f
                }
                i += stride
            }
            val now = System.currentTimeMillis()
            if (now - lastEmit > 250) {
                lastEmit = now
                onUpdate(peaks.copyOf(), (pts.toFloat() / durUs).coerceIn(0f, 1f))
            }
            true
        }
        if (isActive()) onUpdate(peaks.copyOf(), 1f)
    }

    // ---------- Saving ----------

    fun sanitizeFileName(raw: String): String {
        var s = raw.trim().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        if (s.lowercase().endsWith(".mp3")) s = s.dropLast(4)
        s = s.trim().trimStart('.')
        if (s.isEmpty()) s = "audio"
        return s.take(120)
    }

    /** Creates a pending entry in Music/音軌擷取. */
    fun createMusicEntry(context: Context, baseName: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$baseName.mp3")
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, SAVE_FOLDER)
            put(MediaStore.MediaColumns.TITLE, baseName)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                put(MediaStore.Audio.AudioColumns.IS_MUSIC, 1)
            }
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return context.contentResolver.insert(collection, values)
            ?: throw IllegalStateException("無法在「音樂」資料夾建立檔案")
    }

    fun publishMusicEntry(context: Context, uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        context.contentResolver.update(uri, values, null, null)
    }

    fun deleteQuietly(context: Context, uri: Uri) {
        try {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            } else {
                context.contentResolver.delete(uri, null, null)
            }
        } catch (_: Exception) {}
    }
}
