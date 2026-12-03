package com.example.core.autofill

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.AuthenticationAction
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPasswordOption
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.PasswordCredentialEntry
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import androidx.credentials.provider.PublicKeyCredentialEntry
import com.example.KeystoneApp
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Android 14+ CredentialProviderService for offline Passkey (WebAuthn ES256) and Password credentials.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class KeystoneCredentialProviderService : CredentialProviderService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>
    ) {
        val app = applicationContext as? KeystoneApp
        if (app == null) {
            callback.onError(GetCredentialUnknownException("Keystone application unavailable"))
            return
        }
        val repository = app.container.vaultRepository

        serviceScope.launch {
            if (cancellationSignal.isCanceled) return@launch
            val metadata = repository.keyStore.getMetadata()
            if (!metadata.isInitialized) {
                callback.onResult(BeginGetCredentialResponse())
                return@launch
            }

            if (!repository.isUnlocked.value) {
                val unlockIntent = Intent(
                    this@KeystoneCredentialProviderService,
                    CredentialProviderAuthActivity::class.java
                ).apply {
                    action = CredentialProviderAuthActivity.ACTION_UNLOCK_AND_GET
                }
                val pendingIntent = PendingIntent.getActivity(
                    this@KeystoneCredentialProviderService,
                    4100,
                    unlockIntent,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                val authAction = AuthenticationAction(
                    title = "Unlock Keystone Vault",
                    pendingIntent = pendingIntent
                )
                callback.onResult(
                    BeginGetCredentialResponse(authenticationActions = listOf(authAction))
                )
                return@launch
            }

            val response = buildUnlockedGetResponse(request, repository)
            callback.onResult(response)
        }
    }

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>
    ) {
        if (request !is BeginCreatePublicKeyCredentialRequest) {
            callback.onResult(BeginCreateCredentialResponse())
            return
        }

        val requestJson = runCatching { JSONObject(request.requestJson) }.getOrNull()
        val rpName = requestJson?.optJSONObject("rp")?.optString("name").orEmpty()
        val rpId = requestJson?.optJSONObject("rp")?.optString("id").orEmpty()
        val userName = requestJson?.optJSONObject("user")?.optString("name").orEmpty()

        val createIntent = Intent(
            this,
            CredentialProviderAuthActivity::class.java
        ).apply {
            action = CredentialProviderAuthActivity.ACTION_CREATE_PASSKEY
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            4200,
            createIntent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val accountName = userName.ifBlank { rpName.ifBlank { rpId.ifBlank { "Keystone Passkey" } } }
        val createEntry = CreateEntry.Builder(
            accountName = accountName,
            pendingIntent = pendingIntent
        )
            .setDescription("Save offline passkey in Keystone")
            .build()

        callback.onResult(BeginCreateCredentialResponse(createEntries = listOf(createEntry)))
    }

    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>
    ) {
        callback.onResult(null)
    }

    private suspend fun buildUnlockedGetResponse(
        request: BeginGetCredentialRequest,
        repository: com.example.core.vault.VaultRepository
    ): BeginGetCredentialResponse {
        val builder = BeginGetCredentialResponse.Builder()
        val callingPackage = request.callingAppInfo?.packageName
        val signingCert = callingPackage?.let {
            AppSignatureHelper.getPrimarySigningCertSha256(this, it)
        }
        val icon = Icon.createWithResource(this, R.drawable.ic_keystone_inline)

        var reqCode = 4300
        var hasPasswordEntries = false
        var passwordOption: BeginGetPasswordOption? = null

        for (option in request.beginGetCredentialOptions) {
            when (option) {
                is BeginGetPublicKeyCredentialOption -> {
                    val rpId = runCatching {
                        JSONObject(option.requestJson).optString("rpId")
                    }.getOrDefault("")
                    if (rpId.isNotBlank()) {
                        val passkeys = repository.findPasskeysForRpId(rpId)
                        for (entry in passkeys) {
                            val intent = Intent(this, CredentialProviderAuthActivity::class.java).apply {
                                action = CredentialProviderAuthActivity.ACTION_SIGN_PASSKEY
                                putExtra(CredentialProviderAuthActivity.EXTRA_ENTRY_ID, entry.id)
                            }
                            val pendingIntent = PendingIntent.getActivity(
                                this,
                                reqCode++,
                                intent,
                                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                            )
                            val pkEntry = PublicKeyCredentialEntry.Builder(
                                context = this,
                                username = entry.username.ifBlank { entry.title },
                                pendingIntent = pendingIntent,
                                beginGetPublicKeyCredentialOption = option
                            )
                                .setDisplayName(entry.title)
                                .setIcon(icon)
                                .build()
                            builder.addCredentialEntry(pkEntry)
                        }
                    }
                }

                is BeginGetPasswordOption -> {
                    passwordOption = option
                    val matches = repository.findMatchingAutofillEntries(
                        packageName = callingPackage,
                        signingCertSha256 = signingCert,
                        webDomain = null
                    ).filter { it.password.isNotBlank() }

                    for (entry in matches) {
                        hasPasswordEntries = true
                        val intent = Intent(this, CredentialProviderAuthActivity::class.java).apply {
                            action = CredentialProviderAuthActivity.ACTION_GET_PASSWORD
                            putExtra(CredentialProviderAuthActivity.EXTRA_ENTRY_ID, entry.id)
                        }
                        val pendingIntent = PendingIntent.getActivity(
                            this,
                            reqCode++,
                            intent,
                            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                        )
                        val pwdEntry = PasswordCredentialEntry.Builder(
                            context = this,
                            username = entry.username.ifBlank { entry.title },
                            pendingIntent = pendingIntent,
                            beginGetPasswordOption = option
                        )
                            .setDisplayName(entry.title)
                            .setIcon(icon)
                            .build()
                        builder.addCredentialEntry(pwdEntry)
                    }
                }
            }
        }

        if (passwordOption != null && !hasPasswordEntries) {
            val pickIntent = Intent(this, CredentialProviderAuthActivity::class.java).apply {
                action = CredentialProviderAuthActivity.ACTION_PICK_PASSWORD
            }
            val pi = PendingIntent.getActivity(
                this,
                reqCode++,
                pickIntent,
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addCredentialEntry(
                PasswordCredentialEntry.Builder(
                    context = this,
                    username = "Choose login from Keystone",
                    pendingIntent = pi,
                    beginGetPasswordOption = passwordOption
                )
                    .setDisplayName("Keystone Vault")
                    .setIcon(icon)
                    .build()
            )
        }

        return builder.build()
    }
}
