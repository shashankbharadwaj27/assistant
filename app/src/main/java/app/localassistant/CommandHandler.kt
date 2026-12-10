package app.localassistant

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Turns the recognised sentence into an action.
 * Nothing here logs or stores what you said.
 */
class CommandHandler(
    private val ctx: Context,
    private val speaker: Speaker,
    private val music: MusicPlayer,
    private val onQuit: () -> Unit
) {
    private val pm = ctx.packageManager

    fun handle(raw: String) {
        val t = raw.lowercase(Locale.ROOT).trim()
            .replace(Regex("^(please|hey phone|okay phone|ok phone)\\s+"), "").trim()
        if (t.isEmpty()) return

        fun has(vararg words: String) = words.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(t) }

        when {
            // ---- assistant itself
            has("stop listening", "go to sleep", "goodbye", "turn off assistant", "shut down") -> {
                speaker.say("Goodbye."); onQuit()
            }
            has("what can you do", "help") -> speaker.say(HELP)

            // ---- phone navigation (needs the accessibility switch)
            t == "go home" || has("home screen") -> nav(AccessibilityService.GLOBAL_ACTION_HOME)
            t == "go back" || t == "back" -> nav(AccessibilityService.GLOBAL_ACTION_BACK)
            has("recent apps", "recents", "app switcher") -> nav(AccessibilityService.GLOBAL_ACTION_RECENTS)
            has("notifications", "notification panel") -> nav(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            has("quick settings") -> nav(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            has("lock screen", "lock the phone", "lock phone") ->
                if (Build.VERSION.SDK_INT >= 28) nav(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                else speaker.say("Locking the screen needs Android 9 or newer.")

            // ---- music
            t == "play" || has("resume", "continue music", "continue playing") -> music.resume()
            t.startsWith("play ") -> playMusic(t.removePrefix("play "))
            has("pause") -> music.pause()
            has("next", "skip") -> music.next()
            has("previous song", "previous track", "last song") -> music.previous()
            has("stop") -> music.stop()

            // ---- device
            has("volume", "louder", "quieter", "mute", "unmute") -> volume(t)
            has("flashlight", "torch", "flash light") -> torch(!has("off", "disable"))
            has("timer") -> timer(t)
            Regex("^(open|launch|start) (.+)").find(t) != null ->
                openApp(Regex("^(open|launch|start) (.+)").find(t)!!.groupValues[2])
            Regex("^(call|phone|dial) (.+)").find(t) != null ->
                call(Regex("^(call|phone|dial) (.+)").find(t)!!.groupValues[2])
            Regex("\\b(what time|what's the time|what is the time|current time|tell me the time)\\b").containsMatchIn(t) ->
                speaker.say("It's " + SimpleDateFormat("h:mm a", Locale.US).format(Date()))
            Regex("\\b(what's the date|what is the date|today's date|what day)\\b").containsMatchIn(t) ->
                speaker.say("Today is " + SimpleDateFormat("EEEE, d MMMM", Locale.US).format(Date()))
            has("battery") -> {
                val bm = ctx.getSystemService(BatteryManager::class.java)
                speaker.say("Battery is at ${bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} percent")
            }

            // ---- ask anything
            SEARCH_START.containsMatchIn(t) -> ask(t)

            else -> speaker.say("Sorry, I didn't catch that.")
        }
    }

    // ---------------------------------------------------------------- music
    private fun playMusic(rest: String) {
        var q = rest.trim()
            .replace(Regex("\\s+(on|from|in)\\s+(you ?tube|youtube music)$"), "")
            .removePrefix("the song ").removePrefix("song ").removePrefix("some ").trim()
        if (q.isEmpty() || q == "music" || q == "the music") { music.resume(); return }
        try {
            speaker.say(music.play(q))
        } catch (e: Exception) {
            speaker.say("I couldn't reach YouTube. Check your internet connection.")
        }
    }

    // ---------------------------------------------------------------- search
    private fun ask(t: String) {
        val q = t.replace(Regex("^(search for|search|look up|google|tell me about|who is|who was|who are|what is|what was|what are|what's|define|explain)\\s+"), "")
            .removePrefix("the ").trim()
        try {
            val a = WebAnswers.answer(q)
            speaker.say(a ?: "I couldn't find an answer for $q.")
        } catch (e: IOException) {
            speaker.say("I couldn't reach the internet.")
        }
    }

    // ---------------------------------------------------------------- device
    private fun nav(action: Int) {
        val s = PhoneControlService.instance
        if (s == null) speaker.say("Please switch on phone control in the Local Assistant app first.")
        else s.performGlobalAction(action)
    }

    private fun volume(t: String) {
        fun h(vararg w: String) = w.any { Regex("\\b$it\\b").containsMatchIn(t) }
        val am = ctx.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val n = Words.firstNumber(t)
        val flag = AudioManager.FLAG_SHOW_UI
        when {
            n != null -> am.setStreamVolume(AudioManager.STREAM_MUSIC, max * n.coerceIn(0, 100) / 100, flag)
            h("max", "maximum", "full") -> am.setStreamVolume(AudioManager.STREAM_MUSIC, max, flag)
            h("unmute") -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, flag)
            h("mute") -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, flag)
            h("up", "increase", "raise", "louder", "higher") ->
                repeat(3) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, flag) }
            h("down", "decrease", "lower", "quieter", "reduce") ->
                repeat(3) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, flag) }
        }
    }

    private fun torch(on: Boolean) {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        if (id == null) speaker.say("This phone has no flashlight.") else cm.setTorchMode(id, on)
    }

    private fun timer(t: String) {
        val secs = Words.durationSeconds(t)
        if (secs <= 0) { speaker.say("For how long?"); return }
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, secs)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Assistant timer")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(i)
            speaker.say("Timer set for ${describe(secs)}.")
        } catch (e: ActivityNotFoundException) {
            speaker.say("No clock app can set timers on this phone.")
        }
    }

    private fun describe(secs: Int): String {
        val parts = ArrayList<String>()
        val h = secs / 3600; val m = secs % 3600 / 60; val s = secs % 60
        if (h > 0) parts.add("$h hour${if (h > 1) "s" else ""}")
        if (m > 0) parts.add("$m minute${if (m > 1) "s" else ""}")
        if (s > 0) parts.add("$s second${if (s > 1) "s" else ""}")
        return parts.joinToString(" ")
    }

    // ---------------------------------------------------------------- apps
    private fun openApp(spoken: String) {
        val name = norm(spoken).let { ALIASES[it] ?: it }
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
        val best = apps.map { it to norm(it.loadLabel(pm).toString()) }
            .minByOrNull { (_, label) -> score(name, label) }
        if (best == null || !accept(name, best.second)) {
            speaker.say("I couldn't find an app called $spoken.")
            return
        }
        val intent = pm.getLaunchIntentForPackage(best.first.activityInfo.packageName)
        if (intent == null) { speaker.say("I couldn't open that app."); return }
        speaker.say("Opening ${best.first.loadLabel(pm)}.")
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---------------------------------------------------------------- calls
    private fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun call(target: String) {
        if (!granted(Manifest.permission.CALL_PHONE)) {
            speaker.say("I need phone permission. Open the Local Assistant app and allow it."); return
        }
        val digits = Words.spokenDigits(target)
        val number: String
        val label: String
        if (digits != null && digits.length >= 5) {
            number = digits; label = digits.toCharArray().joinToString(" ")
        } else {
            if (!granted(Manifest.permission.READ_CONTACTS)) {
                speaker.say("I need contacts permission. Open the Local Assistant app and allow it."); return
            }
            val found = findContact(target)
            if (found == null) { speaker.say("I couldn't find $target in your contacts."); return }
            label = found.first; number = found.second
        }
        speaker.say("Calling $label.")
        ctx.startActivity(
            Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun findContact(spoken: String): Pair<String, String>? {
        val want = norm(spoken)
        var best: Pair<String, String>? = null
        var bestScore = Int.MAX_VALUE
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val num = c.getString(1) ?: continue
                val sc = score(want, norm(name))
                if (sc < bestScore && accept(want, norm(name))) { bestScore = sc; best = name to num }
            }
        }
        return best
    }

    // ---------------------------------------------------------------- fuzzy matching
    private fun norm(s: String) = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    /** 0 = same, 1 = one contains the other, else edit distance + 2. Lower is better. */
    private fun score(a: String, b: String): Int {
        if (a == b) return 0
        if (a.length >= 3 && b.length >= 3 && (a in b || b in a)) return 1
        return lev(a, b) + 2
    }

    private fun accept(a: String, b: String): Boolean {
        val s = score(a, b)
        return s <= 1 || (s - 2) <= maxOf(1, a.length / 4)
    }

    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return d[b.length]
    }

    companion object {
        private val SEARCH_START = Regex(
            "^(search for|search|look up|google|tell me about|who is|who was|who are|what is|what was|what are|what's|" +
                "define|explain|when is|when was|where is|where are|how many|how much|how old|how tall|how far|" +
                "how does|how do|why is|why do|why does|which|capital of)\\b"
        )
        private val ALIASES = mapOf(
            "whatsup" to "whatsapp", "whatsap" to "whatsapp", "watsapp" to "whatsapp",
            "insta" to "instagram", "gmail" to "gmail", "maps" to "maps"
        )
        private const val HELP = "You can say: play a song, pause, next, volume up, flashlight on, " +
            "open an app, call someone, set a timer, what time is it, or ask me a question, " +
            "like who is Albert Einstein."
    }
}
