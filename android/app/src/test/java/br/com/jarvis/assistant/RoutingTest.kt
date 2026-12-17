package br.com.jarvis.assistant

import br.com.jarvis.assistant.core.IntentRouter
import br.com.jarvis.assistant.core.IntentRouter.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Para onde vai cada frase. Antes, sem a chave, toda pergunta virava "comando desconhecido";
 * com a chave, uma palavra de comando no meio da frase roubava a pergunta do Gemini.
 */
class RoutingTest {
    private fun route(text: String, ai: Boolean): Route {
        val p = VoiceCommandParser.parse(text)
        return IntentRouter.route(p.command != VoiceCommand.UNKNOWN, p.strict, ai)
    }

    @Test fun perguntasGeraisVaoParaAInteligencia() {
        listOf("qual a capital da França", "me conta uma curiosidade sobre o universo", "quanto é 15 por cento de 80",
            "me ajuda a planejar minha semana", "que horas são", "quanto de bateria eu tenho").forEach {
            assertEquals(it, Route.BRAIN, route(it, ai = true))
        }
    }

    @Test fun semChavePerguntaRecebeAvisoClaroNaoComandoDesconhecido() {
        assertEquals(Route.BRAIN_UNAVAILABLE, route("qual a capital da França", ai = false))
        val speech = IntentRouter.unavailableSpeech("senhor", "falta a chave do Gemini na área Desenvolvedor RMD.")
        assertTrue(speech.contains("indisponível"))
        assertTrue(speech.contains("chave do Gemini"))
    }

    @Test fun comandosClarosContinuamDiretos() {
        listOf("abrir WhatsApp", "Jarvis abrir calculadora", "ler a tela", "o que está na tela", "onde estou", "voltar",
            "rolar para baixo", "rota para o shopping Riomar", "ligar câmera").forEach {
            assertEquals(it, Route.COMMAND, route(it, ai = true))
            assertEquals(it, Route.COMMAND, route(it, ai = false))
        }
    }

    @Test fun palavraDeComandoNoMeioDaFraseVaiParaAConversa() {
        listOf("quando eu vou voltar a ver o mar", "o que é a internet afinal", "abrir um negócio próprio dá dinheiro em Aracaju",
            "você acha que devo pausar meus estudos este ano").forEach {
            assertEquals(it, Route.BRAIN, route(it, ai = true))
        }
    }

    @Test fun semInteligenciaComandoSoltoAindaFunciona() {
        // Sem a chave, o comportamento antigo é mantido: nenhuma função é retirada.
        assertEquals(Route.COMMAND, route("quando eu vou voltar a ver o mar", ai = false))
    }
}
