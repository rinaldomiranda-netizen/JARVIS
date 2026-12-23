package br.com.jarvis.assistant

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import br.com.jarvis.assistant.core.ArGeo

/**
 * Para onde o celular (câmera de trás) está virado.
 *
 * Usa o giroscópio (rotação "de jogo", suave e sem a bússola, que dentro do carro erra muito)
 * e corrige o rumo com a própria rota/GPS quando o carro está andando. Parado, usa a bússola
 * só como ponto de partida.
 */
object SensorRumo : SensorEventListener {
    /** Matriz de rotação do aparelho (3x3, linha a linha). */
    @Volatile var matriz: FloatArray? = null; private set
    /** Rumo real = rumo do sensor + correção (graus). */
    @Volatile var correcao: Double = 0.0; private set
    /** true depois que a correção foi feita com o carro andando na rota (confiável). */
    @Volatile var calibrado = false; private set

    private var sm: SensorManager? = null
    private var temJogo = false
    private val rJogo = FloatArray(9)
    private val rBussola = FloatArray(9)
    private var bussolaAz: Double? = null
    private var correcaoInterna: Double? = null

    fun iniciar(c: Context) {
        val s = c.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sm = s
        val jogo = s.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val rot = s.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        temJogo = jogo != null
        jogo?.let { s.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        rot?.let { s.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun parar() { sm?.unregisterListener(this); sm = null }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rJogo, e.values)
                matriz = rJogo.copyOf()
                if (!calibrado) bussolaAz?.let { az -> ajustar(az, ArGeo.rumoDaCamera(rJogo), 0.05) }
            }
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rBussola, e.values)
                bussolaAz = ArGeo.rumoDaCamera(rBussola)
                if (!temJogo) { matriz = rBussola.copyOf(); correcao = correcaoInterna ?: 0.0 }
            }
        }
    }

    /**
     * Rumo real do carro (pela rota ou pelo GPS) com o carro andando: corrige o sensor.
     * O celular fica preso olhando para a frente, então a câmera aponta para onde o carro vai.
     */
    fun rumoReal(rumo: Double, peso: Double = 0.15) {
        val m = matriz ?: return
        ajustar(rumo, ArGeo.rumoDaCamera(m), peso)
        calibrado = true
    }

    private fun ajustar(real: Double, sensor: Double, peso: Double) {
        val c = ArGeo.corrigir(correcaoInterna, real, sensor, peso)
        correcaoInterna = c; correcao = c
    }

    // ---------- versão estável para desenhar (não treme com o carro) ----------
    private val cimaSuave = DoubleArray(3)
    private var temCima = false
    private var rumoSuave = Double.NaN
    private var ultimoMs = 0L

    /**
     * Orientação suavizada para desenhar o traçado: "cima" filtrado em ~0,9 s (a trepidação some)
     * e o rumo puxado para a direção da rota (estável). [rumoRota] = rumo da rua no ponto do carro,
     * ou null se não houver (aí usa o sensor corrigido, também suavizado).
     */
    fun matrizEstavel(agoraMs: Long, rumoRota: Double?, andando: Boolean): FloatArray? {
        val m = matriz ?: return null
        val dt = if (ultimoMs == 0L) 1000.0 else (agoraMs - ultimoMs).toDouble()
        ultimoMs = agoraMs
        val aCima = if (temCima) ArGeo.alfa(dt, 900.0) else 1.0
        for (i in 0..2) cimaSuave[i] += aCima * (m[6 + i] - cimaSuave[i])
        temCima = true
        val rumoSensor = (ArGeo.rumoDaCamera(m) + correcao + 360) % 360
        // Andando com rota: a câmera aponta para onde a rua vai (o celular está preso olhando para a frente).
        val alvo = if (andando && rumoRota != null && calibrado) rumoRota else rumoSensor
        rumoSuave = if (rumoSuave.isNaN()) alvo else ArGeo.suavizarAngulo(rumoSuave, alvo, ArGeo.alfa(dt, 450.0))
        return ArGeo.matrizEstavel(cimaSuave, rumoSuave)
    }

    fun reiniciar() { calibrado = false; correcaoInterna = null; correcao = 0.0; temCima = false; rumoSuave = Double.NaN; ultimoMs = 0L }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
