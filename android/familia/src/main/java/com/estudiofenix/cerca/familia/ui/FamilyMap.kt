package com.estudiofenix.cerca.familia.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.familia.R
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.estudiofenix.cerca.familia.data.SeniorSummary
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker

/**
 * Vista general: todos sus familiares en un mapa, cada uno con su inicial y su nombre (verde si está conectado ahora).
 * Tocar a uno abre su ficha. Se encuadra para que se vean todos y, si lo mueves o lo acercas, el botón de arriba a la
 * derecha lo vuelve a encuadrar. Para quien cuida de varios (la abuela, el padre…).
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun FamilyMap(seniors: List<SeniorSummary>, onOpen: (Long) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val open by rememberUpdatedState(onOpen)
    val placed = seniors.filter { it.lastLocation != null }
    val map = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setTilesScaledToDpi(true)
            setMinZoomLevel(3.0)
            setMaxZoomLevel(18.0)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setDestroyMode(false)
            overlays.add(CopyrightOverlay(context))
            // Dentro de la lista con scroll: al arrastrar en el mapa, se mueve el mapa (no la lista)
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> v.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, map) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); map.onDetach() }
    }

    val online = FamiliaColors.ok.toArgb()
    val offline = FamiliaColors.brand.toArgb()
    val points = placed.map { GeoPoint(it.lastLocation!!.lat, it.lastLocation!!.lng) }
    // Que se vean todos (con [animate], al pulsar el botón)
    val fit: (MapView, Boolean) -> Unit = { m, animate ->
        when {
            points.size == 1 -> { m.controller.setZoom(15.0); if (animate) m.controller.animateTo(points[0]) else m.controller.setCenter(points[0]) }
            points.size > 1 -> m.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(points), animate, (56 * m.resources.displayMetrics.density).toInt(), 16.0, null)
        }
    }
  Box(modifier) {
    AndroidView({ map }, Modifier.matchParentSize()) { view ->
        view.overlays.removeAll { it is Marker }
        placed.forEach { s ->
            val loc = s.lastLocation!!
            view.overlays.add(Marker(view).apply {
                position = GeoPoint(loc.lat, loc.lng)
                val (bitmap, anchorY) = pinBitmap(view, s.name, if (s.online) online else offline)
                icon = BitmapDrawable(view.resources, bitmap)
                setAnchor(Marker.ANCHOR_CENTER, anchorY) // el centro del círculo, en su posición
                title = s.name
                setOnMarkerClickListener { _, _ -> open(s.id); true }
            })
        }
        if (view.width > 0 && view.height > 0) fit(view, false) else view.addOnFirstLayoutListener { _, _, _, _, _ -> fit(view, false) }
        view.invalidate()
    }
    if (points.isNotEmpty()) FilledTonalIconButton(
        onClick = { fit(map, true) },
        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Icon(Icons.Outlined.ZoomOutMap, contentDescription = stringResource(R.string.family_map_fit))
    }
  }
}

/** El marcador: un círculo con su inicial y, debajo, una etiqueta con su nombre (para saber quién es de un vistazo). */
private fun pinBitmap(view: MapView, name: String, fillColor: Int): Pair<Bitmap, Float> {
    val d = view.resources.displayMetrics.density
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13 * d; typeface = Typeface.DEFAULT_BOLD; color = android.graphics.Color.WHITE }
    val label = name.trim().take(18)
    val labelW = text.measureText(label) + 16 * d
    val circle = 40 * d
    val w = maxOf(circle, labelW) + 4 * d
    val h = circle + 6 * d + 22 * d
    val bmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 3 * d }
    // Círculo con la inicial
    val cx = w / 2
    val cy = circle / 2 + 2 * d
    c.drawCircle(cx, cy, circle / 2 - 2 * d, fill)
    c.drawCircle(cx, cy, circle / 2 - 2 * d, border)
    val initial = Paint(text).apply { textSize = 20 * d; textAlign = Paint.Align.CENTER }
    c.drawText(name.trim().take(1).uppercase(), cx, cy + 7 * d, initial)
    // Etiqueta con el nombre
    val top = circle + 6 * d
    c.drawRoundRect(RectF(cx - labelW / 2, top, cx + labelW / 2, top + 22 * d), 11 * d, 11 * d, fill)
    text.textAlign = Paint.Align.CENTER
    c.drawText(label, cx, top + 16 * d, text)
    return bmp to cy / h
}
