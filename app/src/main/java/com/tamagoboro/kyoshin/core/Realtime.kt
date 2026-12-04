package com.tamagoboro.kyoshin.core

import android.content.Context
import com.tamagoboro.kyoshin.alert.Notifier
import com.tamagoboro.kyoshin.data.AppDatabase
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.data.ShakeRecord
import com.tamagoboro.kyoshin.geo.GeoUtil
import com.tamagoboro.kyoshin.net.Kmoni
import com.tamagoboro.kyoshin.net.Station
import com.tamagoboro.kyoshin.widget.WidgetState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class Frame(val time: Long, val values: FloatArray, val fetchedAt: Long) {
    val maxIndex: Int
    val max: Float

    init {
        var mi = -1
        var m = -10f
        values.forEachIndexed { i, v -> if (!v.isNaN() && v > m) { m = v; mi = i } }
        maxIndex = mi; max = m
    }
}

/** 強震モニタの画像を 1 秒ごとに読み取る。画面表示中か、設定で常時監視を ON にしたときだけ動く */
object Realtime {
    private lateinit var app: Context
    private val users = AtomicInteger(0)
    private var job: Job? = null

    private val _frame = MutableStateFlow<Frame?>(null)
    val frame: StateFlow<Frame?> = _frame
    private val _status = MutableStateFlow("停止中")
    val status: StateFlow<String> = _status
    private val _latency = MutableStateFlow(0L)
    val latency: StateFlow<Long> = _latency
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    /** 自分の近くの観測点と、その直近 180 秒の値 */
    class Nearby(val station: Station, val distKm: Double, val history: FloatArray)
    private val _nearby = MutableStateFlow<List<Nearby>>(emptyList())
    val nearby: StateFlow<List<Nearby>> = _nearby
    const val HISTORY = 180

    // 録画
    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording
    private val preRoll = ArrayDeque<Frame>()
    private var rec: MutableList<Frame>? = null
    private var quietCount = 0
    private var lastShakeNotify = 0L
    private var lastBigNotify = 0L
    private var lastWidget = 0L

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun acquire() {
        if (users.incrementAndGet() == 1) start()
    }

    fun release() {
        if (users.decrementAndGet() <= 0) {
            users.set(0)
            stop()
        }
    }

    private fun start() {
        if (job?.isActive == true) return
        _running.value = true
        job = Hub.scope.launch(Dispatchers.IO) {
            Kmoni.stations(app)
            if (!Kmoni.syncTime()) _status.value = "時刻合わせに失敗（推定で取得します）"
            var lastTime = 0L
            var fails = 0
            while (isActive) {
                val loopStart = System.currentTimeMillis()
                if (loopStart - Kmoni.lastSync > 10 * 60_000L || fails >= 5) {
                    Kmoni.syncTime(); fails = 0
                }
                val t = Kmoni.currentImageTime()
                if (t != lastTime) {
                    val values = Kmoni.fetchIntensities(app, t)
                    if (values != null) {
                        lastTime = t
                        fails = 0
                        val f = Frame(t, values, System.currentTimeMillis())
                        _frame.value = f
                        _latency.value = f.fetchedAt - t
                        _status.value = "受信中"
                        onFrame(f)
                    } else {
                        fails++
                        _status.value = "画像を取得できません（$fails）"
                    }
                    // 強震モニタの緊急地震速報（予報も含む）
                    Kmoni.fetchEew(t)?.let { e -> Hub.onEew(e) }
                }
                val spent = System.currentTimeMillis() - loopStart
                delay((1000 - spent).coerceIn(100, 1000))
            }
        }
    }

    private fun stop() {
        job?.cancel()
        job = null
        _running.value = false
        _status.value = "停止中"
        finishRecording()
    }

    private var nearbyFor = ""

    private fun updateNearby(f: Frame) {
        val st = Kmoni.stations(app)
        val lat = if (Settings.hasHome) Settings.homeLat else 35.681
        val lon = if (Settings.hasHome) Settings.homeLon else 139.767
        val key = "$lat,$lon"
        var list = _nearby.value
        if (key != nearbyFor || list.isEmpty()) {
            nearbyFor = key
            list = st.map { it to GeoUtil.distanceKm(lat, lon, it.lat, it.lon) }
                .sortedBy { it.second }.take(3)
                .map { (s, d) -> Nearby(s, d, FloatArray(HISTORY) { Float.NaN }) }
        }
        list = list.map { n ->
            val h = n.history.copyOfRange(1, HISTORY) + floatArrayOf(f.values[n.station.index])
            Nearby(n.station, n.distKm, h)
        }
        _nearby.value = list
    }

