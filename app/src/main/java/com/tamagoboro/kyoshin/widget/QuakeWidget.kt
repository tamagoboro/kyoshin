package com.tamagoboro.kyoshin.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.tamagoboro.kyoshin.MainActivity
import com.tamagoboro.kyoshin.core.Frame
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.QuakeEntity
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.net.Station
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

/** ウィジェットに出す内容（SharedPreferences に保存） */
object WidgetState {
    private fun sp(c: Context) = c.getSharedPreferences("widget", Context.MODE_PRIVATE)
    private val io = CoroutineScope(Dispatchers.IO)

    private fun refresh(c: Context) {
        io.launch { runCatching { QuakeWidget().updateAll(c.applicationContext) } }
    }

    fun setQuake(c: Context, q: QuakeEntity) {
        sp(c).edit()
            .putLong("qTime", q.time)
            .putString("qHypo", q.hypoName.ifEmpty { "震源調査中" })
            .putInt("qScale", q.maxScale)
            .putFloat("qMag", q.mag.toFloat())
            .putInt("qMy", q.myScale)
            .apply()
        refresh(c)
    }

    fun setQuakeIfNewer(c: Context, q: QuakeEntity) {
        if (q.time >= sp(c).getLong("qTime", 0)) setQuake(c, q)
    }

    fun setShake(c: Context, f: Frame, s: Station?) {
        sp(c).edit()
            .putLong("sTime", f.time)
            .putFloat("sMax", f.max)
            .putString("sWhere", s?.let { "${it.pref}${it.name}" } ?: "")
            .apply()
        refresh(c)
    }

    class Data(
        val qTime: Long, val qHypo: String, val qScale: Int, val qMag: Float, val qMy: Int,
        val sTime: Long, val sMax: Float, val sWhere: String,
    )

    fun read(c: Context): Data {
        val p = sp(c)
        return Data(
            p.getLong("qTime", 0), p.getString("qHypo", "") ?: "", p.getInt("qScale", -1), p.getFloat("qMag", -1f), p.getInt("qMy", -1),
            p.getLong("sTime", 0), p.getFloat("sMax", -3f), p.getString("sWhere", "") ?: "",
        )
    }
}

class QuakeWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val d = WidgetState.read(context)
        provideContent { Content(d) }
    }
}

private val Bg = Color(0xFF151C28)
private val Ink = Color(0xFFE5E9F0)
private val Sub = Color(0xFF94A3B8)

@Composable
private fun Content(d: WidgetState.Data) {
    Column(
        modifier = GlanceModifier.fillMaxSize().background(Bg).cornerRadius(18.dp).padding(10.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        if (d.qTime == 0L) {
            Text("地震情報を待っています", style = TextStyle(color = ColorProvider(Sub), fontSize = 13.sp))
        } else {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = GlanceModifier.size(40.dp).background(Scale.color(d.qScale)).cornerRadius(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        Scale.label(d.qScale),
                        style = TextStyle(color = ColorProvider(Scale.textColor(d.qScale)), fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    )
                }
                Spacer(GlanceModifier.width(8.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        d.qHypo,
                        maxLines = 1,
                        style = TextStyle(color = ColorProvider(Ink), fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    )
                    Text(
                        JstTime.display(d.qTime) + (if (d.qMag >= 0) "  M" + String.format(Locale.JAPAN, "%.1f", d.qMag) else "") +
                            (if (d.qMy >= 0) "  地元 " + Scale.label(d.qMy) else ""),
                        maxLines = 1,
                        style = TextStyle(color = ColorProvider(Sub), fontSize = 12.sp),
                    )
                }
            }
        }
        if (d.sTime > 0 && System.currentTimeMillis() - d.sTime < 30 * 60_000L) {
            Spacer(GlanceModifier.height(4.dp))
            Text(
                "いまの揺れ 最大 " + String.format(Locale.JAPAN, "%.1f", d.sMax) + "（${d.sWhere}）" + JstTime.hms(d.sTime).take(5),
                maxLines = 1,
                style = TextStyle(color = ColorProvider(Scale.realtimeColor(d.sMax.toDouble())), fontSize = 12.sp),
            )
        }
    }
}

class QuakeWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuakeWidget()
}
