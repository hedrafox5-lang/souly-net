package com.souly.net.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.souly.net.core.SoulyNetConfig

class Acc1WorkerService : BaseAccountWorkerService()
class Acc2WorkerService : BaseAccountWorkerService()
class Acc3WorkerService : BaseAccountWorkerService()
class Acc4WorkerService : BaseAccountWorkerService()
class Acc5WorkerService : BaseAccountWorkerService()

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            val cfg = SoulyNetConfig(context)
            if (cfg.background5Enabled) {
                val svc = Intent(context, SoulyNetMasterService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(svc)
                } else {
                    context.startService(svc)
                }
            }
        }
    }
}