    private fun onFrame(f: Frame) {
        updateNearby(f)
        val st = Kmoni.stations(app)
        val now = System.currentTimeMillis()

        // 自分の近くの揺れ
        val near = _nearby.value.mapNotNull { n -> n.history.last().takeIf { !it.isNaN() } }.maxOrNull()
        if (Settings.shakeNotify && Settings.hasHome && near != null && near >= Settings.shakeThreshold && now - lastShakeNotify > 90_000) {
            lastShakeNotify = now
            Notifier.onNearbyShake(app, near.toDouble(), _nearby.value.first().station.name)
        }
        // 全国で強い揺れ（震度5弱相当以上を 2 地点以上）
        val strong = f.values.count { !it.isNaN() && it >= 4.5f }
        if (Settings.shakeNotify && strong >= 2 && now - lastBigNotify > 180_000) {
            lastBigNotify = now
            val s = st.getOrNull(f.maxIndex)
            Notifier.onStrongShake(app, f.max.toDouble(), s?.let { "${it.pref}${it.name}" } ?: "")
        }
        Hub.scope.launch { com.tamagoboro.kyoshin.widget.KmoniWidget.refresh(app) }
        if (now - lastWidget > 30_000) {
            lastWidget = now
            WidgetState.setShake(app, f, st.getOrNull(f.maxIndex))
            if (Settings.ongoingShake) Notifier.updateOngoing(app, f, st.getOrNull(f.maxIndex))
        }

        // 録画
        if (!Settings.recordShakes) return
        val th = Settings.recordThreshold.toFloat()
        val triggered = f.values.count { !it.isNaN() && it >= th }
        val r = rec
        if (r == null) {
            preRoll.addLast(f)
            while (preRoll.size > 10) preRoll.removeFirst()
            if (triggered >= 3) {
                rec = preRoll.toMutableList()
                preRoll.clear()
                quietCount = 0
                _recording.value = true
            }
        } else {
            r.add(f)
            val active = f.values.count { !it.isNaN() && it >= th - 0.5f }
            quietCount = if (active < 3) quietCount + 1 else 0
            if (quietCount >= 20 || r.size >= 600) finishRecording()
        }
    }

    private fun finishRecording() {
        val r = rec ?: return
        rec = null
        _recording.value = false
        if (r.size < 15) return
        Hub.scope.launch(Dispatchers.IO) { save(r) }
    }

    private suspend fun save(frames: List<Frame>) {
        val st = Kmoni.stations(app)
        val dir = File(app.filesDir, "shakes").apply { mkdirs() }
        val file = File(dir, "${frames.first().time}.bin")
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(st.size)
            out.writeInt(frames.size)
            frames.forEach { f ->
                out.writeLong(f.time)
                val b = ByteArray(st.size) { i -> encode(f.values[i]) }
                out.write(b)
            }
        }
        val peak = frames.maxBy { it.max }
        val s = st.getOrNull(peak.maxIndex)
        AppDatabase.get(app).misc().insertShake(
            ShakeRecord(
                startTime = frames.first().time,
                endTime = frames.last().time,
                maxIntensity = peak.max.toDouble(),
                centerLat = s?.lat ?: 0.0,
                centerLon = s?.lon ?: 0.0,
                frames = frames.size,
                file = file.name,
                note = s?.let { "${it.pref} ${it.name}" } ?: "",
            ),
        )
    }

    private fun encode(v: Float): Byte = if (v.isNaN()) 255.toByte() else ((v + 3f) * 20f).toInt().coerceIn(0, 254).toByte()
    private fun decode(b: Byte): Float { val u = b.toInt() and 0xFF; return if (u == 255) Float.NaN else u / 20f - 3f }

    /** 録画ファイルを読み込む */
    fun load(context: Context, name: String): List<Frame> {
        val file = File(File(context.filesDir, "shakes"), name)
        if (!file.exists()) return emptyList()
        return DataInputStream(file.inputStream().buffered()).use { inp ->
            val n = inp.readInt()
            val count = inp.readInt()
            (0 until count).map {
                val t = inp.readLong()
                val b = ByteArray(n)
                inp.readFully(b)
                Frame(t, FloatArray(n) { i -> decode(b[i]) }, t)
            }
        }
    }

    fun deleteFile(context: Context, name: String) {
        File(File(context.filesDir, "shakes"), name).delete()
    }
}
