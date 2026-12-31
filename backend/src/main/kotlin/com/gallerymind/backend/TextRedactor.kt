package com.gallerymind.backend

/**
 * Server-side ContextGuard redaction layer.
 * Ensures sensitive values (OTPs, PAN IDs, Aadhaar-like numbers, Luhn-valid cards, UPI IDs)
 * are stripped before any text is sent externally to Gemini.
 */
object TextRedactor {
    data class RedactionResult(
        val redactedText: String,
        val wasRedacted: Boolean,
        val detectedTypes: List<String>,
    )

    private val otpRegex = Regex(
        """\b(?:otp|one[\s\-]time[\s\-]password|verification code|security code|passcode|pin)\b([^\d]{0,24})(\d{4,8})\b""",
        RegexOption.IGNORE_CASE
    )
    private val panRegex = Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""")
    private val cardRegex = Regex("""\b(?:\d[ \-]?){13,19}\b""")
    private val aadhaarRegex = Regex("""\b\d{4}[\s\-]?\d{4}[\s\-]?\d{4}\b""")
    private val ifscRegex = Regex("""\b[A-Z]{4}0[A-Z0-9]{6}\b""")
    private val upiRegex = Regex("""\b[a-zA-Z0-9.\-_]{3,}@(?:oksbi|okaxis|okicici|okhdfcbank|ybl|paytm|upi|ibl|axl)\b""", RegexOption.IGNORE_CASE)

    fun redact(input: String): RedactionResult {
        var text = input
        val types = mutableSetOf<String>()

        if (otpRegex.containsMatchIn(text)) {
            types.add("OTP")
            text = otpRegex.replace(text) { m -> m.value.replace(m.groupValues[2], "[REDACTED_OTP]") }
        }
        if (panRegex.containsMatchIn(text)) {
            types.add("PAN ID")
            text = panRegex.replace(text, "[REDACTED_PAN]")
        }
        if (ifscRegex.containsMatchIn(text)) {
            types.add("IFSC")
            text = ifscRegex.replace(text, "[REDACTED_IFSC]")
        }
        if (upiRegex.containsMatchIn(text)) {
            types.add("UPI")
            text = upiRegex.replace(text, "[REDACTED_UPI]")
        }
        text = cardRegex.replace(text) { m ->
            val digits = m.value.filter { it.isDigit() }
            if (digits.length in 13..19 && passesLuhn(digits)) {
                types.add("Payment Card")
                "[REDACTED_CARD]"
            } else {
                m.value
            }
        }
        if (text.contains("aadhaar", ignoreCase = true) || text.contains("uidai", ignoreCase = true)) {
            text = aadhaarRegex.replace(text) { m ->
                val digits = m.value.filter { it.isDigit() }
                if (digits.length == 12 && digits[0] in '2'..'9') {
                    types.add("Personal ID")
                    "[REDACTED_ID]"
                } else m.value
            }
        }
        return RedactionResult(text, types.isNotEmpty(), types.toList().sorted())
    }

    private fun passesLuhn(digits: String): Boolean {
        var sum = 0
        var dbl = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (dbl) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            dbl = !dbl
        }
        return sum % 10 == 0
    }
}
