package com.tamagoboro.kyoshin.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tamagoboro.kyoshin.alert.AlarmSound
import com.tamagoboro.kyoshin.alert.Notifier
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.core.Realtime
import com.tamagoboro.kyoshin.data.Settings
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** WebSocket をつなぎ続ける常駐サービス。設定で強震モニタの常時監視もここで行う */
class MonitorService : Service() {
    private var job: Job? = null
    private var kmoniHeld = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val n = Notifier.ongoing(this, "接続準備中")
        ServiceCompat.startForeground(
            this, Notifier.ID_ONGOING, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        Hub.startSocket()
        job = Hub.scope.launch {
            combine(Hub.wsInfo, Settings.version) { info, _ -> info }.collect { info ->
                Notifier.ongoingBase = info + if (Settings.bgKmoni) "・強震モニタ監視中" else ""
                Notifier.updateOngoing(this@MonitorService, null, null)
                val want = Settings.bgKmoni
                if (want && !kmoniHeld) { Realtime.acquire(); kmoniHeld = true }
                if (!want && kmoniHeld) { Realtime.release(); kmoniHeld = false }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        job?.cancel()
        if (kmoniHeld) { Realtime.release(); kmoniHeld = false }
        Hub.stopSocket()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            if (!Settings.bgService) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, MonitorService::class.java)) }
            Watchdog.schedule(context)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitorService::class.java))
        }
    }
}

/** 端末の再起動後に常駐を再開する */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MonitorService.start(context)
    }
}

/** 通知のボタン */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACT_STOP -> {
                Settings.bgService = false
                MonitorService.stop(context)
                AlarmSound.stop()
            }
            ACT_SAFE -> SafeMessage.send(context)
        }
    }

    companion object {
        const val ACT_STOP = "com.tamagoboro.kyoshin.STOP"
        const val ACT_SAFE = "com.tamagoboro.kyoshin.SAFE"
    }
}

/** 「無事です」を共有する */
object SafeMessage {
    fun text(context: Context): String {
        val loc = if (Settings.safeAttachLocation) location(context) else null
        return buildString {
            append(Settings.safeMessage)
            if (loc != null) append("\n現在地：https://maps.google.com/?q=${loc.first},${loc.second}")
            else if (Settings.safeAttachLocation && Settings.hasHome) append("\n登録地点：https://maps.google.com/?q=${Settings.homeLat},${Settings.homeLon}")
        }
    }

    fun send(context: Context) {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text(context))
        }
        val chooser = Intent.createChooser(share, "無事を伝える").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(chooser) }
    }

    fun location(context: Context): Pair<Double, Double>? = runCatching {
        val lm = context.getSystemService(LocationManager::class.java)
        var best: Location? = null
        for (p in lm.getProviders(true)) {
            @Suppress("MissingPermission")
            val l = lm.getLastKnownLocation(p) ?: continue
            if (best == null || l.time > best.time) best = l
        }
        best?.let { it.latitude to it.longitude }
    }.getOrNull()

    /** 今の位置を 1 回だけ取る（取れなければ最後に分かった位置） */
    fun currentLocation(context: Context, onResult: (Pair<Double, Double>?) -> Unit) {
        val lm = context.getSystemService(LocationManager::class.java)
        val last = location(context)
        try {
            val provider = when {
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                else -> null
            }
            if (provider == null || Build.VERSION.SDK_INT < 30) { onResult(last); return }
            var done = false
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            handler.postDelayed({ if (!done) { done = true; onResult(last) } }, 15_000)
            @Suppress("MissingPermission")
            lm.getCurrentLocation(provider, null, context.mainExecutor) { l ->
                if (done) return@getCurrentLocation
                done = true
                onResult(l?.let { it.latitude to it.longitude } ?: last)
            }
        } catch (e: SecurityException) {
            onResult(null)
        }
    }

    /** 座標から都道府県・市区町村を調べる */
    fun reverse(context: Context, lat: Double, lon: Double): Pair<String, String>? = runCatching {
        @Suppress("DEPRECATION")
        val a = android.location.Geocoder(context, java.util.Locale.JAPAN).getFromLocation(lat, lon, 1)?.firstOrNull() ?: return null
        val pref = a.adminArea ?: ""
        val city = a.locality ?: a.subAdminArea ?: ""
        pref to city
    }.getOrNull()

    fun openShelterMap(context: Context) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode("避難所"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(i) }.onFailure {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/避難所")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openHazardMap(context: Context) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://disaportal.gsi.go.jp/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** 15 分ごとに常駐が生きているか確認して、落ちていたら起こす */
class Watchdog(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (Settings.bgService) MonitorService.start(applicationContext)
        com.tamagoboro.kyoshin.widget.KmoniWidget.refresh(applicationContext, force = true)
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "watchdog",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<Watchdog>(15, TimeUnit.MINUTES).build(),
            )
        }
    }
}
