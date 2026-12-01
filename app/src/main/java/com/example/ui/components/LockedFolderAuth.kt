package com.example.ui.components

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.data.DiaryEntry
import com.example.data.MovieItem
import com.example.data.ViewingHistory
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FrostWhite
import com.example.ui.theme.IcyBlue
import com.example.ui.theme.LocalHapticStrength
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.MidnightNavy
import com.example.ui.theme.SteelBlue
import com.example.ui.theme.triggerScaledHapticPulse
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.math.roundToInt

/**
 * Pure, deterministic visibility rules for the Locked Folder across the entire app:
 * 1. Home page NEVER displays locked movies — whether the Locked Folder is locked OR unlocked.
 * 2. Every other surface (Watchlist/Library, Search, Diary, Viewing History, Stats, Mood) hides
 *    locked movies while locked, and reveals them once unlocked.
 */
object LockedFolderVisibility {
    fun filterForHome(movies: List<MovieItem>): List<MovieItem> =
        movies.filterNot { it.isLocked }

    fun filterForApp(movies: List<MovieItem>, isUnlocked: Boolean): List<MovieItem> =
        if (isUnlocked) movies else movies.filterNot { it.isLocked }

    fun filterLockedOnly(movies: List<MovieItem>): List<MovieItem> =
        movies.filter { it.isLocked }

