package com.estudiofenix.cerca.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.ui.BigButton
import com.estudiofenix.cerca.ui.FitText
import com.estudiofenix.cerca.ui.Palette
import com.estudiofenix.cerca.ui.Tap
import kotlinx.coroutines.delay

private const val SECONDS = 5

/**
 * Antes de llamar a emergencias, 5 segundos para arrepentirse: por si ha mantenido pulsado el SOS sin querer.
 * Pantalla roja entera, la cuenta atrás muy grande y un botón blanco enorme de «Cancelar». Al llegar a 0, [onCall]
 * (llama y avisa a la familia con su ubicación); con «Cancelar», no pasa nada.
 */
@Composable
fun SosCountdown(number: String, onCancel: () -> Unit, onCall: () -> Unit) {
    val ctx = LocalContext.current
    var left by remember { mutableIntStateOf(SECONDS) }
    LaunchedEffect(Unit) {
        while (left > 0) {
            Tap.strong(ctx)
            delay(1000)
            left--
        }
        onCall()
    }
    Column(
        Modifier.fillMaxSize().background(Palette.red)
            // Que un toque fuera del botón no haga nada (ni llegue a la pantalla de debajo)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            FitText(
                stringResource(R.string.sos_countdown_title, number), 40.sp,
                fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center, maxLines = 3,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.sos_countdown_family), fontSize = 24.sp, color = Color.White,
                textAlign = TextAlign.Center,
            )
        }
        Text("$left", fontSize = 160.sp, fontWeight = FontWeight.Bold, color = Color.White)
        BigButton(
            stringResource(R.string.sos_countdown_cancel), Color.White, height = 140.dp, textColor = Palette.red,
            onClick = onCancel,
        )
    }
}
