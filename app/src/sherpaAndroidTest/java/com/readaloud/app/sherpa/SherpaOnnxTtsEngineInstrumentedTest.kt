package com.readaloud.app.sherpa

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SherpaOnnxTtsEngineInstrumentedTest {

    @Test
    fun synthesizeChineseProducesPcm() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = SherpaOnnxTtsEngine(context, File(context.filesDir, "models"))
        try {
            engine.load()
            assertTrue(engine.isReady)
            val audio = engine.synthesize("你好，世界")
            assertTrue(audio.pcm16.isNotEmpty())
            assertTrue(audio.sampleRate > 0)
        } finally {
            engine.release()
        }
    }
}
