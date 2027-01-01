package it.studio2.audio

/** Gain per PCM16 block, capped at 12x and below clipping. Leave near silence alone. */
object QuietSpeech {
    fun boost(pcm: ByteArray) {
        fun sample(i: Int) = (pcm[i].toInt() and 255) or (pcm[i+1].toInt() shl 8)
        var peak = 0
        for (i in 0 until pcm.lastIndex step 2) peak = maxOf(peak, kotlin.math.abs(sample(i)))
        if (peak < 64 || peak >= 10000) return
        val gain = minOf(12.0, 10000.0 / peak)
        for (i in 0 until pcm.lastIndex step 2) {
            val value = (sample(i) * gain).toInt()
            pcm[i] = value.toByte()
            pcm[i+1] = (value shr 8).toByte()
        }
    }
}
