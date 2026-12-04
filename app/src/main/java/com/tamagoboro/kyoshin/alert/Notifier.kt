package com.tamagoboro.kyoshin.alert

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tamagoboro.kyoshin.MainActivity
import com.tamagoboro.kyoshin.R
import com.tamagoboro.kyoshin.core.Frame
import com.tamagoboro.kyoshin.data.Eew
import com.tamagoboro.kyoshin.data.JstTime
import com.tamagoboro.kyoshin.data.Quake
import com.tamagoboro.kyoshin.data.QuakeEntity
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings
import com.tamagoboro.kyoshin.data.Tsunami
import com.tamagoboro.kyoshin.data.gradeLabel
import com.tamagoboro.kyoshin.geo.Prefs
import com.tamagoboro.kyoshin.net.Station
import com.tamagoboro.kyoshin.service.ActionReceiver
import java.util.Locale

object Notifier {
    const val CH_EEW = "eew"
    const val CH_QUAKE = "quake"
    const val CH_QUIET = "quake_quiet"
    const val CH_TSUNAMI = "tsunami"
    const val CH_SHAKE = "shake"
    const val CH_STATUS = "status"
    const val ID_ONGOING = 1
    const val ID_EEW = 2
    const val ID_TSUNAMI = 3
    const val ID_SHAKE = 4

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        fun ch(id: String, name: String, imp: Int, desc: String, silent: Boolean, dnd: Boolean = false) =
            NotificationChannel(id, name, imp).apply {
                description = desc
                if (silent) setSound(null, null)
                enableVibration(!silent || id == CH_EEW)
                if (dnd) setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        nm.createNotificationChannels(
            listOf(
                // 音はアプリが自分で鳴らすので、チャンネルは無音にしておく
                ch(CH_EEW, "緊急地震速報", NotificationManager.IMPORTANCE_HIGH, "緊急地震速報を全画面で知らせます", silent = true, dnd = true),
                ch(CH_QUAKE, "地震情報", NotificationManager.IMPORTANCE_HIGH, "条件に合う地震情報", silent = true),
                ch(CH_QUIET, "地震情報（夜間・小さい地震）", NotificationManager.IMPORTANCE_LOW, "音を鳴らさずに知らせます", silent = true),
                ch(CH_TSUNAMI, "津波予報", NotificationManager.IMPORTANCE_HIGH, "津波警報・注意報", silent = true, dnd = true),
                ch(CH_SHAKE, "揺れの検知", NotificationManager.IMPORTANCE_HIGH, "強震モニタで近くの揺れを検知したとき", silent = true),
                ch(CH_STATUS, "常駐", NotificationManager.IMPORTANCE_MIN, "受信を続けるための常駐通知", silent = true),
            ),
        )
    }

    private fun canPost(context: Context) =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun post(context: Context, id: Int, n: Notification) {
        if (!canPost(context)) return
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }

