package com.tamagoboro.kyoshin.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.tamagoboro.kyoshin.MainActivity
import com.tamagoboro.kyoshin.alert.toArgbInt
import com.tamagoboro.kyoshin.core.Frame
import com.tamagoboro.kyoshin.core.Hub
import com.tamagoboro.kyoshin.core.Realtime
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.geo.JapanMap
import com.tamagoboro.kyoshin.geo.Proj
import com.tamagoboro.kyoshin.geo.TravelTime
import com.tamagoboro.kyoshin.net.Kmoni
import com.tamagoboro.kyoshin.ui.mapPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** 強震モニタの地図を画像にして描く（ウィジェット用） */
object MapRenderer {
    fun render(context: Context, frame: Frame?, wPx: Int, hPx: Int): Bitmap {
        // ウィジェットに渡せるデータ量には上限があるので、長い辺を 420px までに縮める
        val k = minOf(1f, 420f / maxOf(wPx, hPx, 1))
        val w = (wPx * k).toInt().coerceAtLeast(80)
        val h = (hPx * k).toInt().coerceAtLeast(80)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        val c = Canvas(bmp)
        val pal = mapPalette(Settings.palette)
        c.drawColor(pal.sea.toArgbInt())

        // 表示範囲：全国 or 自分の周り
        val around = Settings.widgetArea == 1 && Settings.hasHome
        val (cx, cy, spanX, spanY) = if (around) {
            listOf(Proj.x(Settings.homeLon), Proj.y(Settings.homeLat), 4.5f, 4.5f)
        } else {
            // 北海道〜九州が収まる範囲（沖縄は左下に少し外れる）
            listOf(Proj.x(137.3), Proj.y(37.6), Proj.x(146.0) - Proj.x(128.6), 16.0f)
        }
        val s = min(w / spanX, h / spanY)
        fun sx(x: Float) = (x - cx) * s + w / 2f
        fun sy(y: Float) = (y - cy) * s + h / 2f

        val land = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.land.toArgbInt(); style = Paint.Style.FILL }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.border.toArgbInt(); style = Paint.Style.STROKE; strokeWidth = 1f }
        JapanMap.load(context).forEach { p ->
            val path = Path()
            p.rings.forEach { r ->
                path.moveTo(sx(r[0]), sy(r[1]))
                var i = 2
                while (i < r.size) { path.lineTo(sx(r[i]), sy(r[i + 1])); i += 2 }
                path.close()
            }
            c.drawPath(path, land)
            c.drawPath(path, border)
        }

        // 観測点
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = (s / 28f).coerceIn(1.6f, 7f)
        if (frame != null) {
            val st = Kmoni.stations(context)
            st.indices.filter { it < frame.values.size && !frame.values[it].isNaN() }
                .sortedBy { frame.values[it] }
                .forEach { i ->
                    val v = frame.values[i].toDouble()
                    val x = sx(Proj.x(st[i].lon)); val y = sy(Proj.y(st[i].lat))
                    if (x < -10 || y < -10 || x > w + 10 || y > h + 10) return@forEach
                    dot.color = Scale.realtimeColor(v).toArgbInt()
                    c.drawCircle(x, y, if (v >= 2.5) r * 1.5f else r, dot)
                }
        }

        // 緊急地震速報の P 波・S 波
        Hub.eews.value.firstOrNull()?.let { e ->
            if (e.hasHypo && !e.isCancel) {
                val ox = sx(Proj.x(e.lon)); val oy = sy(Proj.y(e.lat))
                e.originTime?.let { o ->
                    val (p, sw) = TravelTime.radii(max(0, e.depth), System.currentTimeMillis() - o)
                    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
                    p?.let { ring.color = 0xFF4DA3FF.toInt(); c.drawCircle(ox, oy, (it / 111.0).toFloat() * s, ring) }
                    sw?.let { ring.color = 0xFFFF3B30.toInt(); c.drawCircle(ox, oy, (it / 111.0).toFloat() * s, ring) }
                }
                val x = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt(); strokeWidth = 4f }
                c.drawLine(ox - 8, oy - 8, ox + 8, oy + 8, x)
                c.drawLine(ox - 8, oy + 8, ox + 8, oy - 8, x)
            }
        }

        // 自分の場所
        if (Settings.hasHome) {
            val hx = sx(Proj.x(Settings.homeLon)); val hy = sy(Proj.y(Settings.homeLat))
            dot.color = android.graphics.Color.WHITE; c.drawCircle(hx, hy, 5f, dot)
            dot.color = 0xFF2F80ED.toInt(); c.drawCircle(hx, hy, 3.5f, dot)
        }
        return bmp
    }
}

class KmoniWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // 強震モニタが動いていなければ、この場で 1 枚だけ取ってくる
        var frame = Realtime.frame.value
        if (frame == null || System.currentTimeMillis() - frame.fetchedAt > 60_000) {
            frame = withContext(Dispatchers.IO) {
                runCatching {
                    if (System.currentTimeMillis() - Kmoni.lastSync > 10 * 60_000L) Kmoni.syncTime()
                    val t = Kmoni.currentImageTime()
                    Kmoni.fetchIntensities(context, t)?.let { Frame(t, it, System.currentTimeMillis()) }
                }.getOrNull()
            } ?: frame
        }
        val f = frame
        val density = context.resources.displayMetrics.density
        provideContent { Content(context, f, LocalSize.current, density) }
    }

    companion object {
        private var last = 0L

        /** ウィジェットが置かれていれば更新する（多すぎないよう間引く） */
        suspend fun refresh(context: Context, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - last < 15_000) return
            last = now
            val ids = runCatching { GlanceAppWidgetManager(context).getGlanceIds(KmoniWidget::class.java) }.getOrNull()
            if (ids.isNullOrEmpty()) return
            runCatching { KmoniWidget().updateAll(context) }
        }
    }
}

@Composable
private fun Content(context: Context, f: Frame?, size: DpSize, density: Float) {
    val headH = 22.dp
    val wPx = (size.width.value * density).toInt()
    val hPx = ((size.height - headH).value * density).toInt()
    val bmp = MapRenderer.render(context, f, wPx, hPx)
    val st = if (f != null && f.maxIndex >= 0) Kmoni.stations(context).getOrNull(f.maxIndex) else null
    val eew = Hub.eews.value.firstOrNull()
    Column(
        modifier = GlanceModifier.fillMaxSize().background(Color(0xFF0D1420)).cornerRadius(16.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)
                .background(if (eew != null) Color(0xFFB00020) else Color(0xFF151C28)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (eew != null) "緊急地震速報 ${eew.hypoName}" else if (f != null) "強震モニタ " + JstTime.hms(f.time) else "強震モニタ 取得できません",
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(color = ColorProvider(Color.White), fontSize = 11.sp, fontWeight = FontWeight.Bold),
            )
            if (f != null && f.maxIndex >= 0) {
                Text(
                    "最大 " + String.format(Locale.JAPAN, "%.1f", f.max) + (st?.let { " ${it.name}" } ?: ""),
                    maxLines = 1,
                    style = TextStyle(color = ColorProvider(Scale.realtimeColor(f.max.toDouble())), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                )
            }
            Spacer(GlanceModifier.width(6.dp))
            Text(
                "↻",
                modifier = GlanceModifier.clickable(actionRunCallback<RefreshKmoniAction>()),
                style = TextStyle(color = ColorProvider(Color(0xFFAAB4C3)), fontSize = 14.sp),
            )
        }
        Box(
            modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity<MainActivity>()),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(bmp),
                contentDescription = "強震モニタの地図",
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
    }
}

class RefreshKmoniAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        KmoniWidget().update(context, glanceId)
    }
}

class KmoniWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = KmoniWidget()
}
