package com.local.dndhaptics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class HapticsControllerTest {

    private class FakeSettingsStore(
        var failSecureWrites: Boolean = false,
        var failSystemWrites: Boolean = false
    ) : SettingsStore {
        val globalMap = mutableMapOf<String, Int>()
        val systemMap = mutableMapOf<String, Int>()
        val secureMap = mutableMapOf<String, Int>()
        var writeCount = 0

        override fun getGlobalInt(key: String, default: Int): Int = globalMap[key] ?: default
        override fun getSystemInt(key: String, default: Int): Int = systemMap[key] ?: default
        override fun getSecureInt(key: String, default: Int): Int = secureMap[key] ?: default

        override fun putSystemInt(key: String, value: Int): Result<Unit> {
            writeCount++
            if (failSystemWrites) {
                return Result.failure(SecurityException("Missing WRITE_SETTINGS"))
            }
            systemMap[key] = value
            return Result.success(Unit)
        }

        override fun putSecureInt(key: String, value: Int): Result<Unit> {
            writeCount++
            if (failSecureWrites) {
                return Result.failure(SecurityException("Missing WRITE_SECURE_SETTINGS"))
            }
            secureMap[key] = value
            return Result.success(Unit)
        }
    }

    private class FakeStateStore : StateStore {
        override var isEnabled: Boolean = true
        override var lastAppliedDnd: Boolean? = null
        override var savedHapticIntensity: Int? = null
        override var savedKeyboardIntensity: Int? = null
        val entries = mutableListOf<String>()

        override fun appendLog(entry: String) {
            entries.add(0, entry)
        }

        override fun getLogs(): List<String> = entries.toList()
        override fun clearLogs() = entries.clear()
    }

    @Test
    fun dndOn_disablesAllHapticSettings() {
        val settings = FakeSettingsStore().apply {
            globalMap[HapticsController.KEY_ZEN_MODE] = 1
        }
        val state = FakeStateStore()
        val controller = HapticsController(settings, state, clock = { 0L }, zoneId = ZoneOffset.UTC)

        val result = controller.syncFromSystem("test")

        assertTrue(result is SyncResult.Applied)
        val applied = result as SyncResult.Applied
        assertTrue(applied.dndActive)
        assertTrue(applied.allSucceeded)
        assertEquals(0, settings.systemMap[HapticsController.KEY_VIBRATE_ON])
        assertEquals(0, settings.systemMap[HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED])
        assertEquals(0, settings.secureMap[HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY])
        assertEquals(0, settings.secureMap[HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY])
        assertEquals(true, state.lastAppliedDnd)
        assertEquals(1, state.entries.size)
        assertTrue(state.entries.first().startsWith("00:00:00 "))
        assertTrue(state.entries.first().contains("DND=ON (haptics OFF)"))
    }

    @Test
    fun dndOff_restoresAllHapticSettings() {
        val settings = FakeSettingsStore().apply {
            globalMap[HapticsController.KEY_ZEN_MODE] = 0
        }
        val state = FakeStateStore().apply {
            lastAppliedDnd = true
        }
        val controller = HapticsController(settings, state, clock = { 0L }, zoneId = ZoneOffset.UTC)

        val result = controller.syncFromSystem("test")

        assertTrue(result is SyncResult.Applied)
        val applied = result as SyncResult.Applied
        assertFalse(applied.dndActive)
        assertTrue(applied.allSucceeded)
        assertEquals(1, settings.systemMap[HapticsController.KEY_VIBRATE_ON])
        assertEquals(1, settings.systemMap[HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED])
        assertEquals(3, settings.secureMap[HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY])
        assertEquals(3, settings.secureMap[HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY])
        assertEquals(false, state.lastAppliedDnd)
        assertTrue(state.entries.first().contains("DND=OFF (haptics ON)"))
    }

    @Test
    fun dndOnThenOff_preservesCustomUserIntensities() {
        val settings = FakeSettingsStore().apply {
            globalMap[HapticsController.KEY_ZEN_MODE] = 1
            secureMap[HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY] = 2
            secureMap[HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY] = 1
        }
        val state = FakeStateStore()
        val controller = HapticsController(settings, state, clock = { 0L }, zoneId = ZoneOffset.UTC)

        controller.syncFromSystem("observer")
        assertEquals(0, settings.secureMap[HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY])
        assertEquals(0, settings.secureMap[HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY])
        assertEquals(2, state.savedHapticIntensity)
        assertEquals(1, state.savedKeyboardIntensity)

        // Forced resync while DND is already ON must not clobber saved values with 0.
        controller.syncFromSystem("connected", force = true)
        assertEquals(2, state.savedHapticIntensity)
        assertEquals(1, state.savedKeyboardIntensity)

        settings.globalMap[HapticsController.KEY_ZEN_MODE] = 0
        controller.syncFromSystem("observer")
        assertEquals(1, settings.systemMap[HapticsController.KEY_VIBRATE_ON])
        assertEquals(1, settings.systemMap[HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED])
        assertEquals(2, settings.secureMap[HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY])
        assertEquals(1, settings.secureMap[HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY])
    }

    @Test
    fun dndOffWithActiveCustomIntensities_preservesLiveValuesInsteadOfDefault() {
        val settings = FakeSettingsStore().apply {
            globalMap[HapticsController.KEY_ZEN_MODE] = 0
            secureMap[HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY] = 2
            secureMap[HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY] = 1
        }
        val state = FakeStateStore()
        val controller = HapticsController(settings, state, clock = { 0L }, zoneId = ZoneOffset.UTC)

        controller.syncFromSystem("connected", force = true)

        assertEquals(2, settings.secureMap[HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY])
        assertEquals(1, settings.secureMap[HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY])
        assertEquals(2, state.savedHapticIntensity)
        assertEquals(1, state.savedKeyboardIntensity)
    }

    @Test
    fun dndOffWithoutSavedIntensities_fallsBackToDefaultThree() {
        val settings = FakeSettingsStore().apply {
            globalMap[HapticsController.KEY_ZEN_MODE] = 0
        }
        val state = FakeStateStore()
        val controller = HapticsController(settings, state, clock = { 0L }, zoneId = ZoneOffset.UTC)

        controller.syncFromSystem("manual", force = true)

        assertEquals(3, settings.secureMap[HapticsController.KEY_HAPTIC_FEEDBACK_INTENSITY])
        assertEquals(3, settings.secureMap[HapticsController.KEY_KEYBOARD_VIBRATION_INTENSITY])
    }

    @Test
    fun duplicateEvent_skipsRedundantWritesUnlessForced() {
        val settings = FakeSettingsStore().apply {
            globalMap[HapticsController.KEY_ZEN_MODE] = 1
        }
        val state = FakeStateStore()
        val controller = HapticsController(settings, state, clock = { 0L }, zoneId = ZoneOffset.UTC)

        val first = controller.syncFromSystem("observer")
        assertTrue(first is SyncResult.Applied)
        assertEquals(4, settings.writeCount)

        val second = controller.syncFromSystem("filter=2")
        assertEquals(SyncResult.SkippedUnchanged(true), second)
        assertEquals(4, settings.writeCount)

        val forced = controller.syncFromSystem("manual", force = true)
        assertTrue(forced is SyncResult.Applied)
        assertEquals(8, settings.writeCount)
    }

    @Test
    fun disabledToggle_leavesSettingsUntouched() {
        val settings = FakeSettingsStore().apply {
            globalMap[HapticsController.KEY_ZEN_MODE] = 1
        }
        val state = FakeStateStore().apply {
            isEnabled = false
        }
        val controller = HapticsController(settings, state, clock = { 0L }, zoneId = ZoneOffset.UTC)

        val result = controller.syncFromSystem("observer")

        assertEquals(SyncResult.Disabled, result)
        assertEquals(0, settings.writeCount)
        assertTrue(state.entries.isEmpty())
    }

    @Test
    fun missingSecurePermission_stillWritesSystemSettingsCleanly() {
        val settings = FakeSettingsStore(failSecureWrites = true).apply {
            globalMap[HapticsController.KEY_ZEN_MODE] = 1
        }
        val state = FakeStateStore()
        val controller = HapticsController(settings, state, clock = { 0L }, zoneId = ZoneOffset.UTC)

        val result = controller.syncFromSystem("observer") as SyncResult.Applied

        assertFalse(result.allSucceeded)
        assertTrue(result.systemSucceeded)
        assertEquals(0, settings.systemMap[HapticsController.KEY_VIBRATE_ON])
        assertEquals(0, settings.systemMap[HapticsController.KEY_HAPTIC_FEEDBACK_ENABLED])
        assertEquals(true, state.lastAppliedDnd)
        assertTrue(state.entries.first().contains("2/4 OK"))
    }

    @Test
    fun missingSystemPermission_doesNotLockLastAppliedStateSoFutureRetryWorks() {
        val settings = FakeSettingsStore(failSystemWrites = true).apply {
            globalMap[HapticsController.KEY_ZEN_MODE] = 1
        }
        val state = FakeStateStore()
        val controller = HapticsController(settings, state, clock = { 0L }, zoneId = ZoneOffset.UTC)

        val failed = controller.syncFromSystem("observer") as SyncResult.Applied
        assertFalse(failed.systemSucceeded)
        assertEquals(null, state.lastAppliedDnd)

        settings.failSystemWrites = false
        val retried = controller.syncFromSystem("observer") as SyncResult.Applied
        assertTrue(retried.systemSucceeded)
        assertEquals(true, state.lastAppliedDnd)
    }
}
