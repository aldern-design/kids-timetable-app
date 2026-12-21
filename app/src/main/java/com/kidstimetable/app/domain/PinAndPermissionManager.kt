package com.kidstimetable.app.domain

import com.kidstimetable.app.model.AccountRole
import com.kidstimetable.app.model.DeviceViewMode
import com.kidstimetable.app.model.PersistedAppState
import com.kidstimetable.app.model.PinGuardState
import com.kidstimetable.app.model.SyncBackendMode
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

sealed interface PinVerifyResult {
    data class Success(val updatedGuard: PinGuardState) : PinVerifyResult
    data class InvalidPin(val remainingAttempts: Int, val updatedGuard: PinGuardState) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Long, val updatedGuard: PinGuardState) : PinVerifyResult
    data object PinNotConfigured : PinVerifyResult
}

data class EffectivePermissions(
    val isChildIndependentAccount: Boolean,
    val isParentDeviceKidsMode: Boolean,
    val isReadOnly: Boolean,
    val canEditSchedule: Boolean,
    val canManageFamilyAndPin: Boolean,
    val canSwitchToKidsModeOnDevice: Boolean,
    val canUnlockParentModeWithPin: Boolean,
    val effectiveChildFilterId: String?,
    val modeBannerTitle: String
)

object PinAndPermissionManager {
    const val MAX_PIN_ATTEMPTS = 5
    const val LOCKOUT_DURATION_MS = 30_000L
    private val pinRegex = Regex("^\\d{4,6}$")
    private val secureRandom = SecureRandom()

    fun isValidPinFormat(pin: String): Boolean = pinRegex.matches(pin.trim())

    fun createPinGuard(pin: String): PinGuardState {
        val clean = pin.trim()
        require(isValidPinFormat(clean)) { "家长密码需为 4 至 6 位数字" }
        val saltBytes = ByteArray(16).also { secureRandom.nextBytes(it) }
        val saltHex = bytesToHex(saltBytes)
        val hashHex = hashPin(clean, saltBytes)
        return PinGuardState(
            pinSalt = saltHex,
            pinHash = hashHex,
            failedAttempts = 0,
            lockoutUntilEpochMs = 0L
        )
    }

    fun verifyPin(
        pinInput: String,
        current: PinGuardState,
        nowEpochMs: Long = System.currentTimeMillis()
    ): PinVerifyResult {
        if (!current.isPinSet) return PinVerifyResult.PinNotConfigured

        if (current.lockoutUntilEpochMs > nowEpochMs) {
            val remainingSec = ((current.lockoutUntilEpochMs - nowEpochMs + 999L) / 1000L).coerceAtLeast(1L)
            return PinVerifyResult.LockedOut(remainingSec, current)
        }

        val saltBytes = hexToBytes(current.pinSalt)
        val computedHex = hashPin(pinInput.trim(), saltBytes)
        val matched = MessageDigest.isEqual(
            computedHex.toByteArray(Charsets.UTF_8),
            current.pinHash.toByteArray(Charsets.UTF_8)
        )

        if (matched) {
            return PinVerifyResult.Success(
                current.copy(failedAttempts = 0, lockoutUntilEpochMs = 0L)
            )
        }

        val baseAttempts = if (current.lockoutUntilEpochMs in 1..nowEpochMs) 0 else current.failedAttempts
        val nextAttempts = baseAttempts + 1
        return if (nextAttempts >= MAX_PIN_ATTEMPTS) {
            val lockUntil = nowEpochMs + LOCKOUT_DURATION_MS
            val lockedGuard = current.copy(failedAttempts = 0, lockoutUntilEpochMs = lockUntil)
            PinVerifyResult.LockedOut(LOCKOUT_DURATION_MS / 1000L, lockedGuard)
        } else {
            val updated = current.copy(failedAttempts = nextAttempts, lockoutUntilEpochMs = 0L)
            PinVerifyResult.InvalidPin(MAX_PIN_ATTEMPTS - nextAttempts, updated)
        }
    }

    fun resolvePermissions(state: PersistedAppState): EffectivePermissions {
        val activeSnapshot = if (state.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD) {
            state.cloudCachedSnapshot ?: state.localDemoSnapshot
        } else {
            state.localDemoSnapshot
        }

        val isCloudChildAccount = state.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD &&
            state.cloudSession.hasJoinedFamily &&
            state.cloudSession.accountRole == AccountRole.CHILD

        if (isCloudChildAccount) {
            val boundId = state.cloudSession.boundChildId ?: activeSnapshot.children.firstOrNull()?.id
            val childName = activeSnapshot.children.firstOrNull { it.id == boundId }?.nickname ?: "孩子"
            return EffectivePermissions(
                isChildIndependentAccount = true,
                isParentDeviceKidsMode = false,
                isReadOnly = true,
                canEditSchedule = false,
                canManageFamilyAndPin = false,
                canSwitchToKidsModeOnDevice = false,
                canUnlockParentModeWithPin = false,
                effectiveChildFilterId = boundId,
                modeBannerTitle = "儿童只读视图 · $childName"
            )
        }

        if (state.deviceViewMode == DeviceViewMode.KIDS_MODE_ON_PARENT_DEVICE) {
            val lockedId = state.lockedChildIdOnParentDevice
                ?.takeIf { id -> activeSnapshot.children.any { it.id == id } }
                ?: activeSnapshot.children.firstOrNull()?.id
            val childName = activeSnapshot.children.firstOrNull { it.id == lockedId }?.nickname ?: "孩子"
            return EffectivePermissions(
                isChildIndependentAccount = false,
                isParentDeviceKidsMode = true,
                isReadOnly = true,
                canEditSchedule = false,
                canManageFamilyAndPin = false,
                canSwitchToKidsModeOnDevice = false,
                canUnlockParentModeWithPin = true,
                effectiveChildFilterId = lockedId,
                modeBannerTitle = "儿童模式 · $childName（只读）"
            )
        }

        val validSelectedFilter = state.selectedChildFilterId
            ?.takeIf { id -> activeSnapshot.children.any { it.id == id } }

        return EffectivePermissions(
            isChildIndependentAccount = false,
            isParentDeviceKidsMode = false,
            isReadOnly = false,
            canEditSchedule = true,
            canManageFamilyAndPin = true,
            canSwitchToKidsModeOnDevice = activeSnapshot.children.isNotEmpty(),
            canUnlockParentModeWithPin = false,
            effectiveChildFilterId = validSelectedFilter,
            modeBannerTitle = "家长管理模式"
        )
    }

    private fun hashPin(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 12_000, 256)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return bytesToHex(skf.generateSecret(spec).encoded)
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        if (clean.length % 2 != 0) return ByteArray(0)
        return ByteArray(clean.length / 2) { idx ->
            clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
    }
}
