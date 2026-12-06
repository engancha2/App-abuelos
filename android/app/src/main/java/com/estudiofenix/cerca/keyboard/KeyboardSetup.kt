package com.estudiofenix.cerca.keyboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.device.DeviceGuard
import com.estudiofenix.cerca.setup.DeviceChecks
import com.estudiofenix.cerca.ui.rememberTap
import com.estudiofenix.cerca.ui.strongBorder

/**
 * Poner y quitar el teclado grande ([SeniorKeyboard]). Android pide dos pasos que solo se pueden dar en el móvil:
 * activarlo en «Teclado en pantalla» (con su aviso de que un teclado ve lo que se escribe) y elegirlo. En los móviles
 * preparados por cable (WRITE_SECURE_SETTINGS) se hace todo de una vez.
 */
object KeyboardSetup {
    private fun id(ctx: Context) = ComponentName(ctx, SeniorKeyboard::class.java).flattenToShortString()
    private fun imm(ctx: Context) = ctx.getSystemService(InputMethodManager::class.java)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("keyboard", Context.MODE_PRIVATE)

    /** Activado en los ajustes de Android (se puede elegir). */
    fun enabled(ctx: Context) = runCatching { imm(ctx).enabledInputMethodList.any { it.id == id(ctx) } }.getOrDefault(false)

    /** Es el teclado que sale ahora. */
    fun selected(ctx: Context) =
        runCatching { Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) == id(ctx) }.getOrDefault(false)

    /** Solo con WRITE_SECURE_SETTINGS: lo activa y lo pone ya, recordando el de antes para poder volver a él. */
    fun turnOn(ctx: Context): Boolean {
        if (!DeviceGuard.secureSettings(ctx)) return false
        val cr = ctx.contentResolver
        val me = id(ctx)
        return runCatching {
            val enabled = Settings.Secure.getString(cr, Settings.Secure.ENABLED_INPUT_METHODS).orEmpty()
            if (enabled.split(':').none { it.substringBefore(';') == me }) {
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_INPUT_METHODS, if (enabled.isEmpty()) me else "$enabled:$me")
            }
            val current = Settings.Secure.getString(cr, Settings.Secure.DEFAULT_INPUT_METHOD)
            if (!current.isNullOrEmpty() && current != me) prefs(ctx).edit().putString("previous", current).apply()
            Settings.Secure.putString(cr, Settings.Secure.DEFAULT_INPUT_METHOD, me)
        }.isSuccess
    }

    /** Solo con WRITE_SECURE_SETTINGS: vuelve al teclado de antes (o al primero que haya activado). */
    fun turnOff(ctx: Context): Boolean {
        if (!DeviceGuard.secureSettings(ctx)) return false
        val me = id(ctx)
        val previous = prefs(ctx).getString("previous", null)
            ?: runCatching { imm(ctx).enabledInputMethodList.firstOrNull { it.id != me }?.id }.getOrNull()
            ?: return false
        return runCatching { Settings.Secure.putString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, previous) }.isSuccess
    }

    /** «Teclado en pantalla» de Android, para activarlo a mano. */
    fun openSettings(ctx: Context) =
        DeviceChecks.startFirst(ctx, listOf(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS), Intent(Settings.ACTION_SETTINGS)))

    /** La ventanita de Android para elegir teclado. */
    fun showPicker(ctx: Context) {
        runCatching { imm(ctx).showInputMethodPicker() }
    }
}

/**
 * En el menú de la familia: si está puesto el teclado grande y el botón para ponerlo o quitarlo. [revision] cambia al
 * volver a Grandpa (p. ej. de los ajustes de Android): se vuelve a mirar cómo está.
 */
@Composable
fun KeyboardEntry(revision: Int) {
    val ctx = LocalContext.current
    val tap = rememberTap()
    var changed by remember { mutableIntStateOf(0) }
    val selected = remember(revision, changed) { KeyboardSetup.selected(ctx) }
    val enabled = remember(revision, changed) { KeyboardSetup.enabled(ctx) }
    val onBackground = MaterialTheme.colorScheme.onBackground
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.admin_keyboard_title), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = onBackground)
        Text(stringResource(R.string.admin_keyboard_hint), fontSize = 16.sp, color = onBackground.copy(alpha = 0.8f))
        Text(
            (if (selected) "✅  " else "⬜  ") + stringResource(if (selected) R.string.admin_keyboard_state_on else R.string.admin_keyboard_state_off),
            fontSize = 18.sp, color = onBackground, modifier = Modifier.padding(vertical = 6.dp),
        )
        if (!selected && !enabled && !DeviceGuard.secureSettings(ctx)) {
            Text(stringResource(R.string.admin_keyboard_enable_hint), fontSize = 16.sp, color = onBackground.copy(alpha = 0.8f),
                modifier = Modifier.padding(bottom = 6.dp))
        }
        OutlinedButton(
            onClick = {
                tap()
                when {
                    selected -> if (!KeyboardSetup.turnOff(ctx)) KeyboardSetup.showPicker(ctx)
                    KeyboardSetup.turnOn(ctx) -> Unit
                    enabled -> KeyboardSetup.showPicker(ctx)
                    else -> KeyboardSetup.openSettings(ctx)
                }
                changed++
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
            shape = RoundedCornerShape(16.dp),
            border = strongBorder(),
        ) {
            Text(
                stringResource(
                    when {
                        selected -> R.string.admin_keyboard_off
                        enabled || DeviceGuard.secureSettings(ctx) -> R.string.admin_keyboard_on
                        else -> R.string.admin_keyboard_enable
                    },
                ),
                fontSize = 18.sp, textAlign = TextAlign.Center, color = onBackground,
            )
        }
    }
}
