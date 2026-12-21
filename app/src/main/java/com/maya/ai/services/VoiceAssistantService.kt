package com.maya.ai.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.maya.ai.R
import com.maya.ai.ai.AIManager
import com.maya.ai.ai.voice.VoiceManager
import com.maya.ai.data.datastore.PreferencesManager
import com.maya.ai.presentation.main.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class VoiceAssistantService : Service() {

    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var voiceManager: VoiceManager
    private lateinit var preferencesManager: PreferencesManager

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "maya_voice_assistant"
    }

    override fun onCreate() {
        super.onCreate()
        preferencesManager = PreferencesManager(this)
        val aiManager = AIManager(this, preferencesManager)
        voiceManager = VoiceManager(this, aiManager, preferencesManager)
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                createNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, createNotification())
        }
        scope.launch {
            preferencesManager.setMayaActive(true)
            preferencesManager.setWakeWordEnabled(true)
            voiceManager.startWakeWordDetection()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "START_LISTENING" -> voiceManager.startListening()
            "STOP_LISTENING" -> voiceManager.stopListening()
            "TOGGLE_MAYA" -> {
                scope.launch {
                    val currentState = preferencesManager.mayaActive.first()
                    preferencesManager.setMayaActive(!currentState)
                    if (!currentState) voiceManager.startWakeWordDetection()
                    else voiceManager.stopWakeWordDetection()
                    updateNotification()
                }
            }
            else -> scope.launch { voiceManager.startWakeWordDetection() }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        voiceManager.destroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Maya Voice Assistant",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Maya AI voice assistant service"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val togglePendingIntent = PendingIntent.getService(
            this, 1,
            Intent(this, VoiceAssistantService::class.java).apply { action = "TOGGLE_MAYA" },
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Maya AI")
            .setContentText("Listening for Hey Maya")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .addAction(R.drawable.ic_launcher_foreground, "Toggle Maya", togglePendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, createNotification())
    }
}