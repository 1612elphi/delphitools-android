package com.delphi.delphitools.settings

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.delphi.delphitools.MainActivity
import com.delphi.delphitools.R
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * dt-ios JobEffects: what a long job does besides its work. It keeps the screen on, tells the person when it ends
 * and plays a sound; each part follows its setting.
 */
object JobEffects {
    enum class Outcome { Done, Failed, Cancelled }

    private const val CHANNEL = "jobs"
    private const val NOTIFICATION = 1

    private var holds by mutableIntStateOf(0)

    /** Compose state: the activity keeps the screen on while this is true. */
    val keepsScreenOn get() = holds > 0

    /** Compose state, set by the activity: a job that ends on screen sends no notification. */
    var inForeground by mutableStateOf(false)

    /** Keeps the screen on until the returned function is called. Main thread. [always]: whatever the setting is. */
    fun hold(always: Boolean = false): () -> Unit {
        if (!always && !AppSettings.keepAwake.value) return {}
        holds++
        var held = true
        return {
            if (held) holds--
            held = false
        }
    }

    fun ended(context: Context, outcome: Outcome, title: String, @DrawableRes icon: Int = R.drawable.pencil_hourglass) {
        if (outcome == Outcome.Done && AppSettings.sounds.value) chime()
        if (!AppSettings.jobNotifications.value || inForeground || !mayNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Job notifications", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        // dt-ios JobEffects strings
        val text = when (outcome) {
            Outcome.Done -> "Finished! Return at your convenience."
            Outcome.Failed -> "Something went wrong. Please return for details."
            Outcome.Cancelled -> "Job was cancelled."
        }
        manager.notify(
            NOTIFICATION,
            android.app.Notification.Builder(context, CHANNEL)
                .setSmallIcon(icon).setContentTitle(title).setContentText(text)
                .setContentIntent(open).setAutoCancel(true).build(),
        )
    }

    fun mayNotify(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun chime() {
        val samples = chimeSamples()
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(CHIME_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(samples, 0, samples.size)
        track.notificationMarkerPosition = samples.size
        track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(track: AudioTrack) = track.release()
            override fun onPeriodicNotification(track: AudioTrack) = Unit
        })
        track.play()
    }
}

private const val CHIME_RATE = 44_100

/** The web's three-note chime (`app/lib/sounds.ts`): C5, E5, G5, each 70 ms, starting 85 ms apart. */
@VisibleForTesting
internal fun chimeSamples(notes: List<Double> = listOf(523.0, 659.0, 784.0)): ShortArray {
    val gap = 0.085
    val length = 0.07
    val peak = 0.06
    val attack = 0.005
    val samples = ShortArray((((notes.size - 1) * gap + length) * CHIME_RATE).toInt())
    notes.forEachIndexed { index, hertz ->
        val start = (index * gap * CHIME_RATE).toInt()
        for (offset in 0 until (length * CHIME_RATE).toInt()) {
            if (start + offset >= samples.size) break
            val time = offset.toDouble() / CHIME_RATE
            val gain = if (time < attack) peak * time / attack else peak * (0.0001 / peak).pow((time - attack) / (length - attack))
            samples[start + offset] = (sin(2 * PI * hertz * time) * gain * Short.MAX_VALUE).toInt().toShort()
        }
    }
    return samples
}
