package com.tamagoboro.kyoshin.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.geo.JapanMap
import com.tamagoboro.kyoshin.geo.Proj
import kotlin.math.min

fun Color.toArgbInt(): Int =
    android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

data class MapPalette(val sea: Color, val land: Color, val border: Color, val coast: Color, val label: Color)

fun mapPalette(index: Int): MapPalette = when (index) {
    1 -> MapPalette(Color(0xFFCFE3F2), Color(0xFFF4F1E8), Color(0xFFB8B2A6), Color(0xFF7D8794), Color(0xFF1F2933))
    2 -> MapPalette(Color(0xFF000000), Color(0xFF1C1C1C), Color(0xFF3A3A3A), Color(0xFFE5E5E5), Color.White)
    else -> MapPalette(Color(0xFF0D1420), Color(0xFF263142), Color(0xFF3A4659), Color(0xFF5B6B82), Color(0xFFE5E9F0))
}

/** 画面座標への変換 */
class MapTx(val cx: Float, val cy: Float, val s: Float, val w: Float, val h: Float) {
    fun sx(x: Float) = (x - cx) * s + w / 2
    fun sy(y: Float) = (y - cy) * s + h / 2
    fun ll(lat: Double, lon: Double) = Offset(sx(Proj.x(lon)), sy(Proj.y(lat)))
    /** km を画面上のピクセルに（緯度 1 度 ≒ 111km） */
    fun km(km: Double): Float = (km / 111.0).toFloat() * s
    fun toLatLon(o: Offset): Pair<Double, Double> {
        val x = (o.x - w / 2) / s + cx
        val y = (o.y - h / 2) / s + cy
        return Proj.lat(y) to Proj.lon(x)
    }
    fun visible(o: Offset, margin: Float = 40f) = o.x > -margin && o.y > -margin && o.x < w + margin && o.y < h + margin
}

data class MapFocus(val lat: Double, val lon: Double, val spanDeg: Float)

/**
 * 日本地図。ピンチで拡大、ドラッグで移動。表示位置は key ごとに保存する。
 * prefFill で都道府県を塗り分け、prefStroke で都道府県の境界線を色付けできる。
 */
@Composable
fun JapanMapView(
    modifier: Modifier = Modifier,
    key: String,
    focus: MapFocus? = null,
    prefFill: Map<String, Color> = emptyMap(),
    prefStroke: Map<String, Color> = emptyMap(),
    onLongPress: ((Double, Double) -> Unit)? = null,
    onTap: ((Double, Double) -> Unit)? = null,
    overlay: DrawScope.(MapTx) -> Unit = {},
) {
    val context = LocalContext.current
    val shapes = remember { JapanMap.load(context) }
    val version by Settings.version.collectAsState()
    val pal = remember(version) { mapPalette(Settings.palette) }
    val paths = remember(shapes) {
        shapes.associate { p ->
            p.name to Path().apply {
                p.rings.forEach { r ->
                    moveTo(r[0], r[1])
                    var i = 2
                    while (i < r.size) { lineTo(r[i], r[i + 1]); i += 2 }
                    close()
                }
            }
        }
    }
    val all = remember(paths) { Path().apply { paths.values.forEach { addPath(it) } } }

    val saved = remember(key) { if (focus == null) Settings.mapState(key) else null }
    var cx by remember(key, focus) { mutableFloatStateOf(focus?.let { Proj.x(it.lon) } ?: saved?.first ?: Proj.x(137.5)) }
    var cy by remember(key, focus) { mutableFloatStateOf(focus?.let { Proj.y(it.lat) } ?: saved?.second ?: Proj.y(37.5)) }
    var s by remember(key, focus) { mutableFloatStateOf(saved?.third ?: 0f) }
    val span = focus?.spanDeg ?: 16f
    val currentOnLong by rememberUpdatedState(onLongPress)
    val currentOnTap by rememberUpdatedState(onTap)

    DisposableEffect(key) {
        onDispose { if (s > 0f && focus == null) Settings.saveMapState(key, cx, cy, s) }
    }

    Box(modifier) {
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(key, focus) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        if (s <= 0f) return@detectTransformGestures
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        val wx = cx + (centroid.x - w / 2) / s
                        val wy = cy + (centroid.y - h / 2) / s
                        val ns = (s * zoom).coerceIn(min(w, h) / 60f, min(w, h) * 3f)
                        cx = wx - (centroid.x - w / 2) / ns - pan.x / ns
                        cy = wy - (centroid.y - h / 2) / ns - pan.y / ns
                        s = ns
                    }
                }
                .pointerInput(key, focus) {
                    detectTapGestures(
                        onLongPress = { o ->
                            val cb = currentOnLong ?: return@detectTapGestures
                            if (s <= 0f) return@detectTapGestures
                            val (lat, lon) = MapTx(cx, cy, s, size.width.toFloat(), size.height.toFloat()).toLatLon(o)
                            cb(lat, lon)
                        },
                        onTap = { o ->
                            val cb = currentOnTap ?: return@detectTapGestures
                            if (s <= 0f) return@detectTapGestures
                            val (lat, lon) = MapTx(cx, cy, s, size.width.toFloat(), size.height.toFloat()).toLatLon(o)
                            cb(lat, lon)
                        },
                    )
                },
        ) {
            if (s <= 0f) s = min(size.width, size.height) / span
            val tx = MapTx(cx, cy, s, size.width, size.height)
            drawRect(pal.sea)
            withTransform({
                translate(size.width / 2 - cx * s, size.height / 2 - cy * s)
                scale(s, s, pivot = Offset.Zero)
            }) {
                drawPath(all, pal.land)
                prefFill.forEach { (name, c) -> paths[name]?.let { drawPath(it, c) } }
                drawPath(all, pal.border, style = Stroke(width = 1f / s))
                prefStroke.forEach { (name, c) -> paths[name]?.let { drawPath(it, c, style = Stroke(width = 4f / s)) } }
            }
            overlay(tx)
        }
    }
}
