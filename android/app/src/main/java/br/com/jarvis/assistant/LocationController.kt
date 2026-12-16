package br.com.jarvis.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import android.os.CancellationSignal
import br.com.jarvis.assistant.core.RouteBuilder
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Localização real do aparelho sob demanda. Nunca inventa uma posição: quando não há sinal,
 * informa isso; quando só existe a última posição conhecida, mostra a hora em que foi obtida.
 */
object LocationController {
    enum class Kind(val label: String) {
        IDLE("AGUARDANDO"), NO_PERMISSION("SEM PERMISSÃO"), DISABLED("GPS DESLIGADO"), SEARCHING("BUSCANDO"),
        FIXED("POSIÇÃO ATUAL"), LAST_KNOWN("ÚLTIMA POSIÇÃO"), NO_SIGNAL("SEM SINAL"), MOCK("POSIÇÃO SIMULADA"), ERROR("ERRO")
    }

    data class Status(
        val kind: Kind,
        val message: String,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val accuracy: Float? = null,
        val timeMillis: Long? = null
    ) {
        val hasPosition: Boolean get() = latitude != null && longitude != null && (kind == Kind.FIXED || kind == Kind.LAST_KNOWN)
    }

    val status = mutableStateOf(Status(Kind.IDLE, "Localização ainda não consultada."))

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun isEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return LocationManagerCompat.isLocationEnabled(lm)
    }

    private fun publish(s: Status, onDone: (Status) -> Unit) {
        status.value = s
        onDone(s)
    }

    @SuppressLint("MissingPermission")
    fun request(context: Context, onDone: (Status) -> Unit = {}) {
        val app = context.applicationContext
        if (!hasPermission(app)) {
            publish(Status(Kind.NO_PERMISSION, "Permissão de localização não concedida."), onDone)
            return
        }
        if (!isEnabled(app)) {
            publish(Status(Kind.DISABLED, "A localização do aparelho está desligada. Ative-a nas configurações para usar o GPS."), onDone)
            return
        }
        status.value = Status(Kind.SEARCHING, "Buscando sinal de localização…")
        val gms = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app) == ConnectionResult.SUCCESS
        if (!gms) {
            requestFromPlatform(app, onDone)
            return
        }
        val client = LocationServices.getFusedLocationProviderClient(app)
        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setDurationMillis(25_000)
            .setMaxUpdateAgeMillis(15_000)
            .build()
        try {
            client.getCurrentLocation(request, null)
                .addOnSuccessListener { location ->
                    if (location != null) publish(fromLocation(location, current = true), onDone)
                    else client.lastLocation
                        .addOnSuccessListener { last ->
                            // Sem posição pelo Google Play Services: tenta direto o GPS do Android antes de desistir.
                            if (last != null) publish(fromLocation(last, current = false), onDone)
                            else requestFromPlatform(app, onDone)
                        }
                        .addOnFailureListener { requestFromPlatform(app, onDone) }
                }
                .addOnFailureListener { requestFromPlatform(app, onDone) }
        } catch (_: SecurityException) {
            publish(Status(Kind.NO_PERMISSION, "Permissão de localização não concedida."), onDone)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestFromPlatform(context: Context, onDone: (Status) -> Unit) {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null) {
            publish(Status(Kind.DISABLED, "Nenhum provedor de localização está ligado."), onDone)
            return
        }
        try {
            LocationManagerCompat.getCurrentLocation(lm, provider, CancellationSignal(), ContextCompat.getMainExecutor(context)) { location ->
                if (location != null) {
                    publish(fromLocation(location, current = true), onDone)
                } else {
                    val last = lm.getLastKnownLocation(provider)
                    publish(last?.let { fromLocation(it, current = false) }
                        ?: Status(Kind.NO_SIGNAL, "Sem sinal de localização no momento. Vá para um local aberto e tente novamente."), onDone)
                }
            }
        } catch (_: SecurityException) {
            publish(Status(Kind.NO_PERMISSION, "Permissão de localização não concedida."), onDone)
        } catch (e: Exception) {
            publish(Status(Kind.ERROR, "Falha ao obter localização: ${e.message ?: e.javaClass.simpleName}"), onDone)
        }
    }

    private fun isMock(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= 31) location.isMock else @Suppress("DEPRECATION") location.isFromMockProvider

    private fun fromLocation(location: Location, current: Boolean): Status {
        if (isMock(location)) {
            return Status(Kind.MOCK, "O Android marcou esta posição como simulada por outro aplicativo; o JARVIS não a usa como posição real.")
        }
        val time = SimpleDateFormat("dd/MM HH:mm", Locale.forLanguageTag("pt-BR")).format(Date(location.time))
        val accuracy = if (location.hasAccuracy()) location.accuracy else null
        val base = RouteBuilder.describe(location.latitude, location.longitude, accuracy)
        return if (current) {
            Status(Kind.FIXED, "$base • obtida às $time", location.latitude, location.longitude, accuracy, location.time)
        } else {
            Status(Kind.LAST_KNOWN, "Sem posição nova agora. Última posição conhecida (de $time, pode estar desatualizada): $base",
                location.latitude, location.longitude, accuracy, location.time)
        }
    }
}
