package com.tamagoboro.kyoshin.data

import androidx.compose.ui.graphics.Color

/** P2P地震情報の震度コード（10=震度1 … 70=震度7）を扱うユーティリティ */
object Scale {
    val codes = listOf(10, 20, 30, 40, 45, 50, 55, 60, 70)

    fun label(code: Int): String = when (code) {
        0 -> "0"
        10 -> "1"
        20 -> "2"
        30 -> "3"
        40 -> "4"
        45 -> "5弱"
        46 -> "5弱以上?"
        50 -> "5強"
        55 -> "6弱"
        60 -> "6強"
        70 -> "7"
        99 -> "以上"
        else -> "-"
    }

    fun longLabel(code: Int): String = if (code <= 0 && code != 0) "震度不明" else "震度" + label(code)

    /** 読み上げ用 */
    fun speech(code: Int): String = when (code) {
        45 -> "震度5弱"
        46 -> "震度5弱以上"
        50 -> "震度5強"
        55 -> "震度6弱"
        60 -> "震度6強"
        else -> "震度" + label(code)
    }

    /** 計測震度（強震モニターの値）を震度コードへ */
    fun fromInstrumental(i: Double): Int = when {
        i < 0.5 -> 0
        i < 1.5 -> 10
        i < 2.5 -> 20
        i < 3.5 -> 30
        i < 4.5 -> 40
        i < 5.0 -> 45
        i < 5.5 -> 50
        i < 6.0 -> 55
        i < 6.5 -> 60
        else -> 70
    }

    /** 震度の色（気象庁の配色に近いもの） */
    fun color(code: Int): Color = when (code) {
        10 -> Color(0xFF5A8FB8)
        20 -> Color(0xFF3CB8C8)
        30 -> Color(0xFF4CBF5F)
        40 -> Color(0xFFE6D43A)
        45, 46 -> Color(0xFFF2A23A)
        50 -> Color(0xFFEB6A2C)
        55 -> Color(0xFFE0343A)
        60 -> Color(0xFFB3123A)
        70 -> Color(0xFF8E1B8E)
        else -> Color(0xFF6B7280)
    }

    fun textColor(code: Int): Color = when (code) {
        40, 45, 46, 20, 30 -> Color(0xFF111111)
        else -> Color.White
    }

    /** 強震モニター風のリアルタイム震度カラー（-3 … 7 を連続的に） */
    fun realtimeColor(i: Double): Color {
        val stops = listOf(
            -3.0 to Color(0xFF0000CD),
            -2.0 to Color(0xFF0040FF),
            -1.0 to Color(0xFF00A0FF),
            0.0 to Color(0xFF00E0C0),
            1.0 to Color(0xFF40F040),
            2.0 to Color(0xFFC0FF00),
            3.0 to Color(0xFFFFF000),
            4.0 to Color(0xFFFFA000),
            5.0 to Color(0xFFFF4000),
            6.0 to Color(0xFFE00000),
            7.0 to Color(0xFF900000),
        )
        if (i <= stops.first().first) return stops.first().second
        for (k in 1 until stops.size) {
            val (a, ca) = stops[k - 1]
            val (b, cb) = stops[k]
            if (i <= b) {
                val t = ((i - a) / (b - a)).toFloat()
                return Color(
                    red = ca.red + (cb.red - ca.red) * t,
                    green = ca.green + (cb.green - ca.green) * t,
                    blue = ca.blue + (cb.blue - ca.blue) * t,
                )
            }
        }
        return stops.last().second
    }

    fun instrumentalLabel(i: Double): String = label(fromInstrumental(i)).let { if (i < 0.5) "0" else it }
}
