package it.studio2

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import it.studio2.audio.WhisperModel
import it.studio2.audio.WhisperModelStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files

class DownloadCpuTest {
    @Test
    fun downloadAndVerifyBase() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("downloadBase") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val temp = Files.createTempDirectory(app.cacheDir.toPath(), "whisper-test").toFile()
        val context = object : ContextWrapper(app) {
            override fun getFilesDir() = temp
        }
        try {
            val store = WhisperModelStore(context, WhisperModel.BASE)
            runBlocking {
                store.download(this)
                val state = withTimeout(120000) {
                    store.state.first { it is WhisperModelStore.State.Ready || it is WhisperModelStore.State.Error }
                }
                assertTrue(state.toString(), store.modelReady())
            }
            store.delete()
            assertTrue(!store.modelReady())
        } finally {
            temp.deleteRecursively()
        }
    }
}
