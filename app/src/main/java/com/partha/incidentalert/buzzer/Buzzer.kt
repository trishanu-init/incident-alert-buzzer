package com.partha.incidentalert.buzzer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.partha.incidentalert.R
import com.partha.incidentalert.data.BuzzerSound
import com.partha.incidentalert.data.Store
import com.partha.incidentalert.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Plays the alarm on the ALARM audio stream (so it rings in silent mode),
 * and stops on: notification "Stop" button, in-app Stop, volume keys
 * (via [com.partha.incidentalert.service.VolumeKeyService]), the power
 * button (seen as the screen turning on or off), or the auto-stop timer.
 */
object Buzzer {
    private const val TAG = "Buzzer"
    const val CHANNEL_ID = "buzzer"
    private const val NOTIF_ID = 4711

    /** Ignore screen on/off events this soon after starting, in case the
     *  incoming message itself lights up the screen. */
    private const val SCREEN_GRACE_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val _ringing = MutableStateFlow<String?>(null)
    /** Name of the rule that is ringing, or null when silent. */
    val ringing: StateFlow<String?> = _ringing.asStateFlow()

    private var track: AudioTrack? = null
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var previousAlarmVolume: Int? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var startedAt = 0L
    private var appContext: Context? = null

    val isRinging: Boolean get() = _ringing.value != null

    fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, "Buzzer", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Shown while the buzzer is ringing, with a Stop button"
            setSound(null, null) // the app plays the sound itself
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }

    @Synchronized
    fun start(context: Context, soundId: String, ruleName: String, detail: String, autoStopSeconds: Int) {
        val ctx = context.applicationContext
        appContext = ctx
        if (isRinging) stopInternal("restart")

        startedAt = SystemClock.elapsedRealtime()
        _ringing.value = ruleName.ifBlank { "Buzzer" }

        val pm = ctx.getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IncidentAlert:buzzer").apply {
            acquire(if (autoStopSeconds > 0) autoStopSeconds * 1000L + 5_000 else 30 * 60_000L)
        }

        if (Store.get(ctx).maxVolume.value) raiseAlarmVolume(ctx)

        runCatching { playSound(ctx, soundId) }
            .onFailure {
                Log.w(TAG, "Sound $soundId failed, falling back to built-in beep", it)
                runCatching { playTone(BuzzerSound.DEFAULT_ID) }
            }
        vibrate(ctx)
        registerScreenReceiver(ctx)
        showNotification(ctx, ruleName, detail)

        main.removeCallbacksAndMessages(null)
        if (autoStopSeconds > 0) main.postDelayed({ stop("timeout") }, autoStopSeconds * 1000L)
    }

    fun stop(reason: String) {
        synchronized(this) { stopInternal(reason) }
    }

    private fun stopInternal(reason: String) {
        if (!isRinging) return
        Log.i(TAG, "Stopping buzzer: $reason")
        main.removeCallbacksAndMessages(null)
        runCatching { track?.stop() }; runCatching { track?.release() }; track = null
        runCatching { player?.stop() }; runCatching { player?.release() }; player = null
        appContext?.let { ctx ->
            vibrator(ctx)?.cancel()
            restoreAlarmVolume(ctx)
            screenReceiver?.let { runCatching { ctx.unregisterReceiver(it) } }
            NotificationManagerCompat.from(ctx).cancel(NOTIF_ID)
        }
        screenReceiver = null
        wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null
        _ringing.value = null
    }

    private fun playSound(ctx: Context, soundId: String) {
        when {
            soundId.startsWith("tone:") -> playTone(soundId)
            soundId == "system:alarm" -> playUri(
                ctx,
                RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            )
            soundId.startsWith(BuzzerSound.URI_PREFIX) ->
                playUri(ctx, Uri.parse(soundId.removePrefix(BuzzerSound.URI_PREFIX)))
            else -> playTone(BuzzerSound.DEFAULT_ID)
        }
    }

    private val alarmAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private fun playTone(id: String) {
        val pcm = ToneSynth.render(id)
        val t = AudioTrack.Builder()
            .setAudioAttributes(alarmAttributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(ToneSynth.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        t.write(pcm, 0, pcm.size)
        t.setLoopPoints(0, pcm.size, -1)
        t.play()
        track = t
    }

    private fun playUri(ctx: Context, uri: Uri) {
        player = MediaPlayer().apply {
            setAudioAttributes(alarmAttributes)
            setDataSource(ctx, uri)
            isLooping = true
            setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK)
            prepare()
            start()
        }
    }

    private fun raiseAlarmVolume(ctx: Context) {
        val am = ctx.getSystemService(AudioManager::class.java)
        runCatching {
            previousAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
    }

    private fun restoreAlarmVolume(ctx: Context) {
        val prev = previousAlarmVolume ?: return
        previousAlarmVolume = null
        runCatching {
            ctx.getSystemService(AudioManager::class.java)
                .setStreamVolume(AudioManager.STREAM_ALARM, prev, 0)
        }
    }

    private fun vibrator(ctx: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31)
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)

    private fun vibrate(ctx: Context) {
        val v = vibrator(ctx) ?: return
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        @Suppress("DEPRECATION")
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0), attrs)
    }

    /**
     * Android does not let ordinary apps see the power button. What we can
     * see is the screen turning off (power pressed while the screen is on)
     * or on (power pressed while the phone is asleep). Either one stops the
     * buzzer, after a short grace period.
     */
    private fun registerScreenReceiver(ctx: Context) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (SystemClock.elapsedRealtime() - startedAt < SCREEN_GRACE_MS) return
                stop("power button (${intent.action?.substringAfterLast('.')})")
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(ctx, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenReceiver = r
    }

    private fun showNotification(ctx: Context, ruleName: String, detail: String) {
        val stop = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, StopBuzzerReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val open = PendingIntent.getActivity(
            ctx, 1, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alert)
            .setContentTitle("Alert: ${ruleName.ifBlank { "message matched" }}")
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(open)
            .setDeleteIntent(stop)
            .addAction(0, "Stop", stop)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIF_ID, n) }
            .onFailure { Log.w(TAG, "No permission to post the buzzer notification", it) }
    }
}

class StopBuzzerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Buzzer.stop("notification")
}
