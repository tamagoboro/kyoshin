package com.tamagoboro.kyoshin.net

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import com.tamagoboro.kyoshin.data.Eew
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.P2PParser
import org.json.JSONObject

data class Station(
    val index: Int,
    val code: String,
    val type: Int,
    val name: String,
    val pref: String,
    val region: String,
    val lat: Double,
    val lon: Double,
    val px: Int,
    val py: Int,
)

/**
 * 強震モニタ（防災科学技術研究所）のリアルタイム震度画像を読み取る。
 * 観測点の画像上の位置は KyoshinEewViewer for ingen (MIT License) の観測点データを利用。
 * 色から震度への変換式は KyoshinMonitorLib (MIT License) と同じもの。
 */
object Kmoni {
    private const val HOST = "http://www.kmoni.bosai.go.jp"

    @Volatile private var stations: List<Station>? = null

    fun stations(context: Context): List<Station> {
        stations?.let { return it }
        synchronized(this) {
            stations?.let { return it }
            val list = ArrayList<Station>()
            context.assets.open("kmoni_points.csv").bufferedReader().useLines { lines ->
                lines.forEach { l ->
                    val p = l.split(',')
                    if (p.size >= 9) {
                        list.add(
                            Station(list.size, p[0], p[1].toInt(), p[2], p[3], p[4], p[5].toDouble(), p[6].toDouble(), p[7].toInt(), p[8].toInt()),
                        )
                    }
                }
            }
            stations = list
            return list
        }
    }

    /** サーバ時刻 - 端末時刻 (ms) */
    @Volatile var offsetMs: Long = -2000L
        private set
    @Volatile var lastSync: Long = 0L
        private set

    fun syncTime(): Boolean {
        val text = Http.get("$HOST/webservice/server/pros/latest.json") ?: return false
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return false
        val latest = JstTime.parse(o.optString("latest_time")) ?: return false
        offsetMs = latest - System.currentTimeMillis()
        lastSync = System.currentTimeMillis()
        return true
    }

    /** 今取得すべき画像の時刻（秒単位に丸めたもの） */
    fun currentImageTime(): Long = ((System.currentTimeMillis() + offsetMs) / 1000) * 1000

    fun imageUrl(t: Long): String = "$HOST/data/map_img/RealTimeImg/jma_s/${JstTime.day(t)}/${JstTime.compact(t)}.jma_s.gif"

    /** 画像を取得して各観測点の計測震度を返す。値が無い観測点は NaN */
    fun fetchIntensities(context: Context, t: Long): FloatArray? {
        val bytes = Http.getBytes(imageUrl(t)) ?: return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val st = stations(context)
        val out = FloatArray(st.size) { Float.NaN }
        for (s in st) {
            if (s.px < 0 || s.py < 0 || s.px >= bmp.width || s.py >= bmp.height) continue
            val c = bmp.getPixel(s.px, s.py)
            if (Color.alpha(c) < 128) continue
            val scale = colorToScale(c) ?: continue
            out[s.index] = (scale * 10 - 3).toFloat()
        }
        bmp.recycle()
        return out
    }

    fun fetchEew(t: Long): Eew? {
        val text = Http.get("$HOST/webservice/hypo/eew/${JstTime.compact(t)}.json") ?: return null
        return P2PParser.parseKmoniEew(text)
    }

    /** 色 → 0..1 のスケール（KyoshinMonitorLib と同じ多項式近似） */
    fun colorToScale(color: Int): Double? {
        val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        val v = max / 255.0
        if (max == min) return null
        val s = (max - min).toDouble() / max
        val w = (max - min).toDouble()
        var h = when (max) {
            r -> (g - b) / w
            g -> (b - r) / w + 2
            else -> (r - g) / w + 4
        }
        h *= 60
        if (h < 0) h += 360
        h /= 360
        if (v <= 0.1 || s <= 0.75) return null
        val p = when {
            h > 0.1476 -> ((((((280.31 * h - 916.05) * h + 1142.6) * h - 709.95) * h + 234.65) * h - 40.27) * h) + 3.2217
            h > 0.001 -> ((((151.4 * h - 49.32) * h + 6.753) * h - 2.481) * h) + 0.9033
            else -> ((-0.005171 * v - 0.3282) * v) + 1.2236
        }
        return p.coerceIn(0.0, 1.0)
    }
}
