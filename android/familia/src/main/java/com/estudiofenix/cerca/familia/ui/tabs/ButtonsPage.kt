package com.estudiofenix.cerca.familia.ui.tabs

import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.data.AppEntry
import com.estudiofenix.cerca.data.Countries
import com.estudiofenix.cerca.data.UiConfig
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.ui.SectionTitle
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.str
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import java.util.Locale

/*
 * Ajustes → «Botones»: los botones de abajo del inicio de su móvil (cuáles y en qué orden; también cualquier app
 * suya, p. ej. WhatsApp en vez de Mensajes) y los de dentro de un contacto, con qué app se hacen las videollamadas
 * y los chats. Todo va al borrador y se envía con «Guardar».
 */

val BUTTONS_TITLE: String get() = str(R.string.menu_buttons)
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

// Con get(): los textos salen en el idioma que tenga el móvil en cada momento
private val FIXED_LABELS: Map<String, String> get() = mapOf(
    "phone" to str(R.string.buttons_label_phone), "contacts" to str(R.string.menu_contacts),
    "apps" to str(R.string.menu_apps), "sms" to str(R.string.buttons_label_sms),
)
private val FIXED_HINTS: Map<String, String> get() = mapOf(
    "phone" to str(R.string.buttons_hint_phone),
    "contacts" to str(R.string.buttons_hint_contacts),
    "apps" to str(R.string.buttons_hint_apps),
    "sms" to str(R.string.buttons_hint_sms),
)

private val CONTACT_LABELS: List<Pair<String, Pair<String, String?>>> get() = listOf(
    "call" to (str(R.string.buttons_contact_call) to str(R.string.buttons_contact_call_hint)),
    "video" to (str(R.string.buttons_contact_video) to null),
    "chat" to (str(R.string.buttons_contact_chat) to null),
    "sms" to (str(R.string.buttons_contact_sms) to str(R.string.buttons_contact_sms_hint)),
    "back" to (str(R.string.common_back) to str(R.string.buttons_contact_back_hint)),
)

/** El nombre de un botón del inicio o de una app («app:com.whatsapp» → WhatsApp). */
private fun buttonLabel(key: String, apps: Map<String, AppEntry>): String =
    FIXED_LABELS[key] ?: key.removePrefix("app:").let { pkg -> apps[pkg]?.label ?: pkg }

private fun messengerLabel(key: String, apps: Map<String, AppEntry>): String =
    MESSENGER_NAMES[key] ?: buttonLabel(key, apps)

