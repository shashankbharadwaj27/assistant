package app.localassistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var toggle: Button
    private lateinit var modelBtn: Button
    private lateinit var permBtn: Button
    private lateinit var overlayBtn: Button
    private lateinit var a11yBtn: Button
    private lateinit var batteryBtn: Button
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var downloading = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, sp: Float, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = sp
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(8), 0, dp(4))
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }
        col.addView(text("Local Assistant", 28f, true))
        status = text("", 16f); col.addView(status)

        toggle = button("Turn ON") { onToggle() }.apply { textSize = 20f; setPadding(0, dp(18), 0, dp(18)) }
        col.addView(toggle)

        col.addView(text("One-time setup", 18f, true).apply { setPadding(0, dp(24), 0, dp(4)) })
        modelBtn = button("") { downloadModel() }; col.addView(modelBtn)
        permBtn = button("") { askPermissions() }; col.addView(permBtn)
        overlayBtn = button("") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }; col.addView(overlayBtn)
        a11yBtn = button("") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }; col.addView(a11yBtn)
        batteryBtn = button("") {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }; col.addView(batteryBtn)
        col.addView(button("Open app settings (Oppo: allow auto-start)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        col.addView(text("What you can say", 18f, true).apply { setPadding(0, dp(24), 0, dp(4)) })
        col.addView(text(
            "Say \u201CHey phone\u201D, wait for the beep, then:\n\n" +
            "\u2022 play arijit singh\n\u2022 pause / resume / next / stop\n" +
            "\u2022 volume up / volume down / set volume to fifty\n" +
            "\u2022 flashlight on / off\n\u2022 open whatsapp\n\u2022 call mom\n" +
            "\u2022 set a timer for five minutes\n\u2022 what time is it / battery level\n" +
            "\u2022 who is APJ Abdul Kalam (answer is spoken)\n" +
            "\u2022 go home / go back / recent apps\n\u2022 stop listening\n\n" +
            "You can also switch it on from the notification or from the Quick Settings tile: " +
            "swipe down, tap the pencil, and drag \u201CAssistant\u201D into your tiles.", 15f
        ))

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun missingPerms(): List<String> {
        val all = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= 33) all.add("android.permission.POST_NOTIFICATIONS")
        return all.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    }

    private fun micOk() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun a11yOn(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains("$packageName/")
    }

    private fun refresh() {
        val modelReady = ModelManager.isReady(this)
        val overlay = Settings.canDrawOverlays(this)
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        fun tick(b: Boolean) = if (b) "\u2713 " else ""

        if (!downloading) modelBtn.text = if (modelReady) "\u2713 1. Speech model installed" else "1. Download speech model (~36 MB, once)"
        modelBtn.isEnabled = !downloading && !modelReady
        permBtn.text = "${tick(missingPerms().isEmpty())}2. Allow microphone, calls, contacts"
        overlayBtn.text = "${tick(overlay)}3. Allow \u201Cdisplay over other apps\u201D (to open apps)"
        a11yBtn.text = "${tick(a11yOn())}4. Switch on phone control (Home, Back, Recents)"
        batteryBtn.text = "${tick(battery)}5. Don\u2019t restrict battery for this app"

        toggle.isEnabled = modelReady && micOk()
        if (AssistantService.running) {
            toggle.text = "Turn OFF"
            status.text = "Listening. Say \u201CHey phone\u201D."
        } else {
            toggle.text = "Turn ON"
            status.text = if (toggle.isEnabled) "Off." else "Finish steps 1 and 2 below to start."
        }
    }

    private fun onToggle() {
        if (AssistantService.running) AssistantService.stop(this) else AssistantService.start(this)
        ui.postDelayed({ refresh() }, 700)
        ui.postDelayed({ refresh() }, 2500)
    }

    private fun askPermissions() {
        val m = missingPerms()
        if (m.isEmpty()) Toast.makeText(this, "All permissions already allowed", Toast.LENGTH_SHORT).show()
        else requestPermissions(m.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun downloadModel() {
        if (downloading) return
        downloading = true
        modelBtn.isEnabled = false
        modelBtn.text = "Downloading\u2026 0%"
        Thread {
            try {
                var last = -1
                ModelManager.download(this) { p ->
                    if (p != last) { last = p; runOnUiThread { modelBtn.text = "Downloading\u2026 $p%" } }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Download failed: ${e.message}", Toast.LENGTH_LONG).show() }
            } finally {
                downloading = false
                runOnUiThread { refresh() }
            }
        }.start()
    }
}
