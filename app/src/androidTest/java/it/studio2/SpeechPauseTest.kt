package it.studio2

import androidx.test.ext.junit.runners.AndroidJUnit4
import it.studio2.audio.SpeechPause
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpeechPauseTest {
    @Test
    fun sendsOnlyAfterSpeechAndAnUninterruptedPause() {
        val pause = SpeechPause(120.0)
        val block = 1600 // 50 ms a 16 kHz, PCM16 mono
        repeat(80) { assertFalse(pause.update(8.0, block)) }
        assertFalse(pause.update(190.0, block)) // rumore isolato
        repeat(40) { assertFalse(pause.update(12.0, block)) }
        assertFalse(pause.hasSpeech)
        repeat(4) { assertFalse(pause.update(150.0, block)) }
        assertTrue(pause.hasSpeech)
        repeat(20) { assertFalse(pause.update(12.0, block)) } // pausa di un secondo
        assertFalse(pause.update(95.0, block)) // ultima sillaba, più bassa
        repeat(27) { assertFalse(pause.update(12.0, block)) }
        assertTrue(pause.update(12.0, block))
    }
}
