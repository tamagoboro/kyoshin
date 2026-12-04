package com.tamagoboro.kyoshin.alert

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import com.tamagoboro.kyoshin.data.Settings
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/** 警告音。音声ファイルを持たずにその場で波形を作って鳴らす */
object AlarmSound {
    @Volatile private var track: AudioTrack? = null

    enum class Kind { EEW, QUAKE, TSUNAMI, SHAKE }

    private fun attrs(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(if (Settings.bypassSilent) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION_EVENT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private fun tone(buf: ShortArray, start: Int, len: Int, freq: Double, rate: Int, vol: Double) {
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= buf.size) return
            val env = minOf(1.0, i / 400.0, (len - i) / 400.0)
            buf[idx] = (sin(2 * PI * freq * i / rate) * 32767 * vol * env).toInt().toShort()
        }
    }

    private fun build(kind: Kind, rate: Int): ShortArray {
        val ms = { m: Int -> rate * m / 1000 }
        return when (kind) {
            Kind.EEW -> {
                // 「チャラン、チャラン」に近い上昇 2 音 × 4 回
                val one = ms(900)
                val buf = ShortArray(one * 4)
                repeat(4) { k ->
                    tone(buf, k * one, ms(220), 1318.5, rate, 0.9)
                    tone(buf, k * one + ms(230), ms(320), 1760.0, rate, 0.9)
                }
                buf
            }
            Kind.TSUNAMI -> {
                val one = ms(1000)
                val buf = ShortArray(one * 3)
                repeat(3) { k -> tone(buf, k * one, ms(700), 880.0, rate, 0.9) }
                buf
            }
            Kind.SHAKE -> {
                val buf = ShortArray(ms(1500))
                repeat(3) { k -> tone(buf, k * ms(500), ms(300), 1046.5, rate, 0.8) }
                buf
            }
            Kind.QUAKE -> {
                val buf = ShortArray(ms(900))
                tone(buf, 0, ms(250), 987.8, rate, 0.7)
                tone(buf, ms(300), ms(450), 1318.5, rate, 0.7)
                buf
            }
        }
    }

    fun play(kind: Kind) {
        Thread {
            runCatching {
                stop()
                val rate = 22050
                val data = build(kind, rate)
                val t = AudioTrack.Builder()
                    .setAudioAttributes(attrs())
                    .setAudioFormat(
                        AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    )
                    .setBufferSizeInBytes(data.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                t.write(data, 0, data.size)
                track = t
                t.play()
                Thread.sleep(data.size * 1000L / rate + 200)
                if (track === t) { t.release(); track = null }
            }
        }.start()
    }

    fun stop() {
        runCatching { track?.stop(); track?.release() }
        track = null
    }

    fun vibrate(context: Context, strong: Boolean) {
        runCatching {
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val pattern = if (strong) longArrayOf(0, 600, 200, 600, 200, 600, 200, 600) else longArrayOf(0, 300, 150, 300)
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
    }
}

/** 読み上げ */
object Speaker {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    private val pending = ArrayList<String>()

    fun speak(context: Context, text: String, urgent: Boolean = false) {
        if (!Settings.tts) return
        synchronized(this) {
            if (tts == null) {
                val app = context.applicationContext
                android.os.Handler(android.os.Looper.getMainLooper()).post { createTts(app) }
            }
            if (!ready) pending.add(text) else say(text, urgent)
        }
    }

    private var creating = false

    private fun createTts(app: Context) {
        synchronized(this) {
            if (tts != null || creating) return
            creating = true
        }
        val t = TextToSpeech(app) { status ->
            synchronized(this) {
                ready = status == TextToSpeech.SUCCESS
                flush()
            }
        }
        synchronized(this) {
            tts = t
            flush()
        }
    }

    /** 初期化が終わっていたら、ためておいた文を読み上げる */
    private fun flush() {
        val t = tts ?: return
        if (!ready) return
        t.language = Locale.JAPAN
        pending.forEach { say(it, false) }
        pending.clear()
    }

    private fun say(text: String, urgent: Boolean) {
        val t = tts ?: return
        t.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(if (Settings.bypassSilent) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        )
        t.speak(text, if (urgent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "k" + System.nanoTime())
    }

    fun stop() { runCatching { tts?.stop() } }
}
