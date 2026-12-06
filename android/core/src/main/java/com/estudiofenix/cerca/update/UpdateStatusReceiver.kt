package com.estudiofenix.cerca.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log

/** Cómo ha ido la instalación de [SelfUpdate]. Si ha ido bien, ni llega: la app se reinicia ya actualizada. */
class UpdateStatusReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val interactive = intent.getBooleanExtra(SelfUpdate.EXTRA_INTERACTIVE, false)
        val sha = intent.getStringExtra(SelfUpdate.EXTRA_SHA)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (interactive && confirm != null) {
                    // Se está viendo la app (lo ha pedido onForeground): la ventana de Android con «Actualizar»
                    runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                } else if (sha != null) {
                    // El móvil quiere confirmación: se pide la próxima vez que se vea la app
                    Log.i(TAG, "Pide confirmación: al abrir la app")
                    SelfUpdate.markPending(ctx, sha)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> SelfUpdate.clearPending(ctx)
            PackageInstaller.STATUS_FAILURE_ABORTED -> Log.i(TAG, "No la ha querido instalar: se volverá a pedir")
            else -> {
                Log.w(TAG, "No se ha podido instalar ($status): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                SelfUpdate.failed(ctx, sha)
            }
        }
    }

    private companion object {
        const val TAG = "SelfUpdate"
    }
}
