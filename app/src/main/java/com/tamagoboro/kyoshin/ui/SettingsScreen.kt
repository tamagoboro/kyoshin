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
        item { HealthCard() }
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
            StatCard("地震情報の通知") {
                Toggle("地震情報を通知する", Settings.notifyQuake) { Settings.notifyQuake = it }
                Text("全国でこの震度以上なら通知", fontSize = 13.sp)
                ScalePick(Settings.notifyMinScale) { Settings.notifyMinScale = it }
                Text("自分の地域でこの震度以上なら通知", fontSize = 13.sp)
                ScalePick(Settings.notifyMyAreaMinScale) { Settings.notifyMyAreaMinScale = it }
                Text("通知する都道府県（選ばなければ全国。震度5強以上は常に通知）", fontSize = 13.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Prefs.all.forEach { p ->
                        val sel = p in Settings.notifyPrefs
                        FilterChip(selected = sel, onClick = {
                            Settings.notifyPrefs = if (sel) Settings.notifyPrefs - p else Settings.notifyPrefs + p
                        }, label = { Text(p, fontSize = 12.sp) })
                    }
                }
                Toggle("津波予報を通知する", Settings.notifyTsunami) { Settings.notifyTsunami = it }
            }
        }
        item {
            StatCard("夜間モード") {
                Toggle("夜は大きい地震だけ音を鳴らす", Settings.nightEnabled) { Settings.nightEnabled = it }
                Text("時間帯：${hm(Settings.nightStart)} 〜 ${hm(Settings.nightEnd)}", fontSize = 13.sp)
                Slider(Settings.nightStart / 30f, { Settings.nightStart = it.toInt() * 30 }, valueRange = 0f..47f, steps = 46)
                Slider(Settings.nightEnd / 30f, { Settings.nightEnd = it.toInt() * 30 }, valueRange = 0f..47f, steps = 46)
                Text("夜間でも音を鳴らす震度", fontSize = 13.sp)
                ScalePick(Settings.nightMinScale) { Settings.nightMinScale = it }
            }
        }
        item {
            StatCard("緊急地震速報") {
                Toggle("緊急地震速報で知らせる", Settings.eewNotify) { Settings.eewNotify = it }
                Toggle("全画面で表示する", Settings.eewFullscreen) { Settings.eewFullscreen = it }
                Toggle("予報（強震モニタ）でも知らせる", Settings.eewForecast) { Settings.eewForecast = it }
                Text("この震度以上が予想されたら知らせる（自分の都道府県が対象なら常に）", fontSize = 13.sp)
                ScalePick(Settings.eewMinScale, withZero = true) { Settings.eewMinScale = it }
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + context.packageName)))
                    }
                }) { Text("全画面通知の許可を開く（Android 14 以降）") }
            }
        }
        item {
            StatCard("音・読み上げ") {
                Toggle("マナーモードでも鳴らす（アラーム音量で鳴らす）", Settings.bypassSilent) { Settings.bypassSilent = it }
                Toggle("読み上げる", Settings.tts) { Settings.tts = it }
                OutlinedButton(onClick = {
                    runCatching { context.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                }) { Text("おやすみモードを通す許可を開く") }
            }
        }
        item {
            StatCard("強震モニタ") {
                Toggle("近くで揺れたら知らせる（地点の登録が必要）", Settings.shakeNotify) { Settings.shakeNotify = it }
                Text("知らせる計測震度：${fmt(Settings.shakeThreshold, 1)}（震度${Scale.instrumentalLabel(Settings.shakeThreshold)}相当）", fontSize = 13.sp)
                Slider(Settings.shakeThreshold.toFloat(), { Settings.shakeThreshold = (Math.round(it * 2) / 2.0) }, valueRange = 0.5f..5f)
                Toggle("揺れを自動で録画する", Settings.recordShakes) { Settings.recordShakes = it }
                Text("録画を始める計測震度：${fmt(Settings.recordThreshold, 1)}（3地点以上）", fontSize = 13.sp)
                Slider(Settings.recordThreshold.toFloat(), { Settings.recordThreshold = (Math.round(it * 2) / 2.0) }, valueRange = 0.5f..4f)
            }
        }
        item {
            StatCard("常駐") {
                Toggle("アプリを閉じても地震情報を受信する", Settings.bgService) { Settings.bgService = it }
                Toggle("強震モニタも常時監視する（電池を多く使います）", Settings.bgKmoni) { Settings.bgKmoni = it }
                Toggle("常駐通知に今の揺れを表示", Settings.ongoingShake) { Settings.ongoingShake = it }
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName)))
                    }
                }) { Text("電池の最適化から外す") }
                Hint("止まってしまう場合は、電池の最適化から外してください。")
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


/** 動かない原因になりやすい許可・設定をまとめて確認する */
@Composable
fun HealthCard() {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    tick.hashCode()
    val nm = context.getSystemService(android.app.NotificationManager::class.java)
    val pm = context.getSystemService(android.os.PowerManager::class.java)
    val notif = androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
    val full = if (android.os.Build.VERSION.SDK_INT >= 34) nm.canUseFullScreenIntent() else true
    val battery = pm.isIgnoringBatteryOptimizations(context.packageName)
    val dnd = nm.isNotificationPolicyAccessGranted
    val pkg = Uri.parse("package:" + context.packageName)
    val items = listOf(
        Triple("通知", notif) { Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName) },
        Triple("全画面通知（緊急地震速報）", full) { Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg) },
        Triple("電池の最適化の対象外（常駐が止まらない）", battery) { Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg) },
        Triple("おやすみモード中も鳴らす", dnd) { Intent(AndroidSettings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) },
        Triple("自分の場所", Settings.hasHome) { null },
    )
    val ng = items.count { !it.second }
    StatCard(if (ng == 0) "状態チェック：すべてOK" else "状態チェック：${ng}件 要確認") {
        items.forEach { (label, ok, intent) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (ok) "✓" else "!", color = if (ok) androidx.compose.ui.graphics.Color(0xFF4CBF5F) else androidx.compose.ui.graphics.Color(0xFFFF6B6B), modifier = Modifier.padding(end = 8.dp))
                Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (!ok) {
                    val i = intent()
                    if (i != null) TextButton(onClick = { runCatching { context.startActivity(i) } }) { Text("設定する") }
                    else Text("下で登録", fontSize = 12.sp)
                }
            }
        }
    }
}
