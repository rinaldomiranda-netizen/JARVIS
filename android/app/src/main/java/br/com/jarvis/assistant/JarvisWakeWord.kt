package br.com.jarvis.assistant

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

/**
 * Detector local da palavra de ativação. Mantém um único AudioRecord aberto enquanto aguarda
 * "Jarvis"; o SpeechRecognizer do Android só é iniciado depois da detecção.
 */
internal object JarvisWakeWord {
    private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip"
    private const val MODEL_DIR = "vosk-model-small-pt-0.3"
    private const val SAMPLE_RATE = 16_000
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val active = AtomicBoolean(false)
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var recognizer: Recognizer? = null
    @Volatile private var model: Model? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var callback: (() -> Unit)? = null
    @Volatile var status: ((String) -> Unit)? = null

    fun start(context: Context, onWake: () -> Unit) {
        callback = onWake
        if (!active.compareAndSet(false, true)) return
        val app = context.applicationContext
        io.execute {
            try {
                postStatus("Preparando escuta local…")
                val directory = ensureModel(app)
                if (!active.get()) return@execute
                val loaded = model ?: Model(directory.absolutePath).also { model = it }
                val grammar = """["jarvis","javis","jarvis.","[unk]"]"""
                val rec = Recognizer(loaded, SAMPLE_RATE.toFloat(), grammar)
                recognizer = rec
                val min = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                check(min > 0) { "Microfone indisponível (buffer=$min)." }
                val audio = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(min * 2, SAMPLE_RATE)
                )
                check(audio.state == AudioRecord.STATE_INITIALIZED) { "Não foi possível inicializar o microfone." }
                recorder = audio
                audio.startRecording()
                postStatus("Aguardando JARVIS")
                val buffer = ShortArray(4_096)
                worker = Thread {
                    try {
                        while (active.get()) {
                            val count = audio.read(buffer, 0, buffer.size)
                            if (count <= 0) continue
                            val found = rec.acceptWaveForm(buffer, count)
                            val json = if (found) rec.result else rec.partialResult
                            val phrase = runCatching {
                                JSONObject(json).optString(if (found) "text" else "partial")
                            }.getOrDefault("")
                            if (containsWake(phrase)) {
                                if (active.compareAndSet(true, false)) {
                                    stopRecorder()
                                    postStatus("Ouvindo comando")
                                    main.post { callback?.invoke() }
                                }
                                break
                            }
                        }
                    } catch (e: Exception) {
                        if (active.get()) fail(e)
                    }
                }.apply { name = "JarvisWakeWord"; start() }
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun stop() {
        active.set(false)
        stopRecorder()
    }

    fun close() {
        stop()
        io.execute {
            runCatching { recognizer?.close() }
            recognizer = null
            runCatching { model?.close() }
            model = null
        }
    }

    private fun stopRecorder() {
        val audio = recorder
        recorder = null
        if (audio != null) {
            runCatching { if (audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) audio.stop() }
            runCatching { audio.release() }
        }
        runCatching { recognizer?.close() }
        recognizer = null
    }

    private fun containsWake(value: String): Boolean {
        val normalized = value.lowercase()
            .replace(Regex("[^\\p{L} ]"), " ")
            .trim()
        return normalized.split(Regex("\\s+")).any { it == "jarvis" || it == "javis" }
    }

    private fun ensureModel(context: Context): File {
        val target = File(context.filesDir, MODEL_DIR)
        if (File(target, "am/final.mdl").exists() || File(target, "conf/model.conf").exists()) return target
        val zipFile = File(context.cacheDir, "$MODEL_DIR.zip")
        val tempDir = File(context.filesDir, "$MODEL_DIR.tmp")
        tempDir.deleteRecursively()
        zipFile.parentFile?.mkdirs()
        URL(MODEL_URL).openConnection().apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            getInputStream().use { input -> FileOutputStream(zipFile).use { output -> input.copyTo(output) } }
        }
        tempDir.mkdirs()
        ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\\\', '/')
                if (name.startsWith("/") || name.split('/').any { it == ".." }) {
                    zip.closeEntry()
                    continue
                }
                val relative = name.removePrefix("$MODEL_DIR/").removePrefix("/")
                if (relative.isNotBlank()) {
                    val out = File(tempDir, relative)
                    if (entry.isDirectory) out.mkdirs()
                    else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { zip.copyTo(it) }
                    }
                }
                zip.closeEntry()
            }
        }
        zipFile.delete()
        check(File(tempDir, "am/final.mdl").exists() || File(tempDir, "conf/model.conf").exists()) {
            "O modelo de português foi baixado, mas não passou na validação."
        }
        target.deleteRecursively()
        check(tempDir.renameTo(target)) { "Não foi possível instalar o modelo de escuta." }
        return target
    }

    private fun fail(error: Exception) {
        active.set(false)
        stopRecorder()
        postStatus("Falha na escuta local: ${error.message ?: error.javaClass.simpleName}")
    }

    private fun postStatus(value: String) {
        main.post { status?.invoke(value) }
    }
}
