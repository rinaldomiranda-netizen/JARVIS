package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Realidade aumentada do GPS e alertas da câmera (mesmos casos verificados antes de publicar). */
class ArGeoAlertasTest {
    private fun check(c: Boolean, m: String) = assertTrue(m, c)

    // matriz de rotação para celular em pé (retrato), câmera de trás olhando para o rumo [az] (graus), sem inclinação
    fun matriz(az: Double): FloatArray {
        val a = Math.toRadians(az)
        // colunas = eixos do aparelho no mundo (E,N,U): x (direita) , y (cima da tela) , z (para o usuário)
        val fwd = doubleArrayOf(sin(a), cos(a), 0.0)       // câmera olha para -z → z = -fwd
        val x = doubleArrayOf(cos(a), -sin(a), 0.0)        // direita de quem olha para fwd
        val y = doubleArrayOf(0.0, 0.0, 1.0)
        val z = doubleArrayOf(-fwd[0], -fwd[1], 0.0)
        return floatArrayOf(x[0].toFloat(), y[0].toFloat(), z[0].toFloat(), x[1].toFloat(), y[1].toFloat(), z[1].toFloat(), x[2].toFloat(), y[2].toFloat(), z[2].toFloat())
    }
    

    @Test fun tudo() {    
        // rumo da câmera
        for (az in listOf(0.0, 45.0, 90.0, 200.0)) check(abs(ArGeo.dif(ArGeo.rumoDaCamera(matriz(az)), az)) < 0.5, "rumo da câmera $az")
        val r = matriz(0.0) // olhando para o norte
        val f = ArGeo.focalPixels(2400, 60.0); val cx = 540.0; val cy = 1200.0
        val frente = ArGeo.projetar(ArGeo.Enu(0.0, 20.0, -1.25), r, 0.0, f, cx, cy)!!
        check(abs(frente.x - cx) < 1 && frente.y > cy, "ponto 20 m à frente no chão fica no meio, abaixo do horizonte (${frente.x},${frente.y})")
        val direita = ArGeo.projetar(ArGeo.Enu(3.0, 20.0, -1.25), r, 0.0, f, cx, cy)!!
        check(direita.x > cx + 50, "ponto à direita aparece à direita")
        check(ArGeo.projetar(ArGeo.Enu(0.0, -10.0, -1.25), r, 0.0, f, cx, cy) == null, "ponto atrás não aparece")
        val longe = ArGeo.projetar(ArGeo.Enu(0.0, 200.0, -1.25), r, 0.0, f, cx, cy)!!
        check(longe.y < frente.y && longe.y > cy, "mais longe fica mais perto do horizonte")
        // correção da bússola: sensor diz norte, mas o carro vai para leste (90). Com correção 90, ponto a leste fica no meio
        val corr = ArGeo.corrigir(null, 90.0, 0.0)
        check(abs(corr - 90) < 0.01, "correção inicial = 90")
        val leste = ArGeo.projetar(ArGeo.Enu(20.0, 0.0, -1.25), r, corr, f, cx, cy)!!
        check(abs(leste.x - cx) < 1, "com a correção, a rota para leste fica no meio da tela (${leste.x})")
        var c2: Double? = 10.0; repeat(40) { c2 = ArGeo.corrigir(c2, 350.0, 0.0) }
        check(abs(ArGeo.dif(c2!!, -10.0)) < 1, "correção converge passando pelo norte ($c2)")
    
        // rota em L: norte 556 m e vira à direita (leste)
        val json = """{"features":[{"geometry":{"coordinates":[[-37.0500,-10.9500],[-37.0500,-10.9475],[-37.0500,-10.9450],[-37.0475,-10.9450],[-37.0470,-10.9450]]},
         "properties":{"summary":{"distance":880.0,"duration":120.0},"segments":[{"steps":[
            {"type":11,"instruction":"","name":"Rua A","distance":550.0,"duration":70.0,"way_points":[0,2]},
            {"type":1,"instruction":"","name":"Av","distance":330.0,"duration":50.0,"way_points":[2,4]},
            {"type":10,"instruction":"","name":"-","distance":0.0,"duration":0.0,"way_points":[4,4]}]}]}}]}"""
        val rota = Navegacao.lerRota(json); val acc = Navegacao.acumulado(rota)
        val faixa = ArGeo.faixaAdiante(rota, acc, 480.0)
        check(faixa.centro.size > 40, "faixa tem ${faixa.centro.size} pontos")
        check(abs(faixa.centro[0].e) < 0.01 && abs(faixa.centro[0].n) < 0.01, "faixa começa no carro")
        val ultimo = faixa.centro.last()
        check(ultimo.e > 30 && ultimo.n > 60 && ultimo.n < 90, "faixa vira para leste depois de ~76 m (e=${"%.1f".format(ultimo.e)}, n=${"%.1f".format(ultimo.n)})")
        check(faixa.direita[0].e > faixa.esquerda[0].e, "lado direito está a leste indo para o norte")
        check(abs(ArGeo.rumoSuave(rota, acc, 100.0)) < 1, "rumo da rota no começo = norte")
        check(abs(ArGeo.rumoSuave(rota, acc, 600.0) - 90) < 2, "rumo depois da curva = leste")
        // projetando a faixa com o celular olhando para o norte: a curva deve ir para a direita na tela
        val pts = faixa.centro.mapNotNull { ArGeo.projetar(it, r, 0.0, f, cx, cy) }
        check(pts.size > 30 && pts.last().x > cx + 20, "na tela, a faixa sobe pelo meio e dobra para a direita (último x=${pts.last().x})")
    
        // alertas
        val p = Alertas.Caixa("person", 0.8f, 0.42f, 0.45f, 0.55f, 0.85f)
        check(Alertas.avaliar(p, 40, false)?.nivel == Alertas.Nivel.PERIGO, "pessoa grande no meio da pista = PERIGO")
        val longeP = Alertas.Caixa("person", 0.8f, 0.49f, 0.43f, 0.50f, 0.48f)
        check(Alertas.avaliar(longeP, 40, false) == null, "pessoa pequena e longe não alarma")
        val calcada = Alertas.Caixa("person", 0.8f, 0.02f, 0.40f, 0.10f, 0.70f)
        check(Alertas.avaliar(calcada, 40, false)?.nivel == Alertas.Nivel.ATENCAO, "pessoa na calçada perto = ATENÇÃO")
        check(Alertas.avaliar(Alertas.Caixa("dog", .7f, .45f, .7f, .6f, .95f), 30, false)?.fala?.contains("Cachorro") == true, "cachorro na pista")
        check(Alertas.limiteNoTexto("60") == 60 && Alertas.limiteNoTexto("80 km/h") == 80, "lê limite 60 e 80")
        check(Alertas.limiteNoTexto("65") == null && Alertas.limiteNoTexto("1234") == null && Alertas.limiteNoTexto("Rua 40") == null, "ignora números que não são placas")
        val conf = Alertas.Confirmador()
        check(conf.ver(60, 0) == null && conf.ver(60, 500) == 60, "placa confirmada na segunda leitura")
        val sil = Alertas.Silenciador()
        check(sil.pode("a", 0) && !sil.pode("a", 1000) && sil.pode("a", 9000), "não repete aviso em seguida")
        check(Alertas.corSemaforo(20, 2, 1) == "vermelho" && Alertas.corSemaforo(1, 1, 30) == "verde" && Alertas.corSemaforo(1,1,1) == null, "cor do semáforo")
        
    }

