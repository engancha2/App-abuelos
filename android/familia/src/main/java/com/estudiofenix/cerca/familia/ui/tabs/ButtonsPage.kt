package com.estudiofenix.cerca.familia.ui.tabs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.data.AppEntry
import com.estudiofenix.cerca.data.UiConfig
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.ui.SectionTitle
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import com.estudiofenix.cerca.familia.ui.spanish

/*
 * Ajustes → «Botones»: los botones de abajo del inicio de su móvil (cuáles y en qué orden; también cualquier app
 * suya, p. ej. WhatsApp en vez de Mensajes) y los de dentro de un contacto, con qué app se hacen las videollamadas
 * y los chats. Todo va al borrador y se envía con «Guardar».
 */

const val BUTTONS_TITLE = "Botones"
private const val MIN_VERSION = "1.0.6"

/**
 * Las apps de videollamada y mensajes que conocemos, con su nombre y sus paquetes (para saber si la tiene). Las de
 * siempre (whatsapp, meet…) tienen su clave; las demás van como «app:<paquete>», igual que cualquier otra app suya:
 * su móvil busca en la agenda las videollamadas y chats que haya apuntado cada una, sea cual sea.
 */
private val KNOWN_MESSENGERS = listOf(
    Triple("whatsapp", "WhatsApp", listOf("com.whatsapp", "com.whatsapp.w4b")),
    Triple("meet", "Google Meet", listOf("com.google.android.apps.tachyon")),
    Triple("telegram", "Telegram", listOf("org.telegram.messenger", "org.telegram.messenger.web")),
    Triple("signal", "Signal", listOf("org.thoughtcrime.securesms")),
    Triple("viber", "Viber", listOf("com.viber.voip")),
    Triple("app:com.facebook.orca", "Messenger", listOf("com.facebook.orca")),
    Triple("app:com.tencent.mm", "WeChat", listOf("com.tencent.mm")),
    Triple("app:com.tencent.mobileqq", "QQ", listOf("com.tencent.mobileqq")),
    Triple("app:jp.naver.line.android", "LINE", listOf("jp.naver.line.android")),
    Triple("app:com.imo.android.imoim", "imo", listOf("com.imo.android.imoim")),
    Triple("app:im.thebot.messenger", "Botim", listOf("im.thebot.messenger")),
    Triple("app:com.kakao.talk", "KakaoTalk", listOf("com.kakao.talk")),
    Triple("app:com.zing.zalo", "Zalo", listOf("com.zing.zalo")),
    Triple("app:ch.threema.app", "Threema", listOf("ch.threema.app")),
    Triple("app:im.vector.app", "Element", listOf("im.vector.app")),
    Triple("app:org.thunderdog.challegram", "Telegram X", listOf("org.thunderdog.challegram")),
    Triple("app:com.google.android.apps.dynamite", "Google Chat", listOf("com.google.android.apps.dynamite")),
    Triple("app:com.discord", "Discord", listOf("com.discord")),
    Triple("app:com.instagram.android", "Instagram", listOf("com.instagram.android")),
    Triple("app:com.snapchat.android", "Snapchat", listOf("com.snapchat.android")),
    Triple("app:us.zoom.videomeetings", "Zoom", listOf("us.zoom.videomeetings")),
    Triple("app:com.microsoft.teams", "Teams", listOf("com.microsoft.teams")),
)
/** Solo para videollamadas (no tienen chats con una persona por su número). */
private val VIDEO_ONLY = setOf("meet", "app:us.zoom.videomeetings", "app:com.microsoft.teams")
private val MESSENGER_NAMES = KNOWN_MESSENGERS.associate { it.first to it.second }
private val MESSENGER_PACKAGES = KNOWN_MESSENGERS.associate { it.first to it.third }
/** Las apps de mensajería salen las primeras al añadir un botón: son las que más se ponen en el inicio. */
private val POPULAR = KNOWN_MESSENGERS.flatMap { it.third }

