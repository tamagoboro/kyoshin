package com.tamagoboro.kyoshin.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object JstTime {
    val zone: TimeZone = TimeZone.getTimeZone("Asia/Tokyo")

    private fun fmt(p: String) = SimpleDateFormat(p, Locale.JAPAN).apply { timeZone = zone }

    /** "2006/01/02 15:04:05(.999)" 形式 → epoch ms */
    fun parse(s: String?): Long? {
        if (s.isNullOrBlank() || s == "null") return null
        val t = s.trim()
        val pattern = when {
            t.length >= 23 -> "yyyy/MM/dd HH:mm:ss.SSS"
            t.length >= 19 -> "yyyy/MM/dd HH:mm:ss"
            t.length >= 16 -> "yyyy/MM/dd HH:mm"
            else -> return null
        }
        return runCatching { fmt(pattern).parse(t.take(if (pattern.endsWith("SSS")) 23 else pattern.length))?.time }.getOrNull()
    }

    fun parseCompact(s: String?): Long? {
        if (s.isNullOrBlank() || s.length < 14) return null
        return runCatching { fmt("yyyyMMddHHmmss").parse(s.take(14))?.time }.getOrNull()
    }

    fun compact(ms: Long): String = fmt("yyyyMMddHHmmss").format(ms)
    fun day(ms: Long): String = fmt("yyyyMMdd").format(ms)
    fun display(ms: Long): String = fmt("M/d HH:mm").format(ms)
    fun displayFull(ms: Long): String = fmt("yyyy/MM/dd HH:mm:ss").format(ms)
    fun hms(ms: Long): String = fmt("HH:mm:ss").format(ms)
    fun ym(ms: Long): String = fmt("yyyy/MM").format(ms)
    fun hour(ms: Long): Int = fmt("H").format(ms).toInt()
    fun minuteOfDay(ms: Long): Int = fmt("H").format(ms).toInt() * 60 + fmt("m").format(ms).toInt()
}

data class QPoint(val pref: String, val addr: String, val isArea: Boolean, val scale: Int)

data class Quake(
    val id: String,
    val issueTime: Long?,
    val issueType: String,
    val correct: String,
    val time: Long?,
    val hypoName: String,
    val lat: Double,
    val lon: Double,
    val depth: Int,
    val mag: Double,
    val maxScale: Int,
    val domesticTsunami: String,
    val foreignTsunami: String,
    val points: List<QPoint>,
    val comment: String,
    val raw: String,
) {
    val hasHypo get() = lat > -100 && lon > -100
    val typeLabel
        get() = when (issueType) {
            "ScalePrompt" -> "震度速報"
            "Destination" -> "震源情報"
            "ScaleAndDestination" -> "震源・震度情報"
            "DetailScale" -> "各地の震度"
            "Foreign" -> "遠地地震"
            else -> "その他"
        }
    val depthLabel get() = when { depth < 0 -> "不明"; depth == 0 -> "ごく浅い"; else -> "${depth}km" }
    val magLabel get() = if (mag < 0) "M不明" else "M" + String.format(Locale.JAPAN, "%.1f", mag)
    val tsunamiLabel
        get() = when (domesticTsunami) {
            "None" -> "津波の心配なし"
            "Unknown" -> "津波不明"
            "Checking" -> "津波調査中"
            "NonEffective" -> "若干の海面変動"
            "Watch" -> "津波注意報"
            "Warning" -> "津波予報発表"
            else -> ""
        }

    /** 指定した地域（都道府県・市区町村）での最大震度 */
    fun scaleAt(pref: String, city: String): Int {
        if (pref.isBlank()) return -1
        val inPref = points.filter { it.pref == pref }
        if (inPref.isEmpty()) return -1
        if (city.isNotBlank()) {
            val inCity = inPref.filter { it.addr.contains(city) }
            if (inCity.isNotEmpty()) return inCity.maxOf { it.scale }
        }
        return inPref.maxOf { it.scale }
    }

    fun prefMax(): Map<String, Int> = points.groupBy { it.pref }.mapValues { (_, v) -> v.maxOf { it.scale } }
}

data class TArea(
    val grade: String,
    val immediate: Boolean,
    val name: String,
    val arrival: Long?,
    val condition: String,
    val heightDesc: String,
)

data class Tsunami(
    val id: String,
    val cancelled: Boolean,
    val issueTime: Long?,
    val areas: List<TArea>,
    val raw: String,
) {
    val maxGrade: String
        get() = when {
            areas.any { it.grade == "MajorWarning" } -> "MajorWarning"
            areas.any { it.grade == "Warning" } -> "Warning"
            areas.any { it.grade == "Watch" } -> "Watch"
            else -> "None"
        }
}

