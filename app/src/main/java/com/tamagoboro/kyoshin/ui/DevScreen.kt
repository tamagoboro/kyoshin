package com.tamagoboro.kyoshin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.core.Realtime
import com.tamagoboro.kyoshin.data.AppDatabase
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.net.Kmoni
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val logs by AppDatabase.get(context).misc().logs().collectAsState(initial = emptyList())
    val connected by Hub.wsConnected.collectAsState()
    val info by Hub.wsInfo.collectAsState()
    val lastAt by Hub.lastMessageAt.collectAsState()
    val count by Hub.messageCount.collectAsState()
    val kStatus by Realtime.status.collectAsState()
    val latency by Realtime.latency.collectAsState()
    val v by Settings.version.collectAsState()
    var open by remember { mutableStateOf(-1L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("開発者向け") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "戻る") } },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                StatCard("接続状態") {
                    Text("WebSocket：${if (connected) "●" else "○"} $info")
                    Text("受信数：$count　最終受信：${if (lastAt > 0) "${(now - lastAt) / 1000}秒前" else "-"}")
                    Text("強震モニタ：$kStatus　遅れ ${String.format(Locale.JAPAN, "%.1f", latency / 1000.0)}秒")
                    Text("時刻補正：${Kmoni.offsetMs}ms　最終同期：${if (Kmoni.lastSync > 0) JstTime.hms(Kmoni.lastSync) else "-"}")
                    Toggle("テスト配信（P2P サンドボックス）に接続", Settings.sandbox.also { v.hashCode() }) { Settings.sandbox = it }
                    Hint("サンドボックスは約30秒ごとに過去の情報を流します（10分で切断→自動再接続）。")
                }
            }
            item {
                StatCard("テストデータを流す") {
                    Hint("画面の表示（速報バナー・地図・一覧）を確認できます。内容は架空のテストデータです。")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { Hub.injectTest(Samples.eew()) }) { Text("緊急地震速報") }
                        OutlinedButton(onClick = { Hub.injectTest(Samples.quake()) }) { Text("地震情報") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { Hub.injectTest(Samples.tsunami()) }) { Text("津波") }
                        OutlinedButton(onClick = { Hub.injectTest(Samples.tsunamiCancel()) }) { Text("津波解除") }
                        OutlinedButton(onClick = { Hub.clearEews() }) { Text("速報を消す") }
                    }
                }
            }
            item {
                Row {
                    Text("受信ログ（${logs.size}）", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { scope.launch { AppDatabase.get(context).misc().clearLogs() } }) { Text("消去") }
                }
            }
            items(logs, key = { it.rowId }) { l ->
                Column(Modifier.fillMaxWidth().clickable { open = if (open == l.rowId) -1 else l.rowId }.padding(vertical = 4.dp)) {
                    Text("${JstTime.displayFull(l.receivedAt)} [${l.code}] ${l.source}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(l.summary, fontSize = 13.sp)
                    if (open == l.rowId) {
                        Text(l.raw, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }
}

/** 架空のテストデータ */
object Samples {
    private fun now(offsetSec: Int = 0) =
        java.text.SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.JAPAN).apply { timeZone = JstTime.zone }
            .format(System.currentTimeMillis() + offsetSec * 1000L)

    private fun home(): Pair<Double, Double> =
        if (Settings.hasHome) Settings.homeLat to Settings.homeLon else 35.68 to 139.77

    fun eew(): String {
        val (lat, lon) = home()
        val pref = Settings.homePref.ifEmpty { "東京都" }
        return """{"code":556,"id":"test-eew-${System.currentTimeMillis()}","time":"${now()}","test":true,"cancelled":false,
            "issue":{"time":"${now()}","eventId":"test","serial":"1"},
            "earthquake":{"originTime":"${now(-3)}","arrivalTime":"${now(-1)}","condition":"",
              "hypocenter":{"name":"テスト震源","reduceName":"テスト","latitude":${String.format(Locale.US, "%.1f", lat - 0.9)},"longitude":${String.format(Locale.US, "%.1f", lon + 0.6)},"depth":30.0,"magnitude":6.8}},
            "areas":[{"pref":"$pref","name":"テスト地域","scaleFrom":50.0,"scaleTo":55.0,"kindCode":"10","arrivalTime":null}]}"""
    }

    fun quake(): String {
        val (lat, lon) = home()
        val pref = Settings.homePref.ifEmpty { "東京都" }
        val city = Settings.homeCity.ifEmpty { "千代田区" }
        return """{"code":551,"id":"test-q-${System.currentTimeMillis()}","time":"${now()}",
            "issue":{"source":"テスト","time":"${now()}","type":"DetailScale","correct":"None"},
            "earthquake":{"time":"${now(-120)}","hypocenter":{"name":"テスト震源","latitude":${String.format(Locale.US, "%.1f", lat - 0.9)},"longitude":${String.format(Locale.US, "%.1f", lon + 0.6)},"depth":30,"magnitude":6.8},
              "maxScale":55,"domesticTsunami":"Watch","foreignTsunami":"Unknown"},
            "points":[{"pref":"$pref","addr":"${city}テスト","isArea":false,"scale":45},
              {"pref":"$pref","addr":"テスト町","isArea":false,"scale":55},
              {"pref":"$pref","addr":"テスト村","isArea":false,"scale":40}],
            "comments":{"freeFormComment":"これはテストデータです"}}"""
    }

    fun tsunami(): String {
        val pref = Settings.homePref.ifEmpty { "千葉県" }
        return """{"code":552,"id":"test-t-${System.currentTimeMillis()}","time":"${now()}","cancelled":false,
            "issue":{"source":"テスト","time":"${now()}","type":"Focus"},
            "areas":[{"grade":"Warning","immediate":false,"name":"$pref","firstHeight":{"arrivalTime":"${now(1200)}"},"maxHeight":{"description":"３ｍ","value":3}},
              {"grade":"Watch","immediate":true,"name":"伊豆諸島","firstHeight":{"condition":"ただちに津波来襲と予測"},"maxHeight":{"description":"１ｍ","value":1}}]}"""
    }

    fun tsunamiCancel(): String =
        """{"code":552,"id":"test-tc-${System.currentTimeMillis()}","time":"${now()}","cancelled":true,"issue":{"source":"テスト","time":"${now()}","type":"Focus"},"areas":[]}"""
}
