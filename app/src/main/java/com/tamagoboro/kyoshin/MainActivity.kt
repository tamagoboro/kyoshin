package com.tamagoboro.kyoshin

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.service.MonitorService
import com.tamagoboro.kyoshin.ui.BosaiScreen
import com.tamagoboro.kyoshin.ui.DevScreen
import com.tamagoboro.kyoshin.ui.KyoshinTheme
import com.tamagoboro.kyoshin.ui.MonitorScreen
import com.tamagoboro.kyoshin.ui.QuakeDetailScreen
import com.tamagoboro.kyoshin.ui.QuakeListScreen
import com.tamagoboro.kyoshin.ui.SearchScreen
import com.tamagoboro.kyoshin.ui.SettingsScreen
import com.tamagoboro.kyoshin.ui.ShakeReplayScreen
import com.tamagoboro.kyoshin.ui.StatsScreen

class MainActivity : ComponentActivity() {
    private val navTab = mutableStateOf("")
    private val navQuake = mutableStateOf("")

    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readIntent(intent)
        if (Build.VERSION.SDK_INT >= 33) askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        Hub.startSocket()
        MonitorService.start(this)
        com.tamagoboro.kyoshin.service.Watchdog.schedule(this)
        setContent { KyoshinTheme { Root() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(i: Intent?) {
        i ?: return
        i.getStringExtra("tab")?.takeIf { it.isNotEmpty() }?.let { navTab.value = it }
        i.getStringExtra("quakeId")?.takeIf { it.isNotEmpty() }?.let { navQuake.value = it }
    }

    @Composable
    private fun Root() {
        var tab by rememberSaveable { mutableStateOf("monitor") }
        var quakeId by rememberSaveable { mutableStateOf("") }
        var sub by rememberSaveable { mutableStateOf("") } // search / replay:<id> / dev
        val v by Settings.version.collectAsState()

        LaunchedEffect(navTab.value, navQuake.value) {
            if (navTab.value.isNotEmpty()) { tab = navTab.value; sub = ""; navTab.value = "" }
            if (navQuake.value.isNotEmpty()) { quakeId = navQuake.value; navQuake.value = "" }
        }
        LaunchedEffect(v) {
            if (Settings.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Settings.bgService) MonitorService.start(this@MainActivity) else MonitorService.stop(this@MainActivity)
        }
        LifecycleResumeEffect(Unit) {
            Hub.startSocket()
            onPauseOrDispose { if (!Settings.bgService) Hub.stopSocket() }
        }

        BackHandler(enabled = quakeId.isNotEmpty() || sub.isNotEmpty() || tab != "monitor") {
            when {
                quakeId.isNotEmpty() -> quakeId = ""
                sub.isNotEmpty() -> sub = ""
                else -> tab = "monitor"
            }
        }

        if (quakeId.isNotEmpty()) {
            QuakeDetailScreen(quakeId, onBack = { quakeId = "" })
            return
        }
        when {
            sub == "search" -> { SearchScreen(onBack = { sub = "" }, onOpen = { quakeId = it }); return }
            sub == "dev" -> { DevScreen(onBack = { sub = "" }); return }
            sub.startsWith("replay:") -> { ShakeReplayScreen(sub.removePrefix("replay:").toLongOrNull() ?: 0L, onBack = { sub = "" }); return }
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar {
                    listOf(
                        Triple("monitor", "モニター", Icons.Filled.Home),
                        Triple("quake", "地震", Icons.Filled.List),
                        Triple("stats", "分析", Icons.Filled.Info),
                        Triple("bosai", "防災", Icons.Filled.Warning),
                        Triple("settings", "設定", Icons.Filled.Settings),
                    ).forEach { (k, label, icon) ->
                        NavigationBarItem(
                            selected = tab == k,
                            onClick = { tab = k },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) },
                        )
                    }
                }
            },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                when (tab) {
                    "monitor" -> MonitorScreen()
                    "quake" -> QuakeListScreen(onOpen = { quakeId = it }, onSearch = { sub = "search" })
                    "stats" -> StatsScreen(onOpenQuake = { quakeId = it }, onReplay = { sub = "replay:$it" })
                    "bosai" -> BosaiScreen()
                    else -> SettingsScreen(onDev = { sub = "dev" })
                }
            }
        }
    }
}