    @Test fun matrizEstavelIgualAoSensorComCelularEmPe() {
        // Celular em pé, câmera olhando para o norte: X do aparelho = leste, Y = cima, Z = sul.
        val m = ArGeo.matrizEstavel(doubleArrayOf(0.0, 1.0, 0.0), 0.0)!!
        val esperado = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        for (i in 0..8) assertEquals(esperado[i].toDouble(), m[i].toDouble(), 1e-6)
        // 20 m à frente no rumo 90 (leste), com a câmera virada para o leste: cai no meio da tela (na horizontal).
        val l = ArGeo.matrizEstavel(doubleArrayOf(0.0, 1.0, 0.0), 90.0)!!
        val t = ArGeo.projetar(ArGeo.Enu(20.0, 0.0, -1.25), l, 0.0, 1000.0, 500.0, 1000.0)!!
        assertEquals(500.0, t.x.toDouble(), 0.5)
        assertTrue(t.y > 1000f)   // o chão fica abaixo do meio
    }

    @Test fun suavizacaoTiraATrepidacao() {
        // "cima" tremendo ±8° a cada quadro: depois do filtro o desenho mexe bem menos.
        var cima = doubleArrayOf(0.0, 1.0, 0.0)
        var maior = 0.0
        for (k in 0 until 120) {
            val ang = Math.toRadians(if (k % 2 == 0) 8.0 else -8.0)
            val medido = doubleArrayOf(kotlin.math.sin(ang), kotlin.math.cos(ang), 0.0)
            val a = ArGeo.alfa(16.0, 900.0)
            cima = DoubleArray(3) { cima[it] + a * (medido[it] - cima[it]) }
            if (k > 60) maior = maxOf(maior, kotlin.math.abs(Math.toDegrees(kotlin.math.atan2(cima[0], cima[1]))))
        }
        assertTrue("balanço depois do filtro: $maior graus", maior < 0.5)
        assertEquals(10.0, ArGeo.suavizarAngulo(350.0, 30.0, 0.5), 1e-9)   // passa pelo norte, não dá a volta
    }

    @Test fun telaDeitadaTrocaOsEixos() {
        // Ponto à direita do aparelho (eixo X): em pé vai para a direita da tela; deitado (rotação 90) vai para baixo.
        val r = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)   // em pé olhando para o norte
        val p = ArGeo.Enu(3.0, 20.0, 0.0)                            // 20 m à frente, 3 m a leste (direita do aparelho)
        val emPe = ArGeo.projetar(p, r, 0.0, 1000.0, 500.0, 500.0)!!
        assertTrue(emPe.x > 500f)
        val deitado = ArGeo.projetar(p, r, 0.0, 1000.0, 500.0, 500.0, rotacaoTela = 1)!!
        assertEquals(500.0, deitado.x.toDouble(), 0.01); assertTrue(deitado.y > 500f)
        val deitado2 = ArGeo.projetar(p, r, 0.0, 1000.0, 500.0, 500.0, rotacaoTela = 3)!!
        assertTrue(deitado2.y < 500f)
    }
}
