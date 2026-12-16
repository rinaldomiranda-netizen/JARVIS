package br.com.jarvis.assistant

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** OCR local com ML Kit (modelo embutido no app): a imagem nunca sai do aparelho. */
object OcrEngine {
    fun recognize(bitmap: Bitmap, onResult: (success: Boolean, text: String) -> Unit) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val image = try {
            InputImage.fromBitmap(bitmap, 0)
        } catch (e: Exception) {
            recognizer.close()
            onResult(false, "Falha ao preparar a imagem para OCR: ${e.message ?: e.javaClass.simpleName}")
            return
        }
        recognizer.process(image)
            .addOnSuccessListener { result -> onResult(true, result.text.trim()) }
            .addOnFailureListener { error -> onResult(false, "Falha no OCR local: ${error.localizedMessage ?: error.javaClass.simpleName}") }
            .addOnCompleteListener {
                recognizer.close()
                if (!bitmap.isRecycled) bitmap.recycle()
            }
    }
}
