package com.qwen.tts.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CpuUpgradeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as FeiyuApplication
        val pending = goAsync()
        app.cpuCheck.whenComplete { _, _ -> pending.finish() }
    }
}
