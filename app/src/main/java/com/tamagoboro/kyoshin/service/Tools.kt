package com.tamagoboro.kyoshin.service

import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.widget.KmoniWidget
import java.util.concurrent.TimeUnit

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

/** 15 分ごとにウィジェットを更新する（最新の地震と、強震モニタの地図） */
class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { Hub.refreshHistory() }
        KmoniWidget.refresh(applicationContext, force = true)
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork("watchdog") // 以前の版の常駐見張り
            wm.enqueueUniquePeriodicWork(
                "widget",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WidgetWorker>(15, TimeUnit.MINUTES).build(),
            )
        }
    }
}
