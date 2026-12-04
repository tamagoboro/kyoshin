package com.tamagoboro.kyoshin

import android.app.Application
import com.tamagoboro.kyoshin.alert.Notifier
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.core.Realtime
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.geo.TravelTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class KyoshinApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        Notifier.createChannels(this)
        Hub.init(this)
        Realtime.init(this)
        Hub.scope.launch(Dispatchers.IO) { TravelTime.load(this@KyoshinApp) }
    }
}