/**
 * Qué apps ofrecer: las conocidas que tiene en su móvil (más la elegida, aunque no la tenga). Si su móvil aún no ha
 * mandado su lista, las de siempre.
 */
private fun messengerOptions(video: Boolean, selected: String, byPkg: Map<String, AppEntry>): List<String> {
    val known = KNOWN_MESSENGERS.map { it.first }.filter { video || it !in VIDEO_ONLY }
    val installed = known.filter { k -> MESSENGER_PACKAGES.getValue(k).any { it in byPkg } }
    val base = if (byPkg.isEmpty()) (if (video) UiConfig.VIDEO_APPS else UiConfig.CHAT_APPS) else installed
    return (base + listOfNotNull(selected.takeIf { it in known })).distinct()
}

private val FIXED_LABELS = mapOf(
    "phone" to "Teléfono", "contacts" to "Contactos", "apps" to "Aplicaciones", "sms" to "Mensajes",
)
private val FIXED_HINTS = mapOf(
    "phone" to "El teclado para marcar un número",
    "contacts" to "La agenda completa de su móvil",
    "apps" to "Todas sus aplicaciones (las que no hayáis ocultado)",
    "sms" to "Los SMS, con la app de mensajes de su móvil",
)

private val CONTACT_LABELS = listOf(
    "call" to ("Llamar" to "El botón grande y verde."),
    "video" to ("Videollamada" to null),
    "chat" to ("Enviar mensaje" to null),
    "sms" to ("SMS" to "Con la app de mensajes de su móvil."),
    "back" to ("Volver" to "Sin él, para salir tiene que usar el botón o el gesto de «atrás» de su móvil."),
)

/** El nombre de un botón del inicio o de una app («app:com.whatsapp» → WhatsApp). */
private fun buttonLabel(key: String, apps: Map<String, AppEntry>): String =
    FIXED_LABELS[key] ?: key.removePrefix("app:").let { pkg -> apps[pkg]?.label ?: pkg }

private fun messengerLabel(key: String, apps: Map<String, AppEntry>): String =
    MESSENGER_NAMES[key] ?: buttonLabel(key, apps)

/** Línea del menú de Ajustes: qué hay en el inicio y con qué se hacen las videollamadas. */
fun buttonsLine(ui: UiConfig, apps: List<AppEntry>): String {
    val byPkg = apps.associateBy { it.pkg }
    val home = ui.home.joinToString(", ") { buttonLabel(it, byPkg) }.ifEmpty { "ninguno" }
    val video = if ("video" in ui.contact) " · Videollamadas con ${messengerLabel(ui.videoApp, byPkg)}" else ""
    return "Inicio: $home$video"
}

