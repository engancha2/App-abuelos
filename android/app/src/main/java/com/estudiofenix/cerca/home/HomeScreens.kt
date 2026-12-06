package com.estudiofenix.cerca.home

import android.os.SystemClock
import android.content.Context
import android.Manifest
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.estudiofenix.cerca.calls.CallManager
import com.estudiofenix.cerca.calls.Messengers
import com.estudiofenix.cerca.data.UiConfig
import com.estudiofenix.cerca.CercaApp
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.data.AppColumns
import com.estudiofenix.cerca.data.AppLayout
import com.estudiofenix.cerca.data.AppSlot
import com.estudiofenix.cerca.data.Apps
import com.estudiofenix.cerca.data.Config
import com.estudiofenix.cerca.data.Contact
import com.estudiofenix.cerca.data.Favorites
import com.estudiofenix.cerca.data.Phone
import com.estudiofenix.cerca.data.PhoneBook
import com.estudiofenix.cerca.data.Store
import com.estudiofenix.cerca.device.DeviceGuard
import com.estudiofenix.cerca.keyboard.KeyboardEntry
import com.estudiofenix.cerca.settings.CustomizeEntries
import com.estudiofenix.cerca.settings.CustomizePage
import com.estudiofenix.cerca.setup.DeviceChecks
import com.estudiofenix.cerca.ui.Avatar
import com.estudiofenix.cerca.ui.BackButton
import com.estudiofenix.cerca.ui.BigButton
import com.estudiofenix.cerca.ui.cardBorder
import com.estudiofenix.cerca.ui.CenteredMessage
import com.estudiofenix.cerca.ui.CercaIcons
import com.estudiofenix.cerca.ui.FitText
import com.estudiofenix.cerca.ui.Palette
import com.estudiofenix.cerca.ui.PhotoHeader
import com.estudiofenix.cerca.ui.rememberTap
import com.estudiofenix.cerca.ui.strongBorder
import com.estudiofenix.cerca.ui.Tap
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** La hora como la enseña el móvil: con 24 horas, «09:05» (como siempre); con 12, la de su idioma («9:05 PM»). */
private fun clockPattern(ctx: Context, locale: Locale): String =
    if (DateFormat.is24HourFormat(ctx)) "HH:mm" else DateFormat.getBestDateTimePattern(locale, "hmm")

/** Una hora «08:00» (como la guarda la familia) escrita como las demás horas del móvil. */
private fun clockLabel(ctx: Context, hhmm: String): String {
    if (DateFormat.is24HourFormat(ctx)) return hhmm
    val (h, m) = hhmm.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: return hhmm
    val time = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m) }.time
    val locale = Locale.getDefault()
    return SimpleDateFormat(clockPattern(ctx, locale), locale).format(time)
}

// SOS mientras se mantiene pulsado: fondo amarillo (letra negra) que se llena de naranja hasta que salta
private val SOS_HOLD_BG = Color(0xFFFFD600)
private val SOS_HOLD_FILL = Color(0xFFFF9100)

/**
 * Mantener pulsado [millis] para activar. Evita SOS y menús abiertos sin querer.
 * [whileHolding] se hace desde que toca hasta que suelta o se activa (p. ej. pitar y vibrar, para que note que lo
 * está pulsando).
 */
private fun Modifier.holdToTrigger(
    millis: Int,
    progress: Animatable<Float, AnimationVector1D>,
    scope: kotlinx.coroutines.CoroutineScope,
    whileHolding: (suspend () -> Unit)? = null,
    onTrigger: () -> Unit,
) = composed {
    // La lambda cambia en cada recomposición (y la animación recompone): no puede ser la clave de pointerInput,
    // o el gesto se reinicia a mitad de pulsación.
    val trigger by rememberUpdatedState(onTrigger)
    val holding by rememberUpdatedState(whileHolding)
    pointerInput(Unit) {
    detectTapGestures(onPress = {
        val job = scope.launch {
            // Hijo de este trabajo: se para al soltar (se cancela todo) y al activarse
            val during = holding?.let { launch { it() } }
            // El tiempo, con el reloj y no con una animación: con las animaciones quitadas o aceleradas en el
            // móvil (ajustes de desarrollo o de accesibilidad), una animación de 2 s dura 0 s o 1 s y el SOS
            // saltaba con un solo toque. La barra se llena igual, a cada fotograma.
            val start = SystemClock.uptimeMillis()
            while (true) {
                val elapsed = SystemClock.uptimeMillis() - start
                progress.snapTo((elapsed.toFloat() / millis).coerceAtMost(1f))
                if (elapsed >= millis) break
                withFrameMillis { }
            }
            during?.cancel()
            trigger()
        }
        try {
            tryAwaitRelease()
        } finally {
            // También si el gesto se cancela: que no se dispare solo
            job.cancel()
            scope.launch { progress.snapTo(0f) }
        }
    })
    }
}

