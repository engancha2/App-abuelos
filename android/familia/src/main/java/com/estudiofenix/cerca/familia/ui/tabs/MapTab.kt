package com.estudiofenix.cerca.familia.ui.tabs

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.estudiofenix.cerca.data.LocationConfig
import com.estudiofenix.cerca.familia.data.DeviceStatus
import com.estudiofenix.cerca.familia.data.FamilyApi
import com.estudiofenix.cerca.familia.data.LocationPoint
import com.estudiofenix.cerca.familia.data.Trip
import com.estudiofenix.cerca.familia.data.friendlyError
import com.estudiofenix.cerca.familia.ui.EmptyState
import com.estudiofenix.cerca.familia.ui.FamiliaColors
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.PremiumLock
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.str
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import com.estudiofenix.cerca.familia.ui.StatusDot
import com.estudiofenix.cerca.familia.ui.ago
import com.estudiofenix.cerca.familia.ui.clockFmt
import com.estudiofenix.cerca.familia.ui.dateFmt
import com.estudiofenix.cerca.familia.ui.timeFmt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

private const val POLL_MS = 10_000L
private const val TRIPS_POLL_MS = 60_000L // los trayectos, cada minuto (o a cada vuelta si se ve uno en camino)
private const val TRIPS_PAGE = 15
private val TRIP_COLOR = Color(0xFFDC2626) // rojo, como su línea en el mapa
private const val FAST_POLL_MS = 3_000L   // durante el minuto siguiente a "¿Dónde está ahora?"
private const val FAST_WINDOW_MS = 60_000L

/** "Modo actual: …", con las mismas etiquetas que el panel. */
internal fun modeLabel(loc: LocationConfig): String = when (loc.mode) {
    "continuous" -> str(R.string.location_mode_continuous, loc.continuousSeconds)
    "interval" -> str(R.string.location_mode_interval, loc.intervalMinutes)
    "zone" -> str(R.string.location_mode_zone)
    else -> str(R.string.location_mode_off)
}

/** Lo que impide que su móvil mande la ubicación, según su último latido; null si está bien (o aún no se sabe). */
private fun locationProblem(status: DeviceStatus?): String? = when {
    status == null -> null
    !status.locationEnabled -> str(R.string.map_problem_location_off)
    status.locationPermission == "none" -> str(R.string.map_problem_no_permission)
    status.locationPermission == "foreground" -> str(R.string.map_problem_foreground)
    else -> null
}

/**
 * Pestaña «Mapa»: dónde está, sus trayectos y las zonas seguras, como `tabMap` del panel. En el mapa solo se ve
 * (en rojo) el trayecto que se toque en la lista.
 * Mientras se ve, se actualiza sola cada 10 s (cada 3 s durante el minuto siguiente a pedir la ubicación).
 */
