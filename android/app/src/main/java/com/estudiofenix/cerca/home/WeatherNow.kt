package com.estudiofenix.cerca.home

import android.content.Context
import com.estudiofenix.cerca.data.Weather
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json

/**
 * La temperatura donde está su móvil, para su inicio (junto a la fecha). Llega en cada latido (la pide el servidor:
 * server/src/weather.js) y se guarda, para que salga nada más encender. Si es de hace más de 3 h, no se enseña.
 */
object WeatherNow {
    private const val MAX_AGE_MS = 3 * 3_600_000L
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
