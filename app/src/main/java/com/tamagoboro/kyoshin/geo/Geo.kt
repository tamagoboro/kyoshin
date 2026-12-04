package com.tamagoboro.kyoshin.geo

import android.content.Context
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** 地図の投影。経度は cos(36°) を掛けた正距円筒図法。単位は「度」 */
object Proj {
    const val K = 0.809f
    fun x(lon: Double): Float = (lon * K).toFloat()
    fun y(lat: Double): Float = (-lat).toFloat()
    fun lon(x: Float): Double = (x / K).toDouble()
    fun lat(y: Float): Double = (-y).toDouble()
}

object GeoUtil {
    /** 2点間の距離 (km) */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * asin(min(1.0, sqrt(a)))
    }
}

class PrefShape(val id: Int, val name: String, val rings: List<FloatArray>) {
    val minX: Float
    val maxX: Float
    val minY: Float
    val maxY: Float

    init {
        var a = Float.MAX_VALUE; var b = -Float.MAX_VALUE; var c = Float.MAX_VALUE; var d = -Float.MAX_VALUE
        rings.forEach { r ->
            var i = 0
            while (i < r.size) {
                a = minOf(a, r[i]); b = maxOf(b, r[i]); c = minOf(c, r[i + 1]); d = maxOf(d, r[i + 1]); i += 2
            }
        }
        minX = a; maxX = b; minY = c; maxY = d
    }
}

/** 同梱の日本地図（地球地図日本・国土地理院）を読み込む */
object JapanMap {
    @Volatile private var cache: List<PrefShape>? = null

    fun load(context: Context): List<PrefShape> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val out = ArrayList<PrefShape>()
            var id = 0
            var name = ""
            var rings = ArrayList<FloatArray>()
            context.assets.open("japan_map.txt").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (line.startsWith("P\t")) {
                        if (name.isNotEmpty()) out.add(PrefShape(id, name, rings))
                        val p = line.split('\t')
                        id = p[1].toInt(); name = p[2]; rings = ArrayList()
                    } else if (line.startsWith("R\t")) {
                        val pts = line.substring(2).split(' ')
                        val arr = FloatArray(pts.size * 2)
                        pts.forEachIndexed { i, s ->
                            val c = s.indexOf(',')
                            val lon = s.substring(0, c).toInt() / 1000.0
                            val lat = s.substring(c + 1).toInt() / 1000.0
                            arr[i * 2] = Proj.x(lon); arr[i * 2 + 1] = Proj.y(lat)
                        }
                        rings.add(arr)
                    }
                }
            }
            if (name.isNotEmpty()) out.add(PrefShape(id, name, rings))
            cache = out
            return out
        }
    }
}

object Prefs {
    val all = listOf(
        "北海道", "青森県", "岩手県", "宮城県", "秋田県", "山形県", "福島県", "茨城県", "栃木県", "群馬県",
        "埼玉県", "千葉県", "東京都", "神奈川県", "新潟県", "富山県", "石川県", "福井県", "山梨県", "長野県",
        "岐阜県", "静岡県", "愛知県", "三重県", "滋賀県", "京都府", "大阪府", "兵庫県", "奈良県", "和歌山県",
        "鳥取県", "島根県", "岡山県", "広島県", "山口県", "徳島県", "香川県", "愛媛県", "高知県", "福岡県",
        "佐賀県", "長崎県", "熊本県", "大分県", "宮崎県", "鹿児島県", "沖縄県",
    )

    private val special = mapOf(
        "伊豆諸島" to listOf("東京都"),
        "小笠原" to listOf("東京都"),
        "相模湾" to listOf("神奈川県"),
        "三浦半島" to listOf("神奈川県"),
        "東京湾内湾" to listOf("東京都", "千葉県", "神奈川県"),
        "陸奥湾" to listOf("青森県"),
        "有明・八代海" to listOf("熊本県", "佐賀県", "長崎県", "福岡県"),
        "伊勢・三河湾" to listOf("愛知県", "三重県"),
        "淡路島" to listOf("兵庫県"),
        "種子島" to listOf("鹿児島県"),
        "奄美" to listOf("鹿児島県"),
        "トカラ" to listOf("鹿児島県"),
        "沖縄本島" to listOf("沖縄県"),
        "大東島" to listOf("沖縄県"),
        "宮古島" to listOf("沖縄県"),
        "八重山" to listOf("沖縄県"),
        "佐渡" to listOf("新潟県"),
        "隠岐" to listOf("島根県"),
        "壱岐" to listOf("長崎県"),
        "対馬" to listOf("長崎県"),
        "五島" to listOf("長崎県"),
        "瀬戸内海沿岸" to emptyList(),
    )

    private fun short(p: String) = if (p == "北海道") p else p.dropLast(1)

    /** 津波予報区名・府県予報区名などから都道府県を推定する */
    fun prefsOf(name: String): List<String> {
        val direct = all.filter { name.contains(it) || name.startsWith(short(it)) }
        if (direct.isNotEmpty()) return direct
        val sp = special.entries.filter { name.contains(it.key) }.flatMap { it.value }
        return sp.distinct()
    }
}

/** JMA2001 走時表（同梱）。深さ・距離から P波 / S波 の到達時間を求める */
object TravelTime {
    private class Row(val dist: Int, val p: Int, val s: Int)

    @Volatile private var table: Map<Int, List<Row>>? = null

    fun load(context: Context) {
        if (table != null) return
        val m = HashMap<Int, ArrayList<Row>>()
        context.assets.open("tjma2001.txt").bufferedReader().useLines { lines ->
            lines.forEach { l ->
                val p = l.split(' ')
                if (p.size == 4) m.getOrPut(p[0].toInt()) { ArrayList() }.add(Row(p[1].toInt(), p[2].toInt(), p[3].toInt()))
            }
        }
        m.values.forEach { it.sortBy { r -> r.dist } }
        table = m
    }

    private fun rows(depth: Int): List<Row>? {
        val t = table ?: return null
        val d = ((depth.coerceIn(0, 700) + 5) / 10) * 10
        return t[d] ?: t[0]
    }

    /** 経過時間 (ms) から P 波・S 波の到達距離 (km)。まだなら null */
    fun radii(depth: Int, elapsedMs: Long): Pair<Double?, Double?> {
        val r = rows(depth) ?: return null to null
        fun calc(sel: (Row) -> Int): Double? {
            var last: Row? = null
            for (row in r) {
                val t = sel(row)
                if (t > elapsedMs) {
                    val l = last ?: return null
                    val lt = sel(l)
                    if (t == lt) return l.dist.toDouble()
                    val k = (elapsedMs - lt).toDouble() / (t - lt)
                    return l.dist + k * (row.dist - l.dist)
                }
                last = row
            }
            return last?.dist?.toDouble()
        }
        return calc { it.p } to calc { it.s }
    }

    /** 震央距離 (km) までの P 波・S 波の到達時間 (ms) */
    fun arrival(depth: Int, distKm: Double): Pair<Long, Long>? {
        val r = rows(depth) ?: return null
        for (i in 1 until r.size) {
            if (r[i].dist >= distKm) {
                val a = r[i - 1]; val b = r[i]
                val k = if (b.dist == a.dist) 0.0 else (distKm - a.dist) / (b.dist - a.dist)
                return (a.p + k * (b.p - a.p)).toLong() to (a.s + k * (b.s - a.s)).toLong()
            }
        }
        val last = r.last()
        return last.p.toLong() to last.s.toLong()
    }
}
