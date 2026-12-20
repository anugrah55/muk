package io.github.anugrah55.muk

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MukService.connected.value?.stop("notification")
    }
}

class RunNotification(private val service: MukService) {
    private val manager = service.getSystemService(NotificationManager::class.java)
    private val channel = "running"
    private val id = 915
    @SuppressLint("MissingPermission")
    fun show() {
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(channel, "Running tasks",
            NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val stop = PendingIntent.getBroadcast(service, 0, Intent(service, StopReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(id, Notification.Builder(service, channel)
            .setSmallIcon(R.drawable.ic_voice).setContentTitle(".muk is active")
            .setContentText("Tap Stop or press volume down")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .setContentIntent(stop).build())
    }
    fun hide() = manager.cancel(id)
}
