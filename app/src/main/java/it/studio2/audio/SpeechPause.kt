package it.studio2.audio

/** Detect the end of one spoken turn from PCM duration, independently of decoder latency. */
internal class SpeechPause(private val threshold: Double) {
    var hasSpeech = false
        private set
    var voiceBytes = 0
        private set
    var quietBytes = 0
        private set

    fun update(amplitude: Double, bytes: Int): Boolean {
        val gate = if (hasSpeech) threshold * 0.65 else threshold
        if (amplitude >= gate) {
            voiceBytes += bytes
            quietBytes = 0
            if (voiceBytes >= VoiceRecorder.BYTES_PER_SECOND / 10) hasSpeech = true
        } else {
            voiceBytes = 0
            if (hasSpeech) quietBytes += bytes
        }
        return quietBytes >= VoiceRecorder.BYTES_PER_SECOND * 14 / 10
    }
}