/** Línea del menú de Ajustes: qué hay en el inicio y con qué se hacen las videollamadas. */
fun buttonsLine(ui: UiConfig, apps: List<AppEntry>): String {
    val byPkg = apps.associateBy { it.pkg }
    val home = ui.home.joinToString(", ") { buttonLabel(it, byPkg) }.ifEmpty { str(R.string.buttons_line_none) }
    val video = if ("video" in ui.contact) " · " + str(R.string.buttons_line_video, messengerLabel(ui.videoApp, byPkg)) else ""
    return str(R.string.buttons_line_home, home) + video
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
                    stringResource(R.string.buttons_outdated, it, MIN_VERSION),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        // ---------------------------------------------------------------- Inicio
        SectionTitle(stringResource(R.string.buttons_home_title))
        Hint(stringResource(R.string.buttons_home_hint))
        Spacer(Modifier.height(12.dp))
        val home = ui.home
        val wide = ui.wide
        HomePreview(UiConfig.homeRows(home) { it in wide }.map { row -> row.map { buttonLabel(it, byPkg) } }, showSos = vm.draft?.sos?.show != false)
        Spacer(Modifier.height(12.dp))
        SectionCard {
            if (home.isEmpty()) Hint(stringResource(R.string.buttons_home_empty))
            home.forEachIndexed { i, key ->
                if (i > 0) HorizontalDivider()
              Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(buttonLabel(key, byPkg), fontWeight = FontWeight.SemiBold)
                        val missing = key.startsWith("app:") && apps.isNotEmpty() && key.removePrefix("app:") !in byPkg
                        Hint(if (missing) stringResource(R.string.buttons_app_missing) else FIXED_HINTS[key] ?: stringResource(R.string.buttons_opens_app))
                    }
                    IconButton(onClick = { edit { it.copy(homeButtons = home.move(i, -1)) } }, enabled = i > 0) {
                        Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.buttons_move_up))
                    }
                    IconButton(onClick = { edit { it.copy(homeButtons = home.move(i, 1)) } }, enabled = i < home.lastIndex) {
                        Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.buttons_move_down))
                    }
                    IconButton(onClick = { edit { it.copy(homeButtons = home - key) } }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.common_remove), tint = MaterialTheme.colorScheme.error)
                    }
                }
                // Su tamaño en el inicio: «Normal» comparte la fila con otro; «Grande» ocupa toda la fila
                val isWide = key in wide
                val setWide = { v: Boolean -> edit { it.copy(homeWide = home.filter { k -> if (k == key) v else k in wide }) } }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !isWide, onClick = { setWide(false) }, shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = { Icon(Icons.Outlined.GridView, null, Modifier.size(18.dp)) },
                    ) { Text(stringResource(R.string.buttons_size_normal)) }
                    SegmentedButton(
                        selected = isWide, onClick = { setWide(true) }, shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = { Icon(Icons.Outlined.ViewAgenda, null, Modifier.size(18.dp)) },
                    ) { Text(stringResource(R.string.buttons_size_wide)) }
                }
                Hint(stringResource(if (isWide) R.string.buttons_size_wide_hint else R.string.buttons_size_normal_hint))
              }
            }
            if (home.size < UiConfig.MAX_HOME_BUTTONS) {
                OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.buttons_add))
                }
            } else Hint(pluralStringResource(R.plurals.buttons_max, UiConfig.MAX_HOME_BUTTONS, UiConfig.MAX_HOME_BUTTONS))
        }
        if ("apps" !in home) {
            Spacer(Modifier.height(8.dp))
            Hint(stringResource(R.string.buttons_no_apps_hint))
        }

        // ---------------------------------------------------------------- SOS
        SosSection(vm)

        // ---------------------------------------------------------------- Contacto
        SectionTitle(stringResource(R.string.buttons_contact_title))
        Hint(stringResource(R.string.buttons_contact_hint))
        Spacer(Modifier.height(12.dp))
        val contact = ui.contact
        SectionCard {
            CONTACT_LABELS.forEach { (key, texts) ->
                val (title, fixedHint) = texts
                val hint = when (key) {
                    "video" -> stringResource(R.string.buttons_contact_video_with, messengerLabel(ui.videoApp, byPkg))
                    "chat" -> stringResource(R.string.buttons_contact_chat_with, messengerLabel(ui.chatApp, byPkg))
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
            SectionTitle(stringResource(R.string.buttons_video_app_title))
            MessengerChoice(
                options = messengerOptions(video = true, ui.videoApp, byPkg), selected = ui.videoApp, apps = apps, byPkg = byPkg,
                labels = mapOf("meet" to stringResource(R.string.buttons_meet_label)),
                onSelect = { v -> edit { it.copy(videoApp = v) } },
                onOther = { picking = "video" },
            )
        }
        if ("chat" in contact) {
            SectionTitle(stringResource(R.string.buttons_chat_app_title))
            MessengerChoice(
                options = messengerOptions(video = false, ui.chatApp, byPkg), selected = ui.chatApp, apps = apps, byPkg = byPkg,
                onSelect = { v -> edit { it.copy(chatApp = v) } },
                onOther = { picking = "chat" },
            )
        }
        Spacer(Modifier.height(8.dp))
        Hint(stringResource(R.string.buttons_whatsapp_hint))
    }

    if (adding) AddButtonDialog(
        taken = ui.home.toSet(), apps = apps,
        onDismiss = { adding = false },
        onAdd = { key -> adding = false; edit { it.copy(homeButtons = (ui.home + key).distinct()) } },
    )
    picking?.let { what ->
        AppPickerDialog(
            title = stringResource(if (what == "video") R.string.buttons_other_video_app else R.string.buttons_other_chat_app), apps = apps,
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
            Text(stringResource(R.string.buttons_preview), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (showSos) Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.buttons_preview_sos), Modifier.padding(10.dp), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onError)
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
                FilterChip(selected = other, onClick = onOther, label = { Text(if (other) buttonLabel(selected, byPkg) else stringResource(R.string.buttons_other_app)) })
            }
        }
        // Si su móvil ya mandó sus apps, se avisa cuando no tiene la elegida
        if (apps.isNotEmpty()) {
            val pkgs = MESSENGER_PACKAGES[selected] ?: listOf(selected.removePrefix("app:"))
            if (pkgs.none { it in byPkg }) {
                Text(
                    stringResource(R.string.buttons_not_installed),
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
        AppPickerDialog(stringResource(R.string.buttons_app_from_phone), apps.filter { "app:${it.pkg}" !in taken }, onDismiss = onDismiss) { onAdd("app:$it") }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.buttons_add)) },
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
                    Text(stringResource(R.string.buttons_app_from_phone_more), fontWeight = FontWeight.SemiBold)
                    Hint(stringResource(R.string.buttons_app_from_phone_hint))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Las apps de su móvil (las de mensajería primero), con buscador. */
