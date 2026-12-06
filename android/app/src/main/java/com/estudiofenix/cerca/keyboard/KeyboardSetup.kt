package com.estudiofenix.cerca.keyboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.data.HomeCountry
import com.estudiofenix.cerca.device.DeviceGuard
import com.estudiofenix.cerca.setup.DeviceChecks
import com.estudiofenix.cerca.setup.StepCard
import com.estudiofenix.cerca.ui.rememberTap
import com.estudiofenix.cerca.ui.strongBorder
import java.util.Locale

/** El orden de las letras del teclado grande: el de siempre o el del abecedario. */
enum class KeyOrder { QWERTY, ABC }

/**
 * Poner y quitar el teclado grande ([SeniorKeyboard]) y cómo es. Android pide dos pasos que solo se pueden dar en el
 * móvil: activarlo en «Teclado en pantalla» (con su aviso de que un teclado ve lo que se escribe) y elegirlo. En los
 * móviles preparados por cable (WRITE_SECURE_SETTINGS) se hace todo de una vez.
 */
object KeyboardSetup {
    /** Donde se habla español: Ñ y la tecla «´» para las tildes. En los demás, sin Ñ y con «'». */
    private val SPANISH = setOf(
        "ES", "AD", "MX", "GT", "SV", "HN", "NI", "CR", "PA", "CU", "DO", "PR", "CO", "VE", "EC", "PE", "BO", "CL", "AR",
        "PY", "UY", "GQ",
    )

    private fun id(ctx: Context) = ComponentName(ctx, SeniorKeyboard::class.java).flattenToShortString()
    private fun imm(ctx: Context) = ctx.getSystemService(InputMethodManager::class.java)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("keyboard", Context.MODE_PRIVATE)

    /** Activado en los ajustes de Android (se puede elegir). */
    fun enabled(ctx: Context) = runCatching { imm(ctx).enabledInputMethodList.any { it.id == id(ctx) } }.getOrDefault(false)

    /** Es el teclado que sale ahora. */
    fun selected(ctx: Context) =
        runCatching { Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) == id(ctx) }.getOrDefault(false)

    fun order(ctx: Context): KeyOrder =
        runCatching { KeyOrder.valueOf(prefs(ctx).getString("order", null) ?: "") }.getOrDefault(KeyOrder.QWERTY)

    fun setOrder(ctx: Context, order: KeyOrder) = prefs(ctx).edit().putString("order", order.name).apply()

    /** Con Ñ y «´»: por el país elegido en el asistente (o el detectado); sin país, por el idioma del móvil. */
    fun spanish(ctx: Context): Boolean {
        val country = HomeCountry.current(ctx)?.code ?: return Locale.getDefault().language == "es"
        return country.uppercase() in SPANISH
    }

    /** En el asistente se ha dicho «No, dejar el de siempre». */
    fun declined(ctx: Context) = prefs(ctx).getBoolean("declined", false)
    fun setDeclined(ctx: Context, value: Boolean) = prefs(ctx).edit().putBoolean("declined", value).apply()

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

    /** Ponerlo: de una vez si se puede; si no, elegirlo (ya activado) o, antes, activarlo en los ajustes. */
    fun use(ctx: Context) {
        setDeclined(ctx, false)
        when {
            turnOn(ctx) -> Unit
            enabled(ctx) -> showPicker(ctx)
            else -> openSettings(ctx)
        }
    }

    /** Quitarlo: de una vez si se puede; si no, con la ventanita para elegir otro. */
    fun stopUsing(ctx: Context) {
        if (!turnOff(ctx)) showPicker(ctx)
    }
}

/** Activado y puesto. */
private data class KeyboardStatus(val enabled: Boolean, val selected: Boolean)

/**
 * Cómo está el teclado, al momento: se vuelve a mirar cuando Android cambia de teclado (la ventanita para elegir no
 * saca de la pantalla) y con [revision] (al volver de los ajustes).
 */
@Composable
private fun rememberKeyboardStatus(revision: Int): KeyboardStatus {
    val ctx = LocalContext.current
    var changed by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                changed++
            }
        }
        val cr = ctx.contentResolver
        runCatching {
            cr.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, observer)
            cr.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS), false, observer)
        }
        onDispose { cr.unregisterContentObserver(observer) }
    }
    return remember(revision, changed) { KeyboardStatus(KeyboardSetup.enabled(ctx), KeyboardSetup.selected(ctx)) }
}

