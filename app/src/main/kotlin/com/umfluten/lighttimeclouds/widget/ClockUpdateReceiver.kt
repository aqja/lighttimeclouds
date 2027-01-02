package com.umfluten.lighttimeclouds.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Fired once a minute by [ClockAlarmScheduler]; redraws every placed widget and re-arms the next tick. */
class ClockUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = runAsync { ClockAlarmScheduler.tick(context) }
}
