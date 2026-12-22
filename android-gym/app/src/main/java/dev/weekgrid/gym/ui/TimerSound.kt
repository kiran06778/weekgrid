package dev.weekgrid.gym.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

const val TIMER_BEEP_SAMPLE_RATE = 44100

/**
 * Generates 3 crisp 2000 Hz electronic beeps (180 ms on, 130 ms gap = 800 ms total)
 * resembling a microwave completion alert, with smooth fade-in/out ramps to avoid clicks.
 */
fun generateMicrowaveBeepPcm(): ShortArray {
    val beepSamples = TIMER_BEEP_SAMPLE_RATE * 180 / 1000
    val gapSamples = TIMER_BEEP_SAMPLE_RATE * 130 / 1000
    val totalSamples = beepSamples * 3 + gapSamples * 2
    val pcm = ShortArray(totalSamples)
    val fadeIn = TIMER_BEEP_SAMPLE_RATE * 8 / 1000
    val fadeOut = TIMER_BEEP_SAMPLE_RATE * 18 / 1000
    val peak = 0.55 * Short.MAX_VALUE
    val freqHz = 2000.0

    for (b in 0 until 3) {
        val start = b * (beepSamples + gapSamples)
        for (i in 0 until beepSamples) {
            val env = when {
                i < fadeIn -> i.toDouble() / fadeIn
                i >= beepSamples - fadeOut -> (beepSamples - 1 - i).toDouble() / fadeOut
                else -> 1.0
            }.coerceIn(0.0, 1.0)
            val angle = 2.0 * PI * freqHz * i / TIMER_BEEP_SAMPLE_RATE
            val wave = (sin(angle) + 0.06 * sin(2.0 * angle)) / 1.06
            pcm[start + i] = (wave * env * peak).roundToInt().toShort()
        }
    }
    return pcm
}

private val microwaveBeepPcm: ShortArray by lazy { generateMicrowaveBeepPcm() }
private val playing = AtomicBoolean(false)

/** Plays the microwave-style completion beep asynchronously using alarm attributes so it is audible in a gym. */
fun playTimerBeep(ctx: Context, onFinished: (() -> Unit)? = null) {
    if (!playing.compareAndSet(false, true)) {
        runCatching { onFinished?.invoke() }
        return
    }
    val appCtx = ctx.applicationContext ?: ctx
    Thread({
        try {
            runCatching {
                val pcm = microwaveBeepPcm
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .build()
                runCatching { am?.requestAudioFocus(focusReq) }

                val format = AudioFormat.Builder()
                    .setSampleRate(TIMER_BEEP_SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                try {
                    if (track.state == AudioTrack.STATE_INITIALIZED) {
                        track.write(pcm, 0, pcm.size)
                        track.play()
                        Thread.sleep(900L)
                    }
                } finally {
                    runCatching {
                        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
                    }
                    runCatching { track.release() }
                    runCatching { am?.abandonAudioFocusRequest(focusReq) }
                }
            }
        } finally {
            playing.set(false)
            runCatching { onFinished?.invoke() }
        }
    }, "timer-beep").apply {
        isDaemon = true
        start()
    }
}