// ====================================================================== INICIO
@Composable
fun HomeScreen(
    cfg: Config,
    paired: Boolean,
    inCall: Boolean,
    onReturnToCall: () -> Unit,
    onContact: (Contact) -> Unit,
    onContacts: () -> Unit,
    onDialer: () -> Unit,
    onMessages: () -> Unit,
    onApps: () -> Unit,
    onSos: () -> Boolean,
    onAdmin: () -> Unit,
    onFixProblem: (DeviceGuard.Problem) -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var now by remember { mutableStateOf(Date()) }
    // La temperatura donde está (llega en el latido): la guardada, nada más encender
    remember { WeatherNow.load(ctx) }
    val weather by WeatherNow.state.collectAsState()
    var battery by remember { mutableStateOf(DeviceChecks.battery(ctx)) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            battery = DeviceChecks.battery(ctx)
            delay(1000L * (60 - (System.currentTimeMillis() / 1000 % 60)).coerceAtLeast(1L))
        }
    }
    // «Su móvil»: lo que ha apagado sin querer (desde arriba no se nota que la pantalla de inicio se pausa: se mira a menudo)
    var problems by remember { mutableStateOf(emptyList<DeviceGuard.Problem>()) }
    LaunchedEffect(cfg.device) {
        while (true) {
            problems = withContext(Dispatchers.IO) { runCatching { DeviceGuard.problems(ctx, cfg) }.getOrDefault(emptyList()) }
            delay(3000)
        }
    }
    val quietUntil = remember(now, cfg.quiet) {
        if (cfg.quiet.activeAt()) cfg.quiet.untilLabel()?.let { clockLabel(ctx, it) }.orEmpty() else null
    }
    // La hora y la fecha, en el idioma del móvil (antes, siempre en español)
    val locale = Locale.getDefault()
    val adminHold = remember { Animatable(0f) }
    val sosHold = remember { Animatable(0f) }
    var showPin by remember { mutableStateOf(false) }
    var sosNotice by remember { mutableStateOf(false) }
    val tap = rememberTap()
    // El reloj ya es enorme: con letra grande crece menos que lo demás, para dejar sitio a los contactos
    val fontScale = LocalDensity.current.fontScale
    val clockSize = (84f * minOf(fontScale, 1.25f) / fontScale).sp

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(horizontal = 16.dp),
    ) {
        // ---- Reloj (mantener pulsado 3 s = menú de familia) ----
        Column(
            Modifier.fillMaxWidth().padding(top = 8.dp)
                .holdToTrigger(3000, adminHold, scope) { Tap.strong(ctx); if (cfg.pinHash == null) onAdmin() else showPin = true },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Una sola línea: con letra grande la hora se partía en dos
            FitText(
                SimpleDateFormat(clockPattern(ctx, locale), locale).format(now), clockSize,
                fontWeight = FontWeight.Bold, maxLines = 1, color = MaterialTheme.colorScheme.onBackground,
            )
            if (cfg.ui.showDate) {
                // «Domingo, 6 de diciembre» / «Sunday, December 6»: el orden y las palabras, los de su idioma
                val date = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(now)
                    .replaceFirstChar { it.titlecase(locale) }
                // … y tras ella la temperatura donde está («· ☀️ 14°»), si la hay y es de las últimas horas
                val temperature = WeatherNow.label(weather, now.time)
                if (temperature == null) {
                    Text(date, fontSize = 24.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onBackground)
                } else {
                    // Con la temperatura, siempre en una línea: si no cabe, la letra encoge un poco en vez de bajar a
                    // otra línea, para que el inicio no crezca y los contactos no pierdan sitio
                    FitText(
                        date + temperature, 24.sp, maxLines = 1,
                        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
            // La batería ya sale en la barra de arriba del móvil: aquí solo se avisa cuando queda poca,
            // que es cuando importa (y el iconito de arriba no se ve bien). Así hay más sitio para los contactos
            val (level, charging) = battery
            if (level != null && level <= 20 && !charging) {
                Text(
                    stringResource(R.string.home_low_battery, level),
                    fontSize = 22.sp, textAlign = TextAlign.Center, color = Palette.red, fontWeight = FontWeight.Bold,
                )
            }
            // «No molestar» de la familia: que sepa por qué no suena (y que su familia sí sonará)
            if (quietUntil != null) {
                Text(
                    if (quietUntil.isEmpty()) stringResource(R.string.home_quiet) else stringResource(R.string.home_quiet_until, quietUntil),
                    fontSize = 20.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onBackground,
                )
            }
            if (adminHold.value > 0f) {
                Box(Modifier.fillMaxWidth(adminHold.value).height(4.dp).background(MaterialTheme.colorScheme.primary))
            }
        }

        Spacer(Modifier.height(12.dp))

        // ---- Lo más grave que haya apagado, con un botón para encenderlo ----
        problems.firstOrNull()?.let { p ->
            ProblemCard(p) { tap(); onFixProblem(p) }
            Spacer(Modifier.height(12.dp))
        }

        // ---- Llamada en curso: si se ha salido de la pantalla de llamada (p. ej. con el botón de inicio) ----
        if (inCall) {
            BigButton(stringResource(R.string.home_back_to_call), Palette.green, height = 72.dp, icon = CercaIcons.Call, onClick = onReturnToCall)
            Spacer(Modifier.height(12.dp))
        }

        // ---- Contactos ----
        Box(Modifier.weight(1f)) {
            if (cfg.contacts.isEmpty()) {
                CenteredMessage(
                    stringResource(if (paired) R.string.home_no_contacts_title else R.string.home_hello_title),
                    stringResource(if (paired) R.string.home_no_contacts_body else R.string.home_hello_body),
                    Modifier.verticalScroll(rememberScrollState()),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    // distinctBy: un id repetido desde el servidor cerraría la app (claves duplicadas)
                    items(cfg.contacts.distinctBy { it.id }, key = { it.id }) { c -> ContactTile(c) { onContact(c) } }
                }
            }
        }

        // ---- SOS: mantener pulsado 2 s (la familia puede quitarlo) ----
        // Justo debajo de los contactos, lejos del borde de abajo (donde se apoya la mano) y más bajo que antes:
        // en el borde inferior y tan grande se podía pulsar sin querer
        // Mientras lo pulsa se pone amarillo y se va llenando de naranja hasta que salta, con un pitido y una
        // vibración cada medio segundo: que se note que lo está pulsando (el rojo más oscuro de antes casi no se veía)
        val sosPressing = sosHold.value > 0f
        if (cfg.sos.show) Box(
            // Altura mínima, no fija: con letra grande el texto ocupa dos líneas y antes se cortaba
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(20.dp))
                .background(if (sosPressing) SOS_HOLD_BG else Palette.red.copy(alpha = 0.85f))
                .drawBehind { drawRect(SOS_HOLD_FILL, size = size.copy(width = size.width * sosHold.value)) }
                .holdToTrigger(2000, sosHold, scope, whileHolding = {
                    while (true) {
                        Tap.sosTick(ctx)
                        delay(500)
                    }
                }) { Tap.strong(ctx); if (!onSos()) sosNotice = true },
            contentAlignment = Alignment.Center,
        ) {
            FitText(
                stringResource(if (sosPressing) R.string.home_sos_holding else R.string.home_sos),
                24.sp, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                fontWeight = FontWeight.Bold, color = if (sosPressing) Color.Black else Color.White,
                textAlign = TextAlign.Center, maxLines = 2,
            )
        }
        if (cfg.sos.show) Spacer(Modifier.height(16.dp))

        // ---- Botones fijos: los que elija la familia, en su orden, y cada uno a toda la fila o de dos en dos ----
        // Por defecto: Mensajes (si lo activan) y Aplicaciones arriba; abajo del todo, donde mejor llega el dedo,
        // lo que más se usa: Contactos y Teléfono. También puede ser cualquier app suya (WhatsApp, Telegram…).
        val phoneLabel = stringResource(R.string.home_button_phone)
        val contactsLabel = stringResource(R.string.home_button_contacts)
        val appsLabel = stringResource(R.string.home_button_apps)
        val messagesLabel = stringResource(R.string.home_button_messages)
        val buttons = cfg.ui.home.mapNotNull { key ->
            when (key) {
                "phone" -> HomeButton(key, phoneLabel, null, onDialer)
                "contacts" -> HomeButton(key, contactsLabel, null, onContacts)
                "apps" -> HomeButton(key, appsLabel, null, onApps)
                "sms" -> HomeButton(key, messagesLabel, null, onMessages)
                else -> key.removePrefix("app:").takeIf { key.startsWith("app:") && Apps.installed(ctx, it) }?.let { pkg ->
                    HomeButton(key, Apps.label(ctx, pkg) ?: pkg, pkg) { Apps.launch(ctx, pkg) }
                }
            }
        }
        // De dos en dos: si son impares, el que sobra va solo arriba (la fila de abajo, siempre llena)
        // Cada uno, toda la fila o de dos en dos, como lo elija la familia (la misma regla que su vista previa)
        val wide = cfg.ui.wide
        val rows = UiConfig.homeRows(buttons) { it.key in wide }
        val icons = remember { mutableMapOf<String, ImageBitmap>() }
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { b ->
                    OutlinedButton(
                        onClick = { tap(); b.onClick() },
                        modifier = Modifier.weight(1f).heightIn(min = 72.dp), shape = RoundedCornerShape(20.dp),
                        border = strongBorder(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        // El icono de la app, para que la reconozca aunque no lea bien el nombre
                        b.pkg?.let { pkg ->
                            appIcon(pkg, icons)?.let { Image(it, null, Modifier.size(36.dp)) }
                            Spacer(Modifier.width(8.dp))
                        }
                        // Con letra grande, «Aplicaciones» no cabía en media fila y se cortaba: se encoge lo justo
                        FitText(b.label, 22.sp, color = MaterialTheme.colorScheme.onBackground, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showPin) PinDialog(onDismiss = { showPin = false }, onOk = { showPin = false; onAdmin() })
    if (sosNotice) SosNotice(paired) { sosNotice = false }
}

/** Un botón fijo del inicio: [pkg] si abre una app suya (para poner su icono). */
private class HomeButton(val key: String, val label: String, val pkg: String?, val onClick: () -> Unit)

/** Algo apagado que su familia quiere encendido (DeviceGuard): qué pasa, en sus palabras, y el botón que lo arregla. */
@Composable
private fun ProblemCard(problem: DeviceGuard.Problem, onFix: () -> Unit) {
    val (text, button) = when (problem) {
        DeviceGuard.Problem.AIRPLANE -> R.string.problem_airplane to R.string.problem_airplane_button
        DeviceGuard.Problem.INTERNET -> R.string.problem_internet to R.string.problem_internet_button
        DeviceGuard.Problem.LOCATION -> R.string.problem_location to R.string.problem_location_button
        DeviceGuard.Problem.NFC -> R.string.problem_nfc to R.string.problem_nfc_button
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Palette.red.copy(alpha = 0.12f))
            .border(2.dp, Palette.red, RoundedCornerShape(20.dp)).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(text), fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(8.dp))
        BigButton(stringResource(button), Palette.red, height = 64.dp, onClick = onFix)
    }
}

/** Si el SOS no ha podido llamar a nadie, que al menos se vea que ha hecho algo. */
@Composable
private fun SosNotice(paired: Boolean, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(if (paired) R.string.sos_notice_title_paired else R.string.sos_notice_title_unpaired),
                fontSize = 28.sp, fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                stringResource(if (paired) R.string.sos_notice_body_paired else R.string.sos_notice_body_unpaired),
                fontSize = 22.sp,
            )
        },
        confirmButton = { BigButton(stringResource(R.string.common_ok), Palette.brand, height = 72.dp, onClick = onDismiss) },
    )
}

