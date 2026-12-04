package com.tamagoboro.kyoshin.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.tamagoboro.kyoshin.alert.EewActivity
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.core.Realtime
import com.tamagoboro.kyoshin.data.AppDatabase
import com.tamagoboro.kyoshin.data.Eew
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.data.Tsunami
import com.tamagoboro.kyoshin.data.gradeLabel
import com.tamagoboro.kyoshin.geo.Prefs
import com.tamagoboro.kyoshin.net.Kmoni
import kotlinx.coroutines.delay
import java.util.Locale

val SeriesColors = listOf(Color(0xFFFFB86B), Color(0xFF7CB7FF), Color(0xFFB5E48C))

@Composable
fun MonitorScreen() {
    val context = LocalContext.current
    LifecycleStartEffect(Unit) {
        Realtime.acquire()
        onStopOrDispose { Realtime.release() }
    }
    val stations = remember { Kmoni.stations(context) }
    val frame by Realtime.frame.collectAsState()
    val eews by Hub.eews.collectAsState()
    val tsunami by Hub.tsunami.collectAsState()
    val latest by AppDatabase.get(context).quakes().recent(1).collectAsState(initial = emptyList())
    val v by Settings.version.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(eews.isNotEmpty()) {
        while (eews.isNotEmpty()) { now = System.currentTimeMillis(); delay(100) }
    }
    val eew = eews.firstOrNull()
    val activeTsunami = tsunami?.takeIf { !it.cancelled && it.areas.isNotEmpty() && System.currentTimeMillis() - (it.issueTime ?: 0) < 24 * 3600_000L }
    val strokes = remember(activeTsunami) { tsunamiStrokes(activeTsunami) }
    val recentQuake = latest.firstOrNull()?.takeIf { System.currentTimeMillis() - it.time < 3 * 3600_000L && it.lat > -100 }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val map: @Composable (Modifier) -> Unit = { m ->
            Box(m) {
                JapanMapView(
                    modifier = Modifier.fillMaxSize(),
                    key = "monitor",
                    prefFill = eew?.let { eewPrefFill(it) } ?: emptyMap(),
                    prefStroke = strokes,
                    onLongPress = { lat, lon -> Settings.homeLat = lat; Settings.homeLon = lon },
                ) { tx ->
                    kmoniDots(tx, stations, frame)
                    recentQuake?.let { q -> if (eew == null) hypoMark(tx.ll(q.lat, q.lon), 10f, Color(0xFFFFD43B)) }
                    if (eew != null) EewOverlay(this, tx, eew, now) else homeMark(tx)
                }
                Column(Modifier.statusBarsPadding().padding(8.dp)) {
                    if (eew != null) EewBanner(eew, now) {
                        context.startActivity(Intent(context, EewActivity::class.java))
                    }
                    if (activeTsunami != null) TsunamiBanner(activeTsunami)
                }
                if (Settings.showKmoniLegend.also { v.hashCode() }) {
                    Legend(Modifier.align(Alignment.BottomStart).padding(8.dp))
                }
            }
        }
        if (landscape) {
            Row(Modifier.fillMaxSize()) {
                map(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(8.dp)) { Panel() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                map(Modifier.weight(1f).fillMaxWidth())
                Column(Modifier.fillMaxWidth().height(230.dp).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp)) { Panel() }
            }
        }
    }
}

fun tsunamiStrokes(t: Tsunami?): Map<String, Color> {
    t ?: return emptyMap()
    val rank = mapOf("MajorWarning" to 3, "Warning" to 2, "Watch" to 1)
    val m = HashMap<String, Int>()
    t.areas.forEach { a -> Prefs.prefsOf(a.name).forEach { p -> m[p] = maxOf(m[p] ?: 0, rank[a.grade] ?: 0) } }
    return m.mapValues { (_, r) ->
        when (r) {
            3 -> Color(0xFFC800FF)
            2 -> Color(0xFFFF2800)
            1 -> Color(0xFFFFF000)
            else -> Color(0xFF64B5F6)
        }
    }
}

