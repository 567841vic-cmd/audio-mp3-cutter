package tw.vic.audiocutter

/** Thin JNI wrapper around LAME (libmp3lame). */
object Mp3Encoder {
    init {
        System.loadLibrary("mp3lame_jni")
    }

    @JvmStatic external fun nativeInit(
        sampleRate: Int, channels: Int, bitrateKbps: Int, quality: Int, title: String?
    ): Long

    @JvmStatic external fun nativeEncode(
        handle: Long, pcm: ShortArray, frames: Int, channels: Int, out: ByteArray
    ): Int

    @JvmStatic external fun nativeFlush(handle: Long, out: ByteArray): Int
    @JvmStatic external fun nativeClose(handle: Long)
    @JvmStatic external fun nativeVersion(): String
}