/**
 * Su familia ha activado lo de ver sus SMS: para qué es, con letra grande, antes de la ventana de Android (que solo
 * dice «¿Permitir que Grandpa envíe y vea mensajes SMS?» y asusta). «Ahora no» se lo vuelve a preguntar más tarde.
 */
@Composable
fun SmsPermissionAsk(onAllow: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text(stringResource(R.string.sms_ask_title), fontSize = 28.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.sms_ask_body), fontSize = 22.sp)
                BigButton(stringResource(R.string.sms_ask_allow), Palette.brand, height = 72.dp, onClick = onAllow)
                BigButton(stringResource(R.string.sms_ask_later), Palette.back, height = 64.dp, onClick = onLater)
            }
        },
        confirmButton = {},
    )
}

/** Foto de la agenda de cada favorito sin foto de la familia ("" = no tiene): así el inicio no parpadea cada vez. */
private val bookPhotos = mutableMapOf<String, String>()

/** Si la familia no ha puesto foto a un favorito, la de la agenda del móvil (si la tiene). */
@Composable
internal fun rememberBookPhoto(c: Contact): String? {
    val ctx = LocalContext.current
    val photo by produceState(if (c.photo == null) bookPhotos[c.phone] else "", c.phone, c.photo) {
        if (c.photo != null) return@produceState
        val found = withContext(Dispatchers.IO) { PhoneBook.lookup(ctx, c.phone)?.photo }.orEmpty()
        bookPhotos[c.phone] = found
        value = found
    }
    return photo?.ifEmpty { null }
}

