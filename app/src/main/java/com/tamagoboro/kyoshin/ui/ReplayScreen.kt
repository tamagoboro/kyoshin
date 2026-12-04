package com.tamagoboro.kyoshin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamagoboro.kyoshin.core.Frame
import com.tamagoboro.kyoshin.core.Realtime
import com.tamagoboro.kyoshin.data.AppDatabase
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.ShakeRecord
import com.tamagoboro.kyoshin.net.Kmoni
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** 記録した揺れを再生する */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShakeReplayScreen(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val stations = remember { Kmoni.stations(context) }
    var rec by remember { mutableStateOf<ShakeRecord?>(null) }
    var frames by remember { mutableStateOf<List<Frame>>(emptyList()) }
    var pos by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var speed by remember { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(id) {
        val r = AppDatabase.get(context).misc().shake(id)
        rec = r
        if (r != null) frames = withContext(Dispatchers.IO) { Realtime.load(context, r.file) }
    }
    LaunchedEffect(playing, frames, speed) {
        while (playing && frames.isNotEmpty()) {
            delay(1000L / speed)
            pos = if (pos + 1 >= frames.size) 0 else pos + 1
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("揺れの再生") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "戻る") } },
                actions = {
                    IconButton(onClick = {
                        val r = rec ?: return@IconButton
                        scope.launch {
                            AppDatabase.get(context).misc().deleteShake(r.rowId)
                            withContext(Dispatchers.IO) { Realtime.deleteFile(context, r.file) }
                            onBack()
                        }
                    }) { Icon(Icons.Filled.Delete, "削除") }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            val f = frames.getOrNull(pos)
            JapanMapView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                key = "replay",
                focus = rec?.let { MapFocus(it.centerLat, it.centerLon, 8f) },
            ) { tx ->
                kmoniDots(tx, stations, f)
                homeMark(tx)
            }
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f?.let { JstTime.displayFull(it.time) } ?: "読み込み中…", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (f != null && f.maxIndex >= 0) {
                        Text(
                            "最大 " + String.format(Locale.JAPAN, "%.1f", f.max) + "（" + (stations.getOrNull(f.maxIndex)?.name ?: "") + "）",
                            color = Scale.realtimeColor(f.max.toDouble()), fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (frames.size > 1) {
                    Slider(
                        value = pos.toFloat(),
                        onValueChange = { pos = it.toInt().coerceIn(0, frames.size - 1) },
                        valueRange = 0f..(frames.size - 1).toFloat(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { playing = !playing }) { Text(if (playing) "一時停止" else "再生") }
                    listOf(1, 2, 4).forEach { s -> FilterChip(selected = speed == s, onClick = { speed = s }, label = { Text("×$s") }) }
                    Text("${pos + 1}/${frames.size}秒", fontSize = 12.sp)
                }
            }
        }
    }
}
