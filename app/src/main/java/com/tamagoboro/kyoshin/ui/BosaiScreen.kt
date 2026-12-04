package com.tamagoboro.kyoshin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.service.SafeMessage

@Composable
fun BosaiScreen() {
    val context = LocalContext.current
    val v by Settings.version.collectAsState()
    var editing by rememberSaveable { mutableStateOf(false) }
    var newItem by rememberSaveable { mutableStateOf("") }
    val list = Settings.checklist.also { v.hashCode() }
    val checked = Settings.checked

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            StatCard("地震のあとのチェックリスト（${checked.count { it in list }}/${list.size}）") {
                list.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            Settings.checked = if (item in checked) checked - item else checked + item
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = item in checked, onCheckedChange = {
                            Settings.checked = if (it) checked + item else checked - item
                        })
                        Text(item, modifier = Modifier.weight(1f))
                        if (editing) IconButton(onClick = { Settings.checklist = list - item }) { Icon(Icons.Filled.Close, "削除") }
                    }
                }
                if (editing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(newItem, { newItem = it }, label = { Text("項目を追加") }, modifier = Modifier.weight(1f), singleLine = true)
                        TextButton(onClick = {
                            if (newItem.isNotBlank()) { Settings.checklist = list + newItem.trim(); newItem = "" }
                        }) { Text("追加") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { Settings.checked = emptySet() }) { Text("チェックを外す") }
                    OutlinedButton(onClick = { editing = !editing }) { Text(if (editing) "編集を終わる" else "編集") }
                    if (editing) TextButton(onClick = { Settings.checklist = Settings.defaultChecklist }) { Text("初期に戻す") }
                }
            }
        }
        item {
            StatCard("家族に無事を伝える") {
                var msg by rememberSaveable { mutableStateOf(Settings.safeMessage) }
                OutlinedTextField(msg, { msg = it; Settings.safeMessage = it }, modifier = Modifier.fillMaxWidth(), label = { Text("送る文") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("位置情報（地図リンク）を付ける", modifier = Modifier.weight(1f), fontSize = 13.sp)
                    Switch(checked = Settings.safeAttachLocation, onCheckedChange = { Settings.safeAttachLocation = it })
                }
                Button(onClick = { SafeMessage.send(context) }, modifier = Modifier.fillMaxWidth()) { Text("無事を送る（LINE などを選ぶ）") }
                Text(
                    "現在地が取れないときは、設定で登録した場所の地図リンクを付けます。通知の「無事を送る」ボタンからも送れます。",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            StatCard("避難する場所") {
                Button(onClick = { SafeMessage.openShelterMap(context) }, modifier = Modifier.fillMaxWidth()) { Text("近くの避難所を地図で探す") }
                OutlinedButton(onClick = { SafeMessage.openHazardMap(context) }, modifier = Modifier.fillMaxWidth()) { Text("ハザードマップ（国土地理院）を開く") }
                Text("避難所は事前に自治体の指定を確認しておくと安心です。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            StatCard("揺れたときは") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        "まず身を守る：机の下にもぐる・頭を守る・物が落ちてこない場所へ",
                        "あわてて外に飛び出さない",
                        "揺れがおさまったら火の始末、出口の確保",
                        "海の近くで強い揺れ・長い揺れを感じたら、すぐ高い所へ",
                        "デマに注意。気象庁や自治体の情報を確認する",
                    ).forEach { Text("・$it", fontSize = 13.sp) }
                }
            }
        }
        item {
            Text(
                "このアプリは自分用です。緊急地震速報は端末標準の機能（エリアメール）もオンにしておいてください。",
                fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}