@Composable
private fun ContactTile(c: Contact, onClick: () -> Unit) {
    val tap = rememberTap()
    Card(
        onClick = { tap(); onClick() },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = cardBorder(),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(c.photo, c.name, 112.dp, photoUri = rememberBookPhoto(c))
            Spacer(Modifier.height(8.dp))
            // Siempre el sitio de dos líneas, con el nombre centrado: si no, «Meche Hija» (dos líneas) hacía su tarjeta
            // más alta que la de «Cati» y el inicio quedaba desigual
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val nameStyle = LocalTextStyle.current.merge(TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold))
            val twoLines = remember(nameStyle, density) { with(density) { measurer.measure("A\nA", nameStyle).size.height.toDp() } }
            Box(Modifier.fillMaxWidth().height(twoLines), contentAlignment = Alignment.Center) {
                // Dos líneas sin partir palabras: con letra grande, «Antonio» se quedaba en «Anton…»
                FitText(
                    c.name, 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

// ====================================================================== CONTACTO
/** La estrella de los favoritos: amarillo oscuro, que se ve sobre blanco y sobre negro. */
private val STAR = Color(0xFFE0A100)

@Composable
fun ContactScreen(c: Contact, ui: UiConfig, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val bookPhoto = rememberBookPhoto(c)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Con letra grande ya no cabía todo y "Volver" se salía por abajo: ahora la foto se encoge
        PhotoHeader(
            maxPhoto = 220.dp,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 24.dp),
            photo = { Avatar(c.photo, c.name, it, photoUri = bookPhoto) },
        ) {
            FitText(c.name, 44.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3,
                color = MaterialTheme.colorScheme.onBackground)
        }
        // Los botones que elija la familia (por defecto: Llamar, Videollamada, WhatsApp y Volver)
        val buttons = ui.contact
        // Llamar es lo principal: el botón más grande
        if ("call" in buttons) {
            Spacer(Modifier.height(16.dp))
            BigButton(stringResource(R.string.common_call), Palette.green, height = 120.dp, icon = CercaIcons.Call) {
                CallManager.placeCall(ctx, c.phone)
                onBack()
            }
        }
        MessageButtons(listOf(c.phone), ui, whatsappMarked = c.whatsapp)
        if ("back" in buttons) {
            Spacer(Modifier.height(16.dp))
            BackButton(onBack)
        }
    }
}

/**
 * Debajo de "Llamar": videollamada y chat (con la app que elija la familia; WhatsApp por defecto) y SMS, uno por
 * fila y a lo ancho (de dos en dos, "Videollamada" no cabía y se partía). Con WhatsApp solo salen si la familia lo ha
 * marcado en el contacto o si la agenda del móvil dice que lo tiene; con las demás, si la app está instalada.
 */
@Composable
private fun MessageButtons(numbers: List<String>, ui: UiConfig, whatsappMarked: Boolean, compact: Boolean = false) {
    val ctx = LocalContext.current
    val number = numbers.firstOrNull() ?: return
    val buttons = ui.contact
    val video by produceState<Messengers.Target?>(null, numbers, ui.videoApp, "video" in buttons) {
        if ("video" in buttons) value = withContext(Dispatchers.IO) { Messengers.target(ctx, ui.videoApp, numbers) }
    }
    val chat by produceState<Messengers.Target?>(null, numbers, ui.chatApp, "chat" in buttons) {
        if ("chat" in buttons) value = withContext(Dispatchers.IO) { Messengers.target(ctx, ui.chatApp, numbers) }
    }
    fun usable(t: Messengers.Target?) =
        t != null && (t.app.key != "whatsapp" || whatsappMarked || t.videoRow != null || t.chatRow != null)
    val gap = if (compact) 12.dp else 16.dp
    val height = if (compact) 72.dp else 84.dp
    video?.takeIf { "video" in buttons && usable(it) }?.let { t ->
        Spacer(Modifier.height(gap))
        BigButton(stringResource(R.string.contact_video_call), Palette.video, height = height, icon = CercaIcons.Video) { Messengers.videoCall(ctx, t, number) }
    }
    chat?.takeIf { "chat" in buttons && usable(it) }?.let { t ->
        Spacer(Modifier.height(gap))
        // «Enviar mensaje» y no el nombre de la app: así lo entiende cualquiera (y la familia lo ve igual en su panel)
        BigButton(stringResource(R.string.contact_send_message), Palette.chat, height = height, icon = CercaIcons.Chat) {
            if (!Messengers.openChat(ctx, t, number)) Apps.launch(ctx, t.pkg)
        }
    }
    if ("sms" in buttons) {
        Spacer(Modifier.height(gap))
        BigButton(stringResource(R.string.contact_sms), Palette.sms, height = height, icon = CercaIcons.Sms) { CallManager.openSms(ctx, number) }
    }
}

// ====================================================================== AGENDA
/** Lo que la agenda recuerda al abrir una ficha y volver: los contactos ya leídos, lo buscado y por dónde iba la lista. */
@Stable
class PhoneBookState {
    var entries by mutableStateOf<List<PhoneBook.Entry>?>(null)
    var query by mutableStateOf("")
    val list = LazyListState()
}

private val accents = "\\p{Mn}+".toRegex()

/** Para buscar sin distinguir mayúsculas ni tildes: «María» → «maria». */
private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(accents, "").lowercase(Locale.ROOT)

/** Coincide si tiene todas las palabras buscadas (en cualquier orden) o, si se buscan cifras, alguno de sus números. */
private fun matches(e: PhoneBook.Entry, plainName: String, words: List<String>, digits: String): Boolean =
    words.all { plainName.contains(it) } ||
        (digits.length >= 3 && e.numbers.any { n -> n.number.filter { it.isDigit() }.contains(digits) })

@Composable
fun ContactsScreen(cfg: Config, state: PhoneBookState, onEntry: (PhoneBook.Entry) -> Unit, onAdd: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var allowed by remember { mutableStateOf(PhoneBook.allowed(ctx)) }
    var denied by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        denied = !it
    }
    // Al volver de los ajustes de Android, por si la familia ha dado el permiso desde allí
    LifecycleResumeEffect(Unit) {
        allowed = PhoneBook.allowed(ctx)
        onPauseOrDispose { }
    }
    LaunchedEffect(allowed) {
        if (allowed && state.entries == null) {
            state.entries = withContext(Dispatchers.IO) { runCatching { PhoneBook.load(ctx) }.getOrDefault(emptyList()) }
        }
    }
    // Los nombres se preparan una vez para buscar: filtrar a cada letra no cuesta nada.
    // Los que la familia ha ocultado (los de la operadora, por ejemplo) no salen.
    val hidden = remember(cfg.hiddenContacts) { cfg.hiddenContacts.toSet() }
    val searchable = remember(state.entries, hidden) {
        state.entries.orEmpty()
            .filter { e -> hidden.isEmpty() || e.numbers.none { Phone.matchKey(it.number) in hidden } }
            .map { it to plain(it.name) }
    }
    val results = remember(searchable, state.query) {
        val words = plain(state.query).split(' ').filter { it.isNotBlank() }
        val digits = state.query.filter { it.isDigit() }
        if (words.isEmpty()) searchable.map { it.first }
        else searchable.filter { (e, name) -> matches(e, name, words, digits) }.map { it.first }
    }
    // Al deslizar la lista se esconde el teclado: deja más sitio para ver los resultados
    val scrolling = state.list.isScrollInProgress
    LaunchedEffect(scrolling) { if (scrolling) keyboard?.hide() }

    // safeDrawingPadding incluye el teclado: con él abierto, la lista se acorta en vez de quedar tapada
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(16.dp)) {
        val list = state.entries
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            FitText(stringResource(R.string.phonebook_title), 32.sp, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 1,
                color = MaterialTheme.colorScheme.onBackground)
            // Guardar a alguien nuevo en la agenda (en cuanto se puede leer: si no, primero el permiso)
            if (allowed && list != null) {
                Spacer(Modifier.width(12.dp))
                AddContactButton(onAdd)
            }
        }
        if (allowed && !list.isNullOrEmpty()) {
            SearchField(
                state.query,
                onChange = {
                    state.query = it
                    state.list.requestScrollToItem(0) // los resultados, desde el principio
                },
                onSearch = { keyboard?.hide() },
            )
            Spacer(Modifier.height(12.dp))
        }
        Box(Modifier.weight(1f)) {
            when {
                !allowed -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Si Android ya no enseña la ventana del permiso (se ha denegado), solo queda ir a los ajustes
                    CenteredMessage(
                        stringResource(R.string.phonebook_permission_title),
                        stringResource(if (denied) R.string.phonebook_permission_denied else R.string.phonebook_permission_ask),
                    )
                    BigButton(stringResource(if (denied) R.string.common_open_settings else R.string.phonebook_allow), Palette.brand) {
                        if (denied) DeviceChecks.startFirst(ctx, listOf(DeviceChecks.appDetails(ctx)))
                        else askPermission.launch(Manifest.permission.READ_CONTACTS)
                    }
                }
                list == null -> CenteredMessage(stringResource(R.string.common_loading))
                list.isEmpty() -> CenteredMessage(
                    stringResource(R.string.phonebook_empty_title), stringResource(R.string.phonebook_empty_body),
                    Modifier.verticalScroll(rememberScrollState()),
                )
                results.isEmpty() -> CenteredMessage(
                    stringResource(R.string.phonebook_no_results_title, state.query.trim()),
                    stringResource(R.string.phonebook_no_results_body),
                    Modifier.verticalScroll(rememberScrollState()),
                )
                else -> LazyColumn(state = state.list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(results, key = { it.id }) { e ->
                        PhoneBookRow(e, favorite = e.numbers.any { Favorites.isFavorite(cfg, it.number) }) {
                            keyboard?.hide()
                            onEntry(e)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        BackButton(onBack)
    }
}

/** Buscador grande: letra grande, lupa y un botón para borrar lo escrito de una vez. */
@Composable
internal fun SearchField(query: String, onChange: (String) -> Unit, onSearch: () -> Unit, hint: String? = null) {
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontSize = 26.sp),
        shape = RoundedCornerShape(20.dp),
        leadingIcon = { Icon(CercaIcons.Search, contentDescription = null, modifier = Modifier.size(32.dp)) },
        trailingIcon = if (query.isEmpty()) null else {
            {
                val tap = rememberTap()
                IconButton(onClick = { tap(); onChange("") }, modifier = Modifier.size(56.dp)) {
                    Icon(CercaIcons.Clear, contentDescription = stringResource(R.string.phonebook_clear_search), modifier = Modifier.size(32.dp))
                }
            }
        },
        placeholder = { FitText(hint ?: stringResource(R.string.phonebook_search_hint), 22.sp, maxLines = 1) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
    )
}

@Composable
private fun PhoneBookRow(e: PhoneBook.Entry, favorite: Boolean, onClick: () -> Unit) {
    val tap = rememberTap()
    Card(
        onClick = { tap(); onClick() },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = cardBorder(),
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(null, e.name, 64.dp, photoUri = e.thumbnail ?: e.photo)
            Spacer(Modifier.size(16.dp))
            FitText(e.name, 26.sp, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 2,
                color = MaterialTheme.colorScheme.onSurface)
            if (favorite) {
                Icon(CercaIcons.Star, contentDescription = stringResource(R.string.phonebook_favorite), tint = STAR, modifier = Modifier.padding(start = 8.dp).size(34.dp))
            }
        }
    }
}

