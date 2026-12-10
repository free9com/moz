package com.readaloud.app.tts

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SystemTtsEngineInstrumentedTest {

    @Test
    fun synthesizeChineseProducesPcm() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = SystemTtsEngine(context)
        try {
            try {
                engine.load()
            } catch (e: IllegalStateException) {
                assumeNoException("设备缺少中文 TTS 语音数据，跳过", e)
            }
            assertTrue(engine.isReady)
            val audio = engine.synthesize("你好，世界")
            assertTrue(audio.pcm16.isNotEmpty())
            assertTrue(audio.sampleRate > 0)
        } finally {
            engine.release()
        }
    }
}
