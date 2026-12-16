package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppMatcherTest {
    private val apps = listOf(
        LaunchableApp("WhatsApp", "com.whatsapp"),
        LaunchableApp("Configurações", "com.android.settings"),
        LaunchableApp("Câmera", "com.android.camera2"),
        LaunchableApp("Google Maps", "com.google.android.apps.maps"),
        LaunchableApp("Chrome", "com.android.chrome"),
        LaunchableApp("Fotos", "com.google.android.apps.photos")
    )

    @Test fun exactNameWithoutAccents() {
        assertEquals("com.android.camera2", AppMatcher.bestMatch("camera", apps)?.packageName)
        assertEquals("com.android.settings", AppMatcher.bestMatch("configurações", apps)?.packageName)
    }

    @Test fun partialAndAliasNames() {
        assertEquals("com.google.android.apps.maps", AppMatcher.bestMatch("maps", apps)?.packageName)
        assertEquals("com.whatsapp", AppMatcher.bestMatch("zap", apps)?.packageName)
        assertEquals("com.google.android.apps.photos", AppMatcher.bestMatch("galeria", apps)?.packageName)
    }

    @Test fun unknownAppIsNotGuessed() {
        assertNull(AppMatcher.bestMatch("meu banco", apps))
        assertNull(AppMatcher.bestMatch("", apps))
        assertNull(AppMatcher.bestMatch("ch", apps))
    }
}