    fun filterDiaryEntries(
        entries: List<DiaryEntry>,
        library: List<MovieItem>,
        isUnlocked: Boolean
    ): List<DiaryEntry> {
        if (isUnlocked) return entries
        val lockedIds = library.asSequence().filter { it.isLocked }.map { it.id }.filter { it.isNotBlank() }.toSet()
        val lockedTitles = library.asSequence().filter { it.isLocked }.map { it.title.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        if (lockedIds.isEmpty() && lockedTitles.isEmpty()) return entries
        return entries.filterNot { entry ->
            (entry.titleId.isNotBlank() && entry.titleId in lockedIds) ||
                (entry.movieTitle.isNotBlank() && entry.movieTitle.trim().lowercase() in lockedTitles)
        }
    }

    fun filterViewingHistory(
        history: List<ViewingHistory>,
        library: List<MovieItem>,
        isUnlocked: Boolean
    ): List<ViewingHistory> {
        if (isUnlocked) return history
        val lockedIds = library.asSequence().filter { it.isLocked }.map { it.id }.filter { it.isNotBlank() }.toSet()
        val lockedTitles = library.asSequence().filter { it.isLocked }.map { it.title.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        if (lockedIds.isEmpty() && lockedTitles.isEmpty()) return history
        return history.filterNot { item ->
            (item.titleId.isNotBlank() && item.titleId in lockedIds) ||
                (item.movieTitle.isNotBlank() && item.movieTitle.trim().lowercase() in lockedTitles)
        }
    }
}

/**
 * Cryptographic 4-digit PIN & Biometric (Face Recognition + Fingerprint) credential manager
 * for the Locked Folder.
 * - Stores ONLY a per-device random 16-byte salt + SHA-256 salted digest (never plaintext PIN).
 * - Uses constant-time byte array comparison (`MessageDigest.isEqual`) to prevent timing leaks.
 * - Enforces a 5-attempt lockout cooldown (30 seconds) against brute-force PIN guessing.
 */
object LockedFolderAuthManager {
    private const val PREFS_NAME = "cineverse_locked_vault_auth"
    private const val KEY_PIN_SALT = "locked_pin_salt_b64"
    private const val KEY_PIN_HASH = "locked_pin_hash_b64"
    private const val KEY_BIOMETRIC_ENABLED = "locked_biometric_enabled"
    private const val KEY_FAILED_ATTEMPTS = "locked_failed_attempts"
    private const val KEY_LOCKOUT_UNTIL_MS = "locked_lockout_until_ms"

    const val PIN_LENGTH = 4
    const val MAX_FAILED_ATTEMPTS = 5
    const val LOCKOUT_DURATION_MS = 30_000L

    private val AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isPinConfigured(context: Context): Boolean {
        val p = prefs(context)
        return !p.getString(KEY_PIN_HASH, null).isNullOrBlank() &&
            !p.getString(KEY_PIN_SALT, null).isNullOrBlank()
    }

    fun isBiometricEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BIOMETRIC_ENABLED, true)

    fun setBiometricEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun canUseBiometrics(context: Context): Boolean {
        return try {
            val status = BiometricManager.from(context.applicationContext).canAuthenticate(AUTHENTICATORS)
            status == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    fun setPin(context: Context, pin: String): Boolean {
        if (pin.length != PIN_LENGTH || !pin.all { it.isDigit() }) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = computeSaltedHash(pin, salt)
        prefs(context).edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
            .commit()
        return true
    }

    fun getLockoutRemainingSeconds(context: Context, nowMs: Long = System.currentTimeMillis()): Int {
        val until = prefs(context).getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        if (until <= nowMs) return 0
        return ((until - nowMs + 999L) / 1000L).toInt().coerceAtLeast(1)
    }

    fun getFailedAttempts(context: Context): Int =
        prefs(context).getInt(KEY_FAILED_ATTEMPTS, 0)

    fun resetFailedAttempts(context: Context) {
        prefs(context).edit()
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
            .apply()
    }

    /**
     * Verifies a 4-digit PIN using constant-time digest comparison.
     * Increments failed attempt counter and engages 30-second lockout after 5 consecutive failures.
     */
    fun verifyPin(
        context: Context,
        pin: String,
        nowMs: Long = System.currentTimeMillis()
    ): PinVerifyResult {
        val remainingLockSec = getLockoutRemainingSeconds(context, nowMs)
        if (remainingLockSec > 0) {
            return PinVerifyResult.LockedOut(remainingLockSec)
        }
        val p = prefs(context)
        val saltB64 = p.getString(KEY_PIN_SALT, null) ?: return PinVerifyResult.NotConfigured
        val hashB64 = p.getString(KEY_PIN_HASH, null) ?: return PinVerifyResult.NotConfigured
        if (pin.length != PIN_LENGTH || !pin.all { it.isDigit() }) {
            return recordFailedAttempt(p, nowMs)
        }

        val salt = try { Base64.decode(saltB64, Base64.NO_WRAP) } catch (_: Exception) { return PinVerifyResult.NotConfigured }
        val expectedHash = try { Base64.decode(hashB64, Base64.NO_WRAP) } catch (_: Exception) { return PinVerifyResult.NotConfigured }
        val actualHash = computeSaltedHash(pin, salt)

        return if (MessageDigest.isEqual(expectedHash, actualHash)) {
            p.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                .commit()
            PinVerifyResult.Success
        } else {
            recordFailedAttempt(p, nowMs)
        }
    }

    private fun recordFailedAttempt(p: SharedPreferences, nowMs: Long): PinVerifyResult {
        val nextFails = p.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        return if (nextFails >= MAX_FAILED_ATTEMPTS) {
            val lockoutUntil = nowMs + LOCKOUT_DURATION_MS
            p.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL_MS, lockoutUntil)
                .commit()
            PinVerifyResult.LockedOut((LOCKOUT_DURATION_MS / 1000L).toInt())
        } else {
            p.edit().putInt(KEY_FAILED_ATTEMPTS, nextFails).commit()
            PinVerifyResult.WrongPin(remainingAttempts = (MAX_FAILED_ATTEMPTS - nextFails).coerceAtLeast(1))
        }
    }

    /**
     * Launches the native Android BiometricPrompt supporting both Face Recognition and Fingerprint.
     */
    fun launchBiometricPrompt(
        activity: FragmentActivity,
        title: String = "Unlock Locked Folder",
        subtitle: String = "Verify with Face Recognition or Fingerprint",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val executor = ContextCompat.getMainExecutor(activity)
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    resetFailedAttempts(activity)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_CANCELED
                    ) {
                        onError(errString.toString())
                    }
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    // Prompt stays open so the user can retry Face/Fingerprint or switch to PIN
                }
            }
            val prompt = BiometricPrompt(activity, executor, callback)
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButtonText("Use 4-Digit PIN")
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build()
            prompt.authenticate(promptInfo)
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Biometric unlock unavailable on this device")
        }
    }

    private fun computeSaltedHash(pin: String, salt: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(pin.toByteArray(Charsets.UTF_8))
        var result = digest.digest()
        // Key-stretching iterations for brute-force resistance without noticeable UI delay
        repeat(4096) {
            digest.reset()
            digest.update(salt)
            digest.update(result)
            result = digest.digest()
        }
        return result
    }

    internal fun clearAllForTesting(context: Context) {
        prefs(context).edit().clear().commit()
    }
}

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data object NotConfigured : PinVerifyResult
    data class WrongPin(val remainingAttempts: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Int) : PinVerifyResult
}

enum class LockedFolderAuthRequest {
    UNLOCK,
    SETUP_NEW_PIN,
    CHANGE_PIN
}

private fun Context.findFragmentActivity(): FragmentActivity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is FragmentActivity) return ctx
        ctx = ctx.baseContext
    }
    return ctx as? FragmentActivity
}

/**
 * Glassmorphic 4-Digit PIN + Face Recognition / Fingerprint Unlock & Setup Dialog.
 */
