package br.com.jarvis.assistant.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryBookTest {
    @Test fun guardaEsqueceENaoRepete() {
        val m = MemoryBook()
        assertTrue(m.remember("Mora em Aracaju."))
        assertFalse(m.remember("mora em aracaju."))
        assertTrue(m.remember("Time do coração: Sergipe."))
        assertEquals(1, m.forget("sergipe"))
        assertEquals(listOf("Mora em Aracaju."), m.facts().map { it.text })
    }

    @Test fun nuncaGuardaSegredos() {
        val m = MemoryBook()
        assertFalse(m.remember("A senha do banco é 4321"))
        assertFalse(m.remember("Meu CPF é 123.456.789-00"))
        assertFalse(m.remember("Chave AIzaTESTE_0123456789abcdefghijklmnopq"))
        assertTrue(m.facts().isEmpty())
    }

    @Test fun continuaDepoisDeFecharOJarvis() {
        val m = MemoryBook()
        m.remember("O filho se chama Cassiano.", "2026-12-17")
        m.addTalk("que horas são?", "São dez horas, senhor.")
        val outra = MemoryBook()
        outra.load(m.toJson())
        assertEquals("O filho se chama Cassiano.", outra.facts().single().text)
        assertEquals(listOf(false, true), outra.talk().map { it.fromJarvis })
    }

    @Test fun limitaOTamanho() {
        val m = MemoryBook(maxFacts = 3, maxTalk = 4)
        listOf("um gosto", "dois gostos", "três gostos", "quatro gostos").forEach { m.remember(it) }
        repeat(5) { m.addTalk("pergunta $it", "resposta $it") }
        assertEquals(listOf("dois gostos", "três gostos", "quatro gostos"), m.facts().map { it.text })
        assertEquals(4, m.talk().size)
    }

    @Test fun pedidoLevaAMemoriaEOEsquemaTemLembrar() {
        val corpo = JSONObject(BrainProtocol.chatRequest("como se chama meu filho?", emptyList(), BrainConfig(), facts = listOf("O filho se chama Cassiano.")))
        val instrucao = corpo.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(instrucao.contains("O filho se chama Cassiano."))
        assertTrue(instrucao.contains("Nunca guarde senhas"))
        val props = corpo.getJSONObject("generationConfig").getJSONObject("responseSchema").getJSONObject("properties")
        assertTrue(props.has("lembrar") && props.has("esquecer"))
    }

    @Test fun respostaTrazOQueLembrar() {
        val texto = JSONObject().put("resposta", "Guardado, senhor.").put("acao", JSONObject().put("tipo", "nenhuma"))
            .put("sensivel", false).put("lembrar", "Prefere respostas curtas.").put("esquecer", "")
        val raw = JSONObject().put("candidates", org.json.JSONArray().put(JSONObject().put("content",
            JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", texto.toString())))))).toString()
        val r = BrainProtocol.parseChat(raw, BrainConfig())
        assertEquals("Prefere respostas curtas.", r.remember)
        assertEquals(null, r.forget)
    }
}
