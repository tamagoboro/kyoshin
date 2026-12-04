package com.tamagoboro.kyoshin.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

/** 設定。変更すると [version] が増えるので Compose から監視できる */
object Settings {
    private lateinit var sp: SharedPreferences
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    fun init(context: Context) {
        sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    private fun bump() { _version.value++ }

    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun int(k: String, d: Int) = sp.getInt(k, d)
    private fun str(k: String, d: String) = sp.getString(k, d) ?: d
    private fun dbl(k: String, d: Double) = sp.getFloat(k, d.toFloat()).toDouble()
    private fun put(block: SharedPreferences.Editor.() -> Unit) { sp.edit().apply(block).apply(); bump() }

    // ---- 自分の地域 ----
    var homePref: String get() = str("homePref", ""); set(v) = put { putString("homePref", v) }
    var homeCity: String get() = str("homeCity", ""); set(v) = put { putString("homeCity", v) }
    var homeLat: Double get() = dbl("homeLat", Double.NaN); set(v) = put { putFloat("homeLat", v.toFloat()) }
    var homeLon: Double get() = dbl("homeLon", Double.NaN); set(v) = put { putFloat("homeLon", v.toFloat()) }
    val hasHome get() = !homeLat.isNaN() && !homeLon.isNaN()

    // ---- 地震情報の通知 ----
    var notifyQuake: Boolean get() = bool("notifyQuake", true); set(v) = put { putBoolean("notifyQuake", v) }
    var notifyMinScale: Int get() = int("notifyMinScale", 30); set(v) = put { putInt("notifyMinScale", v) }
    var notifyMyAreaMinScale: Int get() = int("notifyMyAreaMinScale", 10); set(v) = put { putInt("notifyMyAreaMinScale", v) }
    /** 空なら全国。指定するとその都道府県で観測された地震だけ（ただし大きい地震は常に） */
    var notifyPrefs: Set<String> get() = sp.getStringSet("notifyPrefs", emptySet()) ?: emptySet(); set(v) = put { putStringSet("notifyPrefs", v) }
    var notifyTsunami: Boolean get() = bool("notifyTsunami", true); set(v) = put { putBoolean("notifyTsunami", v) }

    // ---- 夜間 ----
    var nightEnabled: Boolean get() = bool("nightEnabled", true); set(v) = put { putBoolean("nightEnabled", v) }
    var nightStart: Int get() = int("nightStart", 23 * 60); set(v) = put { putInt("nightStart", v) }
    var nightEnd: Int get() = int("nightEnd", 7 * 60); set(v) = put { putInt("nightEnd", v) }
    var nightMinScale: Int get() = int("nightMinScale", 45); set(v) = put { putInt("nightMinScale", v) }

    // ---- 緊急地震速報 ----
    var eewNotify: Boolean get() = bool("eewNotify", true); set(v) = put { putBoolean("eewNotify", v) }
    var eewMinScale: Int get() = int("eewMinScale", 0); set(v) = put { putInt("eewMinScale", v) }
    var eewForecast: Boolean get() = bool("eewForecast", false); set(v) = put { putBoolean("eewForecast", v) }
    var eewFullscreen: Boolean get() = bool("eewFullscreen", true); set(v) = put { putBoolean("eewFullscreen", v) }

    // ---- 音・読み上げ ----
    var bypassSilent: Boolean get() = bool("bypassSilent", true); set(v) = put { putBoolean("bypassSilent", v) }
    var tts: Boolean get() = bool("tts", true); set(v) = put { putBoolean("tts", v) }

    // ---- 揺れ検知（強震モニター） ----
    var shakeNotify: Boolean get() = bool("shakeNotify", true); set(v) = put { putBoolean("shakeNotify", v) }
    var shakeThreshold: Double get() = dbl("shakeThreshold", 2.5); set(v) = put { putFloat("shakeThreshold", v.toFloat()) }
    var recordShakes: Boolean get() = bool("recordShakes", true); set(v) = put { putBoolean("recordShakes", v) }
    var recordThreshold: Double get() = dbl("recordThreshold", 1.5); set(v) = put { putFloat("recordThreshold", v.toFloat()) }

    // ---- 常駐 ----
    var bgService: Boolean get() = bool("bgService", true); set(v) = put { putBoolean("bgService", v) }
    var bgKmoni: Boolean get() = bool("bgKmoni", false); set(v) = put { putBoolean("bgKmoni", v) }
    var ongoingShake: Boolean get() = bool("ongoingShake", true); set(v) = put { putBoolean("ongoingShake", v) }

    // ---- 見た目 ----
    var theme: String get() = str("theme", "dark"); set(v) = put { putString("theme", v) }
    var palette: Int get() = int("palette", 0); set(v) = put { putInt("palette", v) }
    var keepScreenOn: Boolean get() = bool("keepScreenOn", false); set(v) = put { putBoolean("keepScreenOn", v) }
    /** ウィジェットの範囲：0=全国 1=自分の周り */
    var widgetArea: Int get() = int("widgetArea", 0); set(v) = put { putInt("widgetArea", v) }
    var showKmoniLegend: Boolean get() = bool("showLegend", true); set(v) = put { putBoolean("showLegend", v) }

    // ---- 開発者 ----
    var sandbox: Boolean get() = bool("sandbox", false); set(v) = put { putBoolean("sandbox", v) }
    var devMode: Boolean get() = bool("devMode", false); set(v) = put { putBoolean("devMode", v) }

    // ---- 防災 ----
    val defaultChecklist = listOf(
        "身の安全を確保した",
        "ガスの元栓を閉めた",
        "ブレーカーを確認した",
        "家族の無事を確認した",
        "靴をはいた（ガラス片対策）",
        "津波の情報を確認した",
        "避難経路を確認した",
        "スマホを充電した",
        "飲み水を確保した",
    )
    var checklist: List<String>
        get() = runCatching {
            val a = JSONArray(str("checklist", ""))
            (0 until a.length()).map { a.getString(it) }
        }.getOrElse { defaultChecklist }
        set(v) = put { putString("checklist", JSONArray(v).toString()) }
    var checked: Set<String> get() = sp.getStringSet("checked", emptySet()) ?: emptySet(); set(v) = put { putStringSet("checked", v) }
    var safeMessage: String get() = str("safeMessage", "【無事です】大きな地震がありましたが、無事です。"); set(v) = put { putString("safeMessage", v) }
    var safeAttachLocation: Boolean get() = bool("safeLoc", true); set(v) = put { putBoolean("safeLoc", v) }

    // ---- 地図の表示位置 ----
    fun mapState(key: String): Triple<Float, Float, Float>? {
        if (!sp.contains("map_${key}_s")) return null
        return Triple(sp.getFloat("map_${key}_x", 0f), sp.getFloat("map_${key}_y", 0f), sp.getFloat("map_${key}_s", 1f))
    }

    fun saveMapState(key: String, x: Float, y: Float, s: Float) {
        sp.edit().putFloat("map_${key}_x", x).putFloat("map_${key}_y", y).putFloat("map_${key}_s", s).apply()
    }

    fun isNight(nowMs: Long): Boolean {
        if (!nightEnabled) return false
        val m = JstTime.minuteOfDay(nowMs)
        val s = nightStart
        val e = nightEnd
        return if (s <= e) m in s until e else (m >= s || m < e)
    }
}
