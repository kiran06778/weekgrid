package dev.weekgrid.gym.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.os.PowerManager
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
    val peak = 0.72 * Short.MAX_VALUE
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
            val wave = (sin(angle) + 0.08 * sin(2.0 * angle)) / 1.08
            pcm[start + i] = (wave * env * peak).roundToInt().toShort()
        }
    }
    return pcm
}

private val microwaveBeepPcm: ShortArray by lazy { generateMicrowaveBeepPcm() }
private val silenceTailPcm: ShortArray by lazy { ShortArray(TIMER_BEEP_SAMPLE_RATE * 200 / 1000) }
private val playing = AtomicBoolean(false)

private fun hasExternalAudioOutput(am: AudioManager?): Boolean {
    if (am == null) return false
    return runCatching {
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { d ->
            when (d.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_BLE_BROADCAST,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                -> true
                else -> false
            }
        }
    }.getOrDefault(false)
}

private fun chooseAudioUsage(am: AudioManager?): Pair<Int, Int> {
    val alarmVol = runCatching { am?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 1 }.getOrDefault(1)
    val musicVol = runCatching { am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 1 }.getOrDefault(1)
    val external = hasExternalAudioOutput(am)
    return when {
        external && musicVol > 0 -> AudioAttributes.USAGE_MEDIA to AudioManager.STREAM_MUSIC
        alarmVol > 0 -> AudioAttributes.USAGE_ALARM to AudioManager.STREAM_ALARM
        musicVol > 0 -> AudioAttributes.USAGE_MEDIA to AudioManager.STREAM_MUSIC
        else -> AudioAttributes.USAGE_ALARM to AudioManager.STREAM_ALARM
    }
}

private fun playFallbackTone(streamType: Int) {
    runCatching {
        val tg = ToneGenerator(streamType, 95)
        try {
            repeat(3) { idx ->
                tg.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
                Thread.sleep(if (idx < 2) 310L else 220L)
            }
        } finally {
            runCatching { tg.release() }
        }
    }
}

/** Plays the microwave-style completion beep asynchronously using streaming AudioTrack + fallback tone. */
fun playTimerBeep(ctx: Context, onFinished: (() -> Unit)? = null) {
    if (!playing.compareAndSet(false, true)) {
        runCatching { onFinished?.invoke() }
        return
    }
    val appCtx = ctx.applicationContext ?: ctx
    Thread({
        val pm = runCatching { appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager }.getOrNull()
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "weekgrid:timer-beep")?.apply {
                setReferenceCounted(false)
                acquire(2500L)
            }
        }.getOrNull()
        try {
            val am = runCatching { appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }.getOrNull()
            val (usage, fallbackStream) = chooseAudioUsage(am)
            val attrs = AudioAttributes.Builder()
                .setUsage(usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .build()
            runCatching { am?.requestAudioFocus(focusReq) }

            var playedOk = false
            try {
                runCatching {
                    val pcm = microwaveBeepPcm
                    val tail = silenceTailPcm
                    val minBuf = AudioTrack.getMinBufferSize(
                        TIMER_BEEP_SAMPLE_RATE,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    )
                    val pcmBytes = (pcm.size + tail.size) * 2
                    val bufBytes = if (minBuf > 0) maxOf(minBuf, pcmBytes) else pcmBytes
                    val format = AudioFormat.Builder()
                        .setSampleRate(TIMER_BEEP_SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                    val track = AudioTrack.Builder()
                        .setAudioAttributes(attrs)
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(bufBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()

                    try {
                        if (track.state == AudioTrack.STATE_INITIALIZED) {
                            runCatching { track.setVolume(1.0f) }
                            track.play()
                            val written = track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
                            if (written > 0) {
                                track.write(tail, 0, tail.size, AudioTrack.WRITE_BLOCKING)
                                val deadline = System.currentTimeMillis() + 1400L
                                while (System.currentTimeMillis() < deadline) {
                                    val head = runCatching { track.playbackHeadPosition }.getOrDefault(pcm.size)
                                    if (head >= pcm.size) break
                                    Thread.sleep(25L)
                                }
                                Thread.sleep(160L)
                                playedOk = true
                            }
                        }
                    } finally {
                        runCatching {
                            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
                        }
                        runCatching { track.release() }
                    }
                }
                if (!playedOk) {
                    playFallbackTone(fallbackStream)
                }
            } finally {
                runCatching { am?.abandonAudioFocusRequest(focusReq) }
            }
        } finally {
            runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            playing.set(false)
            runCatching { onFinished?.invoke() }
        }
    }, "timer-beep").apply {
        isDaemon = true
        start()
    }
}
