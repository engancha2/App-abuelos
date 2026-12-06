package com.estudiofenix.cerca.familia.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.data.Billing
import com.estudiofenix.cerca.familia.data.friendlyError
import kotlin.math.roundToInt

/** Lo que es de pago (lo mismo que PREMIUM_FEATURES en server/src/billing.js). */
private val FEATURES = listOf(
    "📍" to R.string.paywall_feature_zones,
    "🗺️" to R.string.paywall_feature_history,
    "📞" to R.string.paywall_feature_auto_answer,
    "🔔" to R.string.paywall_feature_ringtones,
)

/** "21 nov" (en inglés, "Nov 21") */
private fun dayFmt(ts: Long): String = dateFmt(ts, "dMMM")

/**
 * Aviso arriba de la ficha: cuando quedan pocos días del mes gratis o ya se ha acabado.
 * Con la suscripción pagada (o un servidor sin pagos) no sale nada.
 */
@Composable
fun PlanBanner(vm: SeniorViewModel) {
    val plan = vm.plan
    val (text, urgent) = when {
        plan.isFree -> stringResource(R.string.paywall_trial_over) to true
        plan.isTrial && plan.trialEndsAt != null && (plan.trialDaysLeft ?: 99) <= 7 ->
            (plan.trialDaysLeft ?: 0).let { pluralStringResource(R.plurals.paywall_trial_days_left, it, it) } to false
        else -> return
    }
    Surface(
        color = if (urgent) FamiliaColors.warning.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(8.dp))
            if (urgent) Button(onClick = { vm.paywall = true }) { Text(stringResource(R.string.paywall_subscribe)) }
            else TextButton(onClick = { vm.paywall = true }) { Text(stringResource(R.string.common_view_plans)) }
        }
    }
}

/**
 * En lugar de una opción de pago, cuando no hay plan: qué es y el botón para suscribirse.
 * La configuración que hubiera se guarda: al suscribirse vuelve tal cual.
 */
@Composable
fun PremiumLock(vm: SeniorViewModel, title: String, text: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("🔒  $title", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Hint(text)
            Button(onClick = { vm.paywall = true }) { Text(stringResource(R.string.common_view_plans)) }
        }
    }
}

/** La suscripción en la pestaña Ajustes: en qué plan está y, si paga, cómo gestionarlo en Google Play. */
@Composable
fun SubscriptionSection(vm: SeniorViewModel) {
    val plan = vm.plan
    if (!plan.billingEnabled) return
    val context = LocalContext.current
    SectionTitle(stringResource(R.string.menu_subscription))
    SectionCard {
        when {
            plan.isPaid -> {
                Text(stringResource(R.string.paywall_active), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                plan.premiumUntil?.let {
                    Hint(stringResource(if (plan.autoRenew) R.string.paywall_renews_on else R.string.paywall_cancelled_until, dayFmt(it)))
                }
                Hint(stringResource(R.string.paywall_one_pays))
                OutlinedButton(onClick = { openPlaySubscriptions(context) }) { Text(stringResource(R.string.paywall_manage_play)) }
            }
            plan.isTrial && plan.trialEndsAt == null -> {
                Text(stringResource(R.string.paywall_free_month), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Hint(stringResource(R.string.paywall_trial_not_started))
            }
            plan.isTrial -> {
                val days = plan.trialDaysLeft ?: 0
                Text(pluralStringResource(R.plurals.paywall_free_month_left, days, days), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Hint(stringResource(R.string.paywall_trial_until, dayFmt(plan.trialEndsAt!!)))
                OutlinedButton(onClick = { vm.paywall = true }) { Text(stringResource(R.string.common_view_plans)) }
            }
            else -> {
                Text(stringResource(R.string.paywall_none), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Hint(stringResource(R.string.paywall_none_hint))
                Button(onClick = { vm.paywall = true }) { Text(stringResource(R.string.paywall_subscribe)) }
            }
        }
    }
}

/**
 * La ventana de los planes: qué incluye, los precios de Google Play (mensual y anual) y comprar.
 * El precio y la renovación se dicen claros antes de pagar, como pide Google Play.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallSheet(vm: SeniorViewModel) {
    if (!vm.paywall) return
    val context = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var offers by remember { mutableStateOf<List<Billing.Offer>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        error = null
        try {
            offers = Billing.offers()
        } catch (e: Exception) {
            error = friendlyError(e)
        }
    }

    ModalBottomSheet(onDismissRequest = { if (!vm.purchasing) vm.paywall = false }, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.paywall_title, vm.detail?.name ?: stringResource(R.string.paywall_your_relative)),
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FEATURES.forEach { (icon, text) ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(icon)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(text), color = MaterialTheme.colorScheme.onSurface)
                }
            }
            Hint(stringResource(R.string.paywall_one_for_all, vm.detail?.name ?: stringResource(R.string.paywall_this_person)))

            val list = offers
            when {
                error != null -> {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { attempt++ }) { Text(stringResource(R.string.common_retry)) }
                }
                list == null -> Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
                else -> {
                    val monthly = list.firstOrNull { it.period == "P1M" }
                    list.forEach { offer ->
                        val saving = if (offer.yearly && monthly != null && monthly.priceMicros > 0) {
                            (100 - offer.priceMicros * 100.0 / (monthly.priceMicros * 12)).roundToInt().takeIf { it >= 5 }
                        } else null
                        Button(
                            onClick = {
                                val activity = context.findActivity() ?: return@Button
                                vm.startPurchasing()
                                Billing.buy(activity, offer, vm.detail?.billingRef, vm.seniorId)?.let { problem ->
                                    vm.stopPurchasing()
                                    vm.toast(problem)
                                }
                            },
                            enabled = !vm.purchasing,
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                        ) {
                            Text(
                                "${offer.price} ${offer.periodLabel}" + (saving?.let { "  ·  " + stringResource(R.string.paywall_saving, it) } ?: ""),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (vm.purchasing) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Hint(stringResource(R.string.paywall_checking))
                        }
                    }
                    Hint(stringResource(R.string.paywall_terms))
                }
            }
            TextButton(onClick = { vm.restorePurchases() }, enabled = !vm.purchasing, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.paywall_restore), textAlign = TextAlign.Center)
            }
        }
    }
}

/** Abre las suscripciones de Google Play (para cancelar o cambiar de plan). */
fun openPlaySubscriptions(context: Context) {
    val url = "https://play.google.com/store/account/subscriptions?sku=${Billing.PRODUCT_ID}&package=${context.packageName}"
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
