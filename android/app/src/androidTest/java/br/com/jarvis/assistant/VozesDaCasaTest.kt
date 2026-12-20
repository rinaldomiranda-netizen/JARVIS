package br.com.jarvis.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.jarvis.assistant.TestSupport.context
import br.com.jarvis.assistant.core.Autorizacao.Papel
import br.com.jarvis.assistant.core.VozDigital
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Vozes da casa no aparelho: dono liberado, voz desconhecida bloqueada (só luzes), senhora perguntada com gentileza. */
@RunWith(AndroidJUnit4::class)
class VozesDaCasaTest {
    private val homem = listOf(700.0, 1200.0, 2500.0)
    private val mulher = listOf(850.0, 1600.0, 2900.0)
    private val outroHomem = listOf(550.0, 1700.0, 2400.0)

    private fun fala(tom: Double, f: List<Double>, s: Int) =
        VozDigital.analisar(VozDigital.vozSintetica(tom + (s % 3) * 3, f.map { it * (1 + 0.02 * ((s % 5) - 2)) }, 1.2, s))

    private fun main(bloco: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(bloco)

    private fun ultimas(n: Int = 4): String = JarvisAssistant.lines.takeLast(n).joinToString(" | ") { it.text }

    @Before fun cadastra() {
        main {
            VozesDaCasa.carregar(context)
            VozesDaCasa.pessoas.toList().forEach { VozesDaCasa.apagarPessoa(context, it.id) }
            VozesDaCasa.travar()
            assertNull(VozesDaCasa.salvarPessoa(context, "Rinaldo", "senhor", Papel.PROPRIETARIO, (1..5).map { fala(115.0, homem, it) }))
            VozesDaCasa.ligar(context, true)
            VozesDaCasa.escutaComAudio.value = true
            JarvisAssistant.clear()
        }
    }

    @After fun limpa() {
        main {
            VozesDaCasa.pessoas.toList().forEach { VozesDaCasa.apagarPessoa(context, it.id) }
            VozesDaCasa.esquecerPergunta()
            VozesDaCasa.travar()
            VozesDaCasa.tentarDeNovoComAudio(context)
            JarvisAssistant.clear()
        }
    }

    @Test fun donoPodeTudoEVozDesconhecidaEBloqueada() {
        main {
            assertTrue(VozesDaCasa.ativo(context))
            // O dono pede ao computador: não é bloqueado (aqui o computador não está conectado).
            VozesDaCasa.ultimaAmostra = fala(118.0, homem, 99)
            JarvisAssistant.handle(context, "no computador abre o bloco de notas", spoken = true)
        }
        assertFalse(ultimas(), ultimas().contains("exclusiva do proprietário"))
        assertTrue(VozesDaCasa.falando.value, VozesDaCasa.falando.value.contains("Rinaldo"))
        main {
            JarvisAssistant.clear()
            VozesDaCasa.travar()
            // Outro homem, não cadastrado: chamado de senhor, mas bloqueado e avisado.
            VozesDaCasa.ultimaAmostra = fala(125.0, outroHomem, 55)
            JarvisAssistant.handle(context, "no computador abre o bloco de notas", spoken = true)
        }
        assertTrue(ultimas(), ultimas().contains("Desculpe, senhor. Essa função é exclusiva do proprietário, Rinaldo"))
        assertTrue(JarvisAssistant.result.value.contains("Bloqueado"))
        main {
            // Os comandos do celular também ficam bloqueados.
            VozesDaCasa.ultimaAmostra = fala(125.0, outroHomem, 56)
            JarvisAssistant.handle(context, "liga a lanterna", spoken = true)
        }
        assertTrue(ultimas(), ultimas(2).contains("exclusiva do proprietário"))
        assertFalse(FuncoesCelular.lanternaLigada.value)
    }

    @Test fun vozFemininaDesconhecidaEPerguntadaComGentileza() {
        main {
            VozesDaCasa.ultimaAmostra = fala(210.0, mulher, 21)
            JarvisAssistant.handle(context, "liga a lanterna", spoken = true)
        }
        assertTrue(ultimas(), ultimas().contains("ouvi uma voz de uma senhora"))
        main {
            VozesDaCasa.ultimaAmostra = fala(212.0, mulher, 22)
            JarvisAssistant.handle(context, "sou mulher", spoken = true)
        }
        // Agora é "senhora", e o pedido guardado (lanterna) continua bloqueado.
        assertTrue(ultimas(), ultimas().contains("Obrigado, senhora"))
        assertTrue(ultimas(), ultimas().contains("Desculpe, senhora. Essa função é exclusiva do proprietário"))
        assertFalse(FuncoesCelular.lanternaLigada.value)
    }

    @Test fun senhaDoDesenvolvedorLibera() {
        main {
            assertFalse(VozesDaCasa.liberarComSenha(context, "senha-errada"))
            assertTrue(VozesDaCasa.liberarComSenha(context, "1234"))
            VozesDaCasa.ultimaAmostra = fala(125.0, outroHomem, 57)
            JarvisAssistant.handle(context, "no computador abre o bloco de notas", spoken = true)
        }
        assertFalse(ultimas(), ultimas().contains("exclusiva do proprietário"))
        main { VozesDaCasa.travar() }
        assertEquals(0L, VozesDaCasa.liberadoAte.value)
    }
}
