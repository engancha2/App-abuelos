package com.estudiofenix.cerca.home

import com.estudiofenix.cerca.BuildConfig
import com.estudiofenix.cerca.update.SelfUpdate
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import com.estudiofenix.cerca.device.DeviceGuard
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.estudiofenix.cerca.calls.CallManager
import com.estudiofenix.cerca.calls.DialerActivity
import com.estudiofenix.cerca.calls.InCallActivity
import com.estudiofenix.cerca.data.PhoneBook
import com.estudiofenix.cerca.data.Store
import com.estudiofenix.cerca.data.Sync
import com.estudiofenix.cerca.data.Uninstaller
import com.estudiofenix.cerca.location.CercaService
import com.estudiofenix.cerca.settings.CustomizePage
import com.estudiofenix.cerca.settings.CustomizeScreen
import com.estudiofenix.cerca.setup.DeviceChecks
import com.estudiofenix.cerca.setup.SetupActivity
import com.estudiofenix.cerca.sms.SmsForward
import com.estudiofenix.cerca.ui.CercaTheme
import com.estudiofenix.cerca.ui.cercaSystemBars
import kotlinx.coroutines.launch

/** La pantalla de inicio. Es lo que la persona mayor ve siempre al pulsar el botón de inicio. */
class HomeActivity : ComponentActivity() {

    companion object {
        private var setupAutoOpened = false
        private var lastSyncAt = 0L
        private const val ASK_WRITE_CONTACTS = 7
        private const val ASK_LOCATION_ON = 8
        private const val ASK_SMS = 9

        /** Si la pantalla de inicio está delante: solo entonces se abre la pregunta de desinstalar. */
        @Volatile var visible = false
            private set
    }

    private sealed interface Screen {
        data object Home : Screen
        data class Contact(val id: String) : Screen
        data object Contacts : Screen
        data class PhoneBookContact(val entry: PhoneBook.Entry) : Screen
        /** «Nuevo contacto», desde la agenda (PhoneBookEdit.kt). */
        data object AddContact : Screen
        data object Apps : Screen
        data object Admin : Screen
        data object AllApps : Screen
        /** «Personalizar», dentro del menú de la familia (settings/CustomizeScreens.kt). */
        data class Customize(val page: CustomizePage) : Screen
    }