@Composable
private fun AppPickerDialog(title: String, apps: List<AppEntry>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val sorted = remember(apps) {
        apps.sortedWith(compareBy<AppEntry> { POPULAR.indexOf(it.pkg).let { i -> if (i < 0) Int.MAX_VALUE else i } }.thenBy { it.label.lowercase(Locale.ROOT) })
    }
    val shown = sorted.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (apps.isEmpty()) {
                    Hint(stringResource(R.string.buttons_no_app_list))
                    return@Column
                }
                OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.buttons_search)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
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
    SectionTitle(stringResource(R.string.buttons_sos_title))
    Hint(stringResource(R.string.buttons_sos_hint))
    outdated(vm, "1.0.8")?.let {
        Spacer(Modifier.height(6.dp))
        Hint(stringResource(R.string.buttons_sos_outdated, it))
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        Row(
            Modifier.fillMaxWidth().toggleable(sos.show, role = Role.Switch) { v -> edit { it.copy(show = v) } }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(R.string.buttons_sos_show), style = MaterialTheme.typography.bodyLarge)
                Hint(stringResource(R.string.buttons_sos_show_hint))
            }
            Switch(checked = sos.show, onCheckedChange = null)
        }
        if (sos.show) {
            HorizontalDivider()
            Text(stringResource(R.string.buttons_sos_when_pressed), style = MaterialTheme.typography.bodyLarge)
            val contact = draft.sosContact?.name
            listOf(
                Triple("emergency", stringResource(R.string.buttons_sos_emergency), stringResource(R.string.buttons_sos_emergency_hint)),
                Triple("contact", if (contact != null) stringResource(R.string.buttons_sos_call_name, contact) else stringResource(R.string.buttons_sos_call_contact),
                    stringResource(R.string.buttons_sos_contact_hint)),
                Triple("none", stringResource(R.string.buttons_sos_none), stringResource(R.string.buttons_sos_none_hint)),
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
                // Vacío = el de su país (Ajustes → Móvil → País)
                val country = Countries.of(vm.draft?.country)
                OutlinedTextField(
                    value = sos.number,
                    onValueChange = { v -> edit { it.copy(number = v.filter(Char::isDigit).take(15)) } },
                    label = { Text(stringResource(R.string.buttons_sos_number)) },
                    placeholder = { Text(country?.sos ?: "112") },
                    supportingText = {
                        Text(
                            if (country != null) stringResource(R.string.buttons_sos_number_hint_country, country.name(), country.sos)
                            else stringResource(R.string.buttons_sos_number_hint_none),
                        )
                    },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
