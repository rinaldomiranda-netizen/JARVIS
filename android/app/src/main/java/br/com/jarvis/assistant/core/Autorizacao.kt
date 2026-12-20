package br.com.jarvis.assistant.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Quem pode o quê, pela voz:
 * - Proprietário (Rinaldo): tudo.
 * - Morador com acesso completo: tudo.
 * - Morador (padrão da família) e voz desconhecida: conversar com o JARVIS e acender/apagar as luzes.
 *   O resto (computador, controle do celular, configurações, Desenvolvedor) fica bloqueado e o dono é avisado.
 */
object Autorizacao {
    enum class Papel(val id: String, val rotulo: String) {
        PROPRIETARIO("proprietario", "Proprietário (tudo)"),
        MORADOR_TUDO("morador_tudo", "Morador: acesso completo"),
        MORADOR_LUZES("morador_luzes", "Morador: conversa e luzes");
        companion object { fun de(id: String?) = entries.firstOrNull { it.id == id } ?: MORADOR_LUZES }
    }

    enum class Pedido { CONVERSA, LUZES, OUTRO }

    /** tratamento: "senhor", "senhora" ou "nome" (chama pelo nome). */
    data class Pessoa(val id: String, val nome: String, val tratamento: String, val papel: Papel, val perfil: String = "") {
        fun comoChamar(): String = when (tratamento) {
            "senhora" -> "senhora"
            "nome" -> nome.ifBlank { "senhor" }
            else -> "senhor"
        }
    }

    fun pode(papel: Papel?, pedido: Pedido): Boolean = when (pedido) {
        Pedido.CONVERSA, Pedido.LUZES -> true
        Pedido.OUTRO -> papel == Papel.PROPRIETARIO || papel == Papel.MORADOR_TUDO
    }

    private fun normal(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private val LUZ = Regex("\\b(luz|luzes|lampada|lampadas|iluminacao|abajur|lustre|spot|spots|led|leds)\\b")

    /**
     * Que tipo de pedido é a frase. [deCasa] = a frase fala com a casa inteligente; [paraComputador] = é ordem
     * para o computador; [comando] = comando fixo do celular (lanterna, abrir app, câmera…), exceto ajuda.
     */
    fun classificar(fala: String, deCasa: Boolean, paraComputador: Boolean, comando: Boolean): Pedido = when {
        deCasa && LUZ.containsMatchIn(normal(fala)) -> Pedido.LUZES
        deCasa || paraComputador || comando -> Pedido.OUTRO
        else -> Pedido.CONVERSA
    }

    /** Resposta à pergunta "a senhora é mulher ou homem?": "senhora", "senhor" ou null (não entendi). */
    fun tratamentoDaResposta(fala: String): String? {
        val t = normal(fala)
        val mulher = Regex("\\b(mulher|senhora|moca|menina|feminin[ao]|sou ela|isso mesmo|sim|e sim|correto|certo)\\b").containsMatchIn(t)
        val homem = Regex("\\b(homem|senhor|rapaz|menino|masculin[ao]|nao)\\b").containsMatchIn(t)
        return when {
            homem && !Regex("\\b(mulher|senhora)\\b").containsMatchIn(t) -> "senhor"
            mulher -> "senhora"
            else -> null
        }
    }

    fun perguntaSenhora(): String = "Desculpe, ouvi uma voz de uma senhora e não reconheci quem é. Com quem eu falo: a senhora é mulher ou homem?"

    fun recusa(chamar: String, nomeDono: String): String =
        "Desculpe, ${chamar}. Essa função é exclusiva do proprietário, ${nomeDono}. Posso conversar e acender ou apagar as luzes da casa; " +
            "para o resto, é preciso a autorização dele."

    fun paraJson(pessoas: List<Pessoa>): String = JSONArray().apply {
        pessoas.forEach { put(JSONObject().put("id", it.id).put("nome", it.nome).put("tratamento", it.tratamento).put("papel", it.papel.id).put("perfil", it.perfil)) }
    }.toString()

    fun deJson(texto: String?): List<Pessoa> = runCatching {
        val a = JSONArray(texto ?: "[]")
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Pessoa(o.getString("id"), o.optString("nome"), o.optString("tratamento", "senhor"), Papel.de(o.optString("papel")), o.optString("perfil"))
        }
    }.getOrDefault(emptyList())
}
