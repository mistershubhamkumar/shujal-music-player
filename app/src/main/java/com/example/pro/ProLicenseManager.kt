package com.example.pro

import android.content.Context
import android.provider.Settings
import com.example.BuildConfig
import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class ProPlan(val codePrefix: String, val label: String, val priceInr: Int, val durationLabel: String) {
    MONTHLY("M", "Monthly Pro", 1, "₹1 / 30 Days"),
    LIFETIME("L", "Lifetime Pro", 10, "₹10 / Unlimited")
}

data class ProEntitlement(
    val isPro: Boolean = false,
    val plan: ProPlan? = null,
    val expiresAtMs: Long? = null,
    val daysRemaining: Int? = null,
    val activeCode: String = "",
    val requestId: String = ""
)

sealed interface ProVerificationResult {
    data class ValidLifetime(val normalizedCode: String) : ProVerificationResult
    data class ValidMonthly(
        val normalizedCode: String,
        val expiresAtMs: Long,
        val daysRemaining: Int
    ) : ProVerificationResult
    data class Expired(val message: String) : ProVerificationResult
    data class Invalid(val message: String) : ProVerificationResult
}

object ProLicenseManager {

    const val CROCKFORD_32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val ORIGIN_EPOCH_DAY = 20089L // 2025-01-01 UTC
    const val MONTHLY_DURATION_DAYS = 30L
    private const val DAY_MS = 86_400_000L

    val configuredUpiId: String
        get() = BuildConfig.PRO_UPI_ID.trim()

    val configuredUpiName: String
        get() = BuildConfig.PRO_UPI_NAME.trim().ifBlank { "Shubham Kumar" }

    val configuredAdminSecret: String
        get() = BuildConfig.PRO_ADMIN_SECRET.trim().ifBlank { "SHUJAL_PRO_ADMIN_2026" }

    fun isUpiConfigured(upiId: String = configuredUpiId): Boolean {
        val clean = upiId.trim()
        return clean.contains("@") &&
            !clean.contains("YOUR_UPI_ID", ignoreCase = true) &&
            !clean.contains("REPLACE_", ignoreCase = true) &&
            clean.length >= 6
    }

