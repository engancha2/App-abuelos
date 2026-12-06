package com.estudiofenix.cerca.home

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import com.estudiofenix.cerca.data.Weather
import com.estudiofenix.cerca.setup.DeviceChecks
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/**
 * La temperatura donde está su móvil, para su inicio (junto a la fecha). Llega en cada latido (la pide el servidor:
 * server/src/weather.js) y se guarda, para que salga nada más encender. Si es de hace más de 3 h, no se enseña.
 * Con la ubicación apagada el servidor no sabe dónde está: entonces la pide el propio móvil ([refreshHere]).
 */
object WeatherNow {
    private const val TAG = "WeatherNow"
    private const val MAX_AGE_MS = 3 * 3_600_000L
    private const val HERE_EVERY_MS = 30 * 60_000L
    private const val API = "https://api.open-meteo.com/v1/forecast"
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow<Weather?>(null)
    val state: StateFlow<Weather?> = _state
    private var loaded = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("weather", Context.MODE_PRIVATE)

    /** La guardada, la primera vez (al encender, antes del primer latido). */
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        _state.value = prefs(ctx).getString("now", null)?.let { runCatching { json.decodeFromString(Weather.serializer(), it) }.getOrNull() }
    }

    fun update(ctx: Context, weather: Weather?) {
        weather ?: return // sin dato nuevo, se queda la última (y deja de verse cuando es vieja)
        _state.value = weather
        prefs(ctx).edit().putString("now", json.encodeToString(Weather.serializer(), weather)).apply()
    }

    /**
     * Con la ubicación apagada (la familia no la ha activado), el propio móvil pide el tiempo a Open-Meteo, como mucho
     * cada 30 min, con su última posición conocida redondeada a ~1 km (como hace el servidor). Esa posición no se manda
     * a nuestro servidor ni se guarda: así sale la temperatura sin que la familia vea dónde está.
     */
    @SuppressLint("MissingPermission")
    suspend fun refreshHere(ctx: Context) {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (now - p.getLong("hereAt", 0) < HERE_EVERY_MS) return
        if (DeviceChecks.locationPermission(ctx) == "none") return
        p.edit().putLong("hereAt", now).apply() // también si falla: no insistir en cada latido
        val client = LocationServices.getFusedLocationProviderClient(ctx)
        val loc = runCatching { client.lastLocation.await() }.getOrNull()
            ?: withTimeoutOrNull(10_000) {
                // Sin ninguna conocida (recién encendido): una aproximada, la que menos batería gasta
                val cts = CancellationTokenSource()
                try {
                    runCatching { client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await() }.getOrNull()
                } finally {
                    cts.cancel()
                }
            }
            ?: return
        val weather = withContext(Dispatchers.IO) {
            runCatching { fetch(round(loc.latitude), round(loc.longitude)) }
                .onFailure { Log.w(TAG, "Temperatura no disponible: ${it.message}") }
                .getOrNull()
        }
        update(ctx, weather)
    }

    private fun round(v: Double) = (v * 100).roundToInt() / 100.0

    private fun fetch(lat: Double, lng: Double): Weather {
        val url = URL("$API?latitude=$lat&longitude=$lng&current=temperature_2m,weather_code,is_day&timezone=auto")
        val conn = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 10_000 }
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val current = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getJSONObject("current")
            return Weather(
                temp = current.getDouble("temperature_2m").roundToInt(),
                code = current.optInt("weather_code", 0),
                day = current.optInt("is_day", 1) != 0,
                ts = System.currentTimeMillis(),
            )
        } finally {
            conn.disconnect()
        }
    }

    /** « · ☀️ 14°» para poner tras la fecha; null si no hay o es vieja. */
    fun label(weather: Weather?, now: Long = System.currentTimeMillis()): String? {
        if (weather == null || now - weather.ts > MAX_AGE_MS) return null
        return " · ${icon(weather)} ${weather.temp}°"
    }

    /** El tiempo en un dibujo (códigos WMO de Open-Meteo). */
    private fun icon(w: Weather): String = when (w.code) {
        0 -> if (w.day) "☀️" else "🌙"
        1, 2 -> if (w.day) "🌤️" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..67 -> "🌧️"
        in 71..77, 85, 86 -> "❄️"
        in 80..82 -> "🌦️"
        in 95..99 -> "⛈️"
        else -> "🌡️"
    }
}
