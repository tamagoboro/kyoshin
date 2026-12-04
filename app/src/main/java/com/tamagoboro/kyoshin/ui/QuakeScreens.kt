package com.tamagoboro.kyoshin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.core.StationGeo
import com.tamagoboro.kyoshin.data.AppDatabase
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.P2PMessage
import com.tamagoboro.kyoshin.data.P2PParser
import com.tamagoboro.kyoshin.data.Quake
import com.tamagoboro.kyoshin.data.QuakeEntity
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.data.gradeLabel
import com.tamagoboro.kyoshin.geo.Prefs
import com.tamagoboro.kyoshin.net.P2PApi
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuakeListScreen(onOpen: (String) -> Unit, onSearch: () -> Unit) {
    val context = LocalContext.current
    val list by AppDatabase.get(context).quakes().recent(500).collectAsState(initial = emptyList())
    val tsunamis by AppDatabase.get(context).misc().tsunamis().collectAsState(initial = emptyList())
    var minScale by rememberSaveable { mutableStateOf(-1) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shown = list.filter { it.maxScale >= minScale || (minScale <= 0) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("地震情報") },
            actions = {
                IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, "過去の地震を検索") }
                IconButton(onClick = { scope.launch { loading = true; Hub.refreshHistory(); loading = false } }) {
                    Icon(Icons.Filled.Refresh, "更新")
                }
            },
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(-1 to "すべて", 10 to "1以上", 30 to "3以上", 40 to "4以上", 45 to "5弱以上", 55 to "6弱以上").forEach { (v, label) ->
                FilterChip(selected = minScale == v, onClick = { minScale = v }, label = { Text(label) })
            }
        }
        if (loading) Text("読み込み中…", Modifier.padding(12.dp))
        val latestT = tsunamis.firstOrNull()
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            if (latestT != null && !latestT.cancelled && System.currentTimeMillis() - latestT.issueTime < 24 * 3600_000L) {
                item {
                    val t = (P2PParser.parse(latestT.raw) as? P2PMessage.TsunamiMsg)?.tsunami
                    if (t != null) Column(Modifier.padding(8.dp)) { TsunamiBanner(t); TsunamiDetail(t) }
                }
            }
            if (shown.isEmpty()) item {
                Text("まだ地震情報がありません。右上の更新ボタンで直近の情報を読み込めます。", Modifier.padding(16.dp))
            }
            items(shown, key = { it.id }) { q -> QuakeRow(q) { onOpen(q.id) } }
        }
    }
}

