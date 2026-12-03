package com.example.core.autofill

import android.app.assist.AssistStructure
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.view.inputmethod.EditorInfo

enum class ClassifiedFieldType {
    USERNAME,
    PASSWORD,
    NEW_PASSWORD,
    OTP,
    IGNORED
}

data class ClassifiedField(
    val autofillId: AutofillId,
    val type: ClassifiedFieldType,
    val currentText: String? = null,
    val isFocused: Boolean = false
)

data class ParsedAssistStructure(
    val packageName: String,
    val webDomain: String?,
    val usernameFields: List<ClassifiedField>,
    val passwordFields: List<ClassifiedField>,
    val otpFields: List<ClassifiedField>,
    val hasNewPasswordField: Boolean
) {
    val allCredentialIds: List<AutofillId>
        get() = (usernameFields + passwordFields + otpFields).map { it.autofillId }.distinct()

    val hasAnyCredentialFields: Boolean
        get() = usernameFields.isNotEmpty() || passwordFields.isNotEmpty() || otpFields.isNotEmpty()
}

/**
 * Deterministic 4-tier Credential Input Classifier for AssistStructure traversal:
 * 1. Explicit autofillHints
 * 2. Android inputType flags
 * 3. Web/HTML metadata (htmlInfo type & autocomplete)
 * 4. View ID / placeholder hint heuristics, while filtering out search bars & chat inputs
 */
object AssistStructureClassifier {

    fun parse(structure: AssistStructure): ParsedAssistStructure {
        val packageName = structure.activityComponent?.packageName.orEmpty()
        val usernameFields = mutableListOf<ClassifiedField>()
        val passwordFields = mutableListOf<ClassifiedField>()
        val otpFields = mutableListOf<ClassifiedField>()
        var detectedWebDomain: String? = null
        var hasNewPassword = false

        for (i in 0 until structure.windowNodeCount) {
            val windowNode = structure.getWindowNodeAt(i)
            val root = windowNode.rootViewNode ?: continue
            traverseNode(
                node = root,
                onWebDomain = { domain ->
                    if (detectedWebDomain.isNullOrBlank() && domain.isNotBlank()) {
                        detectedWebDomain = domain
                    }
                },
                onField = { field ->
                    when (field.type) {
                        ClassifiedFieldType.USERNAME -> usernameFields.add(field)
                        ClassifiedFieldType.PASSWORD -> passwordFields.add(field)
                        ClassifiedFieldType.NEW_PASSWORD -> {
                            hasNewPassword = true
                            passwordFields.add(field)
                        }
                        ClassifiedFieldType.OTP -> otpFields.add(field)
                        ClassifiedFieldType.IGNORED -> Unit
                    }
                }
            )
        }

        return ParsedAssistStructure(
            packageName = packageName,
            webDomain = detectedWebDomain,
            usernameFields = usernameFields,
            passwordFields = passwordFields,
            otpFields = otpFields,
            hasNewPasswordField = hasNewPassword
        )
    }

    private fun traverseNode(
        node: AssistStructure.ViewNode,
        onWebDomain: (String) -> Unit,
        onField: (ClassifiedField) -> Unit
    ) {
        val domain = node.webDomain
        if (!domain.isNullOrBlank()) {
            onWebDomain(domain)
        }

        val autofillId = node.autofillId
        if (autofillId != null && node.autofillType != View.AUTOFILL_TYPE_NONE) {
            val fieldType = classifyNode(
                autofillHints = node.autofillHints,
                inputType = node.inputType,
                imeOptions = 0,
                htmlTag = node.htmlInfo?.tag,
                htmlAttributes = node.htmlInfo?.attributes?.associate { it.first to it.second }.orEmpty(),
                idEntry = node.idEntry,
                hint = node.hint,
                contentDescription = node.contentDescription?.toString()
            )
            if (fieldType != ClassifiedFieldType.IGNORED) {
                val text = extractText(node.autofillValue)
                onField(
                    ClassifiedField(
                        autofillId = autofillId,
                        type = fieldType,
                        currentText = text,
                        isFocused = node.isFocused
                    )
                )
            }
        }

        for (c in 0 until node.childCount) {
            traverseNode(node.getChildAt(c), onWebDomain, onField)
        }
    }

