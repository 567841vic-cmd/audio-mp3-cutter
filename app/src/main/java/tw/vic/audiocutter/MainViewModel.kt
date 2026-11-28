package tw.vic.audiocutter

import android.app.Application
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SaveResult(val uri: Uri, val label: String)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx get() = getApplication<Application>()

    var source by mutableStateOf<SourceInfo?>(null); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)

    var startMs by mutableLongStateOf(0L); private set
    var endMs by mutableLongStateOf(0L); private set

    var peaks by mutableStateOf<FloatArray?>(null); private set
    var waveProgress by mutableFloatStateOf(0f); private set

    // preview
    var playerReady by mutableStateOf(false); private set
    var playerError by mutableStateOf<String?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var positionMs by mutableLongStateOf(0L); private set
    var loop by mutableStateOf(false)

    // output
    var fileName by mutableStateOf("")
    var bitrate by mutableIntStateOf(192)
    var exporting by mutableStateOf(false); private set
    var exportProgress by mutableFloatStateOf(0f); private set
    var result by mutableStateOf<SaveResult?>(null); private set

    private var player: MediaPlayer? = null
    private var seeking = false
        set(v) { field = v; if (v) seekStartedAt = System.currentTimeMillis() }
    private var seekStartedAt = 0L
    private var stopAtMs = 0L
    private var pollJob: Job? = null
    private var waveJob: Job? = null
    private var exportJob: Job? = null

    val lengthMs get() = (endMs - startMs).coerceAtLeast(0L)

    // ---------------- loading ----------------

    fun open(uri: Uri) {
        if (exporting) return
        releasePlayer()
        waveJob?.cancel()
        error = null
        result = null
        peaks = null
        waveProgress = 0f
        loading = true
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { MediaTools.probe(ctx, uri) }
                source = info
                startMs = 0L
                endMs = info.durationMs
                positionMs = 0L
                fileName = MediaTools.sanitizeFileName(info.displayName.substringBeforeLast('.'))
                preparePlayer(uri)
                startWaveform(info)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                source = null
                error = e.message ?: "無法開啟這個檔案"
            } finally {
                loading = false
            }
        }
    }

    private fun startWaveform(info: SourceInfo) {
        waveJob = viewModelScope.launch(Dispatchers.Default) {
            val ctxJob = coroutineContext
            try {
                MediaTools.waveform(ctx, info.uri, info.durationMs, 600, { ctxJob.isActive }) { p, prog ->
                    viewModelScope.launch {
                        if (source?.uri == info.uri) { peaks = p; waveProgress = prog }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // waveform is optional; leave whatever was drawn
                viewModelScope.launch { if (source?.uri == info.uri) waveProgress = 1f }
            }
        }
    }

    // ---------------- range ----------------

    fun setStart(ms: Long): Long {
        val d = source?.durationMs ?: return 0L
        startMs = ms.coerceIn(0L, (endMs - MIN_LEN).coerceAtLeast(0L)).coerceAtMost(d)
        return startMs
    }

    fun setEnd(ms: Long): Long {
        val d = source?.durationMs ?: return 0L
        endMs = ms.coerceIn((startMs + MIN_LEN).coerceAtMost(d), d)
        return endMs
    }

    fun setRange(s: Long, e: Long) {
        val d = source?.durationMs ?: return
        var ns = s.coerceIn(0L, d)
        var ne = e.coerceIn(0L, d)
        if (ne - ns < MIN_LEN) {
            if (ns != startMs) ns = (ne - MIN_LEN).coerceAtLeast(0L) else ne = (ns + MIN_LEN).coerceAtMost(d)
        }
        startMs = ns
        endMs = ne
    }

    fun resetRange() {
        val d = source?.durationMs ?: return
        startMs = 0L
        endMs = d
    }

    // ---------------- preview ----------------

    private fun preparePlayer(uri: Uri) {
        playerReady = false
        playerError = null
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setDataSource(ctx, uri)
            mp.setOnPreparedListener { if (player === mp) playerReady = true }
            mp.setOnErrorListener { _, _, _ ->
                if (player === mp) {
                    playerReady = false
                    isPlaying = false
                    playerError = "這個格式無法試聽，但仍可轉存 MP3"
                }
                true
            }
            mp.setOnSeekCompleteListener { seeking = false }
            mp.setOnCompletionListener { if (player === mp) { isPlaying = false; stopPolling() } }
            mp.prepareAsync()
        } catch (e: Exception) {
            playerError = "這個格式無法試聽，但仍可轉存 MP3"
        }
    }

    /** Play from [fromMs] until the end of the selection. */
    fun playFrom(fromMs: Long) {
        val mp = player ?: return
        if (!playerReady) return
        val from = fromMs.coerceIn(startMs, (endMs - 50).coerceAtLeast(startMs))
        stopAtMs = endMs
        seeking = true
        mp.seekTo(from, MediaPlayer.SEEK_CLOSEST)
        positionMs = from
        mp.start()
        isPlaying = true
        startPolling()
    }

    fun playSelection() = playFrom(startMs)
    fun playEnding() = playFrom(endMs - 3000)

    fun togglePlay() {
        if (isPlaying) pause()
        else if (positionMs in startMs until endMs - 50) playFrom(positionMs)
        else playSelection()
    }

    fun pause() {
        player?.let { if (playerReady && it.isPlaying) it.pause() }
        isPlaying = false
        stopPolling()
    }

    fun seekTo(ms: Long) {
        val d = source?.durationMs ?: return
        val t = ms.coerceIn(0L, d)
        positionMs = t
        val mp = player ?: return
        if (!playerReady) return
        seeking = true
        mp.seekTo(t, MediaPlayer.SEEK_CLOSEST)
        if (isPlaying) stopAtMs = if (t < endMs) endMs else d
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                val mp = player ?: break
                if (seeking && System.currentTimeMillis() - seekStartedAt > 800) seeking = false
                if (!seeking) {
                    val pos = try { mp.currentPosition.toLong() } catch (_: Exception) { break }
                    positionMs = pos
                    if (pos >= stopAtMs) {
                        if (loop && stopAtMs == endMs) {
                            seeking = true
                            mp.seekTo(startMs, MediaPlayer.SEEK_CLOSEST)
                            positionMs = startMs
                        } else {
                            mp.pause()
                            isPlaying = false
                            positionMs = stopAtMs
                            break
                        }
                    }
                }
                delay(30)
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun releasePlayer() {
        stopPolling()
        isPlaying = false
        playerReady = false
        player?.let { try { it.release() } catch (_: Exception) {} }
        player = null
    }

    // ---------------- export ----------------

    fun saveToMusic() = runExport(target = null)
    fun saveToDocument(uri: Uri) = runExport(target = uri)

    private fun runExport(target: Uri?) {
        val info = source ?: return
        if (exporting) return
        pause()
        val base = MediaTools.sanitizeFileName(fileName)
        fileName = base
        val s = startMs
        val e = endMs
        val br = bitrate
        exporting = true
        exportProgress = 0f
        result = null
        error = null
        exportJob = viewModelScope.launch {
            var created: Uri? = null
            try {
                val res = withContext(Dispatchers.IO) {
                    val ctxJob = coroutineContext
                    val outUri = target ?: MediaTools.createMusicEntry(ctx, base).also { created = it }
                    val os = ctx.contentResolver.openOutputStream(outUri, "wt")
                        ?: throw IllegalStateException("無法寫入檔案")
                    os.use {
                        MediaTools.exportMp3(ctx, info.uri, s, e, br, base, it, { ctxJob.isActive }) { p ->
                            viewModelScope.launch { exportProgress = p }
                        }
                    }
                    if (!ctxJob.isActive) throw CancellationException()
                    if (target == null) MediaTools.publishMusicEntry(ctx, outUri)
                    val shown = MediaTools.queryDisplayName(ctx, outUri) ?: "$base.mp3"
                    SaveResult(
                        outUri,
                        if (target == null) "音樂 / 音軌擷取 / $shown" else shown
                    )
                }
                result = res
            } catch (ex: CancellationException) {
                created?.let { MediaTools.deleteQuietly(ctx, it) }
                if (target != null) MediaTools.deleteQuietly(ctx, target)
            } catch (ex: Exception) {
                created?.let { MediaTools.deleteQuietly(ctx, it) }
                error = "轉檔失敗：" + (ex.message ?: ex.javaClass.simpleName)
            } finally {
                exporting = false
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    fun dismissResult() { result = null }

    override fun onCleared() {
        releasePlayer()
        super.onCleared()
    }

    companion object {
        const val MIN_LEN = 100L
    }
}
