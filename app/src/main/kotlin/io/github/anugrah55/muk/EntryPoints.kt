package io.github.anugrah55.muk

import android.app.Activity
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** Never accept a task or start a microphone from an external intent. */
open class AssistActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val service = MukService.connected.value
        if (service == null || !muk.prefs.getBoolean("ready", false) || muk.providers.active().isEmpty()) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (!service.running && !service.locked) {
            val fromTile = this is TileActivity
            service.scope.launch {
                yield()
                if (fromTile) service.startPreferred() else service.pill.input()
            }
        }
        finish()
    }
}
class TileActivity : AssistActivity()

class MukTile : TileService() {
    private fun openAssistant() {
        val intent = Intent(this, TileActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        if (Build.VERSION.SDK_INT >= 34) {
            val target = PendingIntent.getActivity(this, 50, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(target)
        } else openBeforeAndroid14(intent)
    }

    // The PendingIntent overload was added in API 34. Earlier systems only have the Intent API.
    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openBeforeAndroid14(intent: Intent) {
        check(Build.VERSION.SDK_INT < 34)
        startActivityAndCollapse(intent)
    }
    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { openAssistant() } else openAssistant()
    }
}

fun Activity.offerTile() {
    fun notice(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    val manual = "Open Quick settings, tap Edit, then add .muk."
    if (Build.VERSION.SDK_INT < 33) { notice(manual); return }
    try {
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, MukTile::class.java), ".muk", Icon.createWithResource(this,R.drawable.ic_voice),
            mainExecutor
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> notice("Added .muk to Quick settings.")
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> notice(".muk is in Quick settings.")
                else -> notice(manual)
            }
        }
    } catch (_: Exception) { notice(manual) }
}