    internal fun classifyNode(
        autofillHints: Array<String>?,
        inputType: Int,
        imeOptions: Int,
        htmlTag: String?,
        htmlAttributes: Map<String, String>,
        idEntry: String?,
        hint: String?,
        contentDescription: String?
    ): ClassifiedFieldType {
        // Pre-filter search bars and chat inputs before heuristic matching
        val imeAction = imeOptions and EditorInfo.IME_MASK_ACTION
        val inputVariation = inputType and InputType.TYPE_MASK_VARIATION
        if (imeAction == EditorInfo.IME_ACTION_SEARCH ||
            imeAction == EditorInfo.IME_ACTION_SEND ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_FILTER ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
        ) {
            return ClassifiedFieldType.IGNORED
        }

        val combinedMeta = listOfNotNull(idEntry, hint, contentDescription)
            .joinToString(" ")
            .lowercase()

        if (IGNORED_KEYWORDS.any { combinedMeta.contains(it) } &&
            autofillHints.isNullOrEmpty() &&
            !isPasswordInputType(inputType)
        ) {
            return ClassifiedFieldType.IGNORED
        }

        // Tier 1: Explicit autofillHints
        if (!autofillHints.isNullOrEmpty()) {
            for (rawHint in autofillHints) {
                val h = rawHint.lowercase()
                when {
                    h.contains("newpassword") || h == "new-password" -> return ClassifiedFieldType.NEW_PASSWORD
                    h.contains("password") -> return ClassifiedFieldType.PASSWORD
                    h.contains("otp") || h.contains("one-time-code") || h.contains("2fa") -> return ClassifiedFieldType.OTP
                    h.contains("username") || h.contains("email") -> return ClassifiedFieldType.USERNAME
                }
            }
        }

        // Tier 2: Android inputType flags
        if (isPasswordInputType(inputType)) {
            return if (combinedMeta.contains("new") || combinedMeta.contains("confirm")) {
                ClassifiedFieldType.NEW_PASSWORD
            } else {
                ClassifiedFieldType.PASSWORD
            }
        }
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        if (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
        ) {
            return ClassifiedFieldType.USERNAME
        }

        // Tier 3: Web / HTML metadata
        if (htmlTag.equals("input", ignoreCase = true)) {
            val autocomplete = htmlAttributes["autocomplete"]?.lowercase().orEmpty()
            val htmlType = htmlAttributes["type"]?.lowercase().orEmpty()
            when {
                autocomplete.contains("new-password") -> return ClassifiedFieldType.NEW_PASSWORD
                autocomplete.contains("current-password") || htmlType == "password" -> return ClassifiedFieldType.PASSWORD
                autocomplete.contains("one-time-code") -> return ClassifiedFieldType.OTP
                autocomplete.contains("username") || autocomplete.contains("email") || htmlType == "email" ->
                    return ClassifiedFieldType.USERNAME
                htmlType == "search" -> return ClassifiedFieldType.IGNORED
            }
        }

        // Tier 4: Fallback heuristics on view IDs and placeholder hints
        return when {
            OTP_KEYWORDS.any { combinedMeta.contains(it) } -> ClassifiedFieldType.OTP
            PASSWORD_KEYWORDS.any { combinedMeta.contains(it) } -> ClassifiedFieldType.PASSWORD
            USERNAME_KEYWORDS.any { combinedMeta.contains(it) } -> ClassifiedFieldType.USERNAME
            else -> ClassifiedFieldType.IGNORED
        }
    }

    private fun isPasswordInputType(inputType: Int): Boolean {
        val klass = inputType and InputType.TYPE_MASK_CLASS
        if (klass != InputType.TYPE_CLASS_TEXT && klass != InputType.TYPE_CLASS_NUMBER) {
            return false
        }
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun extractText(value: AutofillValue?): String? {
        return if (value != null && value.isText) value.textValue?.toString() else null
    }

    private val IGNORED_KEYWORDS = listOf(
        "search", "query", "filter", "chat", "message", "comment", "reply", "compose", "status"
    )
    private val USERNAME_KEYWORDS = listOf(
        "username", "user_name", "userid", "user_id", "email", "e-mail", "login", "account"
    )
    private val PASSWORD_KEYWORDS = listOf("password", "passcode", "passwd", "pwd")
    private val OTP_KEYWORDS = listOf("totp", "otp", "2fa", "mfa", "verification_code", "auth_code")
}