/** «Orden de las letras»: las dos opciones con un trocito de teclado dibujado, para verlo antes de elegir. */
@Composable
private fun KeyOrderPicker(order: KeyOrder, onChange: (KeyOrder) -> Unit) {
    val ctx = LocalContext.current
    val spanish = remember { KeyboardSetup.spanish(ctx) }
    val onSurface = MaterialTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.keyboard_order_title), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = onSurface)
        listOf(
            Triple(KeyOrder.QWERTY, R.string.keyboard_order_qwerty, R.string.keyboard_order_qwerty_hint),
            Triple(KeyOrder.ABC, R.string.keyboard_order_abc, R.string.keyboard_order_abc_hint),
        ).forEach { (value, title, hint) ->
            val chosen = order == value
            Row(
                Modifier.fillMaxWidth()
                    .border(BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                        RoundedCornerShape(12.dp))
                    .selectable(selected = chosen, role = Role.RadioButton) { onChange(value) }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = chosen, onClick = null)
                Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(title), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = onSurface)
                    Text(stringResource(hint), fontSize = 14.sp, color = onSurface.copy(alpha = 0.75f))
                    // Las primeras letras, como se ven en el teclado
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        letterRows(value, spanish).first().take(7).forEach { k ->
                            Box(
                                Modifier.size(28.dp).background(Color.White, RoundedCornerShape(5.dp))
                                    .border(1.dp, Color(0xFFB4BBC1), RoundedCornerShape(5.dp)),
                                contentAlignment = Alignment.Center,
                            ) { Text(k, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFF1D2421)) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * En el menú de la familia: si está puesto el teclado grande, el botón para ponerlo o quitarlo y el orden de las
 * letras. [revision] cambia al volver a Grandpa (p. ej. de los ajustes de Android).
 */
@Composable
fun KeyboardEntry(revision: Int) {
    val ctx = LocalContext.current
    val tap = rememberTap()
    val status = rememberKeyboardStatus(revision)
    var order by remember { mutableStateOf(KeyboardSetup.order(ctx)) }
    val onBackground = MaterialTheme.colorScheme.onBackground
    val secure = remember { DeviceGuard.secureSettings(ctx) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.admin_keyboard_title), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = onBackground)
        Text(stringResource(R.string.admin_keyboard_hint), fontSize = 16.sp, color = onBackground.copy(alpha = 0.8f))
        Text(
            (if (status.selected) "✅  " else "⬜  ") +
                stringResource(if (status.selected) R.string.admin_keyboard_state_on else R.string.admin_keyboard_state_off),
            fontSize = 18.sp, color = onBackground,
        )
        if (!status.selected && !status.enabled && !secure) {
            Text(stringResource(R.string.admin_keyboard_enable_hint), fontSize = 16.sp, color = onBackground.copy(alpha = 0.8f))
        }
        OutlinedButton(
            onClick = {
                tap()
                if (status.selected) KeyboardSetup.stopUsing(ctx) else KeyboardSetup.use(ctx)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
            shape = RoundedCornerShape(16.dp),
            border = strongBorder(),
        ) {
            Text(stringResource(useLabel(status, secure)), fontSize = 18.sp, textAlign = TextAlign.Center, color = onBackground)
        }
        KeyOrderPicker(order) {
            order = it
            KeyboardSetup.setOrder(ctx, it)
        }
    }
}

private fun useLabel(status: KeyboardStatus, secure: Boolean) = when {
    status.selected -> R.string.admin_keyboard_off
    status.enabled || secure -> R.string.admin_keyboard_on
    else -> R.string.admin_keyboard_enable
}

/**
 * El paso del asistente: si quiere el teclado grande y con qué orden de letras. Es opcional: queda hecho tanto si se
 * pone como si se dice «No, dejar el de siempre».
 */
@Composable
fun KeyboardStep(title: String, revision: Int) {
    val ctx = LocalContext.current
    val status = rememberKeyboardStatus(revision)
    var order by remember { mutableStateOf(KeyboardSetup.order(ctx)) }
    var declined by remember { mutableStateOf(KeyboardSetup.declined(ctx)) }
    val secure = remember { DeviceGuard.secureSettings(ctx) }
    StepCard(title, status.selected || declined) {
        Text(stringResource(R.string.setup_keyboard_body), fontSize = 16.sp)
        KeyOrderPicker(order) {
            order = it
            KeyboardSetup.setOrder(ctx, it)
        }
        when {
            status.selected -> {
                Text(stringResource(R.string.setup_keyboard_on), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = { KeyboardSetup.stopUsing(ctx) }) { Text(stringResource(R.string.admin_keyboard_off)) }
            }
            declined -> {
                Text(stringResource(R.string.setup_keyboard_declined), fontSize = 16.sp)
                OutlinedButton(onClick = {
                    declined = false
                    KeyboardSetup.use(ctx)
                }) { Text(stringResource(R.string.admin_keyboard_on)) }
            }
            else -> {
                if (!status.enabled && !secure) Text(stringResource(R.string.admin_keyboard_enable_hint), fontSize = 15.sp)
                Button(onClick = { KeyboardSetup.use(ctx) }) { Text(stringResource(useLabel(status, secure))) }
                TextButton(onClick = {
                    declined = true
                    KeyboardSetup.setDeclined(ctx, true)
                }) { Text(stringResource(R.string.setup_keyboard_no)) }
            }
        }
    }
}