fun gradeLabel(g: String) = when (g) {
    "MajorWarning" -> "大津波警報"
    "Warning" -> "津波警報"
    "Watch" -> "津波注意報"
    "Forecast" -> "津波予報"
    else -> "不明"
}

data class EewArea(
    val pref: String,
    val name: String,
    val scaleFrom: Int,
    val scaleTo: Int,
    val kindCode: String,
    val arrival: Long?,
)

data class Eew(
    val source: String, // "P2P" or "強震モニタ" or "テスト"
    val eventId: String,
    val serial: Int,
    val isWarning: Boolean,
    val isCancel: Boolean,
    val isFinal: Boolean,
    val isTest: Boolean,
    val originTime: Long?,
    val hypoName: String,
    val lat: Double,
    val lon: Double,
    val depth: Int,
    val mag: Double,
    val maxScale: Int,
    val condition: String,
    val areas: List<EewArea>,
    val receivedAt: Long,
) {
    val hasHypo get() = lat > -100 && lon > -100
    val isAssumed get() = condition.contains("仮定震源")
    val magLabel get() = if (mag < 0) "M不明" else "M" + String.format(Locale.JAPAN, "%.1f", mag)
    val depthLabel get() = when { depth < 0 -> "不明"; depth == 0 -> "ごく浅い"; else -> "${depth}km" }
}

sealed class P2PMessage {
    abstract val id: String
    abstract val code: Int
    abstract val raw: String

    data class QuakeMsg(val quake: Quake) : P2PMessage() {
        override val id get() = quake.id
        override val code get() = 551
        override val raw get() = quake.raw
    }

    data class TsunamiMsg(val tsunami: Tsunami) : P2PMessage() {
        override val id get() = tsunami.id
        override val code get() = 552
        override val raw get() = tsunami.raw
    }

    data class EewMsg(override val id: String, val eew: Eew, override val raw: String) : P2PMessage() {
        override val code get() = 556
    }

    data class Other(override val id: String, override val code: Int, override val raw: String) : P2PMessage()
}

