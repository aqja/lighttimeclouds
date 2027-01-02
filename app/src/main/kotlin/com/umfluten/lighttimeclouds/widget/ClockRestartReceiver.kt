package com.umfluten.lighttimeclouds.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Re-arms the minute alarm where it does not go on by itself, if any widget instance is currently
 * placed: after a reboot, which clears it, and after the clock was set. Set back, the alarm would
 * only fire once the old time is reached again, and the widgets stand still until then.
 */
class ClockRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (WidgetIds.activeWidgetIds(context).isEmpty()) return
        when (intent.action) {
            // The system has the widgets redrawn after a reboot.
            Intent.ACTION_BOOT_COMPLETED -> ClockAlarmScheduler.scheduleNextMinute(context)
            Intent.ACTION_TIME_CHANGED -> runAsync { ClockAlarmScheduler.tick(context) }
        }
    }
}
