package com.tamagoboro.kyoshin.alert

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.data.Eew
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.ui.EewOverlay
import com.tamagoboro.kyoshin.ui.JapanMapView
import com.tamagoboro.kyoshin.ui.KyoshinTheme
import com.tamagoboro.kyoshin.ui.MapFocus
import com.tamagoboro.kyoshin.ui.eewPrefFill
import com.tamagoboro.kyoshin.ui.homeForecast
import kotlinx.coroutines.delay

/** 緊急地震速報の全画面表示。ロック画面の上にも出す */
class EewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            KyoshinTheme {
                val eews by Hub.eews.collectAsState()
                val e = eews.firstOrNull()
                Box(Modifier.fillMaxSize().background(Color(0xFF14070A))) {
                    if (e == null) {
                        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
                            Text("現在、緊急地震速報は出ていません", color = Color.White, fontSize = 20.sp)
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = { finish() }) { Text("閉じる") }
                        }
                    } else {
                        EewScreen(e, onClose = { AlarmSound.stop(); Speaker.stop(); finish() })
                    }
                }
            }
        }
    }
}

@Composable
private fun EewScreen(e: Eew, onClose: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(100) }
    }
    val fc = homeForecast(e)
    val bg = when {
        e.isCancel -> Color(0xFF374151)
        e.isWarning -> Color(0xFFB00020)
        else -> Color(0xFFB45309)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(Modifier.fillMaxWidth().background(bg).padding(16.dp)) {
            Text(
                (if (e.isTest) "[テスト] " else "") + if (e.isCancel) "取り消されました" else if (e.isWarning) "緊急地震速報（警報）" else "緊急地震速報（予報）",
                color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                "${e.hypoName}  ${e.magLabel}  深さ${e.depthLabel}  第${e.serial}報${if (e.isFinal) "（最終）" else ""}${if (e.isAssumed) " 仮定震源" else ""}",
                color = Color.White, fontSize = 15.sp,
            )
            Text("情報元：${e.source}", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("予想最大震度", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                Text(Scale.longLabel(e.maxScale), color = Scale.color(e.maxScale), fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1.3f)) {
                if (fc == null) {
                    Text("自分の場所が未設定", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                    Text("設定で地点を登録すると\n到達までの秒数が出ます", color = Color.White, fontSize = 12.sp)
                } else {
                    val remain = ((fc.sArrival - now) / 1000.0)
                    Text("${Settings.homeCity.ifEmpty { "自分の場所" }}（${fc.distKm.toInt()}km）", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    Text(
                        if (remain > 0) "あと ${remain.toInt()} 秒" else "到達",
                        color = if (remain > 0) Color(0xFFFFE066) else Color(0xFFFF5A4F), fontSize = 30.sp, fontWeight = FontWeight.Bold,
                    )
                    Text("推定 ${Scale.longLabel(fc.scale)}（目安）", color = Scale.color(fc.scale), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        JapanMapView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            key = "eew",
            focus = if (e.hasHypo) MapFocus(e.lat, e.lon, 7f) else null,
            prefFill = eewPrefFill(e),
        ) { tx -> EewOverlay(this, tx, e, now) }
        Text(
            "身の安全を確保してください。机の下にもぐる・頭を守る・あわてて外に出ない。",
            color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(12.dp),
        )
        Button(
            onClick = onClose,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
        ) { Text("閉じる（音を止める）", fontSize = 16.sp) }
    }
}