@Composable
fun MapTab(vm: SeniorViewModel, onPair: () -> Unit) {
    val detail = vm.detail ?: return
    if (!detail.paired) {
        EmptyState(
            stringResource(R.string.map_not_paired_title),
            stringResource(R.string.map_not_paired_body),
            stringResource(R.string.menu_pair),
            onPair,
        )
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val last = detail.lastLocation
    val zones = vm.draft?.location?.zones.orEmpty()

    var trips by remember { mutableStateOf<List<Trip>?>(null) }            // null = aún cargando
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }        // la salida del trayecto que se ve
    var shownTrips by rememberSaveable { mutableIntStateOf(TRIPS_PAGE) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) } // para que "hace X min" no se quede viejo
    var failing by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var fastUntil by remember { mutableLongStateOf(0L) }
    // Al pedir "¿Dónde está ahora?": la hora de la posición que había entonces, para saber cuándo llega la nueva
    var askedAfter by remember { mutableStateOf<Long?>(null) }
    // La posición en la que ya se ha centrado el mapa (null = aún ninguna)
    var shownFix by remember { mutableStateOf(last?.ts) }

    // Se abre ya en su posición; si aún no hay, en su primera zona; si tampoco, España entera
    val firstZone = zones.firstOrNull()
    val mapState = rememberOsmMapState(
        lat = last?.lat ?: firstZone?.lat ?: OsmMapDefaults.LAT,
        lng = last?.lng ?: firstZone?.lng ?: OsmMapDefaults.LNG,
        zoom = if (last != null) 16.0 else if (firstZone != null) 15.0 else OsmMapDefaults.ZOOM,
    )

    // Actualización periódica, solo mientras la pestaña se ve y la app está en primer plano
    LaunchedEffect(lifecycle, fastUntil, vm.premium) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var tripsAt = 0L
            while (true) {
                try {
                    if (!vm.saving) vm.reload()
                    val pickedOngoing = trips?.firstOrNull { it.start == picked }?.ongoing == true
                    if (vm.premium && (System.currentTimeMillis() - tripsAt >= TRIPS_POLL_MS || pickedOngoing)) {
                        trips = FamilyApi.trips(vm.seniorId, vm.detail?.config?.location?.retentionDays ?: 30)
                        tripsAt = System.currentTimeMillis()
                    }
                    failing = false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Un solo aviso aunque siga fallando cada 10 s
                    if (!failing) vm.toast(friendlyError(e))
                    failing = true
                }
                now = System.currentTimeMillis()
                delay(if (now < fastUntil) FAST_POLL_MS else POLL_MS)
            }
        }
    }

    // Cuando llega una posición nueva: la primera vez se centra; si la ha pedido, se va a ella;
    // y si el usuario no ha tocado el mapa, lo sigue. Si lo ha movido, se queda donde lo ha dejado.
    LaunchedEffect(last) {
        val p = last ?: return@LaunchedEffect
        if (p.ts == shownFix) return@LaunchedEffect
        val first = shownFix == null
        val asked = askedAfter?.let { p.ts > it } == true
        shownFix = p.ts
        when {
            first -> mapState.moveTo(p.lat, p.lng, zoom = 16.0)
            asked -> {
                mapState.touched = false
                mapState.moveTo(p.lat, p.lng, zoom = 16.0, animate = true)
            }
            !mapState.touched -> mapState.moveTo(p.lat, p.lng, animate = true)
        }
        if (asked) askedAfter = null
    }

    val locate: () -> Unit = {
        locating = true
        vm.launch {
            try {
                val r = FamilyApi.locate(vm.seniorId)
                vm.toast(
                    if (r.live || r.pushed) str(R.string.map_locating)
                    else str(R.string.map_locate_offline)
                )
                askedAfter = vm.detail?.lastLocation?.ts ?: 0L
                now = System.currentTimeMillis()
                fastUntil = now + FAST_WINDOW_MS
            } finally {
                locating = false
            }
        }
    }

    val seen = remember(now, detail.online, detail.lastSeen) {
        if (detail.online) str(R.string.common_connected) else str(R.string.common_last_seen, ago(detail.lastSeen))
    }
    val fixText = remember(now, last) {
        last?.let { p ->
            str(R.string.map_last_fix, ago(p.ts)) + (p.accuracy?.takeIf { it > 0 }?.let { " · ±${it.roundToInt()} m" } ?: "")
        } ?: str(R.string.map_no_fix)
    }
    val waiting = askedAfter != null && now < fastUntil
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var mapY by remember { mutableIntStateOf(0) }

    // Tocar un trayecto lo enseña en el mapa (y sube hasta él); tocarlo otra vez lo quita
    val pick: (Trip) -> Unit = { t ->
        if (picked == t.start) {
            picked = null
        } else {
            picked = t.start
            mapState.touched = true // que no se vaya a seguir su posición mientras se mira el trayecto
            mapState.fitTo(t.path.toGeoPoints())
            scope.launch { scroll.animateScrollTo(mapY) }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- Estado y "¿Dónde está ahora?"
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusDot(detail.online)
                Text(seen, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                detail.status?.battery?.let { BatteryPill(it, detail.status.charging) }
            }
            Hint(fixText)
            if (waiting) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Hint(stringResource(R.string.map_waiting))
                }
            }
            // Por qué no llega su ubicación, si es por su móvil (lo dice en cada latido)
            locationProblem(detail.status)?.let { problem ->
                Text(problem, color = FamiliaColors.warning, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
            Button(onClick = locate, enabled = !locating, modifier = Modifier.fillMaxWidth()) {
                if (locating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.common_where_now))
            }
            // Ir hasta donde está: la ruta en Google Maps (o la app de mapas que haya) desde donde estés tú
            if (last != null) OutlinedButton(
                onClick = { if (!openDirections(context, last, detail.name)) vm.toast(str(R.string.map_no_maps_app)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("🧭  " + stringResource(R.string.map_take_me_there)) }
        }

        // ---- El mapa
        val pickedTrip = trips?.firstOrNull { it.start == picked }
        val trackPoints = remember(pickedTrip) { pickedTrip?.path.orEmpty().toGeoPoints() }
        val pin = last?.let { MapPin(it.lat, it.lng, it.accuracy, title = detail.name, snippet = timeFmt(it.ts)) }
        Box(
            Modifier.fillMaxWidth().height(380.dp).clip(RoundedCornerShape(12.dp))
                .onGloballyPositioned { mapY = it.positionInParent().y.roundToInt() },
        ) {
            OsmMap(
                mapState, Modifier.fillMaxSize(), zones = zones,
                track = trackPoints, trackArrived = pickedTrip?.ongoing != true, pin = pin,
            )
            if (last != null) {
                FilledTonalButton(
                    onClick = {
                        mapState.touched = false // vuelve a seguirla
                        mapState.moveTo(last.lat, last.lng, zoom = 16.0, animate = true)
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                ) { Text("◎ " + stringResource(R.string.map_center)) }
            }
        }

        // ---- Trayectos (de pago: sin plan, solo la última posición)
        if (!vm.premium) {
            PremiumLock(vm, stringResource(R.string.map_trips), stringResource(R.string.map_trips_lock))
        } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.map_trips), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            val list = trips
            when {
                list == null -> Hint(stringResource(R.string.map_trips_loading))
                list.isEmpty() -> {
                    val days = detail.config.location.retentionDays
                    Hint(pluralStringResource(R.plurals.map_trips_empty, days, days))
                }
                else -> {
                    Hint(stringResource(R.string.map_trips_hint))
                    var day: String? = null
                    list.take(shownTrips).forEach { t ->
                        val d = tripDay(t.start)
                        if (d != day) {
                            Text(
                                d, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
                            )
                            day = d
                        }
                        TripRow(t, selected = t.start == picked, now = now, onClick = { pick(t) })
                    }
                    if (list.size > shownTrips) {
                        TextButton(onClick = { shownTrips += TRIPS_PAGE }) {
                            Text(stringResource(R.string.map_trips_more, list.size - shownTrips))
                        }
                    }
                }
            }
        }

        // ---- Modo de ubicación
        val saved = modeLabel(detail.config.location)
        val pending = vm.draft?.location?.let(::modeLabel)
        val current = stringResource(R.string.map_mode_current, saved)
        val unsaved = pending?.let { stringResource(R.string.map_mode_unsaved, it) }
        Text(
            buildAnnotatedString {
                append(boldPart(current, saved))
                if (pending != null && pending != saved) append(" $unsaved")
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "🔋 80 % ⚡", en rojo si queda poca y no está cargando. */
@Composable
private fun BatteryPill(battery: Int, charging: Boolean) {
    val low = battery <= 20 && !charging
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(
            "🔋 " + stringResource(R.string.common_percent, battery) + if (charging) " ⚡" else "",
            style = MaterialTheme.typography.labelLarge,
            color = if (low) FamiliaColors.danger else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

/**
 * "Llévame hasta allí": la ruta hasta su última posición en Google Maps (eliges a pie, en coche…). Sin Google
 * Maps, otra app de mapas en ese punto; si no hay ninguna, Google Maps en el navegador. false si no se ha podido.
 */
private fun openDirections(context: Context, p: LocationPoint, name: String): Boolean {
    val ll = String.format(Locale.US, "%.6f,%.6f", p.lat, p.lng)
    val label = Uri.encode(name.filterNot { it == '(' || it == ')' })
    val route = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$ll")
    return listOf(
        Intent(Intent.ACTION_VIEW, route).setPackage("com.google.android.apps.maps"),
        Intent(Intent.ACTION_VIEW, Uri.parse("geo:$ll?q=$ll($label)")),
        Intent(Intent.ACTION_VIEW, route),
    ).any { intent -> runCatching { context.startActivity(intent) }.isSuccess }
}

private fun List<List<Double>>.toGeoPoints(): List<GeoPoint> = mapNotNull { p -> if (p.size >= 2) GeoPoint(p[0], p[1]) else null }

/** Un trayecto de la lista: horas, de dónde a dónde (si sale o llega a una zona), cuánto tardó y cuánto anduvo. */
@Composable
private fun TripRow(t: Trip, selected: Boolean, now: Long, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) TRIP_COLOR.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) TRIP_COLOR else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (t.ongoing) stringResource(R.string.map_trip_since, clock(t.start)) else "${clock(t.start)} – ${clock(t.end)}",
                    fontWeight = FontWeight.Bold,
                )
                tripPlaces(t)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "${tripDuration((if (t.ongoing) now else t.end) - t.start)} · ${tripKm(t.distance)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** La hora, con el reloj de 12 o 24 horas del móvil. */
private fun clock(ts: Long): String = clockFmt(ts)

/** "Hoy", "Ayer" o "Jueves, 3 de diciembre" (en el idioma del móvil). */
private fun tripDay(ts: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = ts }
    val ref = Calendar.getInstance()
    fun same() = day.get(Calendar.YEAR) == ref.get(Calendar.YEAR) && day.get(Calendar.DAY_OF_YEAR) == ref.get(Calendar.DAY_OF_YEAR)
    if (same()) return str(R.string.map_today)
    ref.add(Calendar.DAY_OF_YEAR, -1)
    if (same()) return str(R.string.map_yesterday)
    return dateFmt(ts, "EEEEdMMMM").replaceFirstChar { it.titlecase(Locale.getDefault()) }
}

private fun tripKm(meters: Int): String =
    if (meters < 1000) "${(meters / 10.0).roundToInt() * 10} m" else String.format(Locale.getDefault(), "%.1f km", meters / 1000.0)

private fun tripDuration(ms: Long): String {
    val min = (ms / 60_000.0).roundToInt().coerceAtLeast(1)
    return when {
        min < 60 -> str(R.string.map_duration_min, min)
        min % 60 > 0 -> str(R.string.map_duration_h_min, min / 60, min % 60)
        else -> str(R.string.map_duration_h, min / 60)
    }
}

/** "Sale de Casa", "Llega a Casa", "Casa → Parque"…; null si no sale ni llega a ninguna zona. */
private fun tripPlaces(t: Trip): String? = when {
    t.ongoing -> t.from?.let { str(R.string.map_trip_on_way_from, it) } ?: str(R.string.map_trip_on_way)
    t.from != null && t.to != null -> "${t.from} → ${t.to}"
    t.from != null -> str(R.string.map_trip_leaves, t.from)
    t.to != null -> str(R.string.map_trip_arrives, t.to)
    else -> null
}

/** [text] con [bold] en negrita (p. ej. el modo dentro de «Modo actual: …»), esté donde esté en la frase. */
private fun boldPart(text: String, bold: String): AnnotatedString = buildAnnotatedString {
    val i = text.indexOf(bold)
    if (i < 0) {
        append(text)
        return@buildAnnotatedString
    }
    append(text.substring(0, i))
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
    append(text.substring(i + bold.length))
}
