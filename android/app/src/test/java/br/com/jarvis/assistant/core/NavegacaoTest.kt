package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavegacaoTest {
    // Rota em "L": ~550 m para o norte e depois ~330 m para o leste (Aracaju).
    private val json = """
    {"features":[{"geometry":{"coordinates":[[-37.0500,-10.9500],[-37.0500,-10.9475],[-37.0500,-10.9450],[-37.0475,-10.9450],[-37.0470,-10.9450]]},
     "properties":{"summary":{"distance":880.0,"duration":120.0},
      "segments":[{"steps":[
        {"type":11,"instruction":"Siga para o norte","name":"Rua A","distance":550.0,"duration":70.0,"way_points":[0,2]},
        {"type":1,"instruction":"Vire à direita","name":"Av. Santos Dumont","distance":330.0,"duration":50.0,"way_points":[2,4]},
        {"type":10,"instruction":"Chegou","name":"-","distance":0.0,"duration":0.0,"way_points":[4,4]}]}]}}]}
    """.trimIndent()

    @Test fun lerRota() {
        val r = Navegacao.lerRota(json)
        assertEquals(5, r.pontos.size)
        assertEquals(3, r.manobras.size)
        assertEquals("", r.manobras[2].rua)
        assertEquals(2, r.manobras[1].inicio)
        assertEquals(880.0, r.distancia, 0.1)
    }

    @Test fun progressoNoInicioApontaParaAVirada() {
        val r = Navegacao.lerRota(json)
        val p = Navegacao.progresso(r, Ponto(-10.9500, -37.0500))
        assertFalse(p.foraDaRota)
        assertFalse(p.chegou)
        assertEquals(1, p.proxima?.tipo)
        assertTrue(p.ateManobra in 500.0..600.0)
        assertEquals(Seta.DIREITA, Navegacao.seta(p.proxima!!.tipo))
    }

    @Test fun foraDaRotaEChegada() {
        val r = Navegacao.lerRota(json)
        assertTrue(Navegacao.progresso(r, Ponto(-10.9480, -37.0450)).foraDaRota)
        assertTrue(Navegacao.progresso(r, Ponto(-10.9450, -37.0471)).chegou)
    }

    @Test fun avisosDeVozNaOrdemCerta() {
        val falados = mutableSetOf<Int>()
        assertNull(Navegacao.nivelDeAviso(800.0, 10.0, falados))
        assertEquals(2, Navegacao.nivelDeAviso(390.0, 10.0, falados)); falados += 2
        assertNull(Navegacao.nivelDeAviso(300.0, 10.0, falados))
        assertNotNull(Navegacao.nivelDeAviso(110.0, 10.0, falados))
    }

    @Test fun escolhaFalada() {
        assertEquals(0, Navegacao.escolhaFalada("Jarvis, o primeiro"))
        assertEquals(1, Navegacao.escolhaFalada("segunda opção"))
        assertEquals(2, Navegacao.escolhaFalada("3"))
        assertNull(Navegacao.escolhaFalada("nenhum desses"))
    }

    @Test fun textos() {
        assertTrue(Navegacao.textoDistancia(1500.0).contains("km"))
        assertTrue(Navegacao.curva(Seta.DIREITA) > 0)
        assertTrue(Navegacao.curva(Seta.ESQUERDA) < 0)
    }

    @Test fun lerLugaresDoPhoton() {
        val j = """{"type":"FeatureCollection","features":[
          {"geometry":{"type":"Point","coordinates":[-37.0920,-11.0140]},"properties":{"name":"Mosqueiro","district":"Mosqueiro","city":"Aracaju","state":"Sergipe"}},
          {"geometry":{"type":"Point","coordinates":[-37.05,-10.95]},"properties":{"street":"Rua do Mosqueiro","housenumber":"10","city":"Aracaju","state":"Sergipe"}}]}"""
        val l = Navegacao.lerLugares(j, Ponto(-10.95, -37.05))
        assertEquals(2, l.size)
        assertEquals("Mosqueiro", l[0].nome)
        assertTrue(l[0].detalhe.contains("Aracaju"))
        assertEquals("Rua do Mosqueiro, 10", l[1].nome)
        assertNotNull(l[1].distanciaM)
    }
}