@Composable
fun LockedFolderAuthDialog(
    request: LockedFolderAuthRequest,
    subtitleOverride: String? = null,
    onAuthenticated: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val hapticStrength = LocalHapticStrength.current
    val coroutineScope = rememberCoroutineScope()

    val isPinAlreadySet = remember(request) { LockedFolderAuthManager.isPinConfigured(context) }
    val biometricsSupported = remember { LockedFolderAuthManager.canUseBiometrics(context) }
    val biometricsEnabled = remember { LockedFolderAuthManager.isBiometricEnabled(context) }

    // Internal multi-step flow state:
    // 0 = Verify current PIN (for UNLOCK or CHANGE_PIN)
    // 1 = Enter new 4-digit PIN
    // 2 = Confirm new 4-digit PIN
    var step by remember(request, isPinAlreadySet) {
        mutableIntStateOf(
            when (request) {
                LockedFolderAuthRequest.SETUP_NEW_PIN -> 1
                LockedFolderAuthRequest.CHANGE_PIN -> if (isPinAlreadySet) 0 else 1
                LockedFolderAuthRequest.UNLOCK -> if (isPinAlreadySet) 0 else 1
            }
        )
    }
    var enteredPin by remember { mutableStateOf("") }
    var firstCreatedPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableIntStateOf(LockedFolderAuthManager.getLockoutRemainingSeconds(context)) }
    val shakeOffset = remember { Animatable(0f) }

    // Live countdown while locked out after 5 failed attempts
    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0) {
            delay(1000L)
            lockoutSeconds = LockedFolderAuthManager.getLockoutRemainingSeconds(context)
            if (lockoutSeconds == 0) {
                errorMessage = null
            }
        }
    }

    val triggerBiometric = remember(context, request) {
        {
            val activity = context.findFragmentActivity()
            if (activity != null && biometricsSupported) {
                LockedFolderAuthManager.launchBiometricPrompt(
                    activity = activity,
                    title = if (request == LockedFolderAuthRequest.CHANGE_PIN) "Verify Identity" else "Unlock Locked Folder",
                    subtitle = "Use Face Recognition or Fingerprint",
                    onSuccess = {
                        if (request == LockedFolderAuthRequest.CHANGE_PIN) {
                            step = 1
                            enteredPin = ""
                            errorMessage = null
                        } else {
                            onAuthenticated()
                        }
                    },
                    onError = { err ->
                        errorMessage = err
                    }
                )
            }
        }
    }

    // Automatically offer native Face/Fingerprint prompt when unlocking (if configured, enabled, and not locked out)
    LaunchedEffect(request, step, biometricsSupported, biometricsEnabled) {
        if (request == LockedFolderAuthRequest.UNLOCK &&
            step == 0 &&
            biometricsSupported &&
            biometricsEnabled &&
            lockoutSeconds == 0
        ) {
            delay(180L)
            triggerBiometric()
        }
    }

    fun triggerErrorShake() {
        coroutineScope.launch {
            if (hapticsEnabled && hapticStrength > 0.005f) {
                if (!triggerScaledHapticPulse(context, hapticStrength, isLongPress = true)) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            }
            for (delta in listOf(-18f, 18f, -12f, 12f, -6f, 0f)) {
                shakeOffset.animateTo(delta, tween(42))
            }
        }
    }

    fun handleCompletePin(pin: String) {
        when (step) {
            0 -> {
                when (val result = LockedFolderAuthManager.verifyPin(context, pin)) {
                    is PinVerifyResult.Success -> {
                        if (request == LockedFolderAuthRequest.CHANGE_PIN) {
                            step = 1
                            enteredPin = ""
                            errorMessage = null
                        } else {
                            onAuthenticated()
                        }
                    }
                    is PinVerifyResult.WrongPin -> {
                        enteredPin = ""
                        errorMessage = "Incorrect PIN • ${result.remainingAttempts} attempt${if (result.remainingAttempts == 1) "" else "s"} left"
                        triggerErrorShake()
                    }
                    is PinVerifyResult.LockedOut -> {
                        enteredPin = ""
                        lockoutSeconds = result.remainingSeconds
                        errorMessage = "Too many attempts. Try again in ${result.remainingSeconds}s"
                        triggerErrorShake()
                    }
                    is PinVerifyResult.NotConfigured -> {
                        step = 1
                        enteredPin = ""
                    }
                }
            }
            1 -> {
                firstCreatedPin = pin
                enteredPin = ""
                errorMessage = null
                step = 2
            }
            2 -> {
                if (pin == firstCreatedPin) {
                    LockedFolderAuthManager.setPin(context, pin)
                    onAuthenticated()
                } else {
                    enteredPin = ""
                    firstCreatedPin = ""
                    step = 1
                    errorMessage = "PINs didn't match. Enter a new 4-digit PIN."
                    triggerErrorShake()
                }
            }
        }
    }

    val titleText = when (step) {
        0 -> if (request == LockedFolderAuthRequest.CHANGE_PIN) "Current Vault PIN" else "Locked Folder"
        1 -> if (request == LockedFolderAuthRequest.CHANGE_PIN) "New 4-Digit PIN" else "Create 4-Digit PIN"
        else -> "Confirm 4-Digit PIN"
    }
    val subtitleText = subtitleOverride?.takeIf { step == 1 && request == LockedFolderAuthRequest.SETUP_NEW_PIN }
        ?: when (step) {
            0 -> "Enter your 4-digit PIN or use Face / Fingerprint"
            1 -> "Protect private movies with a 4-digit PIN & biometrics"
            else -> "Re-enter your 4-digit PIN to confirm"
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF101F33).copy(alpha = 0.96f),
                            MidnightNavy.copy(alpha = 0.98f)
                        )
                    )
                )
                .border(
                    1.dp,
                    ElectricCyan.copy(alpha = 0.32f),
                    RoundedCornerShape(30.dp)
                )
                .padding(horizontal = 22.dp, vertical = 22.dp)
                .testTag("locked_folder_auth_dialog")
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Header row with close button
                Box(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(ElectricCyan.copy(alpha = 0.14f))
                            .border(1.dp, ElectricCyan.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (step == 0) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = titleText,
                            tint = ElectricCyan,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(40.dp)
                            .testTag("locked_auth_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = SteelBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = FrostWhite,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = SteelBlue,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(22.dp))

                // 4-Digit PIN indicator dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                        .testTag("locked_pin_dots")
                ) {
                    repeat(LockedFolderAuthManager.PIN_LENGTH) { idx ->
                        val filled = idx < enteredPin.length
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(
                                    if (filled) ElectricCyan else Color.White.copy(alpha = 0.12f)
                                )
                                .border(
                                    width = 1.5.dp,
                                    color = if (filled) ElectricCyan else IcyBlue.copy(alpha = 0.45f),
                                    shape = CircleShape
                                )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                val statusText = when {
                    lockoutSeconds > 0 -> "Locked out • Try again in ${lockoutSeconds}s"
                    errorMessage != null -> errorMessage!!
                    else -> " "
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (lockoutSeconds > 0 || errorMessage != null) Color(0xFFFF7B7B) else Color.Transparent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.heightIn(min = 18.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Numeric keypad (3x4 grid)
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("BIO", "0", "DEL")
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    rows.forEach { rowKeys ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            rowKeys.forEach { key ->
                                when (key) {
                                    "BIO" -> {
                                        val showBio = step == 0 && biometricsSupported && biometricsEnabled && lockoutSeconds == 0
                                        Box(
                                            modifier = Modifier
                                                .size(64.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (showBio) ElectricCyan.copy(alpha = 0.14f) else Color.Transparent
                                                )
                                                .then(
                                                    if (showBio) {
                                                        Modifier
                                                            .border(1.dp, ElectricCyan.copy(alpha = 0.42f), CircleShape)
                                                            .clickable { triggerBiometric() }
                                                            .testTag("locked_pin_biometric_btn")
                                                    } else Modifier
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (showBio) {
                                                Icon(
                                                    imageVector = Icons.Default.Fingerprint,
                                                    contentDescription = "Unlock with Face or Fingerprint",
                                                    tint = ElectricCyan,
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            }
                                        }
                                    }
                                    "DEL" -> {
                                        Box(
                                            modifier = Modifier
                                                .size(64.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.06f))
                                                .clickable(enabled = enteredPin.isNotEmpty() && lockoutSeconds == 0) {
                                                    if (hapticsEnabled && hapticStrength > 0.005f) {
                                                        if (!triggerScaledHapticPulse(context, hapticStrength * 0.6f)) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                    }
                                                    enteredPin = enteredPin.dropLast(1)
                                                }
                                                .testTag("locked_pin_backspace_btn"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                                contentDescription = "Backspace",
                                                tint = if (enteredPin.isNotEmpty()) FrostWhite else SteelBlue.copy(alpha = 0.5f),
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                    else -> {
                                        Box(
                                            modifier = Modifier
                                                .size(64.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.08f))
                                                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                                                .clickable(enabled = lockoutSeconds == 0 && enteredPin.length < LockedFolderAuthManager.PIN_LENGTH) {
                                                    if (hapticsEnabled && hapticStrength > 0.005f) {
                                                        if (!triggerScaledHapticPulse(context, hapticStrength * 0.7f)) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                    }
                                                    errorMessage = null
                                                    val next = enteredPin + key
                                                    enteredPin = next
                                                    if (next.length == LockedFolderAuthManager.PIN_LENGTH) {
                                                        handleCompletePin(next)
                                                    }
                                                }
                                                .testTag("locked_pin_key_$key"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = key,
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 22.sp
                                                ),
                                                color = FrostWhite
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
