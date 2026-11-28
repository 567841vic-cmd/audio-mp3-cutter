package tw.vic.audiocutter

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/**
 * Decodes the first audio track of an audio or video file to 16-bit PCM,
 * trimmed sample-accurately to [startUs, endUs). Output is mono or stereo
 * (anything with more channels is downmixed to stereo).
 */
object PcmDecoder {

    fun interface Sink {
        /** pcm is interleaved and reused between calls. Return false to stop. */
        fun onPcm(pcm: ShortArray, frames: Int, channels: Int, sampleRate: Int, ptsUs: Long): Boolean
    }

    fun findAudioTrack(ex: MediaExtractor): Int {
        for (i in 0 until ex.trackCount) {
            val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return -1
    }

    fun decode(context: Context, uri: Uri, startUs: Long, endUs: Long, sink: Sink) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            val track = findAudioTrack(ex)
            if (track < 0) throw IllegalStateException("這個檔案裡找不到音軌")
            ex.selectTrack(track)
            val inFormat = ex.getTrackFormat(track)
            val mime = inFormat.getString(MediaFormat.KEY_MIME)!!
            if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(inFormat, null, null, 0)
            c.start()

            var sampleRate = inFormat.safeInt(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var srcChannels = inFormat.safeInt(MediaFormat.KEY_CHANNEL_COUNT, 2)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var formatKnown = false

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var finished = false
            var out = ShortArray(0)
            val feedLimitUs = endUs + 1_000_000L

            fun readOutputFormat() {
                val f = c.outputFormat
                sampleRate = f.safeInt(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                srcChannels = f.safeInt(MediaFormat.KEY_CHANNEL_COUNT, srcChannels)
                pcmEncoding = f.safeInt(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                formatKnown = true
            }

            while (!finished) {
                if (!inputDone) {
                    val inIdx = c.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = c.getInputBuffer(inIdx)!!
                        val size = ex.readSampleData(buf, 0)
                        val t = ex.sampleTime
                        if (size < 0 || t > feedLimitUs) {
                            c.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(inIdx, 0, size, t, 0)
                            ex.advance()
                        }
                    }
                }

                val outIdx = c.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> readOutputFormat()
                    outIdx >= 0 -> {
                        if (!formatKnown) readOutputFormat()
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (info.size > 0) {
                            val buf = c.getOutputBuffer(outIdx)!!
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            buf.order(ByteOrder.nativeOrder())
                            val isFloat = pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT
                            val bytesPerSample = if (isFloat) 4 else 2
                            val ch = srcChannels.coerceAtLeast(1)
                            val frames = info.size / (bytesPerSample * ch)
                            val bufStart = info.presentationTimeUs

                            var skip = 0
                            if (bufStart < startUs) {
                                skip = (((startUs - bufStart) * sampleRate + 999_999) / 1_000_000L)
                                    .toInt().coerceIn(0, frames)
                            }
                            val endFrame = (((endUs - bufStart) * sampleRate) / 1_000_000L)
                                .coerceIn(0L, frames.toLong()).toInt()
                            if (endFrame < frames) finished = true

                            val n = endFrame - skip
                            if (n > 0) {
                                val outCh = if (ch == 1) 1 else 2
                                if (out.size < n * outCh) out = ShortArray(n * outCh)
                                if (isFloat) {
                                    val fb = buf.asFloatBuffer()
                                    convert(n, skip, ch, outCh, out) { idx -> floatToShort(fb.get(idx)) }
                                } else {
                                    val sb = buf.asShortBuffer()
                                    convert(n, skip, ch, outCh, out) { idx -> sb.get(idx).toInt() }
                                }
                                val pts = bufStart + skip * 1_000_000L / sampleRate
                                if (!sink.onPcm(out, n, outCh, sampleRate, pts)) finished = true
                            }
                        }
                        c.releaseOutputBuffer(outIdx, false)
                        if (eos) finished = true
                    }
                }
            }
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            ex.release()
        }
    }

    private fun floatToShort(f: Float): Int = (f * 32767f).toInt()

    private inline fun convert(
        n: Int, skip: Int, ch: Int, outCh: Int, out: ShortArray, sample: (Int) -> Int
    ) {
        for (i in 0 until n) {
            val base = (skip + i) * ch
            if (outCh == 1) {
                out[i] = clip(sample(base))
            } else if (ch == 2) {
                out[2 * i] = clip(sample(base))
                out[2 * i + 1] = clip(sample(base + 1))
            } else if (ch == 6) {
                // 5.1: FL FR FC LFE BL BR -> stereo
                val fl = sample(base); val fr = sample(base + 1); val fc = sample(base + 2)
                val bl = sample(base + 4); val br = sample(base + 5)
                out[2 * i] = clip(((fl + 0.707f * fc + 0.707f * bl) / 2.414f).toInt())
                out[2 * i + 1] = clip(((fr + 0.707f * fc + 0.707f * br) / 2.414f).toInt())
            } else {
                out[2 * i] = clip(sample(base))
                out[2 * i + 1] = clip(sample(base + 1))
            }
        }
    }

    private fun clip(v: Int): Short = v.coerceIn(-32768, 32767).toShort()
}

fun MediaFormat.safeInt(key: String, def: Int): Int =
    try { if (containsKey(key)) getInteger(key) else def } catch (_: Exception) { def }

fun MediaFormat.safeLong(key: String, def: Long): Long =
    try { if (containsKey(key)) getLong(key) else def } catch (_: Exception) { def }
