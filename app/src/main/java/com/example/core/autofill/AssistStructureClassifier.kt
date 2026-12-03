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
 * 3. Web/HTML metadata (htmlInfo type, autocomplete, name, id, placeholder, aria-label)
 * 4. View ID / placeholder hint heuristics, while filtering out browser URL bars, search bars, and chat inputs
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
                inheritedWebDomain = null,
                onWebDomain = { domain ->
                    if (detectedWebDomain.isNullOrBlank() && domain.isNotBlank()) {
                        detectedWebDomain = domain
                    }
                },
                onField = { field, nodeDomain ->
                    if (!nodeDomain.isNullOrBlank()) {
                        detectedWebDomain = nodeDomain
                    }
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
        inheritedWebDomain: String?,
        onWebDomain: (String) -> Unit,
        onField: (ClassifiedField, String?) -> Unit
    ) {
        val domain = node.webDomain?.takeIf { it.isNotBlank() } ?: inheritedWebDomain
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
                val text = extractText(node.autofillValue, node.text?.toString())
                onField(
                    ClassifiedField(
                        autofillId = autofillId,
                        type = fieldType,
                        currentText = text,
                        isFocused = node.isFocused
                    ),
                    domain
                )
            }
        }

        for (c in 0 until node.childCount) {
            traverseNode(node.getChildAt(c), domain, onWebDomain, onField)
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
        // Pre-filter search bars, browser address bars, and chat inputs before heuristic matching
        val imeAction = imeOptions and EditorInfo.IME_MASK_ACTION
        val inputVariation = inputType and InputType.TYPE_MASK_VARIATION
        if (imeAction == EditorInfo.IME_ACTION_SEARCH ||
            imeAction == EditorInfo.IME_ACTION_SEND ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_FILTER ||
            inputVariation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
        ) {
            return ClassifiedFieldType.IGNORED
        }

        val normalizedId = idEntry?.lowercase().orEmpty()
        if (normalizedId in BROWSER_BAR_IDS) {
            return ClassifiedFieldType.IGNORED
        }

        val htmlAttrMeta = listOfNotNull(
            htmlAttributes["name"],
            htmlAttributes["id"],
            htmlAttributes["placeholder"],
            htmlAttributes["aria-label"],
            htmlAttributes["label"],
            htmlAttributes["autocomplete"]
        )
        val combinedMeta = (listOfNotNull(idEntry, hint, contentDescription) + htmlAttrMeta)
            .joinToString(" ")
            .replace(CAMEL_CASE_BOUNDARY, "$1 $2")
            .lowercase()

        // Tier 1: Explicit autofillHints (highest confidence)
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

        // Tier 2: Android inputType password / email flags
        if (isPasswordInputType(inputType)) {
            return if (combinedMeta.contains("new") || combinedMeta.contains("confirm")) {
                ClassifiedFieldType.NEW_PASSWORD
            } else {
                ClassifiedFieldType.PASSWORD
            }
        }

        // Tier 3: Web / HTML metadata
        if (htmlTag.equals("input", ignoreCase = true)) {
            val autocomplete = htmlAttributes["autocomplete"]?.lowercase().orEmpty()
            val htmlType = htmlAttributes["type"]?.lowercase().orEmpty()
            when {
                htmlType == "hidden" || htmlType == "submit" || htmlType == "button" ||
                    htmlType == "checkbox" || htmlType == "radio" -> return ClassifiedFieldType.IGNORED
                autocomplete.contains("new-password") -> return ClassifiedFieldType.NEW_PASSWORD
                autocomplete.contains("current-password") || htmlType == "password" -> return ClassifiedFieldType.PASSWORD
                autocomplete.contains("one-time-code") -> return ClassifiedFieldType.OTP
                autocomplete.contains("username") || autocomplete.contains("email") || htmlType == "email" ->
                    return ClassifiedFieldType.USERNAME
                htmlType == "search" -> return ClassifiedFieldType.IGNORED
            }
        }

        if (IGNORED_KEYWORDS.any { combinedMeta.contains(it) }) {
            return ClassifiedFieldType.IGNORED
        }

        val variation = inputType and InputType.TYPE_MASK_VARIATION
        if (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
        ) {
            return ClassifiedFieldType.USERNAME
        }

        // Tier 4: Fallback heuristics on view IDs, HTML names/ids, and placeholder hints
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

    private fun extractText(value: AutofillValue?, fallbackNodeText: String?): String? {
        if (value != null && value.isText) {
            val txt = value.textValue?.toString()
            if (!txt.isNullOrEmpty()) return txt
        }
        return fallbackNodeText?.takeIf { it.isNotEmpty() }
    }

    private val CAMEL_CASE_BOUNDARY = Regex("([a-z])([A-Z0-9])")
    private val BROWSER_BAR_IDS = setOf(
        "url_bar", "omnibox", "address_bar", "location_bar", "search_box", "search_bar"
    )
    private val IGNORED_KEYWORDS = listOf(
        "url_bar", "omnibox", "address_bar", "location_bar", "search_box",
        "search", "query", "filter", "chat_input", "chat_message", "comment", "reply"
    )
    private val USERNAME_KEYWORDS = listOf(
        "username", "user_name", "userid", "user_id", "user_login", "login_field",
        "email", "e-mail", "e_mail", "signin", "sign_in", "login", "account", "identifier", "user"
    )
    private val PASSWORD_KEYWORDS = listOf(
        "password", "passcode", "passwd", "pwd", "passphrase"
    )
    private val OTP_KEYWORDS = listOf(
        "totp", "otp", "2fa", "mfa", "one_time", "verification_code", "auth_code"
    )
}
