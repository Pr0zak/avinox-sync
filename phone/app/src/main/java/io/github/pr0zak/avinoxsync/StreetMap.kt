package io.github.pr0zak.avinoxsync

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline

/**
 * OpenStreetMap street map with the ride drawn on top, each stretch in
 * [colorAt]'s colour. Pan and pinch as usual; a tap selects the nearest
 * point ([onSelect] gets the sample index); [sel] puts a marker there.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun StreetMap(
    lat: List<Float?>, lon: List<Float?>, gps: List<Int>, colorKey: Any, colorAt: (Int) -> Color,
    sel: Int?, onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
    /** True when the map is pinned (not in the scrolling page): one finger pans it. */
    oneFingerPan: Boolean = false,
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val step = (gps.size / 2000).coerceAtLeast(1)
    val pts = remember(gps) { gps.filterIndexed { j, _ -> j % step == 0 || j == gps.lastIndex } }
    val geo = remember(pts) { pts.associateWith { GeoPoint(lat[it]!!.toDouble(), lon[it]!!.toDouble()) } }
    val marker = remember { SelMarker() }

    val map = remember {
        Configuration.getInstance().userAgentValue = BuildConfig.APPLICATION_ID
        Configuration.getInstance().osmdroidTileCache = java.io.File(context.cacheDir, "osm")
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            // Dark theme: OpenStreetMap tiles turned into a dark-grey map
            // (inverted luminance) so the coloured route stands out.
            if (dark) overlayManager.tilesOverlay.setColorFilter(
                android.graphics.ColorMatrixColorFilter(
                    floatArrayOf(
                        -0.24f, -0.47f, -0.09f, 0f, 225f,
                        -0.24f, -0.47f, -0.09f, 0f, 228f,
                        -0.24f, -0.47f, -0.09f, 0f, 236f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
        }
    }

    // Lines: consecutive points of the same colour make one polyline.
    DisposableEffect(colorKey, pts) {
        map.overlays.removeAll { it is Polyline || it === marker }
        val outline = Polyline(map).apply {
            setPoints(pts.map { geo[it] })
            outlinePaint.color = android.graphics.Color.argb(150, 0, 0, 0)
            outlinePaint.strokeWidth = 14f
            outlinePaint.strokeCap = Paint.Cap.ROUND
        }
        map.overlays.add(outline)
        var run = mutableListOf<GeoPoint>()
        var runColor: Color? = null
        fun flush() {
            if (run.size > 1 && runColor != null) {
                map.overlays.add(Polyline(map).apply {
                    setPoints(run)
                    outlinePaint.color = runColor!!.toArgb()
                    outlinePaint.strokeWidth = 8f
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                })
            }
        }
        pts.forEach { i ->
            val c = colorAt(i)
            if (c != runColor) {
                flush()
                run = mutableListOf(run.lastOrNull() ?: geo[i]!!)
                runColor = c
            }
            run.add(geo[i]!!)
        }
        flush()
        map.overlays.add(marker)
        map.invalidate()
        onDispose { }
    }

    val touchedRef = remember { booleanArrayOf(false) }

    // Fit the whole ride once the view has a size.
    DisposableEffect(pts) {
        val box = BoundingBox.fromGeoPointsSafe(pts.map { geo[it] })
        // Inside a scrolling page the view gets its final size after the
        // first layout: fit again on every size change until the rider
        // moves the map.
        touchedRef[0] = false
        val fit = {
            // zoomToBoundingBox gets the zoom right but can leave the centre
            // off before the map has settled; set the centre explicitly.
            map.zoomToBoundingBox(box.increaseByScale(1.15f), false)
            map.controller.setCenter(box.centerWithDateLine)
            Unit
        }
        val l = android.view.View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (!touchedRef[0] && r - l > 0 && b - t > 0 && (r - l != or - ol || b - t != ob - ot)) map.post { fit() }
        }
        map.addOnLayoutChangeListener(l)
        if (map.width > 0 && map.height > 0) map.post { fit() }
        onDispose { map.removeOnLayoutChangeListener(l) }
    }

    // Selection marker; pan to it when it is off screen.
    val g = sel?.let { s -> gps.minByOrNull { kotlin.math.abs(it - s) } }
    marker.at = g?.let { GeoPoint(lat[it]!!.toDouble(), lon[it]!!.toDouble()) }
    marker.fill = g?.let { colorAt(it).toArgb() } ?: 0
    marker.at?.let { p -> if (!map.boundingBox.contains(p)) map.controller.animateTo(p) }
    map.invalidate()

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) map.onResume()
            if (e == Lifecycle.Event.ON_PAUSE) map.onPause()
        }
        lifecycle.addObserver(obs)
        map.onResume()
        onDispose { lifecycle.removeObserver(obs); map.onPause(); map.onDetach() }
    }

    // In its own frame, so the map lays out at 0,0 even part-way down a
    // scrolling page (osmdroid otherwise mis-centres there).
    // Touches never reach the map view itself; Compose handles them so a
    // one-finger drag can scroll the page: taps select, two fingers (or one,
    // when pinned) pan and zoom.
    val frame = remember {
        object : android.widget.FrameLayout(context) {
            override fun dispatchTouchEvent(ev: MotionEvent) = false
        }.apply {
            (map.parent as? android.view.ViewGroup)?.removeView(map)
            addView(map, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
    }
    AndroidView(
        { frame },
        modifier
            .pointerInput(pts) {
                detectTapGestures { o ->
                    val p = map.projection.fromPixels(o.x.toInt(), o.y.toInt()) as GeoPoint
                    onSelect(pts.minBy { geo[it]!!.distanceToAsDouble(p) })
                }
            }
            .pointerInput(oneFingerPan) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val e = awaitPointerEvent()
                        val fingers = e.changes.count { it.pressed }
                        if (fingers >= 2 || (oneFingerPan && fingers == 1)) {
                            val pan = e.calculatePan()
                            val zoom = e.calculateZoom()
                            if (pan != androidx.compose.ui.geometry.Offset.Zero) map.scrollBy(-pan.x.toInt(), -pan.y.toInt())
                            if (zoom != 1f) map.controller.setZoom(map.zoomLevelDouble + kotlin.math.ln(zoom.toDouble()) / kotlin.math.ln(2.0))
                            touchedRef[0] = true
                            e.changes.forEach { it.consume() }
                        }
                    } while (e.changes.any { it.pressed })
                }
            },
    )
}

/** A white-ringed dot at the selected point. */
private class SelMarker : Overlay() {
    var at: GeoPoint? = null
    var fill: Int = 0
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val p = at ?: return
        val pt = map.projection.toPixels(p, null)
        val d = map.context.resources.displayMetrics.density
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 11 * d, ring)
        dot.color = fill
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 7 * d, dot)
    }
}