    fun computeDeviceRequestId(context: Context, fallbackSeed: String): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val seed = listOf(androidId, fallbackSeed).filter { it.isNotBlank() }.joinToString("|")
        return computeRequestIdFromSeed(seed.ifBlank { "shujal_default_device" })
    }

    fun computeRequestIdFromSeed(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("SHUJAL_REQ_V1|$seed".toByteArray(Charsets.UTF_8))
        val chars = CharArray(8) { i ->
            CROCKFORD_32[digest[i].toInt() and 0x1F]
        }
        val raw = String(chars)
        return "SHJ-${raw.substring(0, 4)}-${raw.substring(4, 8)}"
    }

    fun normalizeRequestId(input: String): String {
        val stripped = input.uppercase().replace(Regex("[^0-9A-Z]"), "")
        return if (stripped.startsWith("SHJ") && stripped.length >= 11) {
            val core = stripped.substring(3, 11)
            "SHJ-${core.substring(0, 4)}-${core.substring(4, 8)}"
        } else {
            input.trim().uppercase()
        }
    }

    fun currentDayIndex(nowMs: Long = System.currentTimeMillis()): Long {
        return (nowMs / DAY_MS) - ORIGIN_EPOCH_DAY
    }

    fun encodeDayBase32(dayIndex: Long): String {
        val d = dayIndex.coerceIn(0L, 32767L).toInt()
        return charArrayOf(
            CROCKFORD_32[(d ushr 10) and 31],
            CROCKFORD_32[(d ushr 5) and 31],
            CROCKFORD_32[d and 31]
        ).concatToString()
    }

    fun decodeDayBase32(threeChars: String): Long? {
        if (threeChars.length != 3) return null
        var acc = 0L
        for (ch in threeChars.uppercase()) {
            val normalized = when (ch) {
                'O' -> '0'
                'I', 'L' -> '1'
                else -> ch
            }
            val idx = CROCKFORD_32.indexOf(normalized)
            if (idx < 0) return null
            acc = (acc shl 5) or idx.toLong()
        }
        return acc
    }

    fun generateUnlockCode(
        secret: String,
        requestId: String,
        plan: ProPlan,
        issueDay: Long = currentDayIndex()
    ): String {
        val cleanReq = normalizeRequestId(requestId)
        return when (plan) {
            ProPlan.LIFETIME -> {
                val mac = hmacSha256(secret, "$cleanReq|L|LIFETIME")
                val sig = encodeBytes32(mac, 10)
                "PRO-L-${sig.substring(0, 5)}-${sig.substring(5, 10)}"
            }
            ProPlan.MONTHLY -> {
                val clampedDay = issueDay.coerceIn(0L, 32767L)
                val dayCode = encodeDayBase32(clampedDay)
                val mac = hmacSha256(secret, "$cleanReq|M|$clampedDay")
                val sig = encodeBytes32(mac, 8)
                "PRO-M-$dayCode-${sig.substring(0, 4)}-${sig.substring(4, 8)}"
            }
        }
    }

    fun verifyUnlockCode(
        code: String,
        requestId: String,
        secret: String = configuredAdminSecret,
        nowMs: Long = System.currentTimeMillis(),
        lastSeenClockMs: Long = 0L
    ): ProVerificationResult {
        if (secret.isBlank()) return ProVerificationResult.Invalid("License verifier unavailable.")
        if (lastSeenClockMs > 0L && nowMs + 7_200_000L < lastSeenClockMs) {
            return ProVerificationResult.Invalid("Device date/time looks out of sync. Please restore automatic date & time.")
        }

        val cleanCode = code.uppercase().replace(Regex("[^0-9A-Z]"), "")
            .replace('O', '0')
            .replace('I', '1')
            .replace('L', '1')
        // Preserve leading "PROL" prefix distinction by checking original stripped string
        val rawUpper = code.uppercase().replace(Regex("[^0-9A-Z]"), "")
        val cleanReq = normalizeRequestId(requestId)

        return when {
            rawUpper.startsWith("PROL") && rawUpper.length == 14 -> {
                val providedSig = rawUpper.substring(4)
                val expectedMac = hmacSha256(secret, "$cleanReq|L|LIFETIME")
                val expectedSig = encodeBytes32(expectedMac, 10)
                if (constantTimeEquals(providedSig, expectedSig)) {
                    ProVerificationResult.ValidLifetime(
                        "PRO-L-${expectedSig.substring(0, 5)}-${expectedSig.substring(5, 10)}"
                    )
                } else {
                    ProVerificationResult.Invalid("Invalid Lifetime code for Request ID $cleanReq.")
                }
            }
            rawUpper.startsWith("PROM") && rawUpper.length == 15 -> {
                val dayPart = rawUpper.substring(4, 7)
                val providedSig = rawUpper.substring(7)
                val issueDay = decodeDayBase32(dayPart)
                    ?: return ProVerificationResult.Invalid("Malformed Monthly code date.")
                val expectedMac = hmacSha256(secret, "$cleanReq|M|$issueDay")
                val expectedSig = encodeBytes32(expectedMac, 8)
                if (!constantTimeEquals(providedSig, expectedSig)) {
                    return ProVerificationResult.Invalid("Invalid Monthly code for Request ID $cleanReq.")
                }
                val today = currentDayIndex(nowMs)
                if (issueDay > today + 2L) {
                    return ProVerificationResult.Invalid("Device date mismatch for this Monthly code.")
                }
                val expiresDay = issueDay + MONTHLY_DURATION_DAYS
                val expiresAtMs = (ORIGIN_EPOCH_DAY + expiresDay + 1L) * DAY_MS
                if (nowMs > expiresAtMs) {
                    return ProVerificationResult.Expired("This 30-day Monthly Pro code has expired. Renew for ₹1!")
                }
                val daysRemaining = ((expiresAtMs - nowMs) / DAY_MS).toInt().coerceIn(1, 31)
                ProVerificationResult.ValidMonthly(
                    normalizedCode = "PRO-M-$dayPart-${expectedSig.substring(0, 4)}-${expectedSig.substring(4, 8)}",
                    expiresAtMs = expiresAtMs,
                    daysRemaining = daysRemaining
                )
            }
            else -> {
                val _unused = cleanCode
                ProVerificationResult.Invalid("Enter a valid PRO-M-... or PRO-L-... unlock code.")
            }
        }
    }

    fun evaluateStoredEntitlement(
        storedCode: String,
        requestId: String,
        secret: String = configuredAdminSecret,
        nowMs: Long = System.currentTimeMillis(),
        lastSeenClockMs: Long = 0L
    ): ProEntitlement {
        if (storedCode.isBlank() || requestId.isBlank()) {
            return ProEntitlement(isPro = false, requestId = requestId)
        }
        return when (val res = verifyUnlockCode(storedCode, requestId, secret, nowMs, lastSeenClockMs)) {
            is ProVerificationResult.ValidLifetime -> ProEntitlement(
                isPro = true,
                plan = ProPlan.LIFETIME,
                expiresAtMs = null,
                daysRemaining = null,
                activeCode = res.normalizedCode,
                requestId = requestId
            )
            is ProVerificationResult.ValidMonthly -> ProEntitlement(
                isPro = true,
                plan = ProPlan.MONTHLY,
                expiresAtMs = res.expiresAtMs,
                daysRemaining = res.daysRemaining,
                activeCode = res.normalizedCode,
                requestId = requestId
            )
            else -> ProEntitlement(isPro = false, requestId = requestId)
        }
    }

    fun buildUpiPaymentUri(
        upiId: String = configuredUpiId,
        payeeName: String = configuredUpiName,
        plan: ProPlan,
        requestId: String
    ): String {
        val pa = URLEncoder.encode(upiId.trim(), "UTF-8")
        val pn = URLEncoder.encode(payeeName.trim(), "UTF-8")
        val tn = URLEncoder.encode("Shujal ${plan.label} ($requestId)", "UTF-8")
        val am = "${plan.priceInr}.00"
        return "upi://pay?pa=$pa&pn=$pn&tn=$tn&am=$am&cu=INR"
    }

    fun hashPin(pin: String, salt: String = "SHUJAL_PRIVATE_VAULT_V1"): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("$salt|${pin.trim()}".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun verifyPin(pin: String, storedHash: String): Boolean {
        if (pin.isBlank() || storedHash.isBlank()) return false
        return constantTimeEquals(hashPin(pin), storedHash)
    }

    private fun hmacSha256(secret: String, message: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(message.toByteArray(Charsets.UTF_8))
    }

    private fun encodeBytes32(bytes: ByteArray, length: Int): String {
        val out = CharArray(length) { idx ->
            CROCKFORD_32[bytes[idx].toInt() and 0x1F]
        }
        return String(out)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.UTF_8),
            b.toByteArray(Charsets.UTF_8)
        )
    }
}
