package com.estudiofenix.cerca.setup

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.estudiofenix.cerca.calls.Ringer
import com.estudiofenix.cerca.data.Api
import com.estudiofenix.cerca.data.Store
import com.estudiofenix.cerca.data.Sync
import com.estudiofenix.cerca.keyboard.KeyboardStep
import com.estudiofenix.cerca.location.CercaService
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.ui.cercaSystemBars
import com.estudiofenix.cerca.ui.CercaTheme
import com.estudiofenix.cerca.ui.Palette
import kotlinx.coroutines.launch

/**
 * Asistente para la familia. Es una lista de pasos con su estado (✅/❌) que se recalcula al volver
 * de cada pantalla de ajustes, así se puede hacer en cualquier orden y repetir cuando algo se rompa.
 */
class SetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cercaSystemBars(highContrast = false) // el asistente siempre va en claro: iconos oscuros aunque el sistema esté en oscuro
        setContent {
            CercaTheme { SetupScreen(onDone = ::finish) }
        }
    }

    override fun onResume() {
        super.onResume()
        Store.bump() // recomprobar todo al volver de los ajustes
    }
}

@SuppressLint("BatteryLife")
@Composable
private fun SetupScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val revision by Store.revision.collectAsStateWithLifecycle()
    val roleManager = remember { ctx.getSystemService(RoleManager::class.java) }
    val refresh = { Store.bump(); CercaService.ensure(ctx.applicationContext) }
    // Cuando Android ya no enseña la ventana de un permiso (se denegó dos veces), solo queda la pantalla de la app
    val appSettings: () -> Unit = { DeviceChecks.startFirst(ctx, listOf(DeviceChecks.appDetails(ctx))) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }
    val activityResult = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    // Recalculado en cada "revision" (al volver de ajustes, al conceder permisos…)
    val paired = remember(revision) { Store.isPaired }
    val phonePerms = remember(revision) {
        DeviceChecks.callPermissions(ctx) &&
            DeviceChecks.granted(ctx, Manifest.permission.READ_CONTACTS) &&
            DeviceChecks.granted(ctx, Manifest.permission.WRITE_CONTACTS) &&
            (Build.VERSION.SDK_INT < 33 || DeviceChecks.granted(ctx, Manifest.permission.POST_NOTIFICATIONS))
    }
    val dialer = remember(revision) { DeviceChecks.isDefaultDialer(ctx) }
    val home = remember(revision) { DeviceChecks.isDefaultHome(ctx) }
    val location = remember(revision) { DeviceChecks.locationPermission(ctx) }
    val battery = remember(revision) { DeviceChecks.ignoringBatteryOptimizations(ctx) }
    val fullScreen = remember(revision) { DeviceChecks.fullScreenAllowed(ctx) }
    val ringtone = remember(revision) { Ringer.allowed(ctx) }
    // «Ajustes restringidos»: solo en los móviles a los que les puede pasar (Grandpa descargada de internet)
    val showRestricted = remember { DeviceChecks.restrictedSettingsMayBlock(ctx) }
    // Para que Android deje permitirlo hay que provocar antes su aviso («Se ha denegado el acceso…»): se pide ser la
    // app de teléfono y, al cerrarlo, se abre la ficha de Grandpa, donde ya está ⋮ → «Permitir ajustes restringidos»
    val restrictedTry = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refresh()
        if (!DeviceChecks.isDefaultDialer(ctx)) appSettings()
    }
    // Los pasos que salen en este móvil, numerados seguidos (1 y 2 son conectar y el país); algunos no salen en todos
    val order = buildList {
        add("permissions"); if (showRestricted) add("restricted"); add("dialer"); add("location"); add("battery")
        if (Build.VERSION.SDK_INT >= 34) add("fullscreen")
        add("ringtone"); add("keyboard"); add("home")
    }
    val numbered = @Composable { key: String, title: Int -> "${order.indexOf(key) + 3}. ${stringResource(title)}" }
    // Lo que se hará (pedir el permiso de ubicación) si aceptan el aviso
    var locationDisclosure by remember { mutableStateOf<(() -> Unit)?>(null) }

    locationDisclosure?.let { proceed ->
        LocationDisclosure(
            onAccept = { locationDisclosure = null; proceed() },
            onDismiss = { locationDisclosure = null },
            onPrivacy = { DeviceChecks.startFirst(ctx, listOf(Intent(Intent.ACTION_VIEW, Uri.parse("${Store.serverUrl}/privacidad")))) },
        )
    }

    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.setup_title), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            Text(
                stringResource(R.string.setup_intro),
                fontSize = 16.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
            )
        }

        item { PairStep(paired) }

        item { CountryStep() }

        item {
            Step(numbered("permissions", R.string.setup_step_permissions), phonePerms,
                stringResource(R.string.setup_step_permissions_body), settings = appSettings) {
                val list = mutableListOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE,
                    Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
                if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
                permissions.launch(list.toTypedArray())
            }
        }
        if (showRestricted) item {
            Step(
                numbered("restricted", R.string.setup_step_restricted), dialer, // permitido o no, no se puede leer: hecho al ser la app de teléfono
                stringResource(R.string.setup_step_restricted_body),
                actionLabel = stringResource(R.string.setup_restricted_start), settings = appSettings,
            ) {
                restrictedTry.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
            }
        }
        item {
            Step(numbered("dialer", R.string.setup_step_dialer), dialer, stringResource(R.string.setup_step_dialer_body)) {
                activityResult.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
            }
        }
        item {
            Step(
                numbered("location", R.string.setup_step_location), location == "always",
                stringResource(
                    when (location) {
                        "none" -> R.string.setup_location_none
                        "foreground" -> R.string.setup_location_foreground
                        else -> R.string.setup_location_body
                    },
                ),
                actionLabel = stringResource(if (location == "foreground") R.string.setup_allow_always else R.string.setup_grant),
                settings = appSettings,
            ) {
                // Google Play exige explicarlo antes de pedir el permiso (aviso destacado de ubicación en segundo plano)
                locationDisclosure = {
                    if (location == "none") {
                        permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    } else {
                        // En Android 11+ esto abre la pantalla de permisos de la app
                        permissions.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                    }
                }
            }
        }
        item {
            Step(numbered("battery", R.string.setup_step_battery), battery, stringResource(R.string.setup_step_battery_body)) {
                try {
                    activityResult.launch(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")),
                    )
                } catch (_: ActivityNotFoundException) {
                    // Algunas capas de fabricante quitan esta ventana: la lista general de batería o la de la app
                    DeviceChecks.startFirst(
                        ctx, listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), DeviceChecks.appDetails(ctx)),
                    )
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 34) {
            item {
                Step(numbered("fullscreen", R.string.setup_step_fullscreen), fullScreen, stringResource(R.string.setup_step_fullscreen_body)) {
                    // Si el sistema no tiene esa pantalla, la de la app (antes se cerraba Cerca)
                    DeviceChecks.startFirst(ctx, listOf(DeviceChecks.fullScreenSettings(ctx), DeviceChecks.appDetails(ctx)))
                }
            }
        }

        item {
            Step(numbered("ringtone", R.string.setup_step_ringtone), ringtone, stringResource(R.string.setup_step_ringtone_body)) {
                DeviceChecks.startFirst(ctx, listOf(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")),
                    DeviceChecks.appDetails(ctx),
                ))
            }
        }

        if (DeviceChecks.isXiaomi) {
            item {
                Text(stringResource(R.string.setup_xiaomi_title), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 8.dp))
                Text(
                    stringResource(R.string.setup_xiaomi_intro),
                    fontSize = 15.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                )
            }
            item {
                ManualStep(
                    "xiaomi_autostart", stringResource(R.string.setup_xiaomi_autostart),
                    stringResource(R.string.setup_xiaomi_autostart_body), revision,
                ) {
                    DeviceChecks.startFirst(ctx, DeviceChecks.xiaomiAutostartIntents(ctx))
                }
            }
            item {
                ManualStep(
                    "xiaomi_battery", stringResource(R.string.setup_xiaomi_battery),
                    stringResource(R.string.setup_xiaomi_battery_body), revision,
                ) {
                    DeviceChecks.startFirst(ctx, DeviceChecks.xiaomiBatteryIntents(ctx))
                }
            }
            item {
                ManualStep(
                    "xiaomi_popups", stringResource(R.string.setup_xiaomi_popups),
                    stringResource(R.string.setup_xiaomi_popups_body),
                    revision,
                ) { DeviceChecks.startFirst(ctx, DeviceChecks.xiaomiOtherPermissionsIntents(ctx)) }
            }
            item {
                ManualStep(
                    "xiaomi_lock", stringResource(R.string.setup_xiaomi_lock),
                    stringResource(R.string.setup_xiaomi_lock_body), revision, action = null,
                )
            }
        }

        // Teclado grande para todo el móvil, opcional (keyboard/KeyboardSetup.kt)
        item { KeyboardStep(numbered("keyboard", R.string.setup_step_keyboard), revision) }

        // La pantalla de inicio, la última: al activarla Android abre Grandpa y se sale del asistente
        item {
            Step(numbered("home", R.string.setup_step_home), home, stringResource(R.string.setup_step_home_body)) {
                if (roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    activityResult.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
                } else {
                    DeviceChecks.startFirst(ctx, listOf(Intent(Settings.ACTION_HOME_SETTINGS), Intent(Settings.ACTION_SETTINGS)))
                }
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Text(stringResource(if (paired && phonePerms && dialer && home) R.string.setup_finish else R.string.setup_later), fontSize = 22.sp)
            }
        }
    }
}

