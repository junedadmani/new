package com.example.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TransferCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val notifId = intent?.getIntExtra(TransferNotificationManager.EXTRA_NOTIFICATION_ID, -1) ?: -1
        if (context != null && notifId > 0) {
            TransferNotificationManager.cancelNotificationImmediate(context, notifId)
        }
        TransferCancelBus.requestCancel()
    }
}