    private val screen = mutableStateOf<Screen>(Screen.Home)
    // Se ha abierto la galería para elegir una foto: al volver, se sigue en la misma pantalla de «Personalizar»
    private var pickingPhoto = false
    // SOS que llama a emergencias: primero 5 segundos para cancelarlo (SosCountdown)
    private val sosCountdown = mutableStateOf(false)
    // Su familia ha activado lo de sus SMS y falta el permiso: primero para qué es (SmsPermissionAsk), luego Android
    private val smsAsk = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cercaSystemBars(Store.config.value.ui.highContrast)
        setContent {
            val cfg by Store.config.collectAsStateWithLifecycle()
            val revision by Store.revision.collectAsStateWithLifecycle()
            val calls by CallManager.state.collectAsStateWithLifecycle()
            val paired = remember(revision) { Store.isPaired }
            val current by screen
            // La agenda empieza de cero al entrar desde el inicio y se conserva al abrir una ficha y volver
            var phoneBook by remember { mutableStateOf(PhoneBookState()) }
            LaunchedEffect(cfg.ui.highContrast) { cercaSystemBars(cfg.ui.highContrast) }

            // Atrás nunca saca del launcher; en subpantallas vuelve al inicio
            BackHandler {
                screen.value = when (val s = current) {
                    Screen.AllApps -> Screen.Admin
                    is Screen.PhoneBookContact, Screen.AddContact -> Screen.Contacts
                    is Screen.Customize -> s.page.parent?.let { Screen.Customize(it) } ?: Screen.Admin
                    else -> Screen.Home
                }
            }

            CercaTheme(highContrast = cfg.ui.highContrast, fontScale = cfg.ui.fontScale) {
              Box(Modifier.fillMaxSize()) {
                when (val s = current) {
                    is Screen.Contact -> {
                        val contact = cfg.contacts.firstOrNull { it.id == s.id }
                        LaunchedEffect(contact) { if (contact == null) screen.value = Screen.Home }
                        if (contact != null) ContactScreen(contact, cfg.ui, onBack = { screen.value = Screen.Home })
                    }
                    Screen.Contacts -> ContactsScreen(
                        cfg = cfg,
                        state = phoneBook,
                        onEntry = { screen.value = Screen.PhoneBookContact(it) },
                        onAdd = { screen.value = Screen.AddContact },
                        onBack = { screen.value = Screen.Home },
                    )
                    is Screen.PhoneBookContact -> PhoneBookContactScreen(
                        s.entry,
                        cfg = cfg,
                        onCalled = { screen.value = Screen.Home },
                        // Se quita de la lista ya leída: se vuelve a ella por donde se iba
                        onDeleted = {
                            phoneBook.entries = phoneBook.entries?.filterNot { it.id == s.entry.id }
                            screen.value = Screen.Contacts
                        },
                        onBack = { screen.value = Screen.Contacts },
                    )
                    // Guardado: la agenda ya releída y su ficha, para llamarle o ponerlo en favoritos
                    Screen.AddContact -> AddContactScreen(
                        onSaved = { entries, entry ->
                            phoneBook.entries = entries
                            phoneBook.query = ""
                            screen.value = entry?.let { Screen.PhoneBookContact(it) } ?: Screen.Contacts
                        },
                        onBack = { screen.value = Screen.Contacts },
                    )
                    Screen.Apps -> AppsScreen(
                        cfg, onBack = { screen.value = Screen.Home },
                        onMenu = if (cfg.ui.showMenuButton) ({ screen.value = Screen.Admin }) else null,
                        menuNeedsPin = cfg.pinHash != null,
                    )
                    Screen.AllApps -> AppsScreen(null, onBack = { screen.value = Screen.Admin })
                    is Screen.Customize -> CustomizeScreen(
                        page = s.page,
                        cfg = cfg,
                        paired = paired,
                        open = { screen.value = Screen.Customize(it) },
                        onBack = { screen.value = s.page.parent?.let { Screen.Customize(it) } ?: Screen.Admin },
                        onPickPhoto = { pickingPhoto = true },
                    )
                    Screen.Admin -> AdminScreen(
                        cfg = cfg,
                        revision = revision,
                        onBack = { screen.value = Screen.Home },
                        onCustomize = { screen.value = Screen.Customize(it) },
                        onSetup = { startActivity(Intent(this@HomeActivity, SetupActivity::class.java)) },
                        // startFirst: si el sistema no tiene esa pantalla, no se cierra la app
                        onAndroidSettings = { DeviceChecks.startFirst(this@HomeActivity, listOf(Intent(Settings.ACTION_SETTINGS))) },
                        onChooseLauncher = {
                            DeviceChecks.startFirst(this@HomeActivity, listOf(Intent(Settings.ACTION_HOME_SETTINGS), Intent(Settings.ACTION_SETTINGS)))
                        },
                        onAllApps = { screen.value = Screen.AllApps },
                        onSync = { lifecycleScope.launch { Sync.syncNow(applicationContext, forceConfig = true) } },
                    )
                    Screen.Home -> HomeScreen(
                        cfg = cfg,
                        paired = paired,
                        inCall = calls.primary != null,
                        onReturnToCall = { startActivity(InCallActivity.intent(this@HomeActivity)) },
                        onContact = { screen.value = Screen.Contact(it.id) },
                        onContacts = {
                            phoneBook = PhoneBookState()
                            screen.value = Screen.Contacts
                        },
                        onDialer = { startActivity(Intent(this@HomeActivity, DialerActivity::class.java)) },
                        onMessages = { CallManager.openSms(this@HomeActivity) },
                        onApps = { screen.value = Screen.Apps },
                        // Emergencias: primero la cuenta atrás; lo demás (su familiar, o solo avisar), al momento
                        onSos = { if (Sos.action == "emergency") { sosCountdown.value = true; true } else Sos.trigger(this@HomeActivity) },
                        onAdmin = { screen.value = Screen.Admin },
                        onFixProblem = ::fixProblem,
                    )
                }
                if (sosCountdown.value) SosCountdown(
                    number = Sos.emergencyNumber(this@HomeActivity),
                    onCancel = { sosCountdown.value = false },
                    onCall = { sosCountdown.value = false; Sos.trigger(this@HomeActivity, "emergency") },
                )
                if (smsAsk.value) SmsPermissionAsk(
                    onAllow = {
                        smsAsk.value = false
                        requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS), ASK_SMS)
                    },
                    onLater = { smsAsk.value = false },
                )
              }
            }
        }
        // Sus SMS para el titular: en cuanto lo active se le pide aquí el permiso (si está en otra app, al volver)
        if (BuildConfig.DIRECTA) lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                SmsForward.needsPermission.collect { need -> if (need) askSmsIfDue() }
            }
        }
    }

    /** Nunca con una llamada, con la cuenta atrás del SOS o sin vincular; y como mucho cada 6 h (SmsForward). */
    private fun askSmsIfDue() {
        if (smsAsk.value || sosCountdown.value || !Store.isPaired || CallManager.state.value.primary != null) return
        if (!SmsForward.shouldAsk(this)) return
        SmsForward.markAsked(this)
        smsAsk.value = true
    }

    // Como el permiso de contactos (askWriteContactsOnce): requestPermissions, sin las ActivityResult (lint las rechaza
    // por el Fragment viejo que traen los servicios de Google)
    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != ASK_SMS) return
        val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED } && SmsForward.allowed(this)
        val canAskAgain = shouldShowRequestPermissionRationale(Manifest.permission.READ_SMS) ||
            shouldShowRequestPermissionRationale(Manifest.permission.RECEIVE_SMS)
        SmsForward.onAskResult(applicationContext, granted, canAskAgain)
        // Que la familia lo vea ya y le lleguen también los de los últimos 7 días
        if (granted) lifecycleScope.launch { Sync.syncNow(applicationContext) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pulsar "inicio" estando ya en el launcher: volver a la pantalla principal
        screen.value = Screen.Home
    }

    override fun onStop() {
        super.onStop()
        // Eligiendo una foto en la galería: es parte de «Personalizar», al volver se sigue ahí
        if (pickingPhoto) {
            pickingPhoto = false
            return
        }
        // Al salir a otra app, el menú de familia no se queda abierto
        val s = screen.value
        if (s == Screen.Admin || s == Screen.AllApps || s is Screen.Customize) screen.value = Screen.Home
    }

    override fun onResume() {
        super.onResume()
        visible = true
        pickingPhoto = false // de vuelta de la galería (si al abrirla no llegó a pasar por onStop)
        Store.bump()
        CercaService.ensure(applicationContext)
        // Con una llamada sonando, el inicio nunca: p. ej. alguien pulsa el botón de inicio (o el sistema lo hace)
        // y, como Grandpa es la pantalla de inicio, taparía la llamada. Se vuelve a ella al momento.
        if (CallManager.isRinging()) {
            startActivity(InCallActivity.intent(this))
            return
        }
        if (!Store.isPaired && !setupAutoOpened) {
            setupAutoOpened = true
            startActivity(Intent(this, SetupActivity::class.java))
            return
        }
        // Vuelve de la pregunta de desinstalar: que la familia vea ya la lista de apps nueva
        val justAsked = Uninstaller.consumeAsked()
        val now = System.currentTimeMillis()
        if (Store.isPaired && (justAsked || now - lastSyncAt > 2 * 60_000)) {
            lastSyncAt = now
            lifecycleScope.launch { Sync.syncNow(applicationContext) }
        }
        askWriteContactsOnce()
        // La familia ha pedido desinstalar alguna app mientras no estaba el inicio delante
        if (Store.isPaired) Uninstaller.showNext(this)
        // La APK de descargas se actualiza sola; si este móvil pide un toque para instalarla (Android 11), aquí
        if (BuildConfig.DIRECTA) SelfUpdate.onForeground(this)
        // Volumen, brillo, «No molestar»… por si lo han cambiado mientras estaba en otra app
        if (Store.isPaired) lifecycleScope.launch { DeviceGuard.apply(applicationContext) }
    }

    /**
     * El botón del aviso de «Su móvil»: la ubicación con la ventanita de Google «¿Activar la ubicación?» (un solo
     * toque en «Aceptar»); lo demás, el interruptor de Android.
     */
    private fun fixProblem(problem: DeviceGuard.Problem) {
        val fallback = when (problem) {
            DeviceGuard.Problem.NFC -> Intent(Settings.ACTION_NFC_SETTINGS)
            DeviceGuard.Problem.LOCATION -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            else -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
        }
        val openSettings = { DeviceChecks.startFirst(this, listOf(DeviceGuard.fixIntent(problem), fallback)) }
        if (problem != DeviceGuard.Problem.LOCATION) { openSettings(); return }
        val request = LocationSettingsRequest.Builder()
            .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 60_000).build())
            .setAlwaysShow(true)
            .build()
        LocationServices.getSettingsClient(this).checkLocationSettings(request)
            .addOnFailureListener { e ->
                val shown = e is ResolvableApiException &&
                    runCatching { e.startResolutionForResult(this, ASK_LOCATION_ON) }.isSuccess
                if (!shown) openSettings()
            }
    }

    override fun onPause() {
        visible = false
        super.onPause()
    }

    /**
     * Para que la familia pueda borrar contactos de su agenda hace falta "modificar contactos". Va en el mismo
     * grupo que "leer contactos": si ya se dio ese, Android lo concede sin preguntar. Se pide una sola vez
     * (el asistente también lo pide, en el paso de permisos).
     */
    private fun askWriteContactsOnce() {
        if (!Store.isPaired || Store.askedWriteContacts) return
        if (!PhoneBook.allowed(this) || PhoneBook.writable(this)) return
        Store.askedWriteContacts = true
        requestPermissions(arrayOf(Manifest.permission.WRITE_CONTACTS), ASK_WRITE_CONTACTS)
    }
}
