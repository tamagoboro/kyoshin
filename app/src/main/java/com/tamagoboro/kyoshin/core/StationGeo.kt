package com.tamagoboro.kyoshin.core

import android.content.Context
import android.location.Geocoder
import com.tamagoboro.kyoshin.data.AppDatabase
import com.tamagoboro.kyoshin.data.GeoCache
import com.tamagoboro.kyoshin.data.QPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 震度観測点名（「宮古島市城辺福北」など）から座標を求める。
 * P2P地震情報には座標が無いので、端末のジオコーダで調べて結果を保存しておく。
 */
object StationGeo {
    fun key(p: QPoint) = p.pref + p.addr

    suspend fun cached(context: Context, points: List<QPoint>): Map<String, Pair<Double, Double>> = withContext(Dispatchers.IO) {
        val keys = points.map { key(it) }.distinct()
        val out = HashMap<String, Pair<Double, Double>>()
        keys.chunked(500).forEach { ch ->
            AppDatabase.get(context).misc().geos(ch).filter { it.ok }.forEach { out[it.key] = it.lat to it.lon }
        }
        out
    }

    /** まだ調べていない観測点を調べる。見つかったものを返す（進捗ごとに onProgress） */
    suspend fun resolve(
        context: Context,
        points: List<QPoint>,
        max: Int = 200,
        onProgress: (Map<String, Pair<Double, Double>>) -> Unit,
    ) = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext
        val dao = AppDatabase.get(context).misc()
        val keys = points.sortedByDescending { it.scale }.map { key(it) to it }.distinctBy { it.first }
        val known = HashSet<String>()
        keys.map { it.first }.chunked(500).forEach { ch -> dao.geos(ch).forEach { known.add(it.key) } }
        val todo = keys.filter { it.first !in known }.take(max)
        if (todo.isEmpty()) return@withContext
        val gc = Geocoder(context, Locale.JAPAN)
        val found = HashMap<String, Pair<Double, Double>>()
        todo.forEachIndexed { i, (k, p) ->
            val query = if (p.isArea) p.pref else p.pref + stripSuffix(p.addr)
            val r = runCatching {
                @Suppress("DEPRECATION")
                gc.getFromLocationName(query, 1)?.firstOrNull()
            }.getOrNull()
            if (r != null) {
                dao.putGeo(GeoCache(k, r.latitude, r.longitude, true))
                found[k] = r.latitude to r.longitude
            } else {
                dao.putGeo(GeoCache(k, 0.0, 0.0, false))
            }
            if (i % 10 == 9) { val m = HashMap(found); withContext(Dispatchers.Main) { onProgress(m) } }
        }
        val m = HashMap(found)
        withContext(Dispatchers.Main) { onProgress(m) }
    }

    /** 「＊」や「（臨時）」のような付記を外す */
    private fun stripSuffix(s: String) = s.replace("＊", "").replace(Regex("（.*?）"), "")
}