object P2PParser {
    fun parseArray(text: String): List<P2PMessage> {
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parse(it) } }
    }

    fun parse(text: String): P2PMessage? = runCatching { parse(JSONObject(text)) }.getOrNull()

    fun parse(o: JSONObject): P2PMessage? {
        val raw = o.toString()
        val id = o.optString("id", o.optString("_id", ""))
        return when (val code = o.optInt("code", 0)) {
            551 -> P2PMessage.QuakeMsg(parseQuake(o, id, raw))
            552 -> P2PMessage.TsunamiMsg(parseTsunami(o, id, raw))
            556 -> P2PMessage.EewMsg(id, parseEew(o, id), raw)
            0 -> null
            else -> P2PMessage.Other(id, code, raw)
        }
    }

    fun parseQuake(o: JSONObject, id: String, raw: String): Quake {
        val issue = o.optJSONObject("issue") ?: JSONObject()
        val eq = o.optJSONObject("earthquake") ?: JSONObject()
        val hypo = eq.optJSONObject("hypocenter") ?: JSONObject()
        val pts = o.optJSONArray("points") ?: JSONArray()
        val points = (0 until pts.length()).mapNotNull { i ->
            val p = pts.optJSONObject(i) ?: return@mapNotNull null
            QPoint(p.optString("pref"), p.optString("addr"), p.optBoolean("isArea"), p.optInt("scale", -1))
        }
        return Quake(
            id = id,
            issueTime = JstTime.parse(issue.optString("time")),
            issueType = issue.optString("type"),
            correct = issue.optString("correct"),
            time = JstTime.parse(eq.optString("time")),
            hypoName = hypo.optString("name"),
            lat = hypo.optDouble("latitude", -200.0),
            lon = hypo.optDouble("longitude", -200.0),
            depth = hypo.optInt("depth", -1),
            mag = hypo.optDouble("magnitude", -1.0),
            maxScale = eq.optInt("maxScale", -1),
            domesticTsunami = eq.optString("domesticTsunami"),
            foreignTsunami = eq.optString("foreignTsunami"),
            points = points,
            comment = o.optJSONObject("comments")?.optString("freeFormComment") ?: "",
            raw = raw,
        )
    }

    fun parseTsunami(o: JSONObject, id: String, raw: String): Tsunami {
        val issue = o.optJSONObject("issue") ?: JSONObject()
        val arr = o.optJSONArray("areas") ?: JSONArray()
        val areas = (0 until arr.length()).mapNotNull { i ->
            val a = arr.optJSONObject(i) ?: return@mapNotNull null
            val fh = a.optJSONObject("firstHeight")
            val mh = a.optJSONObject("maxHeight")
            TArea(
                grade = a.optString("grade"),
                immediate = a.optBoolean("immediate"),
                name = a.optString("name"),
                arrival = JstTime.parse(fh?.optString("arrivalTime")),
                condition = fh?.optString("condition") ?: "",
                heightDesc = mh?.optString("description") ?: "",
            )
        }
        return Tsunami(id, o.optBoolean("cancelled"), JstTime.parse(issue.optString("time")), areas, raw)
    }

    fun parseEew(o: JSONObject, id: String): Eew {
        val issue = o.optJSONObject("issue") ?: JSONObject()
        val eq = o.optJSONObject("earthquake")
        val hypo = eq?.optJSONObject("hypocenter")
        val arr = o.optJSONArray("areas") ?: JSONArray()
        val areas = (0 until arr.length()).mapNotNull { i ->
            val a = arr.optJSONObject(i) ?: return@mapNotNull null
            EewArea(
                pref = a.optString("pref"),
                name = a.optString("name"),
                scaleFrom = a.optDouble("scaleFrom", -1.0).toInt(),
                scaleTo = a.optDouble("scaleTo", -1.0).toInt(),
                kindCode = a.optString("kindCode"),
                arrival = JstTime.parse(a.optString("arrivalTime")),
            )
        }
        val max = areas.maxOfOrNull { maxOf(it.scaleFrom, if (it.scaleTo == 99) it.scaleFrom else it.scaleTo) } ?: -1
        return Eew(
            source = if (o.optBoolean("test")) "テスト" else "P2P",
            eventId = issue.optString("eventId", id),
            serial = issue.optString("serial", "0").toIntOrNull() ?: 0,
            isWarning = true,
            isCancel = o.optBoolean("cancelled"),
            isFinal = false,
            isTest = o.optBoolean("test"),
            originTime = JstTime.parse(eq?.optString("originTime")),
            hypoName = hypo?.optString("name") ?: "",
            lat = hypo?.optDouble("latitude", -200.0) ?: -200.0,
            lon = hypo?.optDouble("longitude", -200.0) ?: -200.0,
            depth = hypo?.optDouble("depth", -1.0)?.toInt() ?: -1,
            mag = hypo?.optDouble("magnitude", -1.0) ?: -1.0,
            maxScale = max,
            condition = eq?.optString("condition") ?: "",
            areas = areas,
            receivedAt = System.currentTimeMillis(),
        )
    }

    /** 強震モニターの EEW JSON（予報も含む） */
    fun parseKmoniEew(text: String): Eew? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val result = o.optJSONObject("result")
        if (result?.optString("message")?.isNotEmpty() == true) return null
        val reportId = o.optString("report_id")
        if (reportId.isBlank()) return null
        fun b(key: String) = when (val v = o.opt(key)) {
            is Boolean -> v
            is String -> v.equals("true", true)
            else -> false
        }
        val calc = o.optString("calcintensity")
        val scale = when (calc) {
            "1" -> 10; "2" -> 20; "3" -> 30; "4" -> 40; "5-" -> 45; "5+" -> 50
            "6-" -> 55; "6+" -> 60; "7" -> 70; "0" -> 0; else -> -1
        }
        return Eew(
            source = "強震モニタ",
            eventId = reportId,
            serial = o.optString("report_num").toIntOrNull() ?: 0,
            isWarning = o.optString("alertflg") == "警報",
            isCancel = b("is_cancel"),
            isFinal = b("is_final"),
            isTest = b("is_training"),
            originTime = JstTime.parseCompact(o.optString("origin_time")),
            hypoName = o.optString("region_name"),
            lat = o.optString("latitude").toDoubleOrNull() ?: -200.0,
            lon = o.optString("longitude").toDoubleOrNull() ?: -200.0,
            depth = o.optString("depth").replace("km", "").trim().toIntOrNull() ?: -1,
            mag = o.optString("magunitude").toDoubleOrNull() ?: -1.0,
            maxScale = scale,
            condition = "",
            areas = emptyList(),
            receivedAt = System.currentTimeMillis(),
        )
    }
}