@Composable
fun PhoneBookContactScreen(e: PhoneBook.Entry, cfg: Config, onCalled: () -> Unit, onDeleted: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val onBackground = MaterialTheme.colorScheme.onBackground
    // El número que ya es favorito (para quitarlo); si no lo es ninguno, se añade el principal (el primero)
    val favoriteNumber = e.numbers.firstOrNull { Favorites.isFavorite(cfg, it.number) }?.number
    val isFavorite = favoriteNumber != null
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // mensaje y si es un error
    var confirmRemove by remember { mutableStateOf(false) }
    val tap = rememberTap()
    val addedMessage = stringResource(R.string.phonebook_added_favorite)
    val removedMessage = stringResource(R.string.phonebook_removed_favorite)

    fun save(add: Boolean) {
        val number = (if (add) null else favoriteNumber) ?: e.numbers.first().number
        saving = true
        result = null
        scope.launch {
            // En el ámbito de la app: si se sale de la ficha a medias, el cambio se termina de guardar igual
            val error = CercaApp.scope.async { Favorites.set(ctx.applicationContext, e.name, number, add) }.await()
            saving = false
            result = when {
                error != null -> error to true
                add -> addedMessage to false
                else -> removedMessage to false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PhotoHeader(
            maxPhoto = 180.dp,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 24.dp),
            photo = { Avatar(null, e.name, it, photoUri = e.photo ?: e.thumbnail) },
        ) {
            FitText(e.name, 40.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3, color = onBackground)
            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                // Mientras se guarda no se puede pulsar otra vez
                onClick = { tap(); if (isFavorite) confirmRemove = true else save(add = true) },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                shape = RoundedCornerShape(20.dp),
                border = strongBorder(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (saving) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = onBackground, strokeWidth = 3.dp)
                    Spacer(Modifier.width(12.dp))
                } else if (!isFavorite) {
                    Icon(CercaIcons.Star, contentDescription = null, tint = STAR, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(10.dp))
                }
                FitText(
                    stringResource(
                        when {
                            saving -> R.string.phonebook_saving
                            isFavorite -> R.string.phonebook_remove_favorite
                            else -> R.string.phonebook_add_favorite
                        },
                    ),
                    22.sp, textAlign = TextAlign.Center, maxLines = 2, color = onBackground,
                )
            }
            result?.let { (message, error) ->
                Text(message, fontSize = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
                    color = if (error) MaterialTheme.colorScheme.error else onBackground)
            }
            // Borrarlo de la agenda, con dos preguntas (PhoneBookEdit.kt)
            if (e.lookupKey != null) {
                Spacer(Modifier.height(12.dp))
                DeleteContactButton(e, favorite = isFavorite, enabled = !saving, onDeleted = onDeleted)
            }
        }
        Spacer(Modifier.height(16.dp))
        // Si tiene varios números (móvil, casa…), un botón por cada uno con su etiqueta
        val numbers = e.numbers.take(4)
        val compact = numbers.size > 2 // con 3 o 4 números, algo más bajos para que quepan con letra grande
        // Los mismos botones que en los contactos del inicio, los que elija la familia
        if ("call" in cfg.ui.contact) numbers.forEachIndexed { i, n ->
            if (i > 0) Spacer(Modifier.height(if (compact) 12.dp else 16.dp))
            BigButton(
                if (numbers.size > 1) stringResource(R.string.phonebook_call_number, n.label) else stringResource(R.string.common_call),
                Palette.green, height = if (compact) 88.dp else 110.dp, icon = CercaIcons.Call,
            ) {
                CallManager.placeCall(ctx, n.number)
                onCalled()
            }
        }
        // Videollamada, chat y SMS al número principal (el primero), que suele ser el móvil
        MessageButtons(
            e.numbers.map { it.number },
            cfg.ui,
            whatsappMarked = e.numbers.any { cfg.contactForNumber(it.number)?.whatsapp == true },
            compact = compact,
        )
        if ("back" in cfg.ui.contact) {
            Spacer(Modifier.height(if (compact) 12.dp else 16.dp))
            BackButton(onBack)
        }
    }

    // Quitar se confirma: un toque sin querer no debe hacer desaparecer a alguien del inicio
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text(stringResource(R.string.phonebook_remove_confirm_title), fontSize = 26.sp) },
        text = { Text(stringResource(R.string.phonebook_remove_confirm_body, e.name), fontSize = 20.sp) },
        confirmButton = {
            TextButton(onClick = { tap(); confirmRemove = false; save(add = false) }) {
                Text(stringResource(R.string.phonebook_remove), fontSize = 20.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = { tap(); confirmRemove = false }) { Text(stringResource(R.string.common_cancel), fontSize = 20.sp) }
        },
    )
}

