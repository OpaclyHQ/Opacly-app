package io.opacly.app.data.security

/**
 * OPACLY Password Policy Validator synchronized with web `passwordPolicy.js`.
 * Enforces NIST SP 800-63B complexity rules and blocks predictable weak passphrases.
 */
object PasswordPolicy {
    private val COMMON_WEAK_PASSWORDS = setOf(
        "admin123",
        "admin@123",
        "password",
        "password123",
        "qwerty123",
        "12345678",
        "123456789",
        "opacly123",
        "secure-admin-pass-2026",
        "changeme123",
        "welcome123"
    )

    private val GENERIC_PATTERN = Regex("^(admin|opacly|password|qwerty|letmein)[!@#$0-9_-]*$")
    private val SPECIAL_CHAR_PATTERN = Regex("[!@#\$%^&*()_+\\-=\\[\\]{};':\"\\\\|,.<>/?`~]")

    data class PasswordChecks(
        val minLength: Boolean,
        val hasUpper: Boolean,
        val hasLower: Boolean,
        val hasNumber: Boolean,
        val hasSpecial: Boolean,
        val notGeneric: Boolean
    )

    data class ValidationResult(
        val isValid: Boolean,
        val score: Int,
        val label: String,
        val message: String,
        val checks: PasswordChecks
    )

    fun isGenericWeakPassword(password: String?): Boolean {
        if (password.isNullOrEmpty()) return true
        val normalized = password.trim().lowercase()
        if (COMMON_WEAK_PASSWORDS.contains(normalized)) return true
        return GENERIC_PATTERN.matches(normalized) && normalized.length < 16
    }

    fun validate(password: String?): ValidationResult {
        if (password.isNullOrEmpty()) {
            return ValidationResult(
                isValid = false,
                score = 0,
                label = "Empty",
                message = "Password is required.",
                checks = PasswordChecks(
                    minLength = false,
                    hasUpper = false,
                    hasLower = false,
                    hasNumber = false,
                    hasSpecial = false,
                    notGeneric = false
                )
            )
        }

        val checks = PasswordChecks(
            minLength = password.length >= 8,
            hasUpper = password.any { it.isUpperCase() },
            hasLower = password.any { it.isLowerCase() },
            hasNumber = password.any { it.isDigit() },
            hasSpecial = SPECIAL_CHAR_PATTERN.containsMatchIn(password),
            notGeneric = !isGenericWeakPassword(password)
        )

        var passedCount = 0
        if (checks.minLength) passedCount++
        if (checks.hasUpper) passedCount++
        if (checks.hasLower) passedCount++
        if (checks.hasNumber) passedCount++
        if (checks.hasSpecial) passedCount++

        val (score, label) = when {
            !checks.notGeneric -> 1 to "Weak"
            passedCount >= 5 && password.length >= 10 -> 4 to "Very Strong"
            passedCount >= 5 -> 3 to "Strong"
            passedCount >= 3 -> 2 to "Fair"
            else -> 1 to "Weak"
        }

        val isValid = checks.minLength &&
            checks.hasUpper &&
            checks.hasLower &&
            checks.hasNumber &&
            checks.hasSpecial &&
            checks.notGeneric

        val message = when {
            !checks.notGeneric -> "Generic or predictable passphrases are not permitted."
            !checks.minLength -> "Password must be at least 8 characters long."
            !checks.hasUpper -> "Password must contain at least one uppercase letter."
            !checks.hasLower -> "Password must contain at least one lowercase letter."
            !checks.hasNumber -> "Password must contain at least one digit."
            !checks.hasSpecial -> "Password must contain at least one special symbol."
            else -> "Password meets all security criteria."
        }

        return ValidationResult(
            isValid = isValid,
            score = score,
            label = label,
            message = message,
            checks = checks
        )
    }
}
