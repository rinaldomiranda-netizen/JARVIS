package br.com.jarvis.assistant.core

import br.com.jarvis.assistant.core.Autorizacao.Papel
import br.com.jarvis.assistant.core.Autorizacao.Pedido
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutorizacaoTest {
    @Test fun vozDesconhecidaSoConversaELuzes() {
        assertTrue(Autorizacao.pode(null, Pedido.CONVERSA))
        assertTrue(Autorizacao.pode(null, Pedido.LUZES))
        assertFalse(Autorizacao.pode(null, Pedido.OUTRO))
        assertFalse(Autorizacao.pode(Papel.MORADOR_LUZES, Pedido.OUTRO))
        assertTrue(Autorizacao.pode(Papel.MORADOR_TUDO, Pedido.OUTRO))
        assertTrue(Autorizacao.pode(Papel.PROPRIETARIO, Pedido.OUTRO))
    }

    @Test fun classificaOsPedidos() {
        assertEquals(Pedido.LUZES, Autorizacao.classificar("acende a luz da sala", deCasa = true, paraComputador = false, comando = false))
        assertEquals(Pedido.LUZES, Autorizacao.classificar("apaga todas as lâmpadas", deCasa = true, paraComputador = false, comando = false))
        assertEquals(Pedido.OUTRO, Autorizacao.classificar("liga o ar condicionado", deCasa = true, paraComputador = false, comando = false))
        assertEquals(Pedido.OUTRO, Autorizacao.classificar("no computador abre o RMD Móveis", deCasa = false, paraComputador = true, comando = false))
        assertEquals(Pedido.OUTRO, Autorizacao.classificar("liga a lanterna", deCasa = false, paraComputador = false, comando = true))
        assertEquals(Pedido.CONVERSA, Autorizacao.classificar("como está o tempo hoje?", deCasa = false, paraComputador = false, comando = false))
    }

    @Test fun entendeARespostaSobreOTratamento() {
        assertEquals("senhora", Autorizacao.tratamentoDaResposta("sou mulher"))
        assertEquals("senhora", Autorizacao.tratamentoDaResposta("Sim, é a senhora"))
        assertEquals("senhor", Autorizacao.tratamentoDaResposta("não, sou homem"))
        assertEquals("senhor", Autorizacao.tratamentoDaResposta("é um rapaz"))
        assertNull(Autorizacao.tratamentoDaResposta("qual é a previsão do tempo"))
    }

    @Test fun pessoasVoltamDoJson() {
        val lista = listOf(
            Autorizacao.Pessoa("a1", "Rinaldo", "senhor", Papel.PROPRIETARIO, "1,2"),
            Autorizacao.Pessoa("b2", "Marlene", "nome", Papel.MORADOR_LUZES, "")
        )
        val volta = Autorizacao.deJson(Autorizacao.paraJson(lista))
        assertEquals(lista, volta)
        assertEquals("Marlene", volta[1].comoChamar())
        assertEquals("senhor", volta[0].comoChamar())
        assertTrue(Autorizacao.recusa("senhora", "Rinaldo").contains("exclusiva do proprietário, Rinaldo"))
    }
}
