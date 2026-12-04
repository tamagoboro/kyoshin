package com.tamagoboro.kyoshin.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.tamagoboro.kyoshin.core.Frame
import com.tamagoboro.kyoshin.data.Eew
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.geo.GeoUtil
import com.tamagoboro.kyoshin.geo.Prefs
import com.tamagoboro.kyoshin.geo.TravelTime
import com.tamagoboro.kyoshin.net.Station
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** 震源の × 印 */
fun DrawScope.hypoMark(o: Offset, size: Float = 14f, color: Color = Color(0xFFFF3B30)) {
    val w = Stroke(width = 6f)
    drawLine(Color.White, o + Offset(-size, -size), o + Offset(size, size), strokeWidth = 9f)
    drawLine(Color.White, o + Offset(-size, size), o + Offset(size, -size), strokeWidth = 9f)
    drawLine(color, o + Offset(-size, -size), o + Offset(size, size), strokeWidth = w.width)
    drawLine(color, o + Offset(-size, size), o + Offset(size, -size), strokeWidth = w.width)
}

/** 自分の場所 */
fun DrawScope.homeMark(tx: MapTx) {
    if (!Settings.hasHome) return
    val o = tx.ll(Settings.homeLat, Settings.homeLon)
    drawCircle(Color.White, 9f, o)
    drawCircle(Color(0xFF2F80ED), 6f, o)
}

/** 強震モニタの観測点を色付きの点で描く */
fun DrawScope.kmoniDots(tx: MapTx, stations: List<Station>, frame: Frame?, dim: Boolean = false) {
    val f = frame ?: return
    val r = (tx.s / 30f).coerceIn(2.5f, 9f)
    // 小さい値から描いて、大きい揺れが上に来るようにする
    val order = stations.indices.filter { !f.values[it].isNaN() }.sortedBy { f.values[it] }
    for (i in order) {
        val st = stations[i]
        val o = tx.ll(st.lat, st.lon)
        if (!tx.visible(o)) continue
        val v = f.values[i].toDouble()
        val c = Scale.realtimeColor(v)
        val rr = if (v >= 2.5) r * 1.4f else r
        drawCircle(if (dim) c.copy(alpha = 0.5f) else c, rr, o)
    }
}

class HomeForecast(val distKm: Double, val pArrival: Long, val sArrival: Long, val scale: Int, val fromAreas: Boolean)

/** 自分の場所への到達時刻と推定震度（司・翠川の距離減衰式による目安） */
fun homeForecast(e: Eew): HomeForecast? {
    if (!Settings.hasHome || !e.hasHypo) return null
    val origin = e.originTime ?: return null
    val epi = GeoUtil.distanceKm(e.lat, e.lon, Settings.homeLat, Settings.homeLon)
    val depth = max(0, e.depth)
    val (p, s) = TravelTime.arrival(depth, epi) ?: return null
    val areaScale = e.areas.filter { Settings.homePref.isNotEmpty() && Settings.homePref in Prefs.prefsOf(it.pref) }
        .maxOfOrNull { it.scaleFrom }
    val est = if (e.mag > 0) Scale.fromInstrumental(estimateIntensity(e.mag, depth, epi)) else -1
    val scale = maxOf(areaScale ?: -1, est)
    return HomeForecast(epi, origin + p, origin + s, scale, areaScale != null)
}

fun estimateIntensity(mj: Double, depth: Int, epiKm: Double): Double {
    val mw = mj - 0.171
    val hypo = sqrt(epiKm * epiKm + depth.toDouble() * depth)
    // 断層の広がりを考えて、震源距離から断層長の半分を引いた距離を使う
    val fault = 10.0.pow(0.5 * mw - 1.85) / 2
    val x = max(3.0, hypo - fault)
    val logPgv600 = 0.58 * mw + 0.0038 * depth - 1.29 - log10(x + 0.0028 * 10.0.pow(0.5 * mw)) - 0.002 * x
    val pgv = 10.0.pow(logPgv600) * 1.41
    return 2.68 + 1.72 * log10(pgv)
}

/** 緊急地震速報の予想震度で都道府県を塗る */
fun eewPrefFill(e: Eew): Map<String, Color> {
    val m = HashMap<String, Int>()
    e.areas.forEach { a ->
        Prefs.prefsOf(a.pref).forEach { p -> m[p] = maxOf(m[p] ?: -1, a.scaleFrom) }
    }
    return m.mapValues { (_, v) -> Scale.color(v).copy(alpha = 0.75f) }
}

/** P 波（青）・S 波（赤）の円 */
fun EewOverlay(scope: DrawScope, tx: MapTx, e: Eew, now: Long) = with(scope) {
    if (!e.hasHypo) return@with
    val c = tx.ll(e.lat, e.lon)
    val origin = e.originTime
    if (origin != null && !e.isCancel) {
        val (p, s) = TravelTime.radii(max(0, e.depth), now - origin)
        p?.let { drawCircle(Color(0xFF4DA3FF), tx.km(it), c, style = Stroke(width = 4f)) }
        s?.let {
            drawCircle(Color(0x33FF3B30), tx.km(it), c)
            drawCircle(Color(0xFFFF3B30), tx.km(it), c, style = Stroke(width = 5f))
        }
    }
    hypoMark(c, 16f)
    homeMark(tx)
}