// ====================================================================== APLICACIONES
/** Lo que enseña «Aplicaciones»: las casillas (apps y carpetas) en orden y el nombre de cada app. */
private class AppsLoaded(val slots: List<AppSlot>, val labels: Map<String, String>)

/**
 * Por defecto se ven todas las apps del móvil menos las que la familia bloquea desde el panel, en el orden y
 * con las carpetas que ponga la familia (AppLayout). [layout] null = «Todas las aplicaciones» del menú de la
 * familia: todas, por nombre y sin carpetas.
 * [onMenu] (si no es null) añade la rueda ⚙ del "Menú de la familia", que la familia puede quitar desde el panel.
 */
@Composable
fun AppsScreen(
    layout: Config?,
    onBack: () -> Unit,
    onMenu: (() -> Unit)? = null,
    menuNeedsPin: Boolean = false,
) {
    val ctx = LocalContext.current
    val showAll = layout == null
    var showPin by remember { mutableStateOf(false) }
    // Carpeta abierta (su id); null = la lista principal
    var openFolder by rememberSaveable { mutableStateOf<String?>(null) }
    // Leer las apps y sus nombres tarda: fuera del hilo principal, para que la pantalla se abra al momento
    val loaded by produceState<AppsLoaded?>(null, layout?.blockedApps, layout?.appOrder, layout?.appFolders) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val all = Apps.launchable(ctx)
                val labels = all.associate { it.pkg to it.label }
                val slots = if (layout == null) all.map { AppSlot.App(it.pkg) }
                else AppLayout.build(layout, all.map { it.pkg }.filter { it !in layout.blockedApps })
                AppsLoaded(slots, labels)
            }.getOrDefault(AppsLoaded(emptyList(), emptyMap()))
        }
    }
    val folder = loaded?.slots?.firstNotNullOfOrNull { s -> (s as? AppSlot.Folder)?.takeIf { it.folder.id == openFolder } }
    // La familia ha quitado o vaciado la carpeta abierta: se vuelve a la lista
    LaunchedEffect(loaded, openFolder) { if (openFolder != null && loaded != null && folder == null) openFolder = null }
    // Atrás, dentro de una carpeta, vuelve a la lista (no al inicio)
    BackHandler(enabled = openFolder != null) { openFolder = null }

    val slots: List<AppSlot>? = if (folder != null) folder.apps.map { AppSlot.App(it) } else loaded?.slots
    val icons = remember { mutableMapOf<String, ImageBitmap>() }
    val count = slots?.size ?: 0
    // Pocas apps: iconos grandes de dos en dos; muchas: de tres en tres para no tener que bajar tanto.
    // Con letra grande, de dos en dos aunque sean muchas: en tres columnas los nombres no caben
    val big = !showAll && count <= 12
    // La misma regla que ve la familia al ordenarlas (AppColumns)
    val twoColumns = big || (!showAll && AppColumns.of(count, LocalDensity.current.fontScale) == 2)
    val iconSize = when { big -> 88.dp; showAll -> 56.dp; else -> 64.dp }
    val labelSize = when { big -> 22.sp; showAll -> 14.sp; twoColumns -> 18.sp; else -> 16.sp }
    val title = when {
        showAll -> stringResource(R.string.apps_all_title)
        folder != null -> folder.folder.name
        else -> stringResource(R.string.apps_title)
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            FitText(title, 32.sp, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 2, color = MaterialTheme.colorScheme.onBackground)
            // Menú de la familia: una rueda discreta junto al título (antes, un botón grande abajo).
            // Icono de verdad, no un emoji: el emoji cambia de dibujo según el móvil y quedaba mal
            if (onMenu != null && folder == null) {
                val tap = rememberTap()
                FilledTonalIconButton(
                    onClick = { tap(); if (menuNeedsPin) showPin = true else onMenu() },
                    modifier = Modifier.size(60.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.admin_title), modifier = Modifier.size(34.dp))
                }
            }
        }
        Box(Modifier.weight(1f)) {
            val list = slots
            val labels = loaded?.labels.orEmpty()
            when {
                list == null -> CenteredMessage(stringResource(R.string.common_loading))
                list.isEmpty() -> CenteredMessage(
                    stringResource(R.string.apps_empty_title), stringResource(R.string.apps_empty_body),
                    Modifier.verticalScroll(rememberScrollState()),
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(if (twoColumns) 2 else 3),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(list, key = { it.key }) { slot ->
                        when (slot) {
                            is AppSlot.App -> AppTile(slot.pkg, labels[slot.pkg] ?: slot.pkg, iconSize, labelSize, icons)
                            is AppSlot.Folder -> FolderTile(slot, iconSize, labelSize, icons) { openFolder = slot.folder.id }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        // Dentro de una carpeta, "Volver" vuelve a la lista de aplicaciones
        BackButton(if (folder != null) ({ openFolder = null }) else onBack)
    }

    if (showPin && onMenu != null) PinDialog(onDismiss = { showPin = false }, onOk = { showPin = false; onMenu() })
}

/** El icono de una app, dibujado fuera del hilo principal (al bajar por la lista iba a saltos) y guardado. */
@Composable
internal fun appIcon(pkg: String, cache: MutableMap<String, ImageBitmap>): ImageBitmap? {
    val ctx = LocalContext.current
    val icon by produceState(cache[pkg], pkg) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching { Apps.icon(ctx, pkg)?.toBitmap(192, 192)?.asImageBitmap() }.getOrNull()
        }?.also { cache[pkg] = it }
    }
    return icon
}

@Composable
private fun AppTile(pkg: String, label: String, iconSize: Dp, labelSize: TextUnit, cache: MutableMap<String, ImageBitmap>) {
    val ctx = LocalContext.current
    val icon = appIcon(pkg, cache)
    val shape = RoundedCornerShape(20.dp)
    val border = cardBorder()
    Column(
        Modifier.clip(shape).then(if (border != null) Modifier.border(border, shape) else Modifier)
            .clickable { Tap.feedback(ctx); Apps.launch(ctx, pkg) }
            .background(MaterialTheme.colorScheme.surface).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) Image(icon, label, Modifier.size(iconSize)) else Spacer(Modifier.size(iconSize))
        // Sin partir palabras («AliExpre / ss»): si el nombre no cabe, la letra se encoge lo justo
        FitText(label, labelSize, textAlign = TextAlign.Center, maxLines = 2, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Una carpeta: hasta cuatro iconos pequeños de sus apps dentro de un cuadrado, y su nombre debajo. */
@Composable
private fun FolderTile(slot: AppSlot.Folder, iconSize: Dp, labelSize: TextUnit, cache: MutableMap<String, ImageBitmap>, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(20.dp)
    val border = cardBorder()
    val description = pluralStringResource(R.plurals.apps_folder_description, slot.apps.size, slot.folder.name, slot.apps.size)
    Column(
        Modifier.clip(shape).then(if (border != null) Modifier.border(border, shape) else Modifier)
            .clickable { Tap.feedback(ctx); onOpen() }
            .background(MaterialTheme.colorScheme.surface).padding(12.dp)
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val mini = (iconSize - 12.dp) / 2
        Box(
            Modifier.size(iconSize).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                slot.apps.take(4).chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { pkg ->
                            val icon = appIcon(pkg, cache)
                            if (icon != null) Image(icon, null, Modifier.size(mini)) else Spacer(Modifier.size(mini))
                        }
                    }
                }
            }
        }
        FitText(slot.folder.name, labelSize, textAlign = TextAlign.Center, maxLines = 2, color = MaterialTheme.colorScheme.onSurface)
    }
}

