package com.escalaia.app.system

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/** Descobre o app em primeiro plano via UsageStats (precisa de "Acesso ao uso"). */
class ForegroundApp(private val context: Context) {
    private var last: String? = null
    private var since = 0L

    fun hasAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun current(): String? {
        if (!hasAccess()) return null
        val now = System.currentTimeMillis()
        if (since == 0L) since = now - 3_600_000
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(since, now)
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = event.packageName
        }
        since = now - 1_000
        return last
    }
}
