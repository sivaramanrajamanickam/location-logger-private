package com.example.locationlogger

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.IBinder
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Foreground service: the single place where this app talks to Telegram and to GPS.
 *
 * It always shows a visible notification while active (Android requires this for
 * background location access). It does two independent things on loops:
 *  1. Every `intervalMinutes`, take a location fix, store it locally, and push it to
 *     every linked Telegram chat (you, and anyone else you've linked, e.g. a parent).
 *  2. Continuously long-poll Telegram for incoming messages, and respond to commands
 *     from any already-linked chat, or link a brand-new chat if it sends the current
 *     link code shown in the app.
 */
class LocationLoggerService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private lateinit var prefs: Prefs
    private lateinit var db: AppDatabase
    private var telegram: TelegramClient? = null

    private var loggingJob: Job? = null
    private var pollingJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        db = AppDatabase.getInstance(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val token = prefs.botToken
        if (token.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        telegram = TelegramClient(token)

        startForeground(NOTIFICATION_ID, buildNotification("Starting up…"))

        loggingJob?.cancel()
        loggingJob = scope.launch { loggingLoop() }

        pollingJob?.cancel()
        pollingJob = scope.launch { commandPollingLoop() }

        return START_STICKY
    }

    override fun onDestroy() {
        loggingJob?.cancel()
        pollingJob?.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------------------------------------------------------------------
    // Periodic capture + send
    // ---------------------------------------------------------------------

    private suspend fun loggingLoop() {
        while (true) {
            captureAndReport()
            val intervalMs = TimeUnit.MINUTES.toMillis(prefs.intervalMinutes.coerceAtLeast(1))
            delay(intervalMs)
        }
    }

    private suspend fun captureAndReport() {
        val fix = getCurrentLocation()

        if (fix != null) {
            val entry = LocationEntry(
                timestampMillis = System.currentTimeMillis(),
                latitude = fix.latitude,
                longitude = fix.longitude,
                accuracyMeters = fix.accuracy
            )
            val id = db.locationDao().insert(entry)

            val recipients = prefs.authorizedChatIds
            if (recipients.isNotEmpty()) {
                val allSentOk = recipients.all { chatId -> trySendLocation(chatId, entry) }
                if (allSentOk) {
                    db.locationDao().update(entry.copy(id = id, sentToTelegram = true))
                }
            }
            updateNotification("Last update: ${formatTime(entry.timestampMillis)}")
        } else {
            updateNotification("Waiting for a GPS/network fix…")
        }

        // Also flush anything queued from while we were offline.
        flushUnsent()
    }

    private suspend fun flushUnsent() {
        val recipients = prefs.authorizedChatIds
        if (recipients.isEmpty()) return
        val unsent = db.locationDao().getUnsent()
        for (entry in unsent) {
            val allSentOk = recipients.all { chatId -> trySendLocation(chatId, entry) }
            if (allSentOk) {
                db.locationDao().update(entry.copy(sentToTelegram = true))
            } else {
                break // likely offline; stop and try again next cycle
            }
        }
    }

    private fun trySendLocation(chatId: Long, entry: LocationEntry): Boolean {
        return try {
            telegram?.sendLocation(chatId, entry.latitude, entry.longitude)
            telegram?.sendMessage(
                chatId,
                "Automatic check-in\n${formatTime(entry.timestampMillis)}\n" +
                    "Accuracy: ~${entry.accuracyMeters.toInt()} m"
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    // ---------------------------------------------------------------------
    // On-demand commands via Telegram
    // ---------------------------------------------------------------------

    private suspend fun commandPollingLoop() {
        val tg = telegram ?: return
        while (true) {
            try {
                val updates = tg.getUpdates(prefs.lastUpdateId + 1)
                for (msg in updates) {
                    prefs.lastUpdateId = msg.updateId
                    handleIncoming(msg)
                }
            } catch (e: Exception) {
                delay(TimeUnit.SECONDS.toMillis(10))
            }
        }
    }

    private suspend fun handleIncoming(msg: TelegramClient.IncomingMessage) {
        val tg = telegram ?: return
        val text = msg.text.trim()
        val isAlreadyLinked = msg.chatId in prefs.authorizedChatIds

        // Anyone, linked or not, can link a new chat by supplying the current code shown
        // in the app -- this is how you link your own chat first, and later a parent's.
        if (text.startsWith("/link", ignoreCase = true)) {
            val suppliedCode = text.removePrefix("/link").trim()
            if (suppliedCode.isNotEmpty() && suppliedCode == prefs.linkCode) {
                prefs.addAuthorizedChatId(msg.chatId)
                tg.sendMessage(
                    msg.chatId,
                    "Linked successfully. You'll now receive location check-ins from this device.\n" +
                        "Commands: /last, /history 10, /status, /unlink"
                )
            } else {
                tg.sendMessage(msg.chatId, "That code didn't match. Check the code shown in the app and try again.")
            }
            return
        }

        if (!isAlreadyLinked) {
            tg.sendMessage(
                msg.chatId,
                "This chat isn't linked yet. Send /link followed by the code shown in the app, e.g. /link 123456"
            )
            return
        }

        when {
            text.equals("/last", ignoreCase = true) -> {
                val latest = db.locationDao().getLatest()
                if (latest == null) {
                    tg.sendMessage(msg.chatId, "No location recorded yet.")
                } else {
                    tg.sendLocation(msg.chatId, latest.latitude, latest.longitude)
                    tg.sendMessage(
                        msg.chatId,
                        "Last known location\n${formatTime(latest.timestampMillis)}\n" +
                            "Accuracy: ~${latest.accuracyMeters.toInt()} m"
                    )
                }
            }

            text.equals("/status", ignoreCase = true) -> {
                val latest = db.locationDao().getLatest()
                val status = if (prefs.trackingEnabled) "ACTIVE" else "STOPPED"
                tg.sendMessage(
                    msg.chatId,
                    "Tracking: $status\n" +
                        "Interval: every ${prefs.intervalMinutes} min\n" +
                        "Linked recipients: ${prefs.authorizedChatIds.size}\n" +
                        "Last fix: ${latest?.let { formatTime(it.timestampMillis) } ?: "none yet"}"
                )
            }

            text.startsWith("/history", ignoreCase = true) -> {
                val parts = text.split(" ")
                val n = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 1000) ?: 20
                val recent = db.locationDao().getRecent(n)
                if (recent.isEmpty()) {
                    tg.sendMessage(msg.chatId, "No history yet.")
                } else {
                    val csv = buildString {
                        append("timestamp,latitude,longitude,accuracy_m\n")
                        for (e in recent.reversed()) {
                            append("${formatTime(e.timestampMillis)},${e.latitude},${e.longitude},${e.accuracyMeters}\n")
                        }
                    }
                    tg.sendDocument(msg.chatId, "location_history.csv", csv)
                }
            }

            text.equals("/unlink", ignoreCase = true) -> {
                prefs.removeAuthorizedChatId(msg.chatId)
                tg.sendMessage(msg.chatId, "This chat has been unlinked and will no longer receive updates.")
            }

            else -> {
                tg.sendMessage(msg.chatId, "Commands: /last, /history [n], /status, /unlink")
            }
        }
    }

    // ---------------------------------------------------------------------
    // Location + notification helpers
    // ---------------------------------------------------------------------

    private suspend fun getCurrentLocation(): Location? {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) return null

        return try {
            val client = LocationServices.getFusedLocationProviderClient(this)
            val request = CurrentLocationRequest.Builder()
                .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                .setMaxUpdateAgeMillis(TimeUnit.MINUTES.toMillis(5))
                .build()
            client.getCurrentLocation(request, null).await()
        } catch (e: Exception) {
            null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Location Logger",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows while this device is reporting its location to your Telegram."
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, openAppIntent,
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Location Logger is active")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun updateNotification(contentText: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun formatTime(millis: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return fmt.format(Date(millis))
    }

    companion object {
        const val CHANNEL_ID = "location_logger_channel"
        const val NOTIFICATION_ID = 1001
    }
}
