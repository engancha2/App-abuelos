package com.estudiofenix.cerca.familia.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.estudiofenix.cerca.familia.FamiliaApp

/** Colores de Cerca Familia: los de Cerca (verde) con un naranja propio, el del icono. */
object FamiliaColors {
    val brand = Color(0xFF1F6F5C)
    val accent = Color(0xFFC2410C)
    val ok = Color(0xFF1E8E3E)
    val danger = Color(0xFFC62828)
    val warning = Color(0xFFB45309)
}

/** Claro, oscuro o como tenga puesto el móvil. */
enum class ThemeMode { AUTO, LIGHT, DARK }

/** El modo que se ha elegido en este móvil (menú ⋮ de la lista): no va a la cuenta, cada móvil el suyo. */
object Appearance {
    private val prefs by lazy { FamiliaApp.app.getSharedPreferences("ajustes", Context.MODE_PRIVATE) }

    var mode by mutableStateOf(
        runCatching { ThemeMode.valueOf(prefs.getString("theme", null) ?: "AUTO") }.getOrDefault(ThemeMode.AUTO),
    )
        private set

    fun choose(m: ThemeMode) {
        mode = m
        prefs.edit().putString("theme", m.name).apply()
    }
}

/** Si la app se ve oscura: lo elegido, o lo del móvil en «Automático». */
@Composable
fun familiaDark(): Boolean = when (Appearance.mode) {
    ThemeMode.AUTO -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun FamiliaTheme(dark: Boolean = familiaDark(), content: @Composable () -> Unit) {
    val colors = if (dark) {
        darkColorScheme(
            primary = Color(0xFF7FD3BC), onPrimary = Color(0xFF00382C),
            secondary = Color(0xFFFFB68F), onSecondary = Color(0xFF4A1A00),
            background = Color(0xFF121614), onBackground = Color(0xFFE2E6E3),
            surface = Color(0xFF1A1F1D), onSurface = Color(0xFFE2E6E3),
            surfaceVariant = Color(0xFF26302C), onSurfaceVariant = Color(0xFFC0C9C4),
            error = Color(0xFFFFB4AB),
            // Sin esto, Material pone sus lilas de serie en la barra de abajo, los diálogos y los chips elegidos
            primaryContainer = Color(0xFF16503F), onPrimaryContainer = Color(0xFFB3F0DA),
            secondaryContainer = Color(0xFF2A4A40), onSecondaryContainer = Color(0xFFCDE8DF),
            surfaceContainerLowest = Color(0xFF0F1311), surfaceContainerLow = Color(0xFF171C1A),
            surfaceContainer = Color(0xFF1B211E), surfaceContainerHigh = Color(0xFF252B28),
            surfaceContainerHighest = Color(0xFF303633),
        )
    } else {
        lightColorScheme(
            primary = FamiliaColors.brand, onPrimary = Color.White,
            secondary = FamiliaColors.accent, onSecondary = Color.White,
            background = Color(0xFFF6F4EF), onBackground = Color(0xFF1D2421),
            surface = Color.White, onSurface = Color(0xFF1D2421),
            surfaceVariant = Color(0xFFE3F0EB), onSurfaceVariant = Color(0xFF3F4945),
            error = FamiliaColors.danger,
            primaryContainer = Color(0xFFCDE8DF), onPrimaryContainer = Color(0xFF00382C),
            secondaryContainer = Color(0xFFD5EBE3), onSecondaryContainer = Color(0xFF0B3D31),
            surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFBFAF7),
            surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFF4F2ED),
            surfaceContainerHighest = Color(0xFFECEAE4),
        )
    }
    MaterialTheme(colorScheme = colors) {
        // El fondo de toda la app: sin él, lo que no pinta el suyo (la pantalla de entrar) deja ver el de la ventana,
        // que es siempre claro, y en oscuro saldrían letras claras sobre fondo claro
        Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground, content = content)
    }
}

/** El fondo de la ventana, para que al abrir la app no se vea un instante del otro color. */
fun backgroundColor(dark: Boolean): Int = if (dark) 0xFF121614.toInt() else 0xFFF6F4EF.toInt()
