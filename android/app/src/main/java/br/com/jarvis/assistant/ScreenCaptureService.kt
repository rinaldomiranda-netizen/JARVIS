package br.com.jarvis.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Captura de tela autorizada pelo próprio Android (MediaProjection). Só começa depois que o
 * proprietário confirma no diálogo do sistema, exibe notificação permanente enquanto ativa
 * e nunca grava imagens: cada quadro é usado apenas em memória para OCR sob demanda.
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var latest: Image? = null
    private var width = 0
    private var height = 0
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture("Captura de tela encerrada pela notificação.")
            return START_NOT_STICKY
        }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java) else intent?.getParcelableExtra(EXTRA_DATA)
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            )
        } catch (e: Exception) {
            status.value = "O Android não permitiu iniciar a captura: ${e.message ?: e.javaClass.simpleName}"
            stopSelf()
            return START_NOT_STICKY
        }
        if (data == null || resultCode == 0) {
            stopCapture("Autorização de captura ausente. Toque em Autorizar captura de tela.")
            return START_NOT_STICKY
        }
        startProjection(resultCode, data)
        return START_NOT_STICKY
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        try {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = manager.getMediaProjection(resultCode, data) ?: run {
                stopCapture("O Android não entregou a autorização de captura.")
                return
            }
            projection = mp
            val t = HandlerThread("jarvis-capture").also { it.start() }
            thread = t
            val h = Handler(t.looper)
            handler = h
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    main.post { stopCapture("A captura de tela foi encerrada pelo Android.") }
                }
            }, h)
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b = wm.currentWindowMetrics.bounds
                width = b.width(); height = b.height()
            } else {
                val m = android.util.DisplayMetrics()
                @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
                width = m.widthPixels; height = m.heightPixels
            }
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
            reader.setOnImageAvailableListener({ r ->
                val img = try { r.acquireLatestImage() } catch (_: Exception) { null }
                if (img != null) {
                    synchronized(this) {
                        latest?.close()
                        latest = img
                    }
                }
            }, h)
            imageReader = reader
            virtualDisplay = mp.createVirtualDisplay(
                "JARVIS-OCR", width, height, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, h
            )
            instance = this
            active.value = true
            status.value = "Captura de tela autorizada e ativa (${width}x${height}). Nada é gravado; use OCR para ler a tela."
            JarvisSession.record("Captura de tela autorizada pelo proprietário", true)
            JarvisAccessibilityService.instance?.refreshOverlay()
        } catch (e: Exception) {
            stopCapture("Falha ao iniciar a captura: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** Copia o quadro mais recente da tela para um bitmap temporário (somente em memória). */
    fun latestBitmap(): Bitmap? = synchronized(this) {
        val img = latest ?: return null
        try {
            val plane = img.planes[0]
            val buffer = plane.buffer
            buffer.rewind()
            val pixelStride = plane.pixelStride
            val rowPadding = plane.rowStride - pixelStride * img.width
            val padded = Bitmap.createBitmap(img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(buffer)
            buffer.rewind()
            val cropped = Bitmap.createBitmap(padded, 0, 0, img.width, img.height)
            if (cropped !== padded) padded.recycle()
            cropped
        } catch (_: Exception) {
            null
        }
    }

    private fun stopCapture(reason: String) {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        synchronized(this) {
            latest?.close()
            latest = null
        }
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        val mp = projection
        projection = null
        try { mp?.stop() } catch (_: Exception) {}
        thread?.quitSafely()
        thread = null
        handler = null
        if (instance === this) instance = null
        val wasActive = active.value
        active.value = false
        status.value = reason
        if (wasActive) JarvisSession.record(reason, true)
        JarvisAccessibilityService.instance?.refreshOverlay()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (active.value || projection != null) stopCapture("Captura de tela encerrada.")
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Captura de tela do JARVIS", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Indica que o JARVIS está autorizado a capturar a tela para OCR."
            })
        }
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openIntent = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("JARVIS: captura de tela ativa")
            .setContentText("Usada só para OCR sob demanda. Nada é gravado.")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Parar captura", stopIntent)
            .build()
    }

    companion object {
        const val ACTION_STOP = "br.com.jarvis.assistant.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "jarvis_capture"
        private const val NOTIFICATION_ID = 4101

        @Volatile var instance: ScreenCaptureService? = null
            private set
        val active = mutableStateOf(false)
        val status = mutableStateOf("Captura de tela não autorizada.")

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (!active.value && instance == null) return
            context.startService(Intent(context, ScreenCaptureService::class.java).setAction(ACTION_STOP))
        }

        /** OCR do quadro atual. Espera [delayMs] para a etiqueta flutuante sair da imagem. */
        fun captureText(delayMs: Long = 400, onResult: (Boolean, String) -> Unit) {
            val service = instance
            if (service == null || !active.value) {
                onResult(false, "A captura de tela não está autorizada. Toque em Autorizar captura de tela no JARVIS.")
                return
            }
            Handler(Looper.getMainLooper()).postDelayed({
                val bitmap = service.latestBitmap()
                if (bitmap == null) {
                    onResult(false, "Ainda não recebi nenhum quadro da tela. Tente novamente em um segundo.")
                } else {
                    OcrEngine.recognize(bitmap, onResult)
                }
            }, delayMs)
        }
    }
}
