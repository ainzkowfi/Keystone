package com.example.core.autofill

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.assist.AssistStructure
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

/**
 * System-wide offline AutofillService replacing Google Password Manager on Android 8+.
 * Supports:
 * - Deterministic 4-tier AssistStructure classification
 * - Multi-screen login stitching via FillResponse clientState + SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE
 * - Inline keyboard suggestion chips on Android 11+ (API 30+)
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
                    existing.copy(
                        username = extracted.username.ifBlank { existing.username },
                        password = extracted.password.ifBlank { existing.password },
                        webDomain = domain.ifBlank { existing.webDomain },
                        appPackageName = targetPackage.ifBlank { existing.appPackageName },
                        appSigningCertSha256 = signingCert.ifBlank { existing.appSigningCertSha256 },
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
        private const val MAX_DATASETS = 12

        fun mergeClientState(existing: Bundle?, parsed: ParsedAssistStructure): Bundle {
            val bundle = existing?.let { Bundle(it) } ?: Bundle()
            val prevUserIds = existing?.getParcelableArrayList<AutofillId>(KEY_STITCHED_USERNAME_IDS)
                ?: arrayListOf()
            val prevPassIds = existing?.getParcelableArrayList<AutofillId>(KEY_STITCHED_PASSWORD_IDS)
                ?: arrayListOf()

            val mergedUsers = ArrayList((prevUserIds + parsed.usernameFields.map { it.autofillId }).distinct())
            val mergedPasses = ArrayList((prevPassIds + parsed.passwordFields.map { it.autofillId }).distinct())

            bundle.putParcelableArrayList(KEY_STITCHED_USERNAME_IDS, mergedUsers)
            bundle.putParcelableArrayList(KEY_STITCHED_PASSWORD_IDS, mergedPasses)
            return bundle
        }

        fun buildLockedFillResponse(
            context: Context,
            parsed: ParsedAssistStructure,
            clientState: Bundle,
            inlineRequest: InlineSuggestionsRequest?
        ): FillResponse {
            val ids = parsed.allCredentialIds.toTypedArray()
            val authIntent = Intent(context, AutofillAuthActivity::class.java).apply {
                putExtra(AutofillAuthActivity.EXTRA_CLIENT_STATE, clientState)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                2001,
                authIntent,
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val presentation = buildDropdownPresentation(
                context = context,
                title = "Unlock Keystone",
                subtitle = "Tap to unlock offline vault"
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

        fun buildUnlockedFillResponse(
            context: Context,
            parsed: ParsedAssistStructure,
            entries: List<VaultEntryEntity>,
            clientState: Bundle,
            inlineRequest: InlineSuggestionsRequest?
        ): FillResponse? {
            val builder = FillResponse.Builder().setClientState(clientState)
            var datasetCount = 0

            entries.take(MAX_DATASETS).forEachIndexed { index, entry ->
                val datasetBuilder = Dataset.Builder()
                val title = entry.title.ifBlank { entry.webDomain.ifBlank { "Login" } }
                val subtitle = entry.username.ifBlank { "Saved credential" }
                val dropdownView = buildDropdownPresentation(context, title, subtitle)
                val inlinePres = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && inlineRequest != null) {
                    buildInlinePresentation(
                        context = context,
                        inlineRequest = inlineRequest,
                        index = index,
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

                if (hasValue) {
                    builder.addDataset(datasetBuilder.build())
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

        private fun attachSaveInfo(
            builder: FillResponse.Builder,
            parsed: ParsedAssistStructure,
            clientState: Bundle
        ) {
            val stitchedUserIds = clientState.getParcelableArrayList<AutofillId>(KEY_STITCHED_USERNAME_IDS)
                .orEmpty()
            val stitchedPassIds = clientState.getParcelableArrayList<AutofillId>(KEY_STITCHED_PASSWORD_IDS)
                .orEmpty()

            val allSaveIds = (stitchedUserIds + stitchedPassIds).distinct()
            if (allSaveIds.isEmpty()) return

            var saveType = 0
            if (stitchedPassIds.isNotEmpty()) saveType = saveType or SaveInfo.SAVE_DATA_TYPE_PASSWORD
            if (stitchedUserIds.isNotEmpty()) saveType = saveType or SaveInfo.SAVE_DATA_TYPE_USERNAME
            if (saveType == 0) saveType = SaveInfo.SAVE_DATA_TYPE_GENERIC

            val saveBuilder = SaveInfo.Builder(saveType, allSaveIds.toTypedArray())

            if (stitchedPassIds.isEmpty() && stitchedUserIds.isNotEmpty()) {
                // Multi-screen login step 1: delay save until step 2 password screen finishes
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
            value: AutofillValue,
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
            val specs = inlineRequest.inlinePresentationSpecs
            if (specs.isEmpty() || index >= inlineRequest.maxSuggestionCount) return null
            val spec = specs.getOrElse(index) { specs.last() }

            val attributionIntent = PendingIntent.getActivity(
                context,
                3000 + index,
                Intent(context, com.example.MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )

            val contentBuilder = InlineSuggestionUi.newContentBuilder(attributionIntent)
                .setTitle(title)
                .setStartIcon(Icon.createWithResource(context, R.mipmap.ic_launcher_round))
            if (!subtitle.isNullOrBlank()) {
                contentBuilder.setSubtitle(subtitle)
            }
            return InlinePresentation(contentBuilder.build().slice, spec, false)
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