    fun openApp(context: Context, tab: String = "", quakeId: String = ""): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("tab", tab)
            putExtra("quakeId", quakeId)
        }
        return PendingIntent.getActivity(context, (tab + quakeId).hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun action(context: Context, act: String, req: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, req,
            Intent(context, ActionReceiver::class.java).setAction(act),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    // ---------------- 地震情報 ----------------
    fun onQuake(context: Context, q: Quake, merged: QuakeEntity, test: Boolean) {
        if (!Settings.notifyQuake) return
        if (q.issueType == "Destination" && merged.maxScale < 0) return // 震源だけの情報は、震度が分かってから
        val max = merged.maxScale
        val my = merged.myScale
        val prefs = Settings.notifyPrefs
        val inPrefs = prefs.isEmpty() || q.points.any { it.pref in prefs } || max >= 50
        val big = max >= Settings.notifyMinScale
        val mine = my >= 0 && my >= Settings.notifyMyAreaMinScale
        val foreignBig = q.issueType == "Foreign" && q.mag >= 7.0
        if (!((big && inPrefs) || mine || foreignBig || test)) return

        val night = Settings.isNight(System.currentTimeMillis())
        val quiet = night && max < Settings.nightMinScale && my < Settings.nightMinScale
        val prefix = if (test) "[テスト] " else ""
        val title = prefix + when {
            q.issueType == "ScalePrompt" -> "震度速報 最大${Scale.longLabel(max)}"
            q.issueType == "Foreign" -> "遠地地震 ${merged.hypoName} ${q.magLabel}"
            else -> "${merged.hypoName.ifEmpty { "地震" }} 最大${Scale.longLabel(max)}"
        }
        val lines = buildList {
            merged.time.let { add(JstTime.display(it) + "ごろ発生" + if (merged.mag >= 0) "  M" + String.format(Locale.JAPAN, "%.1f", merged.mag) else "") }
            if (merged.depth >= 0) add("深さ " + if (merged.depth == 0) "ごく浅い" else "${merged.depth}km")
            if (my >= 0) add("${Settings.homePref}${Settings.homeCity}：${Scale.longLabel(my)}")
            if (q.tsunamiLabel.isNotEmpty()) add(q.tsunamiLabel)
            val top = q.points.sortedByDescending { it.scale }.take(4).joinToString("、") { "${it.addr}${Scale.label(it.scale)}" }
            if (top.isNotEmpty()) add(top)
        }
        val b = NotificationCompat.Builder(context, if (quiet) CH_QUIET else CH_QUAKE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(lines.joinToString(" / "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setColor(Scale.color(max).toArgbInt())
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, "quake", merged.id))
            .setWhen(merged.time)
        if (my >= 40 || max >= 50) {
            b.addAction(0, "チェックリスト", openApp(context, "bosai"))
            b.addAction(0, "無事を送る", action(context, ActionReceiver.ACT_SAFE, 11))
        }
        post(context, merged.id.hashCode(), b.build())

        if (!quiet) {
            AlarmSound.play(if (max >= 50 || my >= 40) AlarmSound.Kind.SHAKE else AlarmSound.Kind.QUAKE)
            val speech = buildString {
                append(if (q.issueType == "ScalePrompt") "震度速報。" else "地震情報。")
                if (merged.hypoName.isNotEmpty()) append("震源は${merged.hypoName}。")
                if (max > 0) append("最大${Scale.speech(max)}。")
                if (my >= 0) append("${Settings.homeCity.ifEmpty { Settings.homePref }}は${Scale.speech(my)}。")
                if (q.domesticTsunami == "Watch" || q.domesticTsunami == "Warning") append("津波の情報に注意してください。")
            }
            Speaker.speak(context, speech)
        }
    }

    // ---------------- 津波 ----------------
    fun onTsunami(context: Context, t: Tsunami, test: Boolean) {
        if (!Settings.notifyTsunami) return
        val prefix = if (test) "[テスト] " else ""
        val title: String
        val text: String
        if (t.cancelled) {
            title = prefix + "津波予報は解除されました"
            text = "すべての津波予報が解除されました"
        } else {
            val g = t.maxGrade
            title = prefix + gradeLabel(g) + "が発表されています"
            val mine = Settings.homePref.takeIf { it.isNotEmpty() }?.let { home ->
                t.areas.filter { home in Prefs.prefsOf(it.name) }
            } ?: emptyList()
            text = buildString {
                if (mine.isNotEmpty()) append("【${Settings.homePref}】" + mine.joinToString("、") { "${it.name} ${gradeLabel(it.grade)}" } + "\n")
                append(
                    t.areas.sortedBy { listOf("MajorWarning", "Warning", "Watch").indexOf(it.grade).let { i -> if (i < 0) 9 else i } }
                        .take(8).joinToString("\n") { a ->
                            "${gradeLabel(a.grade)} ${a.name}" + (if (a.heightDesc.isNotEmpty()) " ${a.heightDesc}" else "") +
                                (a.arrival?.let { " ${JstTime.hms(it).take(5)}到達予想" } ?: if (a.immediate) " ただちに来襲" else "")
                        },
                )
            }
        }
        val n = NotificationCompat.Builder(context, CH_TSUNAMI)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text.lineSequence().firstOrNull() ?: "")
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(0xFFE0343A.toInt())
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(openApp(context, "quake"))
            .setAutoCancel(true)
            .build()
        post(context, ID_TSUNAMI, n)
        AlarmSound.play(AlarmSound.Kind.TSUNAMI)
        AlarmSound.vibrate(context, !t.cancelled)
        Speaker.speak(context, if (t.cancelled) "津波予報は解除されました。" else "${gradeLabel(t.maxGrade)}が発表されました。海岸から離れてください。", urgent = true)
    }

    // ---------------- 緊急地震速報 ----------------
    fun eewShouldAlert(e: Eew): Boolean {
        if (!Settings.eewNotify) return false
        if (e.isCancel) return true
        if (!e.isWarning && !Settings.eewForecast) return false
        val mine = Settings.homePref.isNotEmpty() && e.areas.any { Settings.homePref in Prefs.prefsOf(it.pref) }
        return mine || e.maxScale >= Settings.eewMinScale || e.maxScale < 0
    }

    fun onEew(context: Context, e: Eew, firstTime: Boolean, escalated: Boolean) {
        if (!eewShouldAlert(e)) return
        val tag = if (e.isTest) "[テスト] " else ""
        val kind = if (e.isWarning) "緊急地震速報（警報）" else "緊急地震速報（予報）"
        val title = tag + if (e.isCancel) "緊急地震速報は取り消されました" else "$kind ${e.hypoName}"
        val text = if (e.isCancel) "先ほどの緊急地震速報は取り消されました" else buildString {
            append("第${e.serial}報")
            if (e.isFinal) append("（最終）")
            append(" ${e.magLabel} 深さ${e.depthLabel}")
            if (e.maxScale >= 0) append(" 予想最大${Scale.longLabel(e.maxScale)}")
            if (e.isAssumed) append("（仮定震源）")
            val prefs = e.areas.map { it.pref }.distinct().take(6)
            if (prefs.isNotEmpty()) append("\n強い揺れ：" + prefs.joinToString("、"))
        }
        val full = PendingIntent.getActivity(
            context, 99,
            Intent(context, EewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(context, CH_EEW)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(if (e.isWarning) 0xFFE0343A.toInt() else 0xFFF2A23A.toInt())
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(full)
            .setOnlyAlertOnce(!firstTime && !escalated)
            .setAutoCancel(true)
            .setTimeoutAfter(5 * 60_000L)
        if (Settings.eewFullscreen && (firstTime || escalated) && !e.isCancel) b.setFullScreenIntent(full, true)
        post(context, ID_EEW, b.build())

        if (e.isCancel) {
            AlarmSound.stop()
            Speaker.speak(context, "緊急地震速報は取り消されました。", urgent = true)
            return
        }
        if (firstTime || escalated) {
            AlarmSound.play(AlarmSound.Kind.EEW)
            AlarmSound.vibrate(context, true)
            val speech = buildString {
                append("緊急地震速報。")
                if (e.hypoName.isNotEmpty()) append("${e.hypoName}で地震。")
                append(if (e.isWarning) "強い揺れに警戒してください。" else "揺れに注意してください。")
            }
            Speaker.speak(context, speech, urgent = true)
            // アプリが前面にあれば全画面通知が出ないことがあるので、直接開く
            if (Settings.eewFullscreen) {
                runCatching { context.startActivity(Intent(context, EewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }

    // ---------------- 揺れ検知 ----------------
    fun onNearbyShake(context: Context, intensity: Double, station: String) {
        val label = Scale.instrumentalLabel(intensity)
        val n = NotificationCompat.Builder(context, CH_SHAKE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("近くで揺れを検知（震度${label}相当）")
            .setContentText("$station 計測震度 ${String.format(Locale.JAPAN, "%.1f", intensity)}（強震モニタ・速報値）")
            .setColor(Scale.realtimeColor(intensity).toArgbInt())
            .setContentIntent(openApp(context, "monitor"))
            .setAutoCancel(true)
            .setTimeoutAfter(10 * 60_000L)
            .build()
        post(context, ID_SHAKE, n)
        if (!Settings.isNight(System.currentTimeMillis()) || intensity >= 4.5) {
            AlarmSound.play(AlarmSound.Kind.SHAKE)
            Speaker.speak(context, "近くで揺れを検知しました。震度${label}相当です。")
        }
    }

    fun onStrongShake(context: Context, intensity: Double, where: String) {
        val label = Scale.instrumentalLabel(intensity)
        val n = NotificationCompat.Builder(context, CH_SHAKE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("強い揺れを検知（最大 震度${label}相当）")
            .setContentText("$where など（強震モニタ・速報値）")
            .setColor(Scale.realtimeColor(intensity).toArgbInt())
            .setContentIntent(openApp(context, "monitor"))
            .setAutoCancel(true)
            .setTimeoutAfter(10 * 60_000L)
            .build()
        post(context, ID_SHAKE + 1, n)
    }

    // ---------------- 常駐通知 ----------------
    fun ongoing(context: Context, text: String): Notification =
        NotificationCompat.Builder(context, CH_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("地震情報を受信中")
            .setContentText(text)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(openApp(context, "monitor"))
            .addAction(0, "停止", action(context, ActionReceiver.ACT_STOP, 12))
            .build()

    @Volatile var ongoingBase = "接続準備中"

    fun updateOngoing(context: Context, f: Frame?, s: Station?) {
        val shake = if (f != null && f.max > -3f && s != null) {
            " / 最大 ${String.format(Locale.JAPAN, "%.1f", f.max)}（${s.pref}${s.name}）"
        } else ""
        post(context, ID_ONGOING, ongoing(context, ongoingBase + shake))
    }
}

fun androidx.compose.ui.graphics.Color.toArgbInt(): Int =
    android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())
