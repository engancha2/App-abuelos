package com.estudiofenix.cerca.keyboard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings

/**
 * Pide el permiso del micrófono para dictar: un teclado no puede enseñar la ventana de Android, así que se abre esta
 * pantalla transparente, se pregunta y se cierra. Al volver, el teclado empieza a escuchar solo
 * ([SeniorKeyboard.listenOnReturn]). Si ya se denegó del todo, se abren los permisos de Grandpa.
 */
class MicPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            finish()
            return
        }
        // requestPermissions, sin las ActivityResult (como en HomeActivity)
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val result = grantResults.firstOrNull()
        if (result == PackageManager.PERMISSION_GRANTED) SeniorKeyboard.listenOnReturn = true
        // Denegado y Android ya no lo vuelve a preguntar (sin respuesta, p. ej. tocando fuera, no se hace nada)
        else if (result != null && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        finish()
    }

    private companion object {
        const val ASK = 1
    }
}
