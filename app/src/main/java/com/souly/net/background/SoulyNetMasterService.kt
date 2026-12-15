package com.souly.net.background

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.souly.net.core.BrowserMode
import com.souly.net.core.RamMonitor
import com.souly.net.core.SoulyNetConfig
import com.souly.net.ui.MainActivity
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class SoulyNetMasterService : Service() {

    data class PendingPromptTask(
        val promptId: Long,
        val accountCode: String,
        val promptText: String,
        val targetUrl: String
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var config: SoulyNetConfig
    private var wakeLock: PowerManager.WakeLock? = null

    private val queueLock = Any()
    private val promptQueue = ArrayDeque<PendingPromptTask>()
    private val queuedOrActiveIds = HashSet<Long>()
    private var activeTask: PendingPromptTask? = null
    private var activeStartedAt: Long = 0L

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    override fun onCreate() {
        super.onCreate()
        config = SoulyNetConfig(this)
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("جاهز — حلقة متتابعة (1 عملية باللحظة)"))
        syncWakeLock()
        startLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                config.mode = BrowserMode.ULTRA_LITE
                synchronized(queueLock) {
                    promptQueue.clear()
                    queuedOrActiveIds.clear()
                    activeTask = null
                }
                stopUnlockedWorkers()
                syncWakeLock()
                updateNotification("متوقف مؤقتاً (Ultra-Lite${if (config.keepAliveLockedCount > 0) " | 🔒 ${config.keepAliveLockedCount}" else ""})")
            }
            ACTION_RESUME_ALL -> {
                config.background5Enabled = true
                syncWakeLock()
                updateNotification("حلقة متتابعة نشطة (1 عملية باللحظة)")
            }
            ACTION_UPDATE_KEEP_ALIVE -> {
                syncWakeLock()
                val lockedCount = config.keepAliveLockedCount
                val statusText = if (lockedCount > 0) {
                    "🔒 Keep-Alive نشط ($lockedCount تبويب مقفول)"
                } else if (config.background5Enabled) {
                    "حلقة متتابعة نشطة (1 عملية باللحظة)"
                } else {
                    "خامل"
                }
                updateNotification(statusText)
            }
            ACTION_WORKER_DONE -> {
                val doneId = intent.getLongExtra(BaseAccountWorkerService.EXTRA_PROMPT_ID, 0L)
                val acc = intent.getStringExtra(BaseAccountWorkerService.EXTRA_ACCOUNT_CODE) ?: ""
                synchronized(queueLock) {
                    if (activeTask?.promptId == doneId || activeTask?.accountCode == acc) {
                        queuedOrActiveIds.remove(activeTask?.promptId)
                        activeTask = null
                        activeStartedAt = 0L
                    }
                }
                dispatchNextIfIdle()
            }
        }
        return START_STICKY
    }

    private fun syncWakeLock() {
        val needsLock = config.keepAliveLockedCount > 0
        if (needsLock) {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SoulyNet::KeepAliveLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                runCatching { wakeLock?.acquire() }
            }
        } else {
            if (wakeLock?.isHeld == true) {
                runCatching { wakeLock?.release() }
            }
        }
    }

    private fun startLoop() {
        scope.launch {
            var tick = 0
            while (isActive) {
                try {
                    val freeRam = RamMonitor.getFreeRamMb(this@SoulyNetMasterService)
                    val lockedCount = config.keepAliveLockedCount

                    // Respect Keep-Alive Lock: never kill locked tabs/accounts during auto-throttle
                    if (freeRam in 1..config.autoThrottleMb.toLong() && config.background5Enabled && lockedCount == 0) {
                        config.mode = BrowserMode.ULTRA_LITE
                        synchronized(queueLock) {
                            promptQueue.clear()
                            queuedOrActiveIds.clear()
                            activeTask = null
                        }
                        stopUnlockedWorkers()
                        updateNotification("توفير رام تلقائي (${freeRam}MB) — تم فصل الخلفية")
                    } else {
                        if (tick % 3 == 0) {
                            com.souly.net.core.SoulyHubSyncClient.pollPendingHubCommands(this@SoulyNetMasterService, config) { cmdId, cmdText ->
                                val bcast = Intent(ACTION_HUB_COMMAND).apply {
                                    setPackage(packageName)
                                    putExtra(EXTRA_CMD_ID, cmdId)
                                    putExtra(EXTRA_CMD_TEXT, cmdText)
                                }
                                sendBroadcast(bcast)
                            }
                        }
                        if (config.background5Enabled) {
                            checkStaleWorkerTimeout()
                            if (config.hubApiToken.isNotBlank() && !config.hubApiToken.startsWith("smcp_")) {
                                pollPendingPrompts()
                            } else {
                                pollPendingPromptsMcp()
                            }
                            dispatchNextIfIdle()
                        }
                    }
                } catch (_: Exception) {
                }
                tick++
                delay(5000L)
            }
        }
    }

    private fun checkStaleWorkerTimeout() {
        synchronized(queueLock) {
            val current = activeTask ?: return
            if (System.currentTimeMillis() - activeStartedAt > 85_000L) {
                queuedOrActiveIds.remove(current.promptId)
                activeTask = null
                activeStartedAt = 0L
            }
        }
    }

    private fun pollPendingPromptsMcp() {
        val tok = config.hubApiToken.trim().ifBlank { "smcp_856765b30f7ba6c062d2c112e1fbb3425c84d21b14d317fb" }
        val url = "${config.hubBaseUrl.trimEnd('/')}/mcp?token=$tok"
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", 79)
            put("method", "tools/call")
            put("params", JSONObject().apply {
                put("name", "souly_net_loop_next_turn")
                put("arguments", JSONObject().apply { put("action", "peek") })
            })
        }
        val req = Request.Builder()
            .url(url)
            .post(okhttp3.RequestBody.create("application/json; charset=utf-8".toMediaType(), payload.toString()))
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val body = resp.body?.string() ?: return
                val text = JSONObject(body).optJSONObject("result")?.optJSONArray("content")
                    ?.optJSONObject(0)?.optString("text", "").orEmpty()
                if (text.isBlank()) return
                val obj = JSONObject(text)
                val promptId = obj.optLong("id", 0L)
                val accountCode = obj.optString("account_code", "Account-1")
                val promptText = obj.optString("prompt", obj.optString("prompt_text", ""))
                val targetUrl = obj.optString("target_url", config.getAccountUrl(accountCode))
                if (promptId > 0 && promptText.isNotBlank() && !queuedOrActiveIds.contains(promptId)) {
                    synchronized(queueLock) {
                        queuedOrActiveIds.add(promptId)
                        promptQueue.addLast(PendingPromptTask(promptId, accountCode, promptText, targetUrl))
                    }
                }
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
            synchronized(queueLock) {
                for (i in 0 until prompts.length()) {
                    val item = prompts.getJSONObject(i)
                    val promptId = item.optLong("id", 0L)
                    val accountCode = item.optString("account_code", "Account-1")
                    val promptText = item.optString("prompt_text", "")
                    val targetUrl = item.optString("target_url", config.getAccountUrl(accountCode))
                    if (promptId > 0 && promptText.isNotBlank() && !queuedOrActiveIds.contains(promptId)) {
                        queuedOrActiveIds.add(promptId)
                        promptQueue.addLast(PendingPromptTask(promptId, accountCode, promptText, targetUrl))
                    }
                }
            }
        }
    }

    private fun dispatchNextIfIdle() {
        val nextTask: PendingPromptTask?
        val remainingCount: Int
        synchronized(queueLock) {
            if (activeTask != null || promptQueue.isEmpty()) return
            nextTask = promptQueue.removeFirst()
            activeTask = nextTask
            activeStartedAt = System.currentTimeMillis()
            remainingCount = promptQueue.size
        }

        if (nextTask != null) {
            dispatchToSingleWorker(nextTask, remainingCount)
        }
    }

    private fun dispatchToSingleWorker(task: PendingPromptTask, remainingInQueue: Int) {
        // Sequential Guarantee: ensure no other unlocked worker process is running concurrently
        stopOtherUnlockedWorkers(exceptAccountCode = task.accountCode)

        val cls = workerClassFor(task.accountCode)
        val intent = Intent(this, cls).apply {
            action = BaseAccountWorkerService.ACTION_RUN_PROMPT
            putExtra(BaseAccountWorkerService.EXTRA_PROMPT_ID, task.promptId)
            putExtra(BaseAccountWorkerService.EXTRA_ACCOUNT_CODE, task.accountCode)
            putExtra(BaseAccountWorkerService.EXTRA_PROMPT_TEXT, task.promptText)
            putExtra(BaseAccountWorkerService.EXTRA_TARGET_URL, task.targetUrl)
            putExtra(BaseAccountWorkerService.EXTRA_HUB_URL, config.hubBaseUrl)
            putExtra(BaseAccountWorkerService.EXTRA_HUB_TOKEN, config.hubApiToken)
            putExtra(BaseAccountWorkerService.EXTRA_AUTO_CONFIRM, config.autoConfirmEnabled)
            putExtra(BaseAccountWorkerService.EXTRA_AD_BLOCK, config.adBlockEnabled)
            putExtra(BaseAccountWorkerService.EXTRA_KEEP_ALIVE_LOCK, config.isAccountLocked(task.accountCode))
        }
        startService(intent)
        val lockTag = if (config.keepAliveLockedCount > 0) " | 🔒 ${config.keepAliveLockedCount}" else ""
        updateNotification("حلقة متتابعة: ${task.accountCode} (#${task.promptId} | منتظر: $remainingInQueue)$lockTag")
    }

    private fun workerClassFor(accountCode: String): Class<out BaseAccountWorkerService> = when (accountCode) {
        "Account-1" -> Acc1WorkerService::class.java
        "Account-2" -> Acc2WorkerService::class.java
        "Account-3" -> Acc3WorkerService::class.java
        "Account-4" -> Acc4WorkerService::class.java
        "Account-5" -> Acc5WorkerService::class.java
        else -> Acc1WorkerService::class.java
    }

    private fun stopOtherUnlockedWorkers(exceptAccountCode: String) {
        val all = listOf(
            "Account-1" to Acc1WorkerService::class.java,
            "Account-2" to Acc2WorkerService::class.java,
            "Account-3" to Acc3WorkerService::class.java,
            "Account-4" to Acc4WorkerService::class.java,
            "Account-5" to Acc5WorkerService::class.java
        )
        all.forEach { (code, cls) ->
            if (code != exceptAccountCode && !config.isAccountLocked(code)) {
                stopService(Intent(this, cls))
            }
        }
    }

    private fun stopUnlockedWorkers() {
        val all = listOf(
            "Account-1" to Acc1WorkerService::class.java,
            "Account-2" to Acc2WorkerService::class.java,
            "Account-3" to Acc3WorkerService::class.java,
            "Account-4" to Acc4WorkerService::class.java,
            "Account-5" to Acc5WorkerService::class.java
        )
        all.forEach { (code, cls) ->
            if (!config.isAccountLocked(code)) {
                stopService(Intent(this, cls))
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "SoulyNet Sequential Bridge & Keep-Alive",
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
            .setContentTitle("SoulyNet Sequential Loop")
            .setContentText(text)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "فصل سريع (Ultra-Lite)", pauseIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock?.isHeld == true) {
            runCatching { wakeLock?.release() }
        }
        stopUnlockedWorkers()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "soulynet_bridge_ch"
        const val NOTIF_ID = 4101
        const val ACTION_PAUSE_ALL = "com.souly.net.ACTION_PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.souly.net.ACTION_RESUME_ALL"
        const val ACTION_WORKER_DONE = "com.souly.net.ACTION_WORKER_DONE"
        const val ACTION_UPDATE_KEEP_ALIVE = "com.souly.net.ACTION_UPDATE_KEEP_ALIVE"
        const val ACTION_HUB_COMMAND = "com.souly.net.ACTION_HUB_COMMAND"
        const val EXTRA_CMD_ID = "extra_cmd_id"
        const val EXTRA_CMD_TEXT = "extra_cmd_text"
    }
}
