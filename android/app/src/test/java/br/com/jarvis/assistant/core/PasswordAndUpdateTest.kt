package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordAndUpdateTest {
    @Test fun senhaInicialValeAteSerTrocada() {
        assertTrue(PasswordHash.verify("1234", null))
        assertFalse(PasswordHash.verify("0000", null))
        val stored = PasswordHash.create("nova-senha", iterations = 1_000)
        assertFalse(stored.hash.contains("nova"))
        assertTrue(PasswordHash.verify("nova-senha", stored))
        assertFalse(PasswordHash.verify("1234", stored))
        assertNotNull(PasswordHash.problemWith("12"))
        assertNull(PasswordHash.problemWith("abcd"))
    }

    @Test fun cincoErrosBloqueiamPorUmMinuto() {
        var now = 0L
        val guard = LoginGuard { now }
        repeat(4) { guard.failed() }
        assertEquals(0, guard.secondsLocked())
        guard.failed()
        assertEquals(60, guard.secondsLocked())
        now += 61_000
        assertEquals(0, guard.secondsLocked())
    }

    private val sha = "a".repeat(64)

    @Test fun manifestoDeAtualizacaoValido() {
        val m = UpdateManifest.parseAndroid("""{"versao":"0.3.0","notas":"voz nova","android":{"versionCode":3,"versao":"0.3.0","url":"https://exemplo.com/JARVIS.apk","sha256":"$sha"}}""")!!
        assertEquals(3, m.versionCode)
        assertTrue(m.isNewerThan(2))
        assertFalse(m.isNewerThan(3))
        assertEquals("voz nova", m.notes)
    }

    @Test fun manifestoSemHttpsOuSemShaERecusado() {
        assertNull(UpdateManifest.parseAndroid("""{"android":{"versionCode":3,"url":"http://exemplo.com/a.apk","sha256":"$sha"}}"""))
        assertNull(UpdateManifest.parseAndroid("""{"android":{"versionCode":3,"url":"https://user:x@exemplo.com/a.apk","sha256":"$sha"}}"""))
        assertNull(UpdateManifest.parseAndroid("""{"android":{"versionCode":3,"url":"https://exemplo.com/a.apk","sha256":"curto"}}"""))
        assertNull(UpdateManifest.parseAndroid("não é json"))
    }

    @Test fun sha256DoArquivo() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            UpdateManifest.sha256("abc".byteInputStream()))
    }
}
