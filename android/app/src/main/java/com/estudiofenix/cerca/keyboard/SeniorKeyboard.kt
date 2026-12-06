package com.estudiofenix.cerca.keyboard

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.data.Store

/**
 * «Teclado grande»: el teclado de Grandpa para todo el móvil (WhatsApp, mensajes, el buscador…). Teclas grandes, sin
 * autocorrector, sin sugerencias y sin deslizar: lo que se pulsa es lo que sale. Tildes con «´» antes de la vocal,
 * como en las máquinas de escribir; y en los campos de teléfono y de números, un teclado de números enorme.
 * Sin micrófono: así no pide ese permiso.
 *
 * No guarda ni manda a ningún sitio nada de lo que se escribe: solo se lo pasa a la app donde se está escribiendo.
 * Se activa desde el menú de la familia ([KeyboardSetup]).
 */
class SeniorKeyboard : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner, KeyboardInput {

    private companion object {
        const val FLASH_MS = 700L
    }

    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    private val state = KeyboardState()
    private val handler = Handler(Looper.getMainLooper())
    private val clearFlash = Runnable { state.flash = null }

    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        // Compose necesita una vida «en marcha» para pintar; el teclado la tiene mientras exista
        registry.currentState = Lifecycle.State.RESUMED
    }

    override fun onCreateInputView(): View {
        window.window?.decorView?.let {
            it.setViewTreeLifecycleOwner(this)
            it.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@SeniorKeyboard)
            setViewTreeSavedStateRegistryOwner(this@SeniorKeyboard)
            setContent {
                // Con «alto contraste» en Grandpa, el teclado también
                val cfg by Store.config.collectAsState()
                KeyboardUi(state, this@SeniorKeyboard, cfg.ui.highContrast)
            }
        }
    }

    // Tumbado, nunca la caja de texto a pantalla completa de Android: el campo se sigue viendo donde está
    override fun onEvaluateFullscreenMode() = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        state.page = when (cls) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> Page.NUMBERS
            else -> Page.LETTERS
        }
        state.secret = (cls == InputType.TYPE_CLASS_TEXT && variation in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        state.extra = if (cls != InputType.TYPE_CLASS_TEXT) "," else when (variation) {
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> "@"
            InputType.TYPE_TEXT_VARIATION_URI -> "/"
            else -> ","
        }
        state.action = actionLabel(info)
        state.accent = false
        state.flash = null
        if (!restarting) state.shift = Shift.OFF
        updateShift()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        updateShift()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        registry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    /** Mayúscula sola al empezar una frase, si el campo la quiere (los nombres, los mensajes…). */
    private fun updateShift() {
        if (state.shift == Shift.LOCKED || state.page != Page.LETTERS) return
        val info = currentInputEditorInfo ?: return
        val caps = info.inputType != InputType.TYPE_NULL &&
            (currentInputConnection?.getCursorCapsMode(info.inputType) ?: 0) != 0
        state.shift = if (caps) Shift.ONCE else Shift.OFF
    }

    private fun actionLabel(info: EditorInfo): String? {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> getString(R.string.keyboard_action_go)
            EditorInfo.IME_ACTION_SEARCH -> getString(R.string.keyboard_action_search)
            EditorInfo.IME_ACTION_SEND -> getString(R.string.keyboard_action_send)
            EditorInfo.IME_ACTION_NEXT -> getString(R.string.keyboard_action_next)
            EditorInfo.IME_ACTION_DONE -> getString(R.string.keyboard_action_done)
            EditorInfo.IME_ACTION_PREVIOUS -> getString(R.string.keyboard_action_previous)
            else -> null
        }
    }

    private fun flash(text: String) {
        if (state.secret) return
        state.flash = text
        handler.removeCallbacks(clearFlash)
        handler.postDelayed(clearFlash, FLASH_MS)
    }

    // ---------------------------------------------------------------- teclas

    override fun type(key: String) {
        val ic = currentInputConnection ?: return
        var text = key
        if (state.accent) {
            state.accent = false
            text = ACCENTED[key] ?: key
        }
        // Las letras se ven siempre en mayúscula; salen en minúscula salvo con «⇧»
        if (state.page == Page.LETTERS && text.length == 1 && text[0].isLetter()) {
            text = if (state.shift == Shift.OFF) text.lowercase() else text.uppercase()
            if (state.shift == Shift.ONCE) state.shift = Shift.OFF
        }
        ic.commitText(text, 1)
        flash(text)
    }

    override fun delete() {
        if (state.accent) {
            state.accent = false
            return
        }
        // Como la tecla de borrar de un teclado de verdad: si hay algo seleccionado, borra lo seleccionado
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    override fun space() {
        state.accent = false
        currentInputConnection?.commitText(" ", 1)
    }

    override fun enter() {
        val info = currentInputEditorInfo
        val ic = currentInputConnection ?: return
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noAction = info == null || info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 ||
            action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED
        if (noAction) sendKeyChar('\n') else ic.performEditorAction(action)
    }

    override fun toggleShift() {
        state.shift = when (state.shift) {
            Shift.OFF -> Shift.ONCE
            Shift.ONCE -> Shift.LOCKED
            Shift.LOCKED -> Shift.OFF
        }
    }

    override fun toggleAccent() {
        state.accent = !state.accent
    }

    override fun showPage(page: Page) {
        state.accent = false
        state.page = page
        if (page == Page.LETTERS) updateShift()
    }

    override fun picker() {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }
}
