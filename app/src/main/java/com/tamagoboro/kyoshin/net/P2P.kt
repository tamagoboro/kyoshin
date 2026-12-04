package com.tamagoboro.kyoshin.net

import com.tamagoboro.kyoshin.data.P2PMessage
import com.tamagoboro.kyoshin.data.P2PParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    fun get(url: String): String? = runCatching {
        client.newCall(Request.Builder().url(url).header("User-Agent", "kyoshin-android (personal use)").build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null
        }
    }.getOrNull()

    fun getBytes(url: String): ByteArray? = runCatching {
        client.newCall(Request.Builder().url(url).header("User-Agent", "kyoshin-android (personal use)").build()).execute().use { r ->
            if (r.isSuccessful) r.body?.bytes() else null
        }
    }.getOrNull()
}

/** P2P地震情報 JSON API v2 */
object P2PApi {
    private const val BASE = "https://api.p2pquake.net/v2"
    private const val SANDBOX = "https://api-v2-sandbox.p2pquake.net/v2"

    suspend fun history(codes: List<Int>, limit: Int = 100, offset: Int = 0, sandbox: Boolean = false): List<P2PMessage>? =
        withContext(Dispatchers.IO) {
            val c = codes.joinToString("&") { "codes=$it" }
            val text = Http.get("${if (sandbox) SANDBOX else BASE}/history?$c&limit=$limit&offset=$offset") ?: return@withContext null
            P2PParser.parseArray(text)
        }

    data class Search(
        val since: String = "",
        val until: String = "",
        val minScale: Int? = null,
        val minMag: Double? = null,
        val maxMag: Double? = null,
        val pref: String = "",
        val limit: Int = 100,
        val offset: Int = 0,
    )

    /** 過去の地震を検索（/jma/quake は 10 回/分 までなので、ボタンを押したときだけ呼ぶ） */
    suspend fun search(s: Search): List<P2PMessage>? = withContext(Dispatchers.IO) {
        val q = buildList {
            add("limit=${s.limit}")
            add("offset=${s.offset}")
            add("order=-1")
            add("quake_type=DetailScale")
            if (s.since.isNotBlank()) add("since_date=${s.since}")
            if (s.until.isNotBlank()) add("until_date=${s.until}")
            s.minScale?.let { add("min_scale=$it") }
            s.minMag?.let { add("min_magnitude=$it") }
            s.maxMag?.let { add("max_magnitude=$it") }
            if (s.pref.isNotBlank()) add("prefectures[]=" + URLEncoder.encode("${s.pref},10", "UTF-8"))
        }.joinToString("&")
        val text = Http.get("$BASE/jma/quake?$q") ?: return@withContext null
        P2PParser.parseArray(text)
    }
}

/**
 * P2P地震情報 WebSocket。切れたら自動で再接続する。
 * 回線が遅いと接続に数秒かかるので、接続中に別の接続を始めないようにしている。
 */
class P2PSocket(
    private val scope: CoroutineScope,
    private val sandbox: () -> Boolean,
    private val onMessage: (String) -> Unit,
    private val onState: (connected: Boolean, info: String) -> Unit,
) {
    @Volatile private var ws: WebSocket? = null
    private var job: Job? = null
    @Volatile private var connected = false
    @Volatile private var connectingSince = 0L
    @Volatile private var lastFail = 0L
    @Volatile private var backoff = 2000L
    @Volatile private var generation = 0
    @Volatile private var lastUrl = ""

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val now = System.currentTimeMillis()
                when {
                    connected -> {
                        // 設定でサンドボックスが切り替わったら繋ぎ直す
                        if (urlFor() != lastUrl) ws?.close(1000, "switch")
                    }
                    connectingSince != 0L && now - connectingSince < 20_000 -> Unit // 接続を待つ
                    now - lastFail < backoff -> Unit // 少し待ってから再接続
                    else -> connect()
                }
                delay(500)
            }
        }
    }

    private fun urlFor() = if (sandbox()) "wss://api-realtime-sandbox.p2pquake.net/v2/ws" else "wss://api.p2pquake.net/v2/ws"

    private fun failed(gen: Int, info: String) {
        if (gen != generation) return
        connected = false
        connectingSince = 0L
        lastFail = System.currentTimeMillis()
        backoff = minOf(backoff * 2, 60_000L)
        onState(false, info)
    }

    private fun connect() {
        val url = urlFor()
        lastUrl = url
        val gen = ++generation
        ws?.cancel()
        connectingSince = System.currentTimeMillis()
        onState(false, "接続中…")
        ws = Http.client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen != generation) return
                connected = true
                connectingSince = 0L
                backoff = 2000L
                onState(true, if (url.contains("sandbox")) "接続中（テスト配信）" else "接続中")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen != generation) return
                onMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                if (gen == generation) { backoff = 1000L }
                failed(gen, "切断（$code）再接続します")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                failed(gen, "切断（$code）再接続します")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                failed(gen, "接続エラー：${t.javaClass.simpleName}（再接続します）")
            }
        })
    }

    fun stop() {
        job?.cancel()
        job = null
        generation++
        ws?.close(1000, "bye")
        ws = null
        connected = false
        connectingSince = 0L
        onState(false, "停止")
    }
}
