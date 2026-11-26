package com.local.dndhaptics

import android.content.ComponentName
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

class DndHapticsService : NotificationListenerService() {

    private lateinit var controller: HapticsController
    private var zenObserver: ContentObserver? = null

    override fun onCreate() {
        super.onCreate()
        controller = HapticsController(
            settings = AndroidSettingsStore(contentResolver),
            stateStore = SharedPrefsStateStore(this)
        )
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected.set(true)
        registerZenObserver()
        val result = controller.syncFromSystem(source = "connected", force = true)
        Log.i(TAG, "Listener connected; initial sync=$result")
        onStateUpdated?.invoke()
    }

    override fun onInterruptionFilterChanged(interruptionFilter: Int) {
        super.onInterruptionFilterChanged(interruptionFilter)
        val overrideDnd = when (interruptionFilter) {
            INTERRUPTION_FILTER_UNKNOWN -> null
            INTERRUPTION_FILTER_ALL -> false
            else -> true
        }
        val result = controller.syncFromSystem(
            source = "filter=$interruptionFilter",
            force = false,
            overrideDnd = overrideDnd
        )
        Log.i(TAG, "Interruption filter changed ($interruptionFilter); sync=$result")
        onStateUpdated?.invoke()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected.set(false)
        unregisterZenObserver()
        Log.w(TAG, "Listener disconnected; requesting rebind")
        onStateUpdated?.invoke()
        runCatching {
            requestRebind(ComponentName(this, DndHapticsService::class.java))
        }.onFailure { err ->
            Log.e(TAG, "requestRebind failed", err)
        }
    }

    override fun onDestroy() {
        isConnected.set(false)
        unregisterZenObserver()
        super.onDestroy()
    }

    private fun registerZenObserver() {
        if (zenObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                val result = controller.syncFromSystem(source = "zen_observer", force = false)
                Log.i(TAG, "zen_mode observer changed; sync=$result")
                onStateUpdated?.invoke()
            }
        }
        contentResolver.registerContentObserver(
            Settings.Global.getUriFor(HapticsController.KEY_ZEN_MODE),
            false,
            observer
        )
        zenObserver = observer
    }

    private fun unregisterZenObserver() {
        zenObserver?.let { observer ->
            runCatching { contentResolver.unregisterContentObserver(observer) }
        }
        zenObserver = null
    }

    companion object {
        private const val TAG = "DndHapticsService"
        val isConnected = AtomicBoolean(false)
        @Volatile
        var onStateUpdated: (() -> Unit)? = null
    }
}
