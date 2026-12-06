package com.estudiofenix.cerca.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.ui.CercaIcons
import com.estudiofenix.cerca.ui.FitText
import com.estudiofenix.cerca.ui.Palette
import com.estudiofenix.cerca.ui.Tap
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Letras, números y signos, o el teclado de números grande (campos de teléfono y de números). */
enum class Page { LETTERS, SYMBOLS, NUMBERS }

/** Mayúsculas: no, solo la siguiente letra, o todas (pulsando dos veces). */
internal enum class Shift { OFF, ONCE, LOCKED }

/** El dictado: apagado, escuchando (con lo entendido hasta ahora) o con un aviso. */
internal sealed interface Listen {
    data object Off : Listen
    data class On(val partial: String) : Listen
    data class Failed(val message: String) : Listen
}

/** Lo que enseña el teclado; lo cambia [SeniorKeyboard] según el campo y lo pulsado. */
internal class KeyboardState {
    var page by mutableStateOf(Page.LETTERS)
    var shift by mutableStateOf(Shift.OFF)
    /** Se ha pulsado «´»: la próxima vocal va con tilde. */
    var accent by mutableStateOf(false)
    /** La tecla junto al espacio: «,» y en los campos de correo «@» (en los de direcciones web, «/»). */
    var extra by mutableStateOf(",")
    /** Lo que pone la tecla verde («Enviar», «Buscar»…); null: salto de línea. */
    var action by mutableStateOf<String?>(null)
    /** Contraseña: no se enseña en grande lo pulsado. */
    var secret by mutableStateOf(false)
    /** Lo último pulsado, en grande arriba durante un momento: se ve qué ha tocado. */
    var flash by mutableStateOf<String?>(null)
    var micAvailable by mutableStateOf(false)
    var listen by mutableStateOf<Listen>(Listen.Off)
}

/** Lo que hacen las teclas (en [SeniorKeyboard]). */
internal interface KeyboardInput {
    fun type(key: String)
    fun delete()
    fun space()
    fun enter()
    fun toggleShift()
    fun toggleAccent()
    fun showPage(page: Page)
    fun mic()
    /** La lista de teclados de Android (dejando el dedo en el espacio): para la familia. */
    fun picker()
}

private val KEY_HEIGHT = 60.dp
private val GAP = 5.dp
private val SHAPE = RoundedCornerShape(10.dp)

private val ROW1 = "QWERTYUIOP".map { it.toString() }
private val ROW2 = "ASDFGHJKLÑ".map { it.toString() }
private val ROW3 = "ZXCVBNM".map { it.toString() }
private val SYM1 = "1234567890".map { it.toString() }
private val SYM2 = listOf("@", "#", "€", "%", "&", "-", "+", "(", ")", "/")
private val SYM3 = listOf("¿", "?", "¡", "!", "\"", ":", ";", "ü")

/** Las vocales con tilde (en mayúscula, como se ven en las teclas). */
internal val ACCENTED = mapOf("A" to "Á", "E" to "É", "I" to "Í", "O" to "Ó", "U" to "Ú")

private class KeyColors(
    val bg: Color, val key: Color, val text: Color, val special: Color, val action: Color, val actionText: Color,
    val active: Color, val activeText: Color, val pressed: Color, val border: Color?,
)

private fun colors(highContrast: Boolean) = if (highContrast) KeyColors(
    bg = Color.Black, key = Color(0xFF262626), text = Color.White, special = Color(0xFF3D3D3D),
    action = Color(0xFFFFEB3B), actionText = Color.Black, active = Color(0xFFFFEB3B), activeText = Color.Black,
    pressed = Color(0xFF5A5A5A), border = Color.White,
) else KeyColors(
    bg = Color(0xFFD9DCDF), key = Color.White, text = Palette.ink, special = Color(0xFFB4BBC1),
    action = Palette.green, actionText = Color.White, active = Palette.brand, activeText = Color.White,
    pressed = Color(0xFFC2C9CF), border = null,
)

private enum class Kind { NORMAL, SPECIAL, ACTION, ACTIVE }

@Composable
internal fun KeyboardUi(state: KeyboardState, input: KeyboardInput, highContrast: Boolean) {
    val c = colors(highContrast)
    val density = LocalDensity.current
    // La letra de las teclas no crece con la del sistema: ya es grande y, si creciera, no cabría
    CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
        Column(
            Modifier.fillMaxWidth().background(c.bg).windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 3.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            TopStrip(state, input, c)
            when (state.page) {
                Page.LETTERS -> Letters(state, input, c)
                Page.SYMBOLS -> Symbols(state, input, c)
                Page.NUMBERS -> Numbers(state, input, c)
            }
        }
    }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(KEY_HEIGHT), horizontalArrangement = Arrangement.spacedBy(GAP), content = content)

