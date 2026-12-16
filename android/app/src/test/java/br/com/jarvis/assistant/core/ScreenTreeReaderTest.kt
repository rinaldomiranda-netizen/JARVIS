package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTreeReaderTest {
    private class FakeNode(
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val hintText: String? = null,
        override val className: String? = "android.widget.TextView",
        override val isVisible: Boolean = true,
        override val isPassword: Boolean = false,
        override val isEditable: Boolean = false,
        override val isClickable: Boolean = false,
        override val isCheckable: Boolean = false,
        override val isChecked: Boolean = false,
        override val isHeading: Boolean = false,
        override val isScrollable: Boolean = false,
        override val centerX: Int = 10,
        override val centerY: Int = 20,
        val children: List<FakeNode> = emptyList()
    ) : ScreenNode {
        override val childCount: Int get() = children.size
        override fun child(index: Int): ScreenNode? = children.getOrNull(index)
    }

    private val tree = FakeNode(className = "android.widget.FrameLayout", children = listOf(
        FakeNode(text = "Entrar no banco", isHeading = true),
        FakeNode(className = "android.widget.EditText", isEditable = true, hintText = "Usuário", text = "rinaldo.conta",
            children = listOf(FakeNode(text = "texto interno do campo"))),
        FakeNode(className = "android.widget.EditText", isEditable = true, isPassword = true, hintText = "Senha", text = "segredo123"),
        FakeNode(className = "android.widget.Button", text = "Acessar", isClickable = true, centerX = 300, centerY = 900),
        FakeNode(className = "android.widget.Switch", text = "Lembrar", isCheckable = true, isChecked = true),
        FakeNode(className = "android.widget.ImageView"),
        FakeNode(className = "android.widget.ImageView", contentDescription = "Logotipo"),
        FakeNode(text = "Oculto", isVisible = false),
        FakeNode(className = "android.widget.LinearLayout", isClickable = true, children = listOf(FakeNode(text = "Esqueci a senha")))
    ))

    @Test fun identifiesRolesWithoutReadingSensitiveContent() {
        val reading = ScreenTreeReader.read(tree)
        val text = reading.asText()
        assertTrue(text.contains("Título: Entrar no banco"))
        assertTrue(text.contains("Campo: Usuário"))
        assertTrue(text.contains("Campo de senha: Senha"))
        assertTrue(text.contains("Botão: Acessar"))
        assertTrue(text.contains("Opção: Lembrar (marcado)"))
        assertTrue(text.contains("Imagem descrita: Logotipo"))
        assertFalse(text.contains("segredo123"))
        assertFalse(text.contains("rinaldo.conta"))
        assertFalse(text.contains("texto interno do campo"))
        assertFalse(text.contains("Oculto"))
        assertEquals(1, reading.unlabeledVisuals)
        assertEquals(2, reading.protectedFields)
        assertTrue(reading.summary().contains("sem descrição não foram identificados"))
    }

    @Test fun textInsideClickableContainerIsClickable() {
        val reading = ScreenTreeReader.read(tree)
        val forgot = ScreenTreeReader.findByLabel(reading, "esqueci a senha")
        assertNotNull(forgot)
        assertTrue(forgot!!.clickable)
    }

    @Test fun findsButtonsByLabelButNeverPasswordFields() {
        val reading = ScreenTreeReader.read(tree)
        assertEquals(300, ScreenTreeReader.findByLabel(reading, "acessar")?.centerX)
        assertNull(ScreenTreeReader.findByLabel(reading, "senha")?.takeIf { it.role == ElementRole.PASSWORD_FIELD })
        assertNull(ScreenTreeReader.findByLabel(reading, "inexistente"))
    }

    @Test fun emptyTreeReportsHonestly() {
        val reading = ScreenTreeReader.read(null)
        assertTrue(reading.isEmpty)
        assertTrue(reading.summary().startsWith("Nenhum texto acessível"))
    }

    @Test fun respectsNodeLimit() {
        val big = FakeNode(className = "android.widget.ListView", children = (1..500).map { FakeNode(text = "Item $it") })
        val reading = ScreenTreeReader.read(big, maxNodes = 50)
        assertTrue(reading.truncated)
        assertTrue(reading.elements.size <= 50)
    }
}
