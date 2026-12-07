package io.github.kazewwk.kmeext.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle

internal object HostQuery {
    const val ACTION = "io.github.kazewwk.kmeext.action.QUERY_HOST"
    const val PERMISSION = "io.github.kazewwk.kmeext.permission.HOST_QUERY"
    const val REQUEST_ID = "requestId"
    const val SUCCESS = 1

    @Suppress("DEPRECATION")
    fun register(context: Context, snapshot: () -> Bundle): AutoCloseable {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!isOrderedBroadcast || intent.action != ACTION) return
                val id = intent.getStringExtra(REQUEST_ID)?.takeIf { it.length == 36 } ?: return
                setResultExtras(snapshot().apply { putString(REQUEST_ID, id) })
                resultCode = SUCCESS
            }
        }
        val filter = IntentFilter(ACTION)
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, PERMISSION, null, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter, PERMISSION, null)
        }
        return AutoCloseable { context.unregisterReceiver(receiver) }
    }
}
