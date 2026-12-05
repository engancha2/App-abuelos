package com.estudiofenix.cerca.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log

object Apps {
    /**
     * Apps que se pueden abrir desde un launcher (se envían al panel para que la familia elija), por nombre.
     * removable = false: de fábrica (de Xiaomi, de Google…): no se pueden desinstalar, solo bloquear.
     */
    fun launchable(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map {
                val info = it.activityInfo.applicationInfo
                AppEntry(
                    it.activityInfo.packageName,
                    it.loadLabel(pm).toString(),
                    removable = info.flags and ApplicationInfo.FLAG_SYSTEM == 0,
                )
            }
            .filter { it.pkg != ctx.packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
    }

    fun installed(ctx: Context, pkg: String): Boolean =
        runCatching { ctx.packageManager.getApplicationInfo(pkg, 0) }.isSuccess

    fun icon(ctx: Context, pkg: String): Drawable? = runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()

    fun label(ctx: Context, pkg: String): String? = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

    fun launch(ctx: Context, pkg: String): Boolean {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        // La app puede haberse desinstalado o desactivado con la pantalla abierta: que no se cierre Cerca
        return try {
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * Desinstalar apps que pide la familia. Android no deja hacerlo sin preguntar: sale su pregunta
 * («¿Quieres desinstalar…?») y alguien tiene que tocar «Aceptar» en este móvil.
 *
 * La pregunta solo se abre con la pantalla de inicio delante: desde segundo plano Android la bloquea sin
 * avisar y se perdería. Mientras, queda pendiente (también si se apaga el móvil).
 */
object Uninstaller {
    private const val TAG = "Uninstaller"

    /** Hay una pregunta abierta: al volver al inicio se sincroniza para que la familia vea la lista nueva. */
    @Volatile private var asked = false

    /** La familia pide desinstalar [pkg]. Con el inicio delante, se pregunta ya; si no, al volver a él. */
    fun request(ctx: Context, pkg: String, homeVisible: Boolean) {
        Store.addPendingUninstall(pkg)
        if (homeVisible) showNext(ctx)
    }

    /** Abre la pregunta de Android para la siguiente pendiente. Llamar con la pantalla de inicio delante. */
    fun showNext(ctx: Context) {
        while (true) {
            val pkg = Store.pendingUninstall().firstOrNull() ?: return
            Store.removePendingUninstall(pkg)
            if (!Apps.installed(ctx, pkg)) continue // ya no está
            try {
                @Suppress("DEPRECATION") // ACTION_UNINSTALL_PACKAGE: la pregunta de siempre de Android
                ctx.startActivity(
                    Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.fromParts("package", pkg, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                asked = true
                Log.i(TAG, "Preguntando si se desinstala $pkg")
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo abrir la pregunta para $pkg: ${e.message}")
            }
            return // una cada vez: la siguiente, al volver al inicio
        }
    }

    /** true una sola vez después de una pregunta: es el momento de mandar la lista de apps nueva. */
    fun consumeAsked(): Boolean {
        val was = asked
        asked = false
        return was
    }
}
