package com.estudiofenix.cerca.familia

import com.estudiofenix.cerca.update.SelfUpdate
import android.app.Application
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import com.estudiofenix.cerca.familia.data.Billing
import com.estudiofenix.cerca.familia.data.Push
import com.estudiofenix.cerca.familia.data.Session
import org.osmdroid.config.Configuration

class FamiliaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        app = this
        Session.init(this)
        Billing.init(this)
        Push.init(this)
        // La APK de descargas se actualiza sola desde el servidor (mientras no está en Google Play)
        if (BuildConfig.DIRECTA) SelfUpdate.schedule(this, BuildConfig.SERVER_URL, "familia")
        // OpenStreetMap exige identificar la app que pide los mapas; la caché va en la carpeta de la app
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = cacheDir.resolve("osmdroid")
            osmdroidTileCache = cacheDir.resolve("osmdroid/tiles")
        }
    }

    companion object {
        /** La app, para sacar los textos fuera de Compose (ver [str]). */
        lateinit var app: FamiliaApp
            private set
    }
}

/**
 * Un texto de strings.xml en el idioma del móvil (inglés si no está traducido), para usarlo fuera de Compose:
 * mensajes del ViewModel, errores, avisos… Dentro de un @Composable, mejor stringResource.
 */
fun str(@StringRes id: Int, vararg args: Any): String =
    if (args.isEmpty()) FamiliaApp.app.getString(id) else FamiliaApp.app.getString(id, *args)

/** Como [str], con singular y plural ("1 zona", "3 zonas") según [count]. */
fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String =
    FamiliaApp.app.resources.getQuantityString(id, count, *args)