@Composable
private fun Panel() {
    val frame by Realtime.frame.collectAsState()
    val status by Realtime.status.collectAsState()
    val latency by Realtime.latency.collectAsState()
    val nearby by Realtime.nearby.collectAsState()
    val recording by Realtime.recording.collectAsState()
    val ws by Hub.wsInfo.collectAsState()
    val context = LocalContext.current
    val stations = remember { Kmoni.stations(context) }
    val v by Settings.version.collectAsState()

    Row(verticalAlignment = Alignment.CenterVertically) {
        val f = frame
        Column(Modifier.weight(1f)) {
            Text(
                if (f != null) "強震モニタ ${JstTime.hms(f.time)}" else "強震モニタ",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "$status（遅れ ${String.format(Locale.JAPAN, "%.1f", latency / 1000.0)}秒）" + if (recording) " ●録画中" else "",
                fontSize = 11.sp, color = if (recording) Color(0xFFFF6B6B) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("地震情報：$ws", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (f != null && f.maxIndex >= 0) {
            Column(horizontalAlignment = Alignment.End) {
                Text("最大", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    String.format(Locale.JAPAN, "%.1f", f.max),
                    fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Scale.realtimeColor(f.max.toDouble()),
                )
                stations.getOrNull(f.maxIndex)?.let { Text("${it.pref} ${it.name}", fontSize = 11.sp) }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        if (Settings.hasHome.also { v.hashCode() }) "近くの観測点（直近${Realtime.HISTORY}秒）" else "近くの観測点（地図を長押しで自分の場所を登録）",
        fontSize = 12.sp, fontWeight = FontWeight.Bold,
    )
    nearby.forEachIndexed { i, n ->
        val last = n.history.last()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(SeriesColors[i % 3], RoundedCornerShape(5.dp)))
            Spacer(Modifier.width(6.dp))
            Text("${n.station.name}（${n.distKm.toInt()}km）", fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(
                if (last.isNaN()) "-" else String.format(Locale.JAPAN, "%.1f", last),
                fontSize = 13.sp, fontWeight = FontWeight.Bold,
                color = if (last.isNaN()) Color.Gray else Scale.realtimeColor(last.toDouble()),
            )
        }
    }
    HistoryChart(nearby.map { it.history }, Modifier.fillMaxWidth().height(110.dp).padding(top = 4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = Settings.keepScreenOn, onClick = { Settings.keepScreenOn = !Settings.keepScreenOn }, label = { Text("画面を消さない", fontSize = 12.sp) })
        FilterChip(selected = Settings.showKmoniLegend, onClick = { Settings.showKmoniLegend = !Settings.showKmoniLegend }, label = { Text("凡例", fontSize = 12.sp) })
    }
}

/** 直近の計測震度の折れ線グラフ */
@Composable
fun HistoryChart(series: List<FloatArray>, modifier: Modifier) {
    val grid = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Canvas(modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        val minV = -3f; val maxV = 7f
        fun y(v: Float) = size.height - (v - minV) / (maxV - minV) * size.height
        listOf(0f, 1f, 2f, 3f, 4f, 5f).forEach { g ->
            drawLine(grid, Offset(0f, y(g)), Offset(size.width, y(g)), strokeWidth = 1f)
        }
        series.forEachIndexed { si, data ->
            if (data.isEmpty()) return@forEachIndexed
            val path = Path()
            var started = false
            data.forEachIndexed { i, v ->
                val x = i * size.width / (data.size - 1).coerceAtLeast(1)
                if (v.isNaN()) { started = false; return@forEachIndexed }
                if (!started) { path.moveTo(x, y(v)); started = true } else path.lineTo(x, y(v))
            }
            drawPath(path, SeriesColors[si % 3], style = Stroke(width = 3f))
        }
    }
}

@Composable
private fun Legend(modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xAA000000)).padding(6.dp)) {
        Canvas(Modifier.width(120.dp).height(10.dp)) {
            val n = 50
            for (i in 0 until n) {
                val v = -3.0 + 10.0 * i / n
                drawRect(Scale.realtimeColor(v), Offset(size.width * i / n, 0f), Size(size.width / n + 1, size.height))
            }
        }
        Row(Modifier.width(120.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("-3", "0", "3", "5", "7").forEach { Text(it, fontSize = 9.sp, color = Color.White) }
        }
    }
}

@Composable
fun EewBanner(e: Eew, now: Long, onClick: () -> Unit) {
    val fc = homeForecast(e)
    val bg = if (e.isCancel) Color(0xFF4B5563) else if (e.isWarning) Color(0xFFB00020) else Color(0xFFB45309)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(bg).clickable(onClick = onClick).padding(10.dp),
    ) {
        Text(
            (if (e.isTest) "[テスト] " else "") + (if (e.isCancel) "緊急地震速報 取消" else if (e.isWarning) "緊急地震速報（警報）" else "緊急地震速報（予報）") +
                " 第${e.serial}報",
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
        )
        Text("${e.hypoName} ${e.magLabel} 深さ${e.depthLabel} 予想最大${Scale.longLabel(e.maxScale)}", color = Color.White, fontSize = 13.sp)
        if (fc != null && !e.isCancel) {
            val remain = (fc.sArrival - now) / 1000
            Text(
                (if (remain > 0) "自分の場所まで あと${remain}秒" else "自分の場所に到達") + "・推定${Scale.longLabel(fc.scale)}",
                color = Color(0xFFFFE066), fontWeight = FontWeight.Bold, fontSize = 14.sp,
            )
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
fun TsunamiBanner(t: Tsunami) {
    val c = when (t.maxGrade) { "MajorWarning" -> Color(0xFF8E24AA); "Warning" -> Color(0xFFD32F2F); else -> Color(0xFFB7950B) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c).padding(10.dp)) {
        Text("${gradeLabel(t.maxGrade)} 発表中", color = Color.White, fontWeight = FontWeight.Bold)
        Text(t.areas.take(5).joinToString("、") { it.name } + if (t.areas.size > 5) " など" else "", color = Color.White, fontSize = 12.sp)
    }
    Spacer(Modifier.height(6.dp))
}