@Composable
fun ButtonsPage(vm: SeniorViewModel) {
    val ui = vm.draft?.ui ?: return
    val apps = remember(vm.detail?.apps) { vm.detail?.apps.orEmpty().distinctBy { it.pkg } }
    val byPkg = remember(apps) { apps.associateBy { it.pkg } }
    fun edit(change: (UiConfig) -> UiConfig) = vm.edit { it.copy(ui = change(it.ui)) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) } // otra app para «video» o «chat»

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        outdated(vm, MIN_VERSION)?.let {
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text(
                    "Su móvil tiene Grandpa $it: estos botones le llegan desde la $MIN_VERSION. Instálale la nueva desde la página de " +
                        "descargas (se instala encima, sin perder nada). Hasta entonces, «Mensajes» y «Contactos» sí le cambian.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        // ---------------------------------------------------------------- Inicio
        SectionTitle("Pantalla de inicio")
        Hint("Los botones de abajo, en este orden. Abajo del todo es donde mejor llega el dedo: pon ahí lo que más usa. " +
            "Cada uno puede ocupar toda la fila (más grande, más fácil de leer) o ir de dos en dos.")
        Spacer(Modifier.height(12.dp))
        val home = ui.home
        val wide = ui.wide
        HomePreview(UiConfig.homeRows(home) { it in wide }.map { row -> row.map { buttonLabel(it, byPkg) } }, showSos = vm.draft?.sos?.show != false)
        Spacer(Modifier.height(12.dp))
        SectionCard {
            if (home.isEmpty()) Hint("Ningún botón: solo sus contactos y el SOS.")
            home.forEachIndexed { i, key ->
                if (i > 0) HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(buttonLabel(key, byPkg), fontWeight = FontWeight.SemiBold)
                        val missing = key.startsWith("app:") && apps.isNotEmpty() && key.removePrefix("app:") !in byPkg
                        Hint(if (missing) "Ya no está en su móvil: no sale" else FIXED_HINTS[key] ?: "Abre la app")
                        FilterChip(
                            selected = key in wide,
                            onClick = { edit { it.copy(homeWide = home.filter { k -> if (k == key) k !in wide else k in wide }) } },
                            label = { Text("Fila entera") },
                        )
                    }
                    IconButton(onClick = { edit { it.copy(homeButtons = home.move(i, -1)) } }, enabled = i > 0) {
                        Icon(Icons.Filled.KeyboardArrowUp, "Subir")
                    }
                    IconButton(onClick = { edit { it.copy(homeButtons = home.move(i, 1)) } }, enabled = i < home.lastIndex) {
                        Icon(Icons.Filled.KeyboardArrowDown, "Bajar")
                    }
                    IconButton(onClick = { edit { it.copy(homeButtons = home - key) } }) {
                        Icon(Icons.Filled.Close, "Quitar", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (home.size < UiConfig.MAX_HOME_BUTTONS) {
                OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Añadir un botón")
                }
            } else Hint("Como mucho ${UiConfig.MAX_HOME_BUTTONS} botones, para que quepan grandes.")
        }
        if ("apps" !in home) {
            Spacer(Modifier.height(8.dp))
            Hint("Sin «Aplicaciones» no podrá abrir sus apps desde el inicio (salvo las que pongas como botón). El menú de la familia sigue: mantener pulsada la hora.")
        }

        // ---------------------------------------------------------------- SOS
        SosSection(vm)

        // ---------------------------------------------------------------- Contacto
        SectionTitle("Dentro de un contacto")
        Hint("Lo que sale al tocar a alguien del inicio o de su agenda.")
        Spacer(Modifier.height(12.dp))
        val contact = ui.contact
        SectionCard {
            CONTACT_LABELS.forEach { (key, texts) ->
                val (title, fixedHint) = texts
                val hint = when (key) {
                    "video" -> "Con ${messengerLabel(ui.videoApp, byPkg)}."
                    "chat" -> "Abre su chat de ${messengerLabel(ui.chatApp, byPkg)} para escribirle."
                    else -> fixedHint
                }
                val on = key in contact
                Row(
                    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { v ->
                        edit { it.copy(contactButtons = if (v) contact + key else contact - key) }
                    }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(title, style = MaterialTheme.typography.bodyLarge)
                        if (hint != null) Hint(hint)
                    }
                    Switch(checked = on, onCheckedChange = null)
                }
            }
        }

        if ("video" in contact) {
            SectionTitle("App para las videollamadas")
            MessengerChoice(
                options = messengerOptions(video = true, ui.videoApp, byPkg), selected = ui.videoApp, apps = apps, byPkg = byPkg,
                labels = mapOf("meet" to "Google Meet (la de Android)"),
                onSelect = { v -> edit { it.copy(videoApp = v) } },
                onOther = { picking = "video" },
            )
        }
        if ("chat" in contact) {
            SectionTitle("App para enviar mensajes")
            MessengerChoice(
                options = messengerOptions(video = false, ui.chatApp, byPkg), selected = ui.chatApp, apps = apps, byPkg = byPkg,
                onSelect = { v -> edit { it.copy(chatApp = v) } },
                onOther = { picking = "chat" },
            )
        }
        Spacer(Modifier.height(8.dp))
        Hint(
            "Con WhatsApp, los botones solo salen en quien lo tenga (lo dice su agenda o lo marcas en Contactos). " +
                "Para que la videollamada empiece directamente, la persona tiene que estar guardada en la agenda de su móvil; " +
                "si no, se abre su chat y se pulsa la cámara.",
        )
    }

    if (adding) AddButtonDialog(
        taken = ui.home.toSet(), apps = apps,
        onDismiss = { adding = false },
        onAdd = { key -> adding = false; edit { it.copy(homeButtons = (ui.home + key).distinct()) } },
    )
    picking?.let { what ->
        AppPickerDialog(
            title = if (what == "video") "Otra app para las videollamadas" else "Otra app para enviar mensajes", apps = apps,
            onDismiss = { picking = null },
            onPick = { pkg ->
                picking = null
                // Si es una de las conocidas, con su clave (whatsapp, telegram…); si no, como «app:<paquete>»
                val key = KNOWN_MESSENGERS.firstOrNull { pkg in it.third }?.first ?: "app:$pkg"
                edit { if (what == "video") it.copy(videoApp = key) else it.copy(chatApp = key) }
            },
        )
    }
}

