package com.sidpatchy.Starling

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Keep one inbox collector across activity recreation and while the live node is in the background. */
class StarlingApplication : Application() {
    val node by lazy { SdkReticulumNode(noBackupFilesDir.resolve("reticulum").path) }
    val chat by lazy {
        ReticulumChatRepository(LocalPreviewChatRepository(), node.transport, AndroidChatStateStore(this))
    }
    val controller: ReticulumNodeController by lazy {
        object : ReticulumNodeController by node {
            override suspend fun start(config: ReticulumNodeConfig) {
                node.start(config)
                if (state.value is ReticulumNodeState.Running) {
                    val context = this@StarlingApplication
                    try {
                        ContextCompat.startForegroundService(context, Intent(context, ReticulumNodeService::class.java))
                    } catch (e: IllegalStateException) {
                        // Android may have backgrounded the activity during native startup.
                        node.disconnect()
                    }
                }
            }
        }
    }
}

class ReticulumNodeService : Service() {
    private var observer: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = "reticulum"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "Reticulum connection", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        startForeground(1, NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("Starling")
            .setContentText("Reticulum node running")
            .setContentIntent(open)
            .setOngoing(true)
            .build())
        val node = (application as StarlingApplication).node
        observer?.cancel()
        observer = CoroutineScope(Dispatchers.Main).launch {
            node.state.collect { state ->
                if (state !is ReticulumNodeState.Running && state !is ReticulumNodeState.Starting) stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observer?.cancel()
        super.onDestroy()
    }
}
