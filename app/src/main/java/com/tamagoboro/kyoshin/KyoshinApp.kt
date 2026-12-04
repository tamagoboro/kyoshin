package com.tamagoboro.kyoshin

import android.app.Application
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.core.Realtime
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.geo.TravelTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

class KyoshinApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        // 以前の版で作った通知チャンネルを消す
        runCatching {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            nm.notificationChannels.forEach { nm.deleteNotificationChannel(it.id) }
            nm.cancelAll()
        }
        Hub.init(this)
        Realtime.init(this)
        // アプリを開いている間だけ地震情報を受信する
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { Hub.startSocket() }
            override fun onStop(owner: LifecycleOwner) { Hub.stopSocket() }
        })
        Hub.scope.launch(Dispatchers.IO) {
            // 起動を速くするため、地図などの読み込みを先に始めておく
            TravelTime.load(this@KyoshinApp)
            com.tamagoboro.kyoshin.geo.JapanMap.load(this@KyoshinApp)
            com.tamagoboro.kyoshin.net.Kmoni.stations(this@KyoshinApp)
        }
    }
}
