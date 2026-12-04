package com.tamagoboro.kyoshin.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.geo.Prefs
import com.tamagoboro.kyoshin.service.SafeMessage
import java.util.Locale

@Composable
fun SettingsScreen(onDev: () -> Unit) {
    val context = LocalContext.current
    val v by Settings.version.collectAsState()
    v.hashCode()
    LaunchedEffect(Settings.widgetArea, Settings.palette) {
        com.tamagoboro.kyoshin.widget.KmoniWidget.refresh(context, force = true)
    }

    var locStatus by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val useLocation: () -> Unit = {
        locStatus = "位置を調べています…"
        SafeMessage.currentLocation(context) { l ->
            if (l == null) {
                locStatus = "位置が分かりませんでした（位置情報をオンにしてください）"
            } else {
                Settings.homeLat = l.first; Settings.homeLon = l.second
                locStatus = "登録しました"
                scope.launch {
                    val r = withContext(Dispatchers.IO) { SafeMessage.reverse(context, l.first, l.second) }
                    if (r != null) {
                        if (r.first in Prefs.all) Settings.homePref = r.first
                        if (r.second.isNotEmpty()) Settings.homeCity = r.second
                        locStatus = "登録しました（${r.first}${r.second}）"
                    }
                }
            }
        }
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) useLocation()
        else context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            StatCard("自分の場所") {
                PrefPicker(Settings.homePref, allowEmpty = true, label = "都道府県") { Settings.homePref = it }
                var city by remember(Settings.homeCity.isEmpty()) { mutableStateOf(Settings.homeCity) }
                LaunchedEffect(Settings.homeCity) { if (city.trim() != Settings.homeCity) city = Settings.homeCity }
                OutlinedTextField(
                    city, { city = it; Settings.homeCity = it.trim() },
                    label = { Text("市区町村（例：横浜市、宮古島市）") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (Settings.hasHome) "地点：北緯${fmt(Settings.homeLat, 3)} 東経${fmt(Settings.homeLon, 3)}" else "地点：未設定（到達カウントダウンに使います）",
                    fontSize = 13.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (granted) useLocation() else askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }) { Text("現在地を使う") }
                    Text(locStatus, fontSize = 12.sp)
                }
                Hint("モニター画面の地図を長押ししても登録できます。現在地を使うには位置情報の権限を許可してください。")
                if (Settings.hasHome) {
                    JapanMapView(
                        Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(8.dp)),
                        key = "home",
                        focus = MapFocus(Settings.homeLat, Settings.homeLon, 3f),
                        onLongPress = { lat, lon -> Settings.homeLat = lat; Settings.homeLon = lon },
                    ) { tx -> homeMark(tx) }
                }
            }
        }
        item {
            StatCard("強震モニタ") {
                Toggle("揺れを自動で録画する", Settings.recordShakes) { Settings.recordShakes = it }
                Text("録画を始める計測震度：${fmt(Settings.recordThreshold, 1)}（3地点以上）", fontSize = 13.sp)
                Slider(Settings.recordThreshold.toFloat(), { Settings.recordThreshold = (Math.round(it * 2) / 2.0) }, valueRange = 0.5f..4f)
            }
        }
        item {
            StatCard("見た目") {
                Text("テーマ", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("dark" to "ダーク", "light" to "ライト", "system" to "端末に合わせる").forEach { (k, l) ->
                        FilterChip(selected = Settings.theme == k, onClick = { Settings.theme = k }, label = { Text(l) })
                    }
                }
                Text("地図の配色", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("標準", "明るい", "高コントラスト").forEachIndexed { i, l ->
                        FilterChip(selected = Settings.palette == i, onClick = { Settings.palette = i }, label = { Text(l) })
                    }
                }
                Text("強震モニタのウィジェットの範囲", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("全国", "自分の周り").forEachIndexed { i, l ->
                        FilterChip(selected = Settings.widgetArea == i, onClick = { Settings.widgetArea = i }, label = { Text(l) })
                    }
                }
                Toggle("モニター画面を消さない", Settings.keepScreenOn) { Settings.keepScreenOn = it }
                Hint("地図は端末に入っているので、電波がなくても表示できます。横向きにするとモニター専用のレイアウトになります。")
            }
        }
        item {
            StatCard("その他") {
                TextButton(onClick = onDev) { Text("開発者向け（ログ・テスト）") }
                Hint(
                    "データ：P2P地震情報（気象庁の情報を配信）、強震モニタ（防災科学技術研究所）。" +
                        "地図：地球地図日本（国土地理院）。観測点の位置と色の変換方法は KyoshinEewViewer for ingen / KyoshinMonitorLib（MIT License）を参考にしています。" +
                        "推定震度・到達時間は目安です。",
                )
            }
        }
    }
}

private fun fmt(d: Double, n: Int) = String.format(Locale.JAPAN, "%.${n}f", d)
private fun hm(m: Int) = String.format(Locale.JAPAN, "%d:%02d", m / 60 % 24, m % 60)

@Composable
fun Hint(text: String) {
    Text(text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
fun ScalePick(value: Int, withZero: Boolean = false, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (if (withZero) listOf(0) + Scale.codes else Scale.codes).forEach { s ->
            FilterChip(selected = value == s, onClick = { onPick(s) }, label = { Text(if (s == 0) "すべて" else Scale.label(s)) })
        }
    }
}