@Composable
private fun Letters(state: KeyboardState, input: KeyboardInput, c: KeyColors) {
    // Con «´» pulsada, las vocales ya se ven con su tilde
    @Composable
    fun RowScope.letter(k: String) = TextKey(if (state.accent) ACCENTED[k] ?: k else k, c, onTap = { input.type(k) })

    KeyRow { ROW1.forEach { letter(it) } }
    KeyRow { ROW2.forEach { letter(it) } }
    KeyRow {
        Key(
            1.5f, if (state.shift == Shift.OFF) Kind.SPECIAL else Kind.ACTIVE, c,
            description = stringResource(R.string.keyboard_shift), onTap = input::toggleShift,
        ) { fg -> Text(if (state.shift == Shift.LOCKED) "⇪" else "⇧", color = fg, fontSize = 30.sp, fontWeight = FontWeight.Bold) }
        ROW3.forEach { letter(it) }
        DeleteKey(1.5f, input, c)
    }
    KeyRow {
        WordKey("123", 1.5f, Kind.SPECIAL, c) { input.showPage(Page.SYMBOLS) }
        Key(1f, if (state.accent) Kind.ACTIVE else Kind.SPECIAL, c, description = stringResource(R.string.keyboard_accent), onTap = input::toggleAccent) { fg ->
            Text("´", color = fg, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        }
        TextKey(state.extra, c, onTap = { input.type(state.extra) })
        SpaceKey(3.5f, input, c)
        TextKey(".", c, onTap = { input.type(".") })
        ActionKey(2f, state, input, c)
    }
}

@Composable
private fun Symbols(state: KeyboardState, input: KeyboardInput, c: KeyColors) {
    KeyRow { SYM1.forEach { TextKey(it, c, onTap = { input.type(it) }) } }
    KeyRow { SYM2.forEach { TextKey(it, c, onTap = { input.type(it) }) } }
    KeyRow {
        SYM3.forEach { TextKey(it, c, onTap = { input.type(it) }) }
        DeleteKey(2f, input, c)
    }
    KeyRow {
        WordKey("ABC", 1.5f, Kind.SPECIAL, c) { input.showPage(Page.LETTERS) }
        TextKey("*", c, onTap = { input.type("*") })
        TextKey(",", c, onTap = { input.type(",") })
        SpaceKey(3.5f, input, c)
        TextKey(".", c, onTap = { input.type(".") })
        ActionKey(2f, state, input, c)
    }
}

/** Como el teclado de llamar: cifras enormes, para teléfonos, códigos y números. */
@Composable
private fun Numbers(state: KeyboardState, input: KeyboardInput, c: KeyColors) {
    @Composable
    fun RowScope.digit(d: String) = TextKey(d, c, size = 34.sp, onTap = { input.type(d) })

    KeyRow { digit("1"); digit("2"); digit("3"); DeleteKey(1f, input, c) }
    KeyRow { digit("4"); digit("5"); digit("6"); SpaceKey(1f, input, c) }
    KeyRow { digit("7"); digit("8"); digit("9"); ActionKey(1f, state, input, c) }
    KeyRow {
        digit("+"); digit("0"); digit(".")
        WordKey("ABC", 1f, Kind.SPECIAL, c) { input.showPage(Page.LETTERS) }
    }
}

@Composable
private fun RowScope.TextKey(label: String, c: KeyColors, size: TextUnit = 28.sp, onTap: () -> Unit) =
    Key(1f, Kind.NORMAL, c, onTap = onTap) { fg -> Text(label, color = fg, fontSize = size, fontWeight = FontWeight.Medium, maxLines = 1) }

@Composable
private fun RowScope.WordKey(label: String, weight: Float, kind: Kind, c: KeyColors, onTap: () -> Unit) =
    Key(weight, kind, c, onTap = onTap) { fg -> FitText(label, 22.sp, Modifier.padding(horizontal = 4.dp), color = fg, fontWeight = FontWeight.Bold, maxLines = 1) }

@Composable
private fun RowScope.DeleteKey(weight: Float, input: KeyboardInput, c: KeyColors) =
    Key(weight, Kind.SPECIAL, c, description = stringResource(R.string.keyboard_delete), repeat = true, onTap = input::delete) { fg ->
        Icon(CercaIcons.Backspace, contentDescription = null, tint = fg, modifier = Modifier.size(32.dp))
    }

@Composable
private fun RowScope.SpaceKey(weight: Float, input: KeyboardInput, c: KeyColors) {
    val label = stringResource(R.string.keyboard_space)
    Key(weight, Kind.NORMAL, c, description = label, onLongPress = input::picker, onTap = input::space) { fg ->
        if (weight >= 2f) Text(label, color = fg.copy(alpha = 0.7f), fontSize = 18.sp, maxLines = 1)
        else Text("␣", color = fg, fontSize = 30.sp)
    }
}

@Composable
private fun RowScope.ActionKey(weight: Float, state: KeyboardState, input: KeyboardInput, c: KeyColors) {
    val label = state.action
    Key(weight, Kind.ACTION, c, description = label ?: stringResource(R.string.keyboard_new_line), onTap = input::enter) { fg ->
        if (label == null) Text("↵", color = fg, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        else FitText(label, 22.sp, Modifier.padding(horizontal = 4.dp), color = fg, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * Una tecla. Se nota al pulsarla (vibración, clic y cambia de color) y escribe al levantar el dedo; si se desliza
 * fuera, no escribe. Con [repeat] (borrar) actúa al tocar y, si se deja el dedo, sigue.
 */
@Composable
private fun RowScope.Key(
    weight: Float,
    kind: Kind,
    c: KeyColors,
    description: String? = null,
    repeat: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onTap: () -> Unit,
    content: @Composable (Color) -> Unit,
) {
    val ctx = LocalContext.current
    var pressed by remember { mutableStateOf(false) }
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLongPress)
    val (bg, fg) = when (kind) {
        Kind.NORMAL -> c.key to c.text
        Kind.SPECIAL -> c.special to c.text
        Kind.ACTION -> c.action to c.actionText
        Kind.ACTIVE -> c.active to c.activeText
    }
    Box(
        Modifier.weight(weight).fillMaxHeight().clip(SHAPE)
            .background(if (pressed) c.pressed else bg)
            .then(if (c.border != null) Modifier.border(1.dp, c.border, SHAPE) else Modifier)
            .semantics {
                role = Role.Button
                if (description != null) contentDescription = description
            }
            .pointerInput(repeat, onLongPress != null) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        Tap.feedback(ctx.applicationContext)
                        if (repeat) {
                            tap()
                            coroutineScope {
                                val again = launch {
                                    delay(500)
                                    while (isActive) {
                                        tap()
                                        delay(90)
                                    }
                                }
                                tryAwaitRelease()
                                again.cancel()
                            }
                        } else tryAwaitRelease()
                        pressed = false
                    },
                    onTap = if (repeat) null else ({ tap() }),
                    onLongPress = if (onLongPress == null) null else ({ long?.invoke() }),
                )
            },
        contentAlignment = Alignment.Center,
    ) { content(if (pressed && kind != Kind.NORMAL && kind != Kind.SPECIAL) c.text else fg) }
}

/** Arriba: el micrófono para dictar y, al lado, lo dictado, el aviso de la tilde o la letra recién pulsada en grande. */
@Composable
private fun TopStrip(state: KeyboardState, input: KeyboardInput, c: KeyColors) {
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.micAvailable) {
            val listening = state.listen is Listen.On
            Row(Modifier.width(140.dp).fillMaxHeight()) {
                Key(
                    1f, if (listening) Kind.ACTIVE else Kind.SPECIAL,
                    if (listening) c.withActive(Palette.red) else c, onTap = input::mic,
                ) { fg ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (listening) STOP else CercaIcons.Mic, contentDescription = null, tint = fg, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (listening) R.string.keyboard_stop else R.string.keyboard_speak), color = fg, fontSize = 20.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
            val text = c.text
            when (val l = state.listen) {
                is Listen.On -> Text(
                    l.partial.takeLast(80).ifEmpty { stringResource(R.string.keyboard_listening) },
                    color = text, fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                is Listen.Failed -> Text(l.message, color = if (c.border != null) Color(0xFFFFEB3B) else Palette.red, fontSize = 18.sp, maxLines = 2)
                Listen.Off -> when {
                    state.accent -> Text(stringResource(R.string.keyboard_accent_hint), color = text, fontSize = 20.sp, maxLines = 1)
                    state.flash != null -> Text(state.flash!!, color = text, fontSize = 40.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.fillMaxWidth().padding(end = if (state.micAvailable) 150.dp else 0.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

private fun KeyColors.withActive(color: Color) =
    KeyColors(bg, key, text, special, action, actionText, color, Color.White, pressed, border)

/** Cuadrado de «Parar» mientras escucha. */
private val STOP: ImageVector = CercaIcons.Stop