// ====================================================================== MENÚ FAMILIA
@Composable
fun AdminScreen(
    cfg: Config,
    revision: Int,
    onBack: () -> Unit,
    onCustomize: (CustomizePage) -> Unit,
    onSetup: () -> Unit,
    onAndroidSettings: () -> Unit,
    onChooseLauncher: () -> Unit,
    onAllApps: () -> Unit,
    onSync: () -> Unit,
) {
    val ctx = LocalContext.current
    val checks = remember(revision) {
        listOf(
            R.string.admin_check_paired to Store.isPaired,
            R.string.admin_check_home to DeviceChecks.isDefaultHome(ctx),
            R.string.admin_check_dialer to DeviceChecks.isDefaultDialer(ctx),
            R.string.admin_check_location to (DeviceChecks.locationPermission(ctx) == "always"),
            R.string.admin_check_battery to DeviceChecks.ignoringBatteryOptimizations(ctx),
        )
    }
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(stringResource(R.string.admin_title), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            if (Store.isPaired) Text(stringResource(R.string.admin_phone_of, Store.seniorName, Store.serverUrl), fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f))
        }
        // Lo que se ve en el inicio, cambiado aquí mismo: sin la app de los hijos (settings/CustomizeScreens.kt)
        item {
            Spacer(Modifier.height(8.dp))
            CustomizeEntries(cfg, paired = checks.first().second, open = onCustomize)
        }
        item {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.admin_phone_setup), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        }
        items(checks) { (label, ok) ->
            Text((if (ok) "✅  " else "❌  ") + stringResource(label), fontSize = 18.sp, color = MaterialTheme.colorScheme.onBackground)
        }
        item { AdminButton(stringResource(R.string.admin_setup), onSetup) }
        if (checks.first().second) item { AdminButton(stringResource(R.string.admin_sync), onSync) }
        item { AdminButton(stringResource(R.string.admin_all_apps), onAllApps) }
        item { AdminButton(stringResource(R.string.admin_android_settings), onAndroidSettings) }
        item { AdminButton(stringResource(R.string.admin_change_launcher), onChooseLauncher) }
        // Teclado grande para todo el móvil (keyboard/)
        item {
            Spacer(Modifier.height(16.dp))
            KeyboardEntry(revision)
        }
        item {
            Spacer(Modifier.height(8.dp))
            BackButton(onBack)
        }
    }
}

@Composable
private fun AdminButton(text: String, onClick: () -> Unit) {
    val tap = rememberTap()
    // Altura mínima, no fija: con letra grande el texto ocupa dos líneas y antes se cortaba
    OutlinedButton(
        onClick = { tap(); onClick() }, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp), shape = RoundedCornerShape(16.dp),
        border = strongBorder(),
    ) {
        Text(text, fontSize = 18.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onBackground)
    }
}

@Composable
private fun PinDialog(onDismiss: () -> Unit, onOk: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val tap = rememberTap()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pin_title)) },
        text = {
            OutlinedTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter { it.isDigit() }.take(8); error = false },
                singleLine = true,
                isError = error,
                supportingText = { if (error) Text(stringResource(R.string.pin_wrong)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
        },
        confirmButton = { TextButton(onClick = { tap(); if (Store.checkPin(pin)) onOk() else error = true }) { Text(stringResource(R.string.pin_enter)) } },
        dismissButton = { TextButton(onClick = { tap(); onDismiss() }) { Text(stringResource(R.string.common_cancel)) } },
    )
}
