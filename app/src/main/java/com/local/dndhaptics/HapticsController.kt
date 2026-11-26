package com.local.dndhaptics

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class KeyWriteOutcome(
    val table: String,
    val key: String,
    val value: Int,
    val error: String? = null
) {
    val succeeded: Boolean get() = error == null
}

sealed class SyncResult {
    data object Disabled : SyncResult()
    data class SkippedUnchanged(val dndActive: Boolean) : SyncResult()
    data class Applied(
        val dndActive: Boolean,
        val zenMode: Int,
        val outcomes: List<KeyWriteOutcome>
    ) : SyncResult() {
        val allSucceeded: Boolean get() = outcomes.all { it.succeeded }
        val systemSucceeded: Boolean
            get() = outcomes.filter { it.table == HapticsController.TABLE_SYSTEM }.all { it.succeeded }
    }
}

class HapticsController(
    private val settings: SettingsStore,
    private val stateStore: StateStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {

    fun syncFromSystem(
        source: String,
        force: Boolean = false,
        overrideDnd: Boolean? = null
    ): SyncResult {
        if (!stateStore.isEnabled) {
            if (force) {
                stateStore.appendLog("${timestamp()} [$source] paused (toggle OFF)")
            }
            return SyncResult.Disabled
        }

        val zenMode = settings.getGlobalInt(KEY_ZEN_MODE, 0)
        val dndActive = overrideDnd ?: (zenMode != 0)

        if (!force && stateStore.lastAppliedDnd == dndActive) {
            return SyncResult.SkippedUnchanged(dndActive)
        }

        // Always capture active non-zero intensities before applying target values so that:
        // 1) Initial sync or reboot while DND is OFF preserves the user's live settings.
        // 2) Entering DND saves the pre-DND values before zeroing them.
        // 3) Repeated syncs while intensities are already 0 never clobber the saved values.
        val currentHaptic = settings.getSecureInt(KEY_HAPTIC_FEEDBACK_INTENSITY, -1)
        if (currentHaptic > 0) {
            stateStore.savedHapticIntensity = currentHaptic
        }
        val currentKeyboard = settings.getSecureInt(KEY_KEYBOARD_VIBRATION_INTENSITY, -1)
        if (currentKeyboard > 0) {
            stateStore.savedKeyboardIntensity = currentKeyboard
        }

        val targetVibrateOn = if (dndActive) 0 else 1
        val targetHapticEnabled = if (dndActive) 0 else 1
        val targetHapticIntensity = if (dndActive) {
            0
        } else {
            stateStore.savedHapticIntensity ?: DEFAULT_RESTORE_INTENSITY
        }
        val targetKeyboardIntensity = if (dndActive) {
            0
        } else {
            stateStore.savedKeyboardIntensity ?: DEFAULT_RESTORE_INTENSITY
        }

        val outcomes = listOf(
            writeSystem(KEY_VIBRATE_ON, targetVibrateOn),
            writeSystem(KEY_HAPTIC_FEEDBACK_ENABLED, targetHapticEnabled),
            writeSecure(KEY_HAPTIC_FEEDBACK_INTENSITY, targetHapticIntensity),
            writeSecure(KEY_KEYBOARD_VIBRATION_INTENSITY, targetKeyboardIntensity)
        )

        val result = SyncResult.Applied(
            dndActive = dndActive,
            zenMode = zenMode,
            outcomes = outcomes
        )

        if (result.systemSucceeded) {
            stateStore.lastAppliedDnd = dndActive
        }

        stateStore.appendLog(formatSummary(source, result))
        return result
    }

    private fun writeSystem(key: String, value: Int): KeyWriteOutcome {
        val outcome = settings.putSystemInt(key, value)
        return KeyWriteOutcome(
            table = TABLE_SYSTEM,
            key = key,
            value = value,
            error = outcome.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
        )
    }

    private fun writeSecure(key: String, value: Int): KeyWriteOutcome {
        val outcome = settings.putSecureInt(key, value)
        return KeyWriteOutcome(
            table = TABLE_SECURE,
            key = key,
            value = value,
            error = outcome.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
        )
    }

    private fun formatSummary(source: String, result: SyncResult.Applied): String {
        val stateLabel = if (result.dndActive) "DND=ON (haptics OFF)" else "DND=OFF (haptics ON)"
        val failed = result.outcomes.filterNot { it.succeeded }
        return if (failed.isEmpty()) {
            "${timestamp()} [$source] zen=${result.zenMode} $stateLabel -> all 4 keys OK"
        } else {
            val okCount = result.outcomes.count { it.succeeded }
            val errDetail = failed.joinToString("; ") { "${it.table}.${it.key} failed (${it.error})" }
            "${timestamp()} [$source] zen=${result.zenMode} $stateLabel -> $okCount/4 OK; $errDetail"
        }
    }

    private fun timestamp(): String {
        return TIME_FORMATTER.format(Instant.ofEpochMilli(clock()).atZone(zoneId))
    }

    companion object {
        const val TABLE_SYSTEM = "system"
        const val TABLE_SECURE = "secure"

        const val KEY_ZEN_MODE = "zen_mode"
        const val KEY_VIBRATE_ON = "vibrate_on"
        const val KEY_HAPTIC_FEEDBACK_ENABLED = "haptic_feedback_enabled"
        const val KEY_HAPTIC_FEEDBACK_INTENSITY = "haptic_feedback_intensity"
        const val KEY_KEYBOARD_VIBRATION_INTENSITY = "keyboard_vibration_intensity"
        const val DEFAULT_RESTORE_INTENSITY = 3

        private val TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
    }
}
