package com.tamagoboro.kyoshin.core

import android.content.Context
import com.tamagoboro.kyoshin.alert.Notifier
import com.tamagoboro.kyoshin.data.AppDatabase
import com.tamagoboro.kyoshin.data.Eew
import com.tamagoboro.kyoshin.data.EewEntity
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.P2PMessage
import com.tamagoboro.kyoshin.data.P2PParser
import com.tamagoboro.kyoshin.data.Quake
import com.tamagoboro.kyoshin.data.QuakeEntity
import com.tamagoboro.kyoshin.data.RawLog
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.data.Tsunami
import com.tamagoboro.kyoshin.data.TsunamiEntity
import com.tamagoboro.kyoshin.data.gradeLabel
import com.tamagoboro.kyoshin.net.P2PApi
import com.tamagoboro.kyoshin.net.P2PSocket
import com.tamagoboro.kyoshin.widget.WidgetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** アプリ全体の状態と、受信した情報の処理をまとめた場所 */
object Hub {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var app: Context
    private val db get() = AppDatabase.get(app)

    // ---- 接続状態 ----
    private val _wsConnected = MutableStateFlow(false)
    val wsConnected: StateFlow<Boolean> = _wsConnected
    private val _wsInfo = MutableStateFlow("未接続")
    val wsInfo: StateFlow<String> = _wsInfo
    private val _lastMessageAt = MutableStateFlow(0L)
    val lastMessageAt: StateFlow<Long> = _lastMessageAt
    private val _messageCount = MutableStateFlow(0)
    val messageCount: StateFlow<Int> = _messageCount

    // ---- 緊急地震速報 ----
    private val _eews = MutableStateFlow<List<Eew>>(emptyList())
    /** いま有効な緊急地震速報（イベントごとに最新の1件） */
    val eews: StateFlow<List<Eew>> = _eews
    private val alertedEvents = HashMap<String, Int>()

    // ---- 津波 ----
    private val _tsunami = MutableStateFlow<Tsunami?>(null)
    val tsunami: StateFlow<Tsunami?> = _tsunami

