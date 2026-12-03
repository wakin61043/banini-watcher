package com.threadswatcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts polling after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        if (Prefs.pollEnabled(c) && Prefs.hasAnyAccounts(c)) {
            try {
                PollingService.start(c)
            } catch (e: Exception) {
                Prefs.log(c, "開機自動啟動輪詢失敗：${e.message}")
            }
        }
    }
}
