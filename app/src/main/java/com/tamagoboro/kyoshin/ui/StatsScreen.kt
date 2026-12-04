package com.tamagoboro.kyoshin.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamagoboro.kyoshin.data.AppDatabase
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.QuakeEntity
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.geo.GeoUtil
import java.util.Locale
import kotlin.math.pow

class Swarm(val center: QuakeEntity, val count: Int, val maxMag: Double, val from: Long, val to: Long)

/** 群発地震：直近 7 日で、半径 30km 以内に 5 回以上 */
fun detectSwarms(all: List<QuakeEntity>, now: Long = System.currentTimeMillis()): List<Swarm> {
    val recent = all.filter { now - it.time < 7 * 86400_000L && it.lat > -100 && !it.id.startsWith("test-") }
    val used = HashSet<String>()
    val out = ArrayList<Swarm>()
    for (q in recent.sortedByDescending { it.mag }) {
        if (q.id in used) continue
        val near = recent.filter { it.id !in used && GeoUtil.distanceKm(q.lat, q.lon, it.lat, it.lon) <= 30 }
        if (near.size >= 5) {
            near.forEach { used.add(it.id) }
            out.add(Swarm(q, near.size, near.maxOf { it.mag }, near.minOf { it.time }, near.maxOf { it.time }))
        }
    }
    return out.sortedByDescending { it.count }
}

@Composable
fun StatsScreen(onOpenQuake: (String) -> Unit, onReplay: (Long) -> Unit) {
    val context = LocalContext.current
    val db = AppDatabase.get(context)
    val count by db.quakes().count().collectAsState(initial = 0)
    var all by remember { mutableStateOf<List<QuakeEntity>>(emptyList()) }
    LaunchedEffect(count) { all = db.quakes().all().filter { !it.id.startsWith("test-") } }
    val shakes by db.misc().shakes().collectAsState(initial = emptyList())
    val eews by db.misc().eews().collectAsState(initial = emptyList())
    var showHeat by rememberSaveable { mutableStateOf(true) }
    var heatDays by rememberSaveable { mutableStateOf(30) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            val felt = all.count { it.myScale >= 10 }
            val area = if (Settings.homePref.isEmpty()) "自分の地域（設定で登録）" else Settings.homePref + Settings.homeCity
            StatCard("記録した地震 ${all.size}件") {
                Text("$area で揺れた地震：$felt 回", fontWeight = FontWeight.Bold)
                val byScale = all.filter { it.myScale >= 10 }.groupBy { it.myScale }.toSortedMap()
                if (byScale.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                        byScale.forEach { (s, l) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                ScaleBadge(s, 30.dp, 12)
                                Text("${l.size}", fontSize = 12.sp)
                            }
                        }
                    }
                }
                Text("※ このアプリが受信・読み込みした地震だけを数えています", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            StatCard("月別の地震回数（震度1以上）") { MonthlyBars(all) }
        }
        item {
            StatCard("震源の多い地域") {
                val top = all.filter { it.hypoName.isNotEmpty() }.groupBy { it.hypoName }.mapValues { it.value.size }
                    .entries.sortedByDescending { it.value }.take(10)
                val mx = top.maxOfOrNull { it.value } ?: 1
                top.forEach { (name, c) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        Text(name, fontSize = 12.sp, modifier = Modifier.width(130.dp), maxLines = 1)
                        Canvas(Modifier.weight(1f).height(12.dp)) {
                            drawRect(Color(0xFF7CB7FF), size = Size(size.width * c / mx, size.height))
                        }
                        Text(" $c", fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            StatCard("震源の分布（ヒートマップ）") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7, 30, 365, 3650).forEach { d ->
                        FilterChip(selected = heatDays == d, onClick = { heatDays = d }, label = { Text(if (d >= 3650) "全部" else if (d == 365) "1年" else "${d}日") })
                    }
                    FilterChip(selected = showHeat, onClick = { showHeat = !showHeat }, label = { Text("表示") })
                }
                if (showHeat) {
                    val now = System.currentTimeMillis()
                    val pts = all.filter { it.lat > -100 && now - it.time < heatDays * 86400_000L }
                    JapanMapView(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(8.dp)), key = "heat") { tx ->
                        pts.forEach { q ->
                            val o = tx.ll(q.lat, q.lon)
                            if (!tx.visible(o)) return@forEach
                            val r = (6f + 2.2f.pow((q.mag.coerceAtLeast(1.0) - 1).toFloat())).coerceAtMost(60f)
                            drawCircle(Color(0x33FF5A1F), r, o)
                            drawCircle(Color(0x88FFB020), 2.5f, o)
                        }
                        homeMark(tx)
                    }
                    Text("${pts.size}件。円の大きさはマグニチュード", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            val swarms = detectSwarms(all)
            StatCard("群発地震の検知（直近7日・半径30km以内で5回以上）") {
                if (swarms.isEmpty()) Text("いまは検知していません", fontSize = 13.sp)
                swarms.forEach { s ->
                    Row(Modifier.fillMaxWidth().clickable { onOpenQuake(s.center.id) }.padding(vertical = 4.dp)) {
                        Text("${s.center.hypoName} 付近", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("${s.count}回 最大M${String.format(Locale.JAPAN, "%.1f", s.maxMag)}", fontSize = 12.sp)
                    }
                    Text("${JstTime.display(s.from)} 〜 ${JstTime.display(s.to)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            StatCard("強震モニタで記録した揺れ（${shakes.size}件）") {
                if (shakes.isEmpty()) Text("まだありません。モニター画面を開いているときや、常時監視中に揺れを検知すると自動で記録します。", fontSize = 12.sp)
            }
        }
        items(shakes, key = { "sh" + it.rowId }) { s ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface)
                    .clickable { onReplay(s.rowId) }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    String.format(Locale.JAPAN, "%.1f", s.maxIntensity),
                    color = Scale.realtimeColor(s.maxIntensity), fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.width(56.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(JstTime.displayFull(s.startTime), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("${s.note}・${s.frames}秒", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("再生 ▶", color = MaterialTheme.colorScheme.primary)
            }
        }
        item {
            StatCard("緊急地震速報の受信履歴") {
                if (eews.isEmpty()) Text("まだありません", fontSize = 12.sp)
                eews.distinctBy { it.eventId }.take(30).forEach { e ->
                    Text(
                        "${JstTime.display(e.receivedAt)} ${if (e.isTest) "[テスト] " else ""}${e.hypoName} " +
                            "${if (e.mag >= 0) "M" + String.format(Locale.JAPAN, "%.1f", e.mag) else ""} 予想${Scale.longLabel(e.maxScale)}" +
                            " ${if (e.isWarning) "警報" else "予報"}（${e.source}）",
                        fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun StatCard(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

@Composable
private fun MonthlyBars(all: List<QuakeEntity>) {
    val now = System.currentTimeMillis()
    val months = (11 downTo 0).map { i -> JstTime.ym(now - i * 30L * 86400_000L) }.distinct()
    val counts = months.map { m -> all.count { JstTime.ym(it.time) == m && it.maxScale >= 10 } }
    val mx = (counts.maxOrNull() ?: 0).coerceAtLeast(1)
    val bar = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val w = size.width / months.size
        counts.forEachIndexed { i, c ->
            val h = size.height * c / mx
            drawRect(bar, Offset(i * w + w * 0.15f, size.height - h), Size(w * 0.7f, h))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        months.forEachIndexed { i, m ->
            Text(
                m.takeLast(2).trimStart('0') + "\n" + counts[i],
                fontSize = 9.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}