private fun List<String>.move(i: Int, delta: Int): List<String> {
    val j = i + delta
    if (j !in indices) return this
    return toMutableList().apply { add(j, removeAt(i)) }
}

/** Así quedan en su inicio: de dos en dos y, si son impares, el que sobra solo arriba (como en su móvil). */
@Composable
private fun HomePreview(rows: List<List<String>>, showSos: Boolean) {
    if (rows.isEmpty() && !showSos) return
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Así se ve en su móvil", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (showSos) Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth()) {
                Text("SOS · mantén pulsado", Modifier.padding(10.dp), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onError)
            }
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { label ->
                        Surface(
                            shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            Box(Modifier.heightIn(min = 44.dp).padding(6.dp), contentAlignment = Alignment.Center) {
                                Text(label, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Elegir la app: las conocidas como chips (avisando si no la tiene instalada) y, si se puede, «Otra app…». */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessengerChoice(
    options: List<String>,
    selected: String,
    apps: List<AppEntry>,
    byPkg: Map<String, AppEntry>,
    labels: Map<String, String> = emptyMap(),
    onSelect: (String) -> Unit,
    onOther: (() -> Unit)? = null,
) {
    SectionCard {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { key ->
                FilterChip(selected = selected == key, onClick = { onSelect(key) }, label = { Text(labels[key] ?: MESSENGER_NAMES[key] ?: key) })
            }
            if (onOther != null) {
                val other = selected !in options
                FilterChip(selected = other, onClick = onOther, label = { Text(if (other) buttonLabel(selected, byPkg) else "Otra app…") })
            }
        }
        // Si su móvil ya mandó sus apps, se avisa cuando no tiene la elegida
        if (apps.isNotEmpty()) {
            val pkgs = MESSENGER_PACKAGES[selected] ?: listOf(selected.removePrefix("app:"))
            if (pkgs.none { it in byPkg }) {
                Text(
                    "No está instalada en su móvil: hasta que la instales, este botón no sale.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun AddButtonDialog(taken: Set<String>, apps: List<AppEntry>, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var choosingApp by remember { mutableStateOf(false) }
    if (choosingApp) {
        AppPickerDialog("Una app de su móvil", apps.filter { "app:${it.pkg}" !in taken }, onDismiss = onDismiss) { onAdd("app:$it") }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añadir un botón") },
        text = {
            Column {
                UiConfig.HOME_BUTTONS.filter { it !in taken }.forEach { key ->
                    Column(Modifier.fillMaxWidth().clickable { onAdd(key) }.padding(vertical = 10.dp)) {
                        Text(FIXED_LABELS.getValue(key), fontWeight = FontWeight.SemiBold)
                        Hint(FIXED_HINTS.getValue(key))
                    }
                    HorizontalDivider()
                }
                Column(Modifier.fillMaxWidth().clickable { choosingApp = true }.padding(vertical = 10.dp)) {
                    Text("Una app de su móvil…", fontWeight = FontWeight.SemiBold)
                    Hint("WhatsApp, Telegram, la radio… la que más use")
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Las apps de su móvil (las de mensajería primero), con buscador. */
@Composable
private fun AppPickerDialog(title: String, apps: List<AppEntry>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val sorted = remember(apps) {
        apps.sortedWith(compareBy<AppEntry> { POPULAR.indexOf(it.pkg).let { i -> if (i < 0) Int.MAX_VALUE else i } }.thenBy { it.label.lowercase(spanish) })
    }
    val shown = sorted.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (apps.isEmpty()) {
                    Hint("Su móvil aún no ha mandado la lista de sus aplicaciones. Saldrá cuando se conecte.")
                    return@Column
                }
                OutlinedTextField(query, { query = it }, label = { Text("Buscar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.pkg }) { app ->
                        Text(
                            app.label,
                            Modifier.fillMaxWidth().clickable { onPick(app.pkg) }.padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/**
 * El botón SOS: si sale en su inicio y qué hace al mantenerlo pulsado 2 segundos. Siempre avisa a la familia con
 * su ubicación; además llama a emergencias (tras 5 segundos para cancelarlo), a su contacto de emergencia o a nadie.
 */
@Composable
private fun SosSection(vm: SeniorViewModel) {
    val draft = vm.draft ?: return
    val sos = draft.sos
    fun edit(change: (com.estudiofenix.cerca.data.SosConfig) -> com.estudiofenix.cerca.data.SosConfig) = vm.edit { it.copy(sos = change(it.sos)) }
    SectionTitle("Botón SOS")
    Hint("Se mantiene pulsado 2 segundos. Siempre os llega un aviso con su ubicación.")
    outdated(vm, "1.0.8")?.let {
        Spacer(Modifier.height(6.dp))
        Hint("Su móvil tiene Grandpa $it: hasta la 1.0.8 el SOS siempre llama a su contacto de emergencia y no se puede quitar.")
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        Row(
            Modifier.fillMaxWidth().toggleable(sos.show, role = Role.Switch) { v -> edit { it.copy(show = v) } }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Mostrar el botón SOS", style = MaterialTheme.typography.bodyLarge)
                Hint("Debajo de sus contactos, en rojo.")
            }
            Switch(checked = sos.show, onCheckedChange = null)
        }
        if (sos.show) {
            HorizontalDivider()
            Text("Al pulsarlo, además de avisaros:", style = MaterialTheme.typography.bodyLarge)
            val contact = draft.sosContact?.name
            listOf(
                Triple("emergency", "Llamar a emergencias", "Antes cuenta 5 segundos con un botón grande de «Cancelar», por si lo ha pulsado sin querer."),
                Triple("contact", if (contact != null) "Llamar a $contact" else "Llamar a su contacto de emergencia",
                    "Su contacto de emergencia se elige en Contactos (el del SOS)."),
                Triple("none", "No llamar a nadie", "Solo os llega el aviso."),
            ).forEach { (value, title, desc) ->
                Row(
                    Modifier.fillMaxWidth().clickable { edit { it.copy(call = value) } }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    RadioButton(selected = sos.call == value, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, fontWeight = FontWeight.SemiBold)
                        Hint(desc)
                    }
                }
            }
            if (sos.call == "emergency") {
                OutlinedTextField(
                    value = sos.number,
                    onValueChange = { v -> edit { it.copy(number = v.filter(Char::isDigit).take(15)) } },
                    label = { Text("Número de emergencias") },
                    placeholder = { Text("El de su país (112, 911…)") },
                    supportingText = { Text("Déjalo vacío para el de su país: 112 en Europa, 911 en América.") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