    private var socket: P2PSocket? = null
    private val seen = LinkedHashSet<String>()
    private val mutex = Mutex()

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        // 古くなった緊急地震速報を消す
        scope.launch {
            while (true) {
                delay(1000)
                val now = System.currentTimeMillis()
                val keep = _eews.value.filter { e ->
                    val base = e.originTime ?: e.receivedAt
                    if (e.isTest && e.source == "テスト") now - e.receivedAt < 120_000
                    else now - maxOf(base, e.receivedAt - 60_000) < 180_000 && !(e.isCancel && now - e.receivedAt > 20_000)
                }
                if (keep.size != _eews.value.size) _eews.value = keep
            }
        }
        scope.launch {
            db.misc().latestTsunami().collect { t ->
                _tsunami.value = t?.let { P2PParser.parse(it.raw) as? P2PMessage.TsunamiMsg }?.tsunami
            }
        }
    }

    fun startSocket() {
        if (socket != null) return
        socket = P2PSocket(
            scope = scope,
            sandbox = { Settings.sandbox },
            onMessage = { text -> scope.launch { handleText(text, "WebSocket") } },
            onState = { c, info -> _wsConnected.value = c; _wsInfo.value = info },
        ).also { it.start() }
        scope.launch { refreshHistory() }
    }

    fun stopSocket() {
        socket?.stop()
        socket = null
    }

    /** 起動時などに直近の情報を取り込む（通知はしない） */
    suspend fun refreshHistory(): Boolean {
        val list = P2PApi.history(listOf(551, 552), limit = 100, sandbox = Settings.sandbox) ?: return false
        list.reversed().forEach { m -> handleMessage(m, "API", silent = true) }
        return true
    }

    suspend fun handleText(text: String, source: String) {
        val m = P2PParser.parse(text) ?: return
        handleMessage(m, source, silent = false)
    }

    suspend fun handleMessage(m: P2PMessage, source: String, silent: Boolean, test: Boolean = false) {
        mutex.withLock { handleLocked(m, source, silent, test) }
    }

    private suspend fun handleLocked(m: P2PMessage, source: String, silent: Boolean, test: Boolean) {
        _lastMessageAt.value = System.currentTimeMillis()
        _messageCount.value++
        if (m.id.isNotEmpty() && !test) {
            if (!seen.add(m.id)) return
            if (seen.size > 2000) seen.remove(seen.first())
        }
        if (m.code in listOf(551, 552, 554, 556) && !silent) {
            db.misc().insertLog(RawLog(0, System.currentTimeMillis(), source + if (test) "(テスト)" else "", m.code, summarize(m), m.raw))
            db.misc().trimLogs()
        }
        when (m) {
            is P2PMessage.QuakeMsg -> onQuake(m.quake, silent, test)
            is P2PMessage.TsunamiMsg -> onTsunami(m.tsunami, silent, test)
            is P2PMessage.EewMsg -> {
                if (!silent) onEew(m.eew)
            }
            is P2PMessage.Other -> {}
        }
    }

    fun summarize(m: P2PMessage): String = when (m) {
        is P2PMessage.QuakeMsg -> with(m.quake) { "$typeLabel $hypoName ${Scale.longLabel(maxScale)} $magLabel" }
        is P2PMessage.TsunamiMsg -> if (m.tsunami.cancelled) "津波予報 解除" else "津波 ${gradeLabel(m.tsunami.maxGrade)} ${m.tsunami.areas.size}区域"
        is P2PMessage.EewMsg -> with(m.eew) { "緊急地震速報 #$serial $hypoName ${Scale.longLabel(maxScale)}${if (isCancel) " 取消" else ""}" }
        is P2PMessage.Other -> "code ${m.code}"
    }

    fun eventKey(q: Quake): String = q.time?.let { JstTime.compact(it).take(12) } ?: q.id

    // ---------------- 地震情報 ----------------
    /** 検索結果などを保存して、詳細画面で開けるようにする */
    suspend fun importQuake(q: Quake): String {
        mutex.withLock { onQuake(q, silent = true, test = false) }
        return eventKey(q)
    }

    private suspend fun onQuake(q: Quake, silent: Boolean, test: Boolean) {
        val key = (if (test) "test-" else "") + eventKey(q)
        val old = db.quakes().byId(key)
        val my = q.scaleAt(Settings.homePref, Settings.homeCity)
        val hasPoints = q.points.isNotEmpty()
        val merged = QuakeEntity(
            id = key,
            eventKey = key,
            time = q.time ?: old?.time ?: System.currentTimeMillis(),
            issueTime = q.issueTime ?: System.currentTimeMillis(),
            issueType = q.issueType,
            hypoName = if (q.hasHypo || old == null) q.hypoName else old.hypoName,
            lat = if (q.hasHypo || old == null) q.lat else old.lat,
            lon = if (q.hasHypo || old == null) q.lon else old.lon,
            depth = if (q.hasHypo || old == null) q.depth else old.depth,
            mag = if (q.mag >= 0 || old == null) q.mag else old.mag,
            maxScale = maxOf(q.maxScale, if (hasPoints) -1 else (old?.maxScale ?: -1)),
            myScale = if (hasPoints) my else (old?.myScale ?: -1),
            raw = if (hasPoints || old == null) q.raw else old.raw,
        )
        if (old != null && (old.issueTime > merged.issueTime) && !test) return
        db.quakes().upsert(merged)
        if (!silent) {
            WidgetState.setQuake(app, merged)
            Notifier.onQuake(app, q, merged, test)
        } else if (old == null) {
            WidgetState.setQuakeIfNewer(app, merged)
        }
    }

    // ---------------- 津波 ----------------
    private suspend fun onTsunami(t: Tsunami, silent: Boolean, test: Boolean) {
        db.misc().upsertTsunami(TsunamiEntity((if (test) "test-" else "") + t.id.ifEmpty { "t" + t.issueTime }, t.issueTime ?: System.currentTimeMillis(), t.cancelled, t.maxGrade, t.raw))
        if (!silent) Notifier.onTsunami(app, t, test)
    }

    // ---------------- 緊急地震速報 ----------------
    fun onEew(e: Eew) {
        scope.launch {
            val now = System.currentTimeMillis()
            // 発生から 3 分以上たった速報は表示しない（強震モニタは終わった速報を返し続けることがある）
            val origin = e.originTime
            if (origin != null && now - origin > 180_000 && !e.isTest) return@launch
            val current = _eews.value
            val prev = current.firstOrNull { it.eventId == e.eventId && it.source == e.source }
            // 強震モニタは同じ報を毎秒返すので、新しい報（または取消）のときだけ処理する
            if (prev != null && (prev.serial > e.serial || (prev.serial == e.serial && prev.isCancel == e.isCancel))) return@launch
            // P2P（警報）と強震モニタ（予報含む）が同じ地震を伝えることがあるので、
            // 発生時刻が近く震源も近いものは同じイベントとしてまとめる
            val merged = current.filterNot { it.eventId == e.eventId || isSameQuake(it, e) } + e
            _eews.value = merged.sortedByDescending { it.receivedAt }
            db.misc().insertEew(
                EewEntity(0, e.eventId, e.serial, e.source, e.receivedAt, e.isWarning, e.isCancel, e.isTest, e.hypoName, e.mag, e.maxScale),
            )
            val lastScale = alertedEvents[e.eventId]
            val firstTime = lastScale == null && current.none { isSameQuake(it, e) }
            alertedEvents[e.eventId] = maxOf(lastScale ?: -1, e.maxScale)
            if (alertedEvents.size > 50) alertedEvents.remove(alertedEvents.keys.first())
            Notifier.onEew(app, e, firstTime = firstTime, escalated = lastScale != null && e.maxScale > lastScale && e.maxScale >= 45)
        }
    }

    private fun isSameQuake(a: Eew, b: Eew): Boolean {
        if (a.eventId == b.eventId) return true
        val ta = a.originTime ?: return false
        val tb = b.originTime ?: return false
        if (kotlin.math.abs(ta - tb) > 30_000) return false
        if (!a.hasHypo || !b.hasHypo) return true
        return com.tamagoboro.kyoshin.geo.GeoUtil.distanceKm(a.lat, a.lon, b.lat, b.lon) < 150
    }

    fun clearEews() { _eews.value = emptyList() }

    /** 開発者用：テストデータを流す */
    fun injectTest(json: String) {
        scope.launch {
            val m = P2PParser.parse(json) ?: return@launch
            if (m is P2PMessage.EewMsg) {
                val now = System.currentTimeMillis()
                // テストでは「いま発生した」ことにしてカウントダウンを確認できるようにする
                val e = m.eew.copy(source = "テスト", isTest = true, originTime = now - 3000, receivedAt = now, eventId = "test-" + now / 60000)
                _lastMessageAt.value = now
                db.misc().insertLog(RawLog(0, now, "テスト", 556, summarize(m), m.raw))
                onEew(e)
            } else {
                handleMessage(m, "テスト", silent = false, test = true)
            }
        }
    }
}
