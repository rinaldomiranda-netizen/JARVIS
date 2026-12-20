package br.com.jarvis.assistant

import android.content.Context
import android.media.AudioManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.jarvis.assistant.TestSupport.context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Lanterna, volume e foto por voz no aparelho de verdade (emulador): o comando age e responde certo. */
@RunWith(AndroidJUnit4::class)
class FuncoesCelularTest {

    @Test
    fun lanternaLigaEDesligaOuExplicaQueNaoTem() {
        TestSupport.endSession()
        // Frase falada de verdade, com a sessão encerrada: tem que agir (a sessão começa sozinha).
        assertEquals(VoiceCommand.FLASH_ON, VoiceCommandParser.parse("Jarvis, liga a lanterna").command)
        val liga = TestSupport.execute(VoiceCommand.FLASH_ON)
        if (FuncoesCelular.temLanterna(context)) {
            assertTrue(liga.message, liga.success)
            assertTrue(TestSupport.waitUntil { FuncoesCelular.lanternaLigada.value })
            val desliga = TestSupport.execute(VoiceCommand.FLASH_OFF)
            assertTrue(desliga.message, desliga.success)
            assertTrue(TestSupport.waitUntil { !FuncoesCelular.lanternaLigada.value })
        } else {
            assertFalse(liga.success)
            assertTrue(liga.message, liga.message.contains("não tem lanterna"))
        }
        assertFalse(liga.message.contains("Inicie uma sessão"))
    }

    @Test
    fun volumeSobeEDesce() {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, max / 2, 0)
        val antes = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        assertTrue(TestSupport.execute(VoiceCommand.VOLUME_UP).success)
        assertTrue(am.getStreamVolume(AudioManager.STREAM_MUSIC) > antes)
        assertTrue(TestSupport.execute(VoiceCommand.VOLUME_DOWN).success)
        assertEquals(antes, am.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun fotoPorVozAbreACameraDoJarvis() {
        val r = TestSupport.execute(VoiceCommand.TAKE_PHOTO)
        assertTrue(r.message, r.success)
        assertTrue(TestSupport.waitUntil { JarvisNav.screen.value == Screen.FOTO })
        TestSupport.onMain { JarvisNav.go(Screen.INICIO) }
    }
}