@Composable
private fun PairStep(paired: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmUnpair by remember { mutableStateOf(false) }
    val connectFailed = stringResource(R.string.setup_connect_failed)

    StepCard(stringResource(R.string.setup_step_pair), paired) {
        if (paired) {
            Text(stringResource(R.string.setup_paired_as, Store.seniorName), fontSize = 16.sp)
            // Se confirma: un toque sin querer dejaría a la familia sin avisos ni ubicación (lo del inicio se queda)
            OutlinedButton(onClick = { confirmUnpair = true }) { Text(stringResource(R.string.setup_unpair)) }
        } else {
            Text(stringResource(R.string.setup_pair_instructions), fontSize = 16.sp)
            OutlinedTextField(code, { v -> code = v.filter { it.isDigit() }.take(6) }, label = { Text(stringResource(R.string.setup_code_label)) },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = Palette.red, fontSize = 15.sp) }
            Button(
                enabled = !busy && code.length == 6,
                onClick = {
                    busy = true; error = null
                    scope.launch {
                        try {
                            val res = Api.pair(code)
                            Store.token = res.token
                            Store.seniorId = res.seniorId
                            Store.seniorName = res.name
                            Sync.syncNow(ctx.applicationContext, forceConfig = true)
                            Sync.schedule(ctx.applicationContext)
                            Store.bump()
                        } catch (e: Exception) {
                            error = e.message ?: connectFailed
                        } finally {
                            busy = false
                        }
                    }
                },
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.setup_connect))
            }
        }
    }

    if (confirmUnpair) AlertDialog(
        onDismissRequest = { confirmUnpair = false },
        title = { Text(stringResource(R.string.setup_unpair_confirm_title)) },
        text = { Text(stringResource(R.string.setup_unpair_confirm_body)) },
        confirmButton = {
            TextButton(onClick = {
                confirmUnpair = false
                Store.unpair(); Store.bump(); CercaService.ensure(ctx.applicationContext)
            }) { Text(stringResource(R.string.setup_disconnect), color = Palette.red) }
        },
        dismissButton = { TextButton(onClick = { confirmUnpair = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun Step(
    title: String,
    ok: Boolean,
    body: String,
    actionLabel: String = stringResource(R.string.setup_activate),
    settings: (() -> Unit)? = null,
    action: () -> Unit,
) {
    StepCard(title, ok) {
        Text(body, fontSize = 16.sp)
        if (!ok) Button(onClick = action) { Text(actionLabel) }
        if (!ok && settings != null) OutlinedButton(onClick = settings) { Text(stringResource(R.string.setup_open_app_settings)) }
    }
}

@Composable
private fun ManualStep(key: String, title: String, body: String, revision: Int, action: (() -> Unit)?) {
    val done = remember(revision) { Store.manualStepDone(key) }
    StepCard(title, done) {
        Text(body, fontSize = 16.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (action != null) OutlinedButton(onClick = action) { Text(stringResource(R.string.common_open_settings)) }
            Checkbox(checked = done, onCheckedChange = { Store.setManualStep(key, it) })
            Text(stringResource(R.string.setup_done))
        }
    }
}

/**
 * Aviso destacado antes de pedir la ubicación, como exige Google Play para la ubicación en segundo plano:
 * qué se recoge, para qué, que es también con la app cerrada y quién lo ve. Sale cada vez que se va a pedir.
 */
@Composable
private fun LocationDisclosure(onAccept: () -> Unit, onDismiss: () -> Unit, onPrivacy: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.setup_disclosure_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.setup_disclosure_what), fontSize = 17.sp)
                Text(stringResource(R.string.setup_disclosure_who), fontSize = 16.sp)
                Text(stringResource(R.string.setup_disclosure_consent), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onPrivacy) { Text(stringResource(R.string.setup_privacy_policy)) }
            }
        },
        confirmButton = { Button(onClick = onAccept) { Text(stringResource(R.string.setup_disclosure_accept)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.setup_not_now)) } },
    )
}

@Composable
internal fun StepCard(title: String, ok: Boolean, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text((if (ok) "✅  " else "⬜  ") + title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}
