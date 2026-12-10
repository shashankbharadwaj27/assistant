package app.localassistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.service.quicksettings.TileService
import android.widget.Toast
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The always-on part. Listens for "Hey phone" using a tiny offline recogniser,
 * then listens for one command with the full offline model.
 * Audio is processed in memory only: it is never written to disk or sent anywhere.
 */
class AssistantService : Service() {

    companion object {
        const val ACTION_STOP = "app.localassistant.STOP"
        private const val CHANNEL = "assistant"
        @Volatile var running = false

        fun start(ctx: Context) {
            val i = Intent(ctx, AssistantService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, AssistantService::class.java))
        }
    }

    @Volatile private var alive = false
    private var worker: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var speaker: Speaker? = null
    @Volatile private var music: MusicPlayer? = null
    private val busy = AtomicBoolean(false)
    private val commands = Executors.newSingleThreadExecutor()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (alive) return START_STICKY

        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!micOk || !ModelManager.isReady(this)) {
            Toast.makeText(this, "Open Local Assistant and finish setup first", Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }
        alive = true
        running = true
        refreshTile()
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "localassistant:listen").apply { acquire() }
        worker = Thread { runAssistant() }.apply { name = "assistant-loop"; start() }
        return START_STICKY
    }

    override fun onDestroy() {
        alive = false
        running = false
        try { worker?.join(2000) } catch (_: InterruptedException) {}
        speaker?.shutdown()
        music?.release()
        commands.shutdownNow()
        wakeLock?.let { if (it.isHeld) it.release() }
        refreshTile()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ main loop
    private fun runAssistant() {
        var model: Model? = null
        var wakeRec: Recognizer? = null
        var cmdRec: Recognizer? = null
        var rec: AudioRecord? = null
        var tone: ToneGenerator? = null
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS)
            val m = Model(ModelManager.dir(this).absolutePath)
            model = m
            val sp = Speaker(this); speaker = sp
            val mp = MusicPlayer(this); music = mp
            val handler = CommandHandler(this, sp, mp) { stopSelf() }
            val sr = Config.SAMPLE_RATE
            val wake = Recognizer(m, sr.toFloat(), Config.WAKE_GRAMMAR); wakeRec = wake
            val cmd = Recognizer(m, sr.toFloat()); cmdRec = cmd
            val beep = ToneGenerator(AudioManager.STREAM_MUSIC, 70); tone = beep

            sp.say("Assistant ready. Say hey phone.")

            val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val bufSize = maxOf(minBuf, sr)
            var r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sr,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                r.release()
                r = AudioRecord(MediaRecorder.AudioSource.MIC, sr,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
            }
            if (r.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Microphone unavailable")
            rec = r
            r.startRecording()

            val buf = ByteArray(4096)         // about 128 ms of audio
            var commandMode = false
            var deadline = 0L
            var wasBusy = false

            while (alive) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) { Thread.sleep(20); continue }

                // Ignore the mic while we are speaking or running a command.
                if (busy.get() || sp.isBusy()) { wasBusy = true; continue }
                if (wasBusy) { wake.reset(); cmd.reset(); commandMode = false; wasBusy = false }

                val now = System.currentTimeMillis()
                if (!commandMode) {
                    val heard = if (wake.acceptWaveForm(buf, n)) field(wake.result, "text")
                                else field(wake.partialResult, "partial")
                    if (heard.contains("phone")) {
                        wake.reset(); cmd.reset()
                        commandMode = true
                        deadline = now + 7000
                        mp.duck(true)
                        beep.startTone(ToneGenerator.TONE_PROP_ACK, 120)
                    }
                } else if (cmd.acceptWaveForm(buf, n)) {
                    val text = field(cmd.result, "text")
                    commandMode = false
                    wake.reset()
                    if (text.isBlank()) {
                        mp.duck(false)
                    } else {
                        busy.set(true)
                        commands.execute {
                            try {
                                handler.handle(text)
                            } catch (e: Exception) {
                                sp.say("Sorry, something went wrong.")
                            } finally {
                                mp.duck(false)
                                busy.set(false)
                            }
                        }
                    }
                } else {
                    if (field(cmd.partialResult, "partial").isNotEmpty()) deadline = maxOf(deadline, now + 4000)
                    if (now > deadline) {          // nobody spoke
                        cmd.reset(); wake.reset()
                        commandMode = false
                        mp.duck(false)
                    }
                }
            }
        } catch (t: Throwable) {
            speaker?.say("The assistant stopped because of an error.")
            stopSelf()
        } finally {
            try { rec?.stop() } catch (_: Exception) {}
            rec?.release()
            tone?.release()
            wakeRec?.close()
            cmdRec?.close()
            model?.close()
        }
    }

    private fun field(json: String, key: String): String =
        try { JSONObject(json).optString(key, "") } catch (e: Exception) { "" }

    // ------------------------------------------------------------------ notification
    private fun goForeground() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Assistant status", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, AssistantService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        @Suppress("DEPRECATION")
        val n = b.setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Assistant is listening")
            .setContentText("Say \u201CHey phone\u201D, then a command")
            .setContentIntent(open)
            .addAction(R.drawable.ic_mic, "Turn off", stop)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
    }

    private fun refreshTile() {
        try {
            TileService.requestListeningState(this, ComponentName(this, ToggleTileService::class.java))
        } catch (_: Exception) {}
    }
}
