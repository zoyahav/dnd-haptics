package com.local.dndhaptics

import android.content.Context
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class AndroidSimulationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val cr = context.contentResolver
        Settings.Global.putInt(cr, HapticsController.KEY_ZEN_MODE, 0)
        Settings.System.putInt(cr, HapticsController.KEY_VIBRATE_ON, 1)
        Settings.System.putInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED, 1)
        Settings.Secure.putInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY, 2)
        Settings.Secure.putInt(cr, HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY, 1)
        SharedPrefsStateStore(context).apply {
            isEnabled = true
            lastAppliedDnd = null
            savedHapticIntensity = null
            savedKeyboardIntensity = null
            clearLogs()
        }
        DndHapticsService.isConnected.set(false)
        DndHapticsService.onStateUpdated = null
    }

    @After
    fun tearDown() {
        DndHapticsService.isConnected.set(false)
        DndHapticsService.onStateUpdated = null
    }

    @Test
    fun endToEnd_dndToggleViaInterruptionFilterAndZenObserver() {
        val cr = context.contentResolver
        val serviceController = Robolectric.buildService(DndHapticsService::class.java).create()
        val service = serviceController.get()

        // 1. Service connects while DND is OFF -> haptics stay ON with custom intensities
        service.onListenerConnected()
        assertTrue(DndHapticsService.isConnected.get())
        assertEquals(1, Settings.System.getInt(cr, HapticsController.KEY_VIBRATE_ON))
        assertEquals(1, Settings.System.getInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED))
        assertEquals(2, Settings.Secure.getInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY))
        assertEquals(1, Settings.Secure.getInt(cr, HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY))

        // 2. Simulate Pixel DND turning ON (priority mode: zen_mode=1)
        Settings.Global.putInt(cr, HapticsController.KEY_ZEN_MODE, 1)
        service.onInterruptionFilterChanged(NotificationListenerService.INTERRUPTION_FILTER_PRIORITY)

        assertEquals(0, Settings.System.getInt(cr, HapticsController.KEY_VIBRATE_ON))
        assertEquals(0, Settings.System.getInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED))
        assertEquals(0, Settings.Secure.getInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY))
        assertEquals(0, Settings.Secure.getInt(cr, HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY))

        // 3. ContentObserver notification for the same DND=ON state should be deduplicated
        val logsAfterFilter = SharedPrefsStateStore(context).getLogs().size
        cr.notifyChange(Settings.Global.getUriFor(HapticsController.KEY_ZEN_MODE), null)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(logsAfterFilter, SharedPrefsStateStore(context).getLogs().size)

        // 4. Simulate DND turning OFF via zen_mode ContentObserver only (e.g. Pixel Mode ending)
        Settings.Global.putInt(cr, HapticsController.KEY_ZEN_MODE, 0)
        cr.notifyChange(Settings.Global.getUriFor(HapticsController.KEY_ZEN_MODE), null)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, Settings.System.getInt(cr, HapticsController.KEY_VIBRATE_ON))
        assertEquals(1, Settings.System.getInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED))
        assertEquals(2, Settings.Secure.getInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY))
        assertEquals(1, Settings.Secure.getInt(cr, HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY))

        // 5. Simulate disconnect & reconnect after reboot while DND changed offline
        service.onListenerDisconnected()
        assertFalse(DndHapticsService.isConnected.get())

        Settings.Global.putInt(cr, HapticsController.KEY_ZEN_MODE, 2)
        service.onListenerConnected()
        assertTrue(DndHapticsService.isConnected.get())
        assertEquals(0, Settings.System.getInt(cr, HapticsController.KEY_VIBRATE_ON))
        assertEquals(0, Settings.System.getInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED))

        serviceController.destroy()
        assertFalse(DndHapticsService.isConnected.get())
    }

    @Test
    fun mainActivity_displaysLiveStateAndRespectsMasterToggle() {
        val cr = context.contentResolver
        val service = Robolectric.buildService(DndHapticsService::class.java).create().get()
        service.onListenerConnected()

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val switchEnabled = activity.findViewById<Switch>(R.id.switchEnabled)
        val txtStatus = activity.findViewById<TextView>(R.id.txtStatus)
        val txtLog = activity.findViewById<TextView>(R.id.txtLog)
        val btnSyncNow = activity.findViewById<Button>(R.id.btnSyncNow)
        val btnClearLog = activity.findViewById<Button>(R.id.btnClearLog)

        assertTrue(switchEnabled.isChecked)
        assertTrue(txtStatus.text.toString().contains("CONNECTED"))
        assertTrue(txtStatus.text.toString().contains("OFF (zen_mode=0)"))

        // Pause automation in UI -> DND turning ON should not turn off haptics
        switchEnabled.isChecked = false
        Settings.Global.putInt(cr, HapticsController.KEY_ZEN_MODE, 1)
        service.onInterruptionFilterChanged(NotificationListenerService.INTERRUPTION_FILTER_PRIORITY)
        assertEquals(1, Settings.System.getInt(cr, HapticsController.KEY_VIBRATE_ON))

        // Re-enable automation in UI -> immediately syncs to active DND (haptics OFF)
        switchEnabled.isChecked = true
        assertEquals(0, Settings.System.getInt(cr, HapticsController.KEY_VIBRATE_ON))
        assertTrue(txtStatus.text.toString().contains("ACTIVE (zen_mode=1)"))
        assertTrue(txtLog.text.toString().contains("DND=ON (haptics OFF)"))

        // Clear log and trigger manual Sync Now
        btnClearLog.performClick()
        assertEquals("No events recorded yet.", txtLog.text.toString())

        Settings.Global.putInt(cr, HapticsController.KEY_ZEN_MODE, 0)
        btnSyncNow.performClick()
        assertEquals(1, Settings.System.getInt(cr, HapticsController.KEY_VIBRATE_ON))
        assertEquals(2, Settings.Secure.getInt(cr, HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY))
        assertEquals(1, Settings.Secure.getInt(cr, HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY))
        assertTrue(txtLog.text.toString().contains("[manual]"))
    }
}
