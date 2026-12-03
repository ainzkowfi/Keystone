package com.example.core.autofill

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillContext
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.autofill.inline.v1.InlineSuggestionUi
import com.example.KeystoneApp
import com.example.R
import com.example.core.crypto.TotpEngine
import com.example.core.vault.VaultEntryEntity
import com.example.core.vault.VaultEntryType
import com.example.core.vault.VaultRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * System-wide offline AutofillService replacing Google Password Manager on Android 8+.
 * Supports:
 * - Deterministic 4-tier AssistStructure classification
 * - Multi-screen login stitching via FillResponse clientState + SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE
 * - Inline keyboard suggestion chips on Android 11+ (API 30+)
 * - Always-available "Choose from Keystone" interactive picker fallback when no exact match exists
 * - Offline SHA-256 package signing certificate + webDomain verification
 */
class KeystoneAutofillService : AutofillService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        val latestStructure = request.fillContexts.lastOrNull()?.structure
        if (latestStructure == null) {
            callback.onSuccess(null)
            return
        }

        val parsed = AssistStructureClassifier.parse(latestStructure)
        if (parsed.packageName == packageName || !parsed.hasAnyCredentialFields) {
            callback.onSuccess(null)
            return
        }

        val app = applicationContext as? KeystoneApp
        if (app == null) {
            callback.onSuccess(null)
            return
        }

        serviceScope.launch {
            if (cancellationSignal.isCanceled) return@launch
            val repository = app.container.vaultRepository
            val metadata = repository.keyStore.getMetadata()
            if (!metadata.isInitialized) {
                callback.onSuccess(null)
                return@launch
            }

            val inlineRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                request.inlineSuggestionsRequest
            } else {
                null
            }

            val clientState = mergeClientState(request.clientState, parsed)

            if (!repository.isUnlocked.value) {
                val authResponse = buildLockedFillResponse(
                    context = this@KeystoneAutofillService,
                    parsed = parsed,
                    clientState = clientState,
                    inlineRequest = inlineRequest
                )
                callback.onSuccess(authResponse)
                return@launch
            }

            val signingSha256 = AppSignatureHelper.getPrimarySigningCertSha256(
                this@KeystoneAutofillService,
                parsed.packageName
            )
            val matches = repository.findMatchingAutofillEntries(
                packageName = parsed.packageName,
                signingCertSha256 = signingSha256,
                webDomain = parsed.webDomain
            )

            val response = buildUnlockedFillResponse(
                context = this@KeystoneAutofillService,
                parsed = parsed,
                entries = matches,
                clientState = clientState,
                inlineRequest = inlineRequest
            )
            callback.onSuccess(response)
        }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val app = applicationContext as? KeystoneApp
        if (app == null) {
            callback.onFailure("Vault unavailable")
            return
        }
        val repository = app.container.vaultRepository
        if (!repository.isUnlocked.value) {
            callback.onFailure("Unlock Keystone before saving credentials")
            return
        }

        serviceScope.launch {
            try {
                val extracted = extractCredentialsFromContexts(request.fillContexts)
                if (extracted.password.isBlank() && extracted.username.isBlank()) {
                    callback.onSuccess()
                    return@launch
                }

                val targetPackage = extracted.packageName
                val signingCert = AppSignatureHelper.getPrimarySigningCertSha256(
                    this@KeystoneAutofillService,
                    targetPackage
                ).orEmpty()
                val domain = VaultRepository.normalizeDomain(extracted.webDomain)
                val title = domain.ifBlank {
                    resolveAppLabel(this@KeystoneAutofillService, targetPackage)
                }

                val existing = repository.findMatchingAutofillEntries(
                    packageName = targetPackage,
                    signingCertSha256 = signingCert,
                    webDomain = domain
                ).firstOrNull {
                    it.username.equals(extracted.username, ignoreCase = true) ||
                        (extracted.username.isBlank() && it.password.isNotBlank())
                }

                val now = System.currentTimeMillis()
                val updatedEntry = if (existing != null) {
                    val mergedPackages = VaultEntryEntity.joinCommaList(
                        existing.linkedPackages() + listOfNotNull(targetPackage.takeIf { it.isNotBlank() })
                    )
                    val mergedCerts = VaultEntryEntity.joinCommaList(
                        existing.linkedSigningCerts() + listOfNotNull(signingCert.takeIf { it.isNotBlank() })
                    )
                    existing.copy(
                        username = extracted.username.ifBlank { existing.username },
                        password = extracted.password.ifBlank { existing.password },
                        webDomain = domain.ifBlank { existing.webDomain },
                        appPackageName = mergedPackages,
                        appSigningCertSha256 = mergedCerts,
                        updatedAt = now
                    )
                } else {
                    VaultEntryEntity(
                        type = VaultEntryType.LOGIN.name,
                        title = title,
                        username = extracted.username,
                        password = extracted.password,
                        webDomain = domain,
                        appPackageName = targetPackage,
                        appSigningCertSha256 = signingCert,
                        createdAt = now,
                        updatedAt = now
                    )
                }
                repository.upsertEntry(updatedEntry)
                callback.onSuccess()
            } catch (e: Exception) {
                callback.onFailure(e.message ?: "Failed to save credential")
            }
        }
    }

    private data class ExtractedSaveData(
        val packageName: String,
        val webDomain: String?,
        val username: String,
        val password: String
    )

    private fun extractCredentialsFromContexts(contexts: List<FillContext>): ExtractedSaveData {
        var packageName = ""
        var webDomain: String? = null
        var username = ""
        var password = ""

        for (ctx in contexts) {
            val parsed = AssistStructureClassifier.parse(ctx.structure)
            if (packageName.isBlank()) packageName = parsed.packageName
            if (webDomain.isNullOrBlank()) webDomain = parsed.webDomain
            parsed.usernameFields.firstOrNull { !it.currentText.isNullOrBlank() }?.let {
                username = it.currentText.orEmpty()
            }
            parsed.passwordFields.lastOrNull { !it.currentText.isNullOrBlank() }?.let {
                password = it.currentText.orEmpty()
            }
        }
        return ExtractedSaveData(
            packageName = packageName,
            webDomain = webDomain,
            username = username,
            password = password
        )
    }

    companion object {
        private const val KEY_STITCHED_USERNAME_IDS = "stitched_username_ids"
        private const val KEY_STITCHED_PASSWORD_IDS = "stitched_password_ids"
        private const val KEY_STITCHED_OTP_IDS = "stitched_otp_ids"
        private const val KEY_PACKAGE_NAME = "stitched_package_name"
        private const val KEY_WEB_DOMAIN = "stitched_web_domain"
        private const val MAX_DATASETS = 10
        private val requestCounter = AtomicInteger(2000)

        fun mergeClientState(existing: Bundle?, parsed: ParsedAssistStructure): Bundle {
            val bundle = existing?.let { Bundle(it) } ?: Bundle()
            val prevUserIds = getParcelableIdList(existing, KEY_STITCHED_USERNAME_IDS)
            val prevPassIds = getParcelableIdList(existing, KEY_STITCHED_PASSWORD_IDS)
            val prevOtpIds = getParcelableIdList(existing, KEY_STITCHED_OTP_IDS)

            val mergedUsers = ArrayList((prevUserIds + parsed.usernameFields.map { it.autofillId }).distinct())
            val mergedPasses = ArrayList((prevPassIds + parsed.passwordFields.map { it.autofillId }).distinct())
            val mergedOtps = ArrayList((prevOtpIds + parsed.otpFields.map { it.autofillId }).distinct())

            bundle.putParcelableArrayList(KEY_STITCHED_USERNAME_IDS, mergedUsers)
            bundle.putParcelableArrayList(KEY_STITCHED_PASSWORD_IDS, mergedPasses)
            bundle.putParcelableArrayList(KEY_STITCHED_OTP_IDS, mergedOtps)
            if (parsed.packageName.isNotBlank()) {
                bundle.putString(KEY_PACKAGE_NAME, parsed.packageName)
            }
            if (!parsed.webDomain.isNullOrBlank()) {
                bundle.putString(KEY_WEB_DOMAIN, parsed.webDomain)
            }
            return bundle
        }

        fun reconstructFromClientState(clientState: Bundle?): ParsedAssistStructure? {
            if (clientState == null) return null
            val users = getParcelableIdList(clientState, KEY_STITCHED_USERNAME_IDS)
                .map { ClassifiedField(autofillId = it, type = ClassifiedFieldType.USERNAME) }
            val passes = getParcelableIdList(clientState, KEY_STITCHED_PASSWORD_IDS)
                .map { ClassifiedField(autofillId = it, type = ClassifiedFieldType.PASSWORD) }
            val otps = getParcelableIdList(clientState, KEY_STITCHED_OTP_IDS)
                .map { ClassifiedField(autofillId = it, type = ClassifiedFieldType.OTP) }
            val parsed = ParsedAssistStructure(
                packageName = clientState.getString(KEY_PACKAGE_NAME).orEmpty(),
                webDomain = clientState.getString(KEY_WEB_DOMAIN),
                usernameFields = users,
                passwordFields = passes,
                otpFields = otps,
                hasNewPasswordField = false
            )
            return parsed.takeIf { it.hasAnyCredentialFields }
        }

        @Suppress("DEPRECATION")
        private fun getParcelableIdList(bundle: Bundle?, key: String): ArrayList<AutofillId> {
            if (bundle == null) return arrayListOf()
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                bundle.getParcelableArrayList(key, AutofillId::class.java) ?: arrayListOf()
            } else {
                bundle.getParcelableArrayList(key) ?: arrayListOf()
            }
        }

        fun buildLockedFillResponse(
            context: Context,
            parsed: ParsedAssistStructure,
            clientState: Bundle,
            inlineRequest: InlineSuggestionsRequest?
        ): FillResponse {
            val ids = parsed.allCredentialIds.toTypedArray()
            val authIntent = Intent(context, AutofillAuthActivity::class.java).apply {
                action = AutofillAuthActivity.ACTION_UNLOCK_FILL
                putExtra(AutofillAuthActivity.EXTRA_CLIENT_STATE, clientState)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                requestCounter.incrementAndGet(),
                authIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val presentation = buildDropdownPresentation(
                context = context,
                title = "Unlock Keystone",
                subtitle = "Biometric unlock for autofill"
            )
            val builder = FillResponse.Builder()
                .setClientState(clientState)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && inlineRequest != null) {
                val inlinePres = buildInlinePresentation(
                    context = context,
                    inlineRequest = inlineRequest,
                    index = 0,
                    title = "Unlock Keystone",
                    subtitle = null
                )
                if (inlinePres != null) {
                    builder.setAuthentication(ids, pendingIntent.intentSender, presentation, inlinePres)
                } else {
                    builder.setAuthentication(ids, pendingIntent.intentSender, presentation)
                }
            } else {
                builder.setAuthentication(ids, pendingIntent.intentSender, presentation)
            }

            attachSaveInfo(builder, parsed, clientState)
            return builder.build()
        }

        fun buildDatasetForEntry(
            context: Context,
            parsed: ParsedAssistStructure,
            entry: VaultEntryEntity,
            inlineRequest: InlineSuggestionsRequest?,
            inlineIndex: Int
        ): Dataset? {
            val datasetBuilder = Dataset.Builder()
            val title = entry.title.ifBlank { entry.webDomain.ifBlank { "Login" } }
            val subtitle = entry.username.ifBlank { entry.webDomain.ifBlank { "Saved credential" } }
            val dropdownView = buildDropdownPresentation(context, title, subtitle)
            val inlinePres = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && inlineRequest != null) {
                buildInlinePresentation(
                    context = context,
                    inlineRequest = inlineRequest,
                    index = inlineIndex,
                    title = title,
                    subtitle = entry.username.takeIf { it.isNotBlank() }
                )
            } else {
                null
            }

            var hasValue = false
            parsed.usernameFields.forEach { field ->
                if (entry.username.isNotBlank()) {
                    setDatasetField(
                        datasetBuilder,
                        field.autofillId,
                        AutofillValue.forText(entry.username),
                        dropdownView,
                        inlinePres
                    )
                    hasValue = true
                }
            }
            parsed.passwordFields.forEach { field ->
                if (entry.password.isNotBlank()) {
                    setDatasetField(
                        datasetBuilder,
                        field.autofillId,
                        AutofillValue.forText(entry.password),
                        dropdownView,
                        inlinePres
                    )
                    hasValue = true
                }
            }
            if (entry.hasTotp()) {
                val totp = TotpEngine.generateCode(
                    secretBase32 = entry.totpSecret,
                    digits = entry.totpDigits,
                    periodSeconds = entry.totpPeriod,
                    algorithm = entry.totpAlgorithm
                )
                if (totp != null) {
                    parsed.otpFields.forEach { field ->
                        setDatasetField(
                            datasetBuilder,
                            field.autofillId,
                            AutofillValue.forText(totp.code),
                            dropdownView,
                            inlinePres
                        )
                        hasValue = true
                    }
                }
            }

            return if (hasValue) datasetBuilder.build() else null
        }

        fun buildUnlockedFillResponse(
            context: Context,
            parsed: ParsedAssistStructure,
            entries: List<VaultEntryEntity>,
            clientState: Bundle,
            inlineRequest: InlineSuggestionsRequest?,
            includePickerFallback: Boolean = true
        ): FillResponse? {
            val builder = FillResponse.Builder().setClientState(clientState)
            var datasetCount = 0

            entries.take(MAX_DATASETS).forEachIndexed { index, entry ->
                val dataset = buildDatasetForEntry(
                    context = context,
                    parsed = parsed,
                    entry = entry,
                    inlineRequest = inlineRequest,
                    inlineIndex = index
                )
                if (dataset != null) {
                    builder.addDataset(dataset)
                    datasetCount++
                }
            }

            if (includePickerFallback && parsed.allCredentialIds.isNotEmpty()) {
                val pickerDataset = buildPickerDataset(
                    context = context,
                    parsed = parsed,
                    clientState = clientState,
                    inlineRequest = inlineRequest,
                    inlineIndex = datasetCount,
                    hasExistingMatches = datasetCount > 0
                )
                if (pickerDataset != null) {
                    builder.addDataset(pickerDataset)
                    datasetCount++
                }
            }

            attachSaveInfo(builder, parsed, clientState)
            return if (datasetCount > 0 || parsed.passwordFields.isNotEmpty() || parsed.usernameFields.isNotEmpty()) {
                builder.build()
            } else {
                null
            }
        }

        private fun buildPickerDataset(
            context: Context,
            parsed: ParsedAssistStructure,
            clientState: Bundle,
            inlineRequest: InlineSuggestionsRequest?,
            inlineIndex: Int,
            hasExistingMatches: Boolean
        ): Dataset? {
            val ids = parsed.allCredentialIds
            if (ids.isEmpty()) return null

            val title = if (hasExistingMatches) "More from Keystone…" else "Fill with Keystone"
            val subtitle = parsed.webDomain?.takeIf { it.isNotBlank() }
                ?: resolveAppLabel(context, parsed.packageName)

            val pickerIntent = Intent(context, AutofillAuthActivity::class.java).apply {
                action = AutofillAuthActivity.ACTION_PICK_CREDENTIAL
                putExtra(AutofillAuthActivity.EXTRA_CLIENT_STATE, clientState)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                requestCounter.incrementAndGet(),
                pickerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )

            val dropdownView = buildDropdownPresentation(context, title, subtitle)
            val inlinePres = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && inlineRequest != null) {
                buildInlinePresentation(
                    context = context,
                    inlineRequest = inlineRequest,
                    index = inlineIndex,
                    title = title,
                    subtitle = null
                )
            } else {
                null
            }

            val datasetBuilder = Dataset.Builder()
            datasetBuilder.setAuthentication(pendingIntent.intentSender)
            ids.forEach { id ->
                setDatasetField(
                    datasetBuilder = datasetBuilder,
                    id = id,
                    value = null,
                    dropdownView = dropdownView,
                    inlinePresentation = inlinePres
                )
            }
            return runCatching { datasetBuilder.build() }.getOrNull()
        }

        private fun attachSaveInfo(
            builder: FillResponse.Builder,
            parsed: ParsedAssistStructure,
            clientState: Bundle
        ) {
            val stitchedUserIds = getParcelableIdList(clientState, KEY_STITCHED_USERNAME_IDS)
            val stitchedPassIds = getParcelableIdList(clientState, KEY_STITCHED_PASSWORD_IDS)

            val allSaveIds = (stitchedUserIds + stitchedPassIds).distinct()
            if (allSaveIds.isEmpty()) return

            var saveType = 0
            if (stitchedPassIds.isNotEmpty()) saveType = saveType or SaveInfo.SAVE_DATA_TYPE_PASSWORD
            if (stitchedUserIds.isNotEmpty()) saveType = saveType or SaveInfo.SAVE_DATA_TYPE_USERNAME
            if (saveType == 0) saveType = SaveInfo.SAVE_DATA_TYPE_GENERIC

            val saveBuilder = SaveInfo.Builder(saveType, allSaveIds.toTypedArray())

            if (stitchedPassIds.isEmpty() && stitchedUserIds.isNotEmpty()) {
                var flags = SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    flags = flags or SaveInfo.FLAG_DELAY_SAVE
                }
                saveBuilder.setFlags(flags)
            } else if (stitchedUserIds.isNotEmpty() && stitchedPassIds.isNotEmpty()) {
                saveBuilder.setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
            }

            builder.setSaveInfo(saveBuilder.build())
        }

        private fun setDatasetField(
            datasetBuilder: Dataset.Builder,
            id: AutofillId,
            value: AutofillValue?,
            dropdownView: RemoteViews,
            inlinePresentation: InlinePresentation?
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && inlinePresentation != null) {
                datasetBuilder.setValue(id, value, null, dropdownView, inlinePresentation)
            } else {
                datasetBuilder.setValue(id, value, dropdownView)
            }
        }

        private fun buildDropdownPresentation(
            context: Context,
            title: String,
            subtitle: String
        ): RemoteViews {
            return RemoteViews(context.packageName, R.layout.autofill_suggestion_item).apply {
                setTextViewText(R.id.autofill_title, title)
                setTextViewText(R.id.autofill_subtitle, subtitle)
            }
        }

        @SuppressLint("RestrictedApi")
        @RequiresApi(Build.VERSION_CODES.R)
        private fun buildInlinePresentation(
            context: Context,
            inlineRequest: InlineSuggestionsRequest,
            index: Int,
            title: String,
            subtitle: String?
        ): InlinePresentation? {
            return runCatching {
                val specs = inlineRequest.inlinePresentationSpecs
                if (specs.isEmpty() || index >= inlineRequest.maxSuggestionCount) return@runCatching null
                val spec = specs.getOrElse(index) { specs.last() }

                val attributionIntent = PendingIntent.getActivity(
                    context,
                    3000 + index,
                    Intent(context, com.example.MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val contentBuilder = InlineSuggestionUi.newContentBuilder(attributionIntent)
                    .setTitle(title)
                    .setStartIcon(Icon.createWithResource(context, R.drawable.ic_keystone_inline))
                if (!subtitle.isNullOrBlank()) {
                    contentBuilder.setSubtitle(subtitle)
                }
                InlinePresentation(contentBuilder.build().slice, spec, false)
            }.getOrNull()
        }

        private fun resolveAppLabel(context: Context, packageName: String): String {
            if (packageName.isBlank()) return "Saved Login"
            return runCatching {
                val pm = context.packageManager
                val appInfo = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault(packageName)
        }
    }
}
