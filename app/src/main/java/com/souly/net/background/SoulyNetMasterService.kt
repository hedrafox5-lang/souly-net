package com.souly.net.background

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.souly.net.core.BrowserMode
import com.souly.net.core.RamMonitor
import com.souly.net.core.SoulyNetConfig
import com.souly.net.ui.MainActivity
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class SoulyNetMasterService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var config: SoulyNetConfig
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    override fun onCreate() {
        super.onCreate()
        config = SoulyNetConfig(this)
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("جاهز (5 حسابات خلفية)"))
        startLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                config.mode = BrowserMode.ULTRA_LITE
                stopAllWorkers()
                updateNotification("متوقف مؤقتاً (وضع Ultra-Lite)")
            }
            ACTION_RESUME_ALL -> {
                config.background5Enabled = true
                updateNotification("يعمل في الخلفية (5 حسابات)")
            }
        }
        return START_STICKY
    }

    private fun startLoop() {
        scope.launch {
            while (isActive) {
                try {
                    val freeRam = RamMonitor.getFreeRamMb(this@SoulyNetMasterService)
                    if (freeRam in 1..config.autoThrottleMb.toLong() && config.background5Enabled) {
                        config.mode = BrowserMode.ULTRA_LITE
                        stopAllWorkers()
                        updateNotification("توفير رام تلقائي (${freeRam}MB) — تم فصل الخلفية")
                    } else if (config.background5Enabled && config.hubApiToken.isNotBlank()) {
                        pollPendingPrompts()
                    }
                } catch (_: Exception) {
                }
                delay(5000L)
            }
        }
    }

    private fun pollPendingPrompts() {
        val url = "${config.hubBaseUrl}/api/v1/soulynet/prompts/pending"
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${config.hubApiToken}")
            .addHeader("Accept", "application/json")
            .get()
            .build()

        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return
            val body = resp.body?.string() ?: return
            val json = JSONObject(body)
            val prompts = json.optJSONArray("prompts") ?: return
            for (i in 0 until prompts.length()) {
                val item = prompts.getJSONObject(i)
                val promptId = item.optLong("id", 0L)
                val accountCode = item.optString("account_code", "Account-1")
                val promptText = item.optString("prompt_text", "")
                val targetUrl = item.optString("target_url", "https://gemini.google.com/app")
                if (promptId > 0 && promptText.isNotBlank()) {
                    dispatchToWorker(accountCode, promptId, promptText, targetUrl)
                }
            }
        }
    }

    private fun dispatchToWorker(accountCode: String, promptId: Long, promptText: String, targetUrl: String) {
        val cls = when (accountCode) {
            "Account-1" -> Acc1WorkerService::class.java
            "Account-2" -> Acc2WorkerService::class.java
            "Account-3" -> Acc3WorkerService::class.java
            "Account-4" -> Acc4WorkerService::class.java
            "Account-5" -> Acc5WorkerService::class.java
            else -> Acc1WorkerService::class.java
        }
        val intent = Intent(this, cls).apply {
            action = BaseAccountWorkerService.ACTION_RUN_PROMPT
            putExtra(BaseAccountWorkerService.EXTRA_PROMPT_ID, promptId)
            putExtra(BaseAccountWorkerService.EXTRA_ACCOUNT_CODE, accountCode)
            putExtra(BaseAccountWorkerService.EXTRA_PROMPT_TEXT, promptText)
            putExtra(BaseAccountWorkerService.EXTRA_TARGET_URL, targetUrl)
            putExtra(BaseAccountWorkerService.EXTRA_HUB_URL, config.hubBaseUrl)
            putExtra(BaseAccountWorkerService.EXTRA_HUB_TOKEN, config.hubApiToken)
            putExtra(BaseAccountWorkerService.EXTRA_AUTO_CONFIRM, config.autoConfirmEnabled)
            putExtra(BaseAccountWorkerService.EXTRA_AD_BLOCK, config.adBlockEnabled)
        }
        startService(intent)
        updateNotification("معالجة طلب #$promptId عبر $accountCode")
    }

    private fun stopAllWorkers() {
        listOf(
            Acc1WorkerService::class.java,
            Acc2WorkerService::class.java,
            Acc3WorkerService::class.java,
            Acc4WorkerService::class.java,
            Acc5WorkerService::class.java
        ).forEach { stopService(Intent(this, it)) }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "SoulyNet 5-Account Bridge",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this, 1,
            Intent(this, SoulyNetMasterService::class.java).apply { action = ACTION_PAUSE_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("SoulyNet Bridge")
            .setContentText(text)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "فصل سريع (Ultra-Lite)", pauseIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        stopAllWorkers()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "soulynet_bridge_ch"
        const val NOTIF_ID = 4101
        const val ACTION_PAUSE_ALL = "com.souly.net.ACTION_PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.souly.net.ACTION_RESUME_ALL"
    }
}
