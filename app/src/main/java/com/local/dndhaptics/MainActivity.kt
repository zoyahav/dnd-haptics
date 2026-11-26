package com.local.dndhaptics

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var stateStore: SharedPrefsStateStore
    private lateinit var settingsStore: AndroidSettingsStore
    private lateinit var controller: HapticsController

    private lateinit var switchEnabled: Switch
    private lateinit var txtStatus: TextView
    private lateinit var txtPermissions: TextView
    private lateinit var txtLog: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootContainer = findViewById<View>(R.id.rootContainer)
        val baseLeft = rootContainer.paddingLeft
        val baseTop = rootContainer.paddingTop
        val baseRight = rootContainer.paddingRight
        val baseBottom = rootContainer.paddingBottom
        rootContainer.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            view.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom
            )
            insets
        }

        stateStore = SharedPrefsStateStore(this)
        settingsStore = AndroidSettingsStore(contentResolver)
        controller = HapticsController(settingsStore, stateStore)

        switchEnabled = findViewById(R.id.switchEnabled)
        txtStatus = findViewById(R.id.txtStatus)
        txtPermissions = findViewById(R.id.txtPermissions)
        txtLog = findViewById(R.id.txtLog)

        switchEnabled.isChecked = stateStore.isEnabled
        switchEnabled.setOnCheckedChangeListener { _, isChecked ->
            stateStore.isEnabled = isChecked
            if (isChecked) {
                controller.syncFromSystem(source = "toggle_on", force = true)
            } else {
                stateStore.appendLog("Automation paused by user")
            }
            refreshUi()
        }

        findViewById<Button>(R.id.btnSyncNow).setOnClickListener {
            controller.syncFromSystem(source = "manual", force = true)
            refreshUi()
        }

        findViewById<Button>(R.id.btnRefresh).setOnClickListener {
            refreshUi()
        }

        findViewById<Button>(R.id.btnClearLog).setOnClickListener {
            stateStore.clearLogs()
            refreshUi()
        }

        findViewById<Button>(R.id.btnWriteSettings).setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        }

        findViewById<Button>(R.id.btnNotificationAccess).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnBattery).setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        }

        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        DndHapticsService.onStateUpdated = {
            runOnUiThread { refreshUi() }
        }
        refreshUi()
    }

    override fun onPause() {
        DndHapticsService.onStateUpdated = null
        super.onPause()
    }

    fun refreshUi() {
        val zenMode = settingsStore.getGlobalInt(HapticsController.KEY_ZEN_MODE, 0)
        val vibrateOn = settingsStore.getSystemInt(HapticsController.KEY_VIBRATE_ON, -1)
        val hapticEnabled = settingsStore.getSystemInt(HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED, -1)
        val hapticIntensity = settingsStore.getSecureInt(HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY, -1)
        val keyboardIntensity = settingsStore.getSecureInt(HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY, -1)

        val dndText = if (zenMode != 0) "ACTIVE (zen_mode=$zenMode)" else "OFF (zen_mode=0)"
        val listenerText = if (DndHapticsService.isConnected.get()) "CONNECTED" else "WAITING"

        txtStatus.text = buildString {
            appendLine("DND state:           $dndText")
            appendLine("Listener service:    $listenerText")
            appendLine("system.vibrate_on:   $vibrateOn")
            appendLine("system.haptic_fb:    $hapticEnabled")
            appendLine("secure.haptic_int:   $hapticIntensity")
            append("secure.kbd_vib_int:  $keyboardIntensity")
        }

        val canWriteSystem = Settings.System.canWrite(this)
        val hasNotifAccess = isNotificationListenerEnabled()
        val hasSecureWrite =
            checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
        val powerManager = getSystemService(PowerManager::class.java)
        val batteryUnrestricted = powerManager?.isIgnoringBatteryOptimizations(packageName) == true

        txtPermissions.text = buildString {
            appendLine("[${okFlag(canWriteSystem)}] Modify system settings (required)")
            appendLine("[${okFlag(hasNotifAccess)}] Notification access (required)")
            appendLine("[${okFlag(hasSecureWrite)}] Write secure settings (optional/ADB)")
            append("[${okFlag(batteryUnrestricted)}] Battery unrestricted (recommended)")
        }

        val logs = stateStore.getLogs()
        txtLog.text = if (logs.isEmpty()) {
            "No events recorded yet."
        } else {
            logs.joinToString("\n")
        }
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        val component = ComponentName(this, DndHapticsService::class.java)
        return enabled.contains(component.flattenToString()) ||
            enabled.contains(component.flattenToShortString())
    }

    private fun okFlag(granted: Boolean): String = if (granted) "OK" else "MISSING"
}
