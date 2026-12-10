package app.localassistant

import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: swipe down, tap "Assistant" to switch the assistant on or off. */
class ToggleTileService : TileService() {
    override fun onStartListening() = render(AssistantService.running)

    override fun onClick() {
        if (AssistantService.running) {
            AssistantService.stop(this)
            render(false)
        } else {
            val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!micOk || !ModelManager.isReady(this)) {
                startActivityAndCollapse(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                AssistantService.start(this)
                render(true)
            }
        }
    }

    private fun render(on: Boolean) {
        val t = qsTile ?: return
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Assistant"
        t.updateTile()
    }
}