@Composable
fun TsunamiDetail(t: com.tamagoboro.kyoshin.data.Tsunami) {
    t.areas.forEach { a ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(gradeLabel(a.grade), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(80.dp))
            Text(a.name, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(
                a.heightDesc + (a.arrival?.let { " " + JstTime.hms(it).take(5) } ?: if (a.immediate) " ただちに" else ""),
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
fun QuakeRow(q: QuakeEntity, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScaleBadge(q.maxScale)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(q.hypoName.ifEmpty { "震源調査中" } + if (q.id.startsWith("test-")) "（テスト）" else "", fontWeight = FontWeight.Bold)
            Text(
                JstTime.displayFull(q.time).dropLast(3) + "  " +
                    (if (q.mag >= 0) "M" + String.format(Locale.JAPAN, "%.1f", q.mag) else "M-") + "  " +
                    (if (q.depth < 0) "" else if (q.depth == 0) "ごく浅い" else "${q.depth}km"),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (q.myScale >= 0) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("地元", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ScaleBadge(q.myScale, size = 28.dp, fontSize = 12)
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuakeDetailScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var entity by remember { mutableStateOf<QuakeEntity?>(null) }
    var quake by remember { mutableStateOf<Quake?>(null) }
    val coords = remember { mutableStateMapOf<String, Pair<Double, Double>>() }
    var geoStatus by remember { mutableStateOf("") }
    LaunchedEffect(id) {
        val e = AppDatabase.get(context).quakes().byId(id)
        entity = e
        val q = e?.let { (P2PParser.parse(it.raw) as? P2PMessage.QuakeMsg)?.quake }
        quake = q
        if (q != null && q.points.isNotEmpty()) {
            coords.putAll(StationGeo.cached(context, q.points))
            geoStatus = "観測点の位置を調べています…"
            StationGeo.resolve(context, q.points) { found -> coords.putAll(found) }
            geoStatus = ""
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(entity?.hypoName?.ifEmpty { "地震情報" } ?: "地震情報") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "戻る") } },
            )
        },
    ) { pad ->
        val e = entity
        if (e == null) {
            Text("読み込み中…", Modifier.padding(pad).padding(16.dp))
            return@Scaffold
        }
        val q = quake
        val prefMax = q?.prefMax() ?: emptyMap()
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            item {
                JapanMapView(
                    modifier = Modifier.fillMaxWidth().height(340.dp),
                    key = "detail",
                    focus = if (e.lat > -100) MapFocus(e.lat, e.lon, 8f) else null,
                    prefFill = prefMax.mapValues { (_, v) -> Scale.color(v).copy(alpha = 0.35f) },
                ) { tx ->
                    val r = (tx.s / 14f).coerceIn(5f, 14f)
                    q?.points?.sortedBy { it.scale }?.forEach { p ->
                        val c = coords[StationGeo.key(p)] ?: return@forEach
                        val o = tx.ll(c.first, c.second)
                        if (!tx.visible(o)) return@forEach
                        drawCircle(Color.Black, r + 1.5f, o)
                        drawCircle(Scale.color(p.scale), r, o)
                    }
                    if (e.lat > -100) hypoMark(tx.ll(e.lat, e.lon), 14f)
                    homeMark(tx)
                }
            }
            item {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ScaleBadge(e.maxScale, 56.dp, 22)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(JstTime.displayFull(e.time) + " ごろ", fontWeight = FontWeight.Bold)
                            Text(
                                (if (e.mag >= 0) "M" + String.format(Locale.JAPAN, "%.1f", e.mag) else "M不明") + "  深さ " +
                                    (if (e.depth < 0) "不明" else if (e.depth == 0) "ごく浅い" else "${e.depth}km"),
                            )
                            if (e.lat > -100) Text("北緯${e.lat} 東経${e.lon}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    q?.let {
                        Spacer(Modifier.height(6.dp))
                        Text("${it.typeLabel}（${it.issueTime?.let { t -> JstTime.display(t) } ?: ""} 発表）  ${it.tsunamiLabel}", fontSize = 13.sp)
                        if (e.myScale >= 0) Text("${Settings.homePref}${Settings.homeCity}：${Scale.longLabel(e.myScale)}", fontWeight = FontWeight.Bold)
                        if (it.comment.isNotBlank()) Text(it.comment, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (geoStatus.isNotEmpty()) Text(geoStatus, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (q != null) {
                val groups = q.points.groupBy { it.scale }.toSortedMap(compareByDescending { it })
                groups.forEach { (scale, pts) ->
                    item(key = "s$scale") {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ScaleBadge(scale, 30.dp, 13)
                                Spacer(Modifier.width(8.dp))
                                Text("${Scale.longLabel(scale)}（${pts.size}地点）", fontWeight = FontWeight.Bold)
                            }
                            pts.groupBy { it.pref }.forEach { (pref, ps) ->
                                Text(
                                    "【$pref】" + ps.joinToString("　") { it.addr },
                                    fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    var since by rememberSaveable { mutableStateOf("") }
    var until by rememberSaveable { mutableStateOf("") }
    var minScale by rememberSaveable { mutableStateOf(30) }
    var minMag by rememberSaveable { mutableStateOf("") }
    var pref by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Quake>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("過去の地震を検索") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "戻る") } },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            item {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(since, { since = it.filter(Char::isDigit).take(8) }, label = { Text("いつから 20240101") },
                            modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(until, { until = it.filter(Char::isDigit).take(8) }, label = { Text("いつまで") },
                            modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(10, 30, 40, 45, 50, 55, 60, 70).forEach { s ->
                            FilterChip(selected = minScale == s, onClick = { minScale = s }, label = { Text("${Scale.label(s)}以上") })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(minMag, { minMag = it.filter { c -> c.isDigit() || c == '.' }.take(4) }, label = { Text("M以上") },
                            modifier = Modifier.width(110.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        PrefPicker(pref, allowEmpty = true, label = "都道府県", modifier = Modifier.weight(1f)) { pref = it }
                    }
                    Button(onClick = {
                        scope.launch {
                            status = "検索中…"
                            val r = P2PApi.search(P2PApi.Search(since, until, minScale, minMag.toDoubleOrNull(), null, pref))
                            if (r == null) { status = "検索できませんでした（回数制限：1分に10回まで）"; return@launch }
                            results = r.mapNotNull { (it as? P2PMessage.QuakeMsg)?.quake }
                            status = "${results.size}件" + if (results.size >= 100) "（最大100件まで表示）" else ""
                        }
                    }) { Text("検索") }
                    Text(status, fontSize = 12.sp)
                }
            }
            items(results, key = { it.id }) { q ->
                Row(
                    Modifier.fillMaxWidth().clickable { scope.launch { onOpen(Hub.importQuake(q)) } }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScaleBadge(q.maxScale)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(q.hypoName.ifEmpty { "不明" }, fontWeight = FontWeight.Bold)
                        Text((q.time?.let { JstTime.displayFull(it) } ?: "") + "  " + q.magLabel + "  " + q.depthLabel, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrefPicker(value: String, allowEmpty: Boolean, label: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = value.ifEmpty { if (allowEmpty) "指定なし" else "" },
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (allowEmpty) DropdownMenuItem(text = { Text("指定なし") }, onClick = { onPick(""); open = false })
            Prefs.all.forEach { p -> DropdownMenuItem(text = { Text(p) }, onClick = { onPick(p); open = false }) }
        }
    }
}
