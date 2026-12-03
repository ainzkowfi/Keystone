package com.example.core.autofill

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.view.autofill.AutofillManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.GetCredentialResponse
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PasswordCredential
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPasswordOption
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.PasswordCredentialEntry
import androidx.credentials.provider.PendingIntentHandler
import androidx.credentials.provider.PublicKeyCredentialEntry
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.example.KeystoneApp
import com.example.R
import com.example.core.biometric.BiometricPromptHelper
import com.example.core.crypto.MemoryWipe
import com.example.core.crypto.ScreenSecurityHelper
import com.example.ui.theme.KeystoneTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Lightweight unlock overlay invoked by KeystoneAutofillService when the user taps
 * "Unlock Keystone" in the IME strip or autofill dropdown.
 */
class AutofillAuthActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenSecurityHelper.applyFlagSecure(
            this,
            ScreenSecurityHelper.shouldEnableFlagSecure(null)
        )

        val app = application as KeystoneApp
        val repository = app.container.vaultRepository
        lifecycleScope.launch {
            val meta = repository.keyStore.metadataFlow.first()
            ScreenSecurityHelper.applyFlagSecure(
                this@AutofillAuthActivity,
                ScreenSecurityHelper.shouldEnableFlagSecure(meta.screenSecurityOverride)
            )
        }

        setContent {
            KeystoneTheme {
                var errorMsg by remember { mutableStateOf<String?>(null) }
                var biometricAvailable by remember { mutableStateOf(false) }

                LaunchedEffect(Unit) {
                    val meta = repository.keyStore.getMetadata()
                    biometricAvailable = meta.biometricEnabled &&
                        BiometricPromptHelper.checkAvailability(this@AutofillAuthActivity) ==
                        BiometricPromptHelper.Availability.AVAILABLE
                    if (biometricAvailable) {
                        triggerBiometricUnlock(
                            onError = { errorMsg = it },
                            onUnlocked = { finishWithAutofillResult() }
                        )
                    }
                }

                QuickUnlockSurface(
                    title = "Unlock to Autofill",
                    errorMessage = errorMsg,
                    showBiometricButton = biometricAvailable,
                    onBiometricClick = {
                        triggerBiometricUnlock(
                            onError = { errorMsg = it },
                            onUnlocked = { finishWithAutofillResult() }
                        )
                    },
                    onUnlockWithPassword = { chars ->
                        lifecycleScope.launch {
                            val res = repository.unlockWithMasterPassword(chars)
                            MemoryWipe.wipe(chars)
                            if (res.isSuccess) {
                                finishWithAutofillResult()
                            } else {
                                errorMsg = getString(R.string.unlock_error_invalid_password)
                            }
                        }
                    },
                    onCancel = {
                        setResult(Activity.RESULT_CANCELED)
                        finish()
                    }
                )
            }
        }
    }

    private fun triggerBiometricUnlock(
        onError: (String) -> Unit,
        onUnlocked: () -> Unit
    ) {
        val repository = (application as KeystoneApp).container.vaultRepository
        lifecycleScope.launch {
            try {
                val cipher = repository.keyStore.prepareBiometricDecryptCipher()
                BiometricPromptHelper.authenticateWithCipher(
                    activity = this@AutofillAuthActivity,
                    cipher = cipher,
                    title = "Unlock Keystone",
                    subtitle = "Verify identity to autofill credentials",
                    negativeButtonText = "Use Master Password",
                    onSuccess = { authedCipher ->
                        lifecycleScope.launch {
                            val res = repository.unlockWithBiometricCipher(authedCipher)
                            if (res.isSuccess) onUnlocked()
                            else onError(getString(R.string.unlock_error_biometric_invalidated))
                        }
                    },
                    onError = onError
                )
            } catch (e: Exception) {
                repository.disableBiometrics()
                onError(getString(R.string.unlock_error_biometric_invalidated))
            }
        }
    }

    private fun finishWithAutofillResult() {
        val repository = (application as KeystoneApp).container.vaultRepository
        val structure: android.app.assist.AssistStructure? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(
                    AutofillManager.EXTRA_ASSIST_STRUCTURE,
                    android.app.assist.AssistStructure::class.java
                )
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(AutofillManager.EXTRA_ASSIST_STRUCTURE)
            }

        if (structure == null) {
            setResult(Activity.RESULT_OK)
            finish()
            return
        }

        val parsed = AssistStructureClassifier.parse(structure)
        val clientState = intent.getBundleExtra(EXTRA_CLIENT_STATE) ?: Bundle()

        lifecycleScope.launch {
            val signingSha256 = AppSignatureHelper.getPrimarySigningCertSha256(
                this@AutofillAuthActivity,
                parsed.packageName
            )
            val matches = repository.findMatchingAutofillEntries(
                packageName = parsed.packageName,
                signingCertSha256 = signingSha256,
                webDomain = parsed.webDomain
            )
            val fillResponse = KeystoneAutofillService.buildUnlockedFillResponse(
                context = this@AutofillAuthActivity,
                parsed = parsed,
                entries = matches,
                clientState = clientState,
                inlineRequest = null
            )
            val reply = Intent().apply {
                putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, fillResponse)
            }
            setResult(Activity.RESULT_OK, reply)
            finish()
        }
    }

    companion object {
        const val EXTRA_CLIENT_STATE = "extra_client_state"
    }
}

/**
 * Android 14+ Credential Manager authentication, passkey creation, and passkey assertion Activity.
 */
class CredentialProviderAuthActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            finish()
            return
        }
        ScreenSecurityHelper.applyFlagSecure(
            this,
            ScreenSecurityHelper.shouldEnableFlagSecure(null)
        )

        val app = application as KeystoneApp
        val repository = app.container.vaultRepository
        lifecycleScope.launch {
            val meta = repository.keyStore.metadataFlow.first()
            ScreenSecurityHelper.applyFlagSecure(
                this@CredentialProviderAuthActivity,
                ScreenSecurityHelper.shouldEnableFlagSecure(meta.screenSecurityOverride)
            )
        }

        if (repository.isUnlocked.value && intent.action != ACTION_UNLOCK_AND_GET) {
            lifecycleScope.launch { completeCredentialOperation() }
            return
        }

        setContent {
            KeystoneTheme {
                var errorMsg by remember { mutableStateOf<String?>(null) }
                var biometricAvailable by remember { mutableStateOf(false) }

                LaunchedEffect(Unit) {
                    val meta = repository.keyStore.getMetadata()
                    biometricAvailable = meta.biometricEnabled &&
                        BiometricPromptHelper.checkAvailability(this@CredentialProviderAuthActivity) ==
                        BiometricPromptHelper.Availability.AVAILABLE
                    if (biometricAvailable) {
                        triggerBiometricUnlock(
                            onError = { errorMsg = it },
                            onUnlocked = { lifecycleScope.launch { completeCredentialOperation() } }
                        )
                    }
                }

                QuickUnlockSurface(
                    title = "Confirm Keystone Identity",
                    errorMessage = errorMsg,
                    showBiometricButton = biometricAvailable,
                    onBiometricClick = {
                        triggerBiometricUnlock(
                            onError = { errorMsg = it },
                            onUnlocked = { lifecycleScope.launch { completeCredentialOperation() } }
                        )
                    },
                    onUnlockWithPassword = { chars ->
                        lifecycleScope.launch {
                            val res = repository.unlockWithMasterPassword(chars)
                            MemoryWipe.wipe(chars)
                            if (res.isSuccess) {
                                completeCredentialOperation()
                            } else {
                                errorMsg = getString(R.string.unlock_error_invalid_password)
                            }
                        }
                    },
                    onCancel = {
                        setResult(Activity.RESULT_CANCELED)
                        finish()
                    }
                )
            }
        }
    }

    private fun triggerBiometricUnlock(
        onError: (String) -> Unit,
        onUnlocked: () -> Unit
    ) {
        val repository = (application as KeystoneApp).container.vaultRepository
        lifecycleScope.launch {
            try {
                val cipher = repository.keyStore.prepareBiometricDecryptCipher()
                BiometricPromptHelper.authenticateWithCipher(
                    activity = this@CredentialProviderAuthActivity,
                    cipher = cipher,
                    title = "Keystone Passkey Verification",
                    subtitle = "Authenticate to access credentials",
                    negativeButtonText = "Use Master Password",
                    onSuccess = { authedCipher ->
                        lifecycleScope.launch {
                            val res = repository.unlockWithBiometricCipher(authedCipher)
                            if (res.isSuccess) onUnlocked()
                            else onError(getString(R.string.unlock_error_biometric_invalidated))
                        }
                    },
                    onError = onError
                )
            } catch (_: Exception) {
                repository.disableBiometrics()
                onError(getString(R.string.unlock_error_biometric_invalidated))
            }
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private suspend fun completeCredentialOperation() {
        val repository = (application as KeystoneApp).container.vaultRepository
        val resultIntent = Intent()

        when (intent.action) {
            ACTION_UNLOCK_AND_GET -> {
                val beginReq = PendingIntentHandler.retrieveBeginGetCredentialRequest(intent)
                if (beginReq == null) {
                    setResult(Activity.RESULT_CANCELED)
                    finish()
                    return
                }
                val responseBuilder = BeginGetCredentialResponse.Builder()
                val callingPkg = beginReq.callingAppInfo?.packageName
                val signingCert = callingPkg?.let {
                    AppSignatureHelper.getPrimarySigningCertSha256(this, it)
                }
                val icon = android.graphics.drawable.Icon.createWithResource(
                    this,
                    R.mipmap.ic_launcher_round
                )
                var reqCode = 4400
                for (option in beginReq.beginGetCredentialOptions) {
                    when (option) {
                        is BeginGetPublicKeyCredentialOption -> {
                            val rpId = runCatching {
                                JSONObject(option.requestJson).optString("rpId")
                            }.getOrDefault("")
                            if (rpId.isNotBlank()) {
                                repository.findPasskeysForRpId(rpId).forEach { entry ->
                                    val pi = android.app.PendingIntent.getActivity(
                                        this,
                                        reqCode++,
                                        Intent(this, CredentialProviderAuthActivity::class.java).apply {
                                            action = ACTION_SIGN_PASSKEY
                                            putExtra(EXTRA_ENTRY_ID, entry.id)
                                        },
                                        android.app.PendingIntent.FLAG_MUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                                    )
                                    responseBuilder.addCredentialEntry(
                                        PublicKeyCredentialEntry.Builder(
                                            this,
                                            entry.username.ifBlank { entry.title },
                                            pi,
                                            option
                                        ).setDisplayName(entry.title).setIcon(icon).build()
                                    )
                                }
                            }
                        }

                        is BeginGetPasswordOption -> {
                            repository.findMatchingAutofillEntries(callingPkg, signingCert, null)
                                .filter { it.password.isNotBlank() }
                                .forEach { entry ->
                                    val pi = android.app.PendingIntent.getActivity(
                                        this,
                                        reqCode++,
                                        Intent(this, CredentialProviderAuthActivity::class.java).apply {
                                            action = ACTION_GET_PASSWORD
                                            putExtra(EXTRA_ENTRY_ID, entry.id)
                                        },
                                        android.app.PendingIntent.FLAG_MUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                                    )
                                    responseBuilder.addCredentialEntry(
                                        PasswordCredentialEntry.Builder(
                                            this,
                                            entry.username.ifBlank { entry.title },
                                            pi,
                                            option
                                        ).setDisplayName(entry.title).setIcon(icon).build()
                                    )
                                }
                        }
                    }
                }
                PendingIntentHandler.setBeginGetCredentialResponse(
                    resultIntent,
                    responseBuilder.build()
                )
            }

            ACTION_CREATE_PASSKEY -> {
                val createReq = PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent)
                val pkReq = createReq?.callingRequest as? CreatePublicKeyCredentialRequest
                if (pkReq == null) {
                    PendingIntentHandler.setCreateCredentialException(
                        resultIntent,
                        CreateCredentialUnknownException("Missing passkey creation request")
                    )
                    setResult(Activity.RESULT_OK, resultIntent)
                    finish()
                    return
                }
                val reqJson = JSONObject(pkReq.requestJson)
                val rpObj = reqJson.optJSONObject("rp")
                val userObj = reqJson.optJSONObject("user")
                val rpId = rpObj?.optString("id").orEmpty()
                val rpName = rpObj?.optString("name").orEmpty()
                val userId = userObj?.optString("id").orEmpty()
                val username = userObj?.optString("name").orEmpty()
                val challenge = reqJson.optString("challenge")
                val origin = resolveCallingOrigin(createReq.callingAppInfo, rpId)
                val pkg = createReq.callingAppInfo.packageName
                val cert = AppSignatureHelper.getPrimarySigningCertSha256(this, pkg)

                val (_, material) = repository.createAndStorePasskey(
                    rpId = rpId,
                    rpName = rpName,
                    userIdB64Url = userId,
                    username = username,
                    challengeB64Url = challenge,
                    clientDataHash = pkReq.clientDataHash,
                    origin = origin,
                    packageName = pkg,
                    signingCertSha256 = cert
                )
                PendingIntentHandler.setCreateCredentialResponse(
                    resultIntent,
                    CreatePublicKeyCredentialResponse(material.registrationResponseJson)
                )
            }

            ACTION_SIGN_PASSKEY -> {
                val entryId = intent.getStringExtra(EXTRA_ENTRY_ID).orEmpty()
                val getReq = PendingIntentHandler.retrieveProviderGetCredentialRequest(intent)
                val pkOpt = getReq?.credentialOptions
                    ?.filterIsInstance<GetPublicKeyCredentialOption>()
                    ?.firstOrNull()
                if (pkOpt == null || entryId.isBlank()) {
                    PendingIntentHandler.setGetCredentialException(
                        resultIntent,
                        GetCredentialUnknownException("Missing passkey assertion request")
                    )
                    setResult(Activity.RESULT_OK, resultIntent)
                    finish()
                    return
                }
                val reqJson = JSONObject(pkOpt.requestJson)
                val challenge = reqJson.optString("challenge")
                val rpId = reqJson.optString("rpId")
                val origin = resolveCallingOrigin(getReq.callingAppInfo, rpId)
                val signed = repository.signPasskeyAssertion(
                    entryId = entryId,
                    challengeB64Url = challenge,
                    clientDataHash = pkOpt.clientDataHash,
                    origin = origin
                )
                PendingIntentHandler.setGetCredentialResponse(
                    resultIntent,
                    GetCredentialResponse(PublicKeyCredential(signed.assertionResponseJson))
                )
            }

            ACTION_GET_PASSWORD -> {
                val entryId = intent.getStringExtra(EXTRA_ENTRY_ID).orEmpty()
                val entry = repository.getEntryById(entryId)
                if (entry == null) {
                    PendingIntentHandler.setGetCredentialException(
                        resultIntent,
                        GetCredentialUnknownException("Credential no longer in vault")
                    )
                } else {
                    repository.markEntryUsed(entry.id)
                    PendingIntentHandler.setGetCredentialResponse(
                        resultIntent,
                        GetCredentialResponse(PasswordCredential(entry.username, entry.password))
                    )
                }
            }
        }

        setResult(Activity.RESULT_OK, resultIntent)
        finish()
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun resolveCallingOrigin(callingAppInfo: CallingAppInfo, rpId: String): String {
        val certBytes = callingAppInfo.signingInfo.apkContentsSigners.firstOrNull()?.toByteArray()
        return if (certBytes != null) {
            val hash = MessageDigest.getInstance("SHA-256").digest(certBytes)
            val b64 = android.util.Base64.encodeToString(
                hash,
                android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
            )
            "android:apk-key-hash:$b64"
        } else {
            "https://$rpId"
        }
    }

    companion object {
        const val ACTION_UNLOCK_AND_GET = "com.example.action.UNLOCK_AND_GET"
        const val ACTION_CREATE_PASSKEY = "com.example.action.CREATE_PASSKEY"
        const val ACTION_SIGN_PASSKEY = "com.example.action.SIGN_PASSKEY"
        const val ACTION_GET_PASSWORD = "com.example.action.GET_PASSWORD"
        const val EXTRA_ENTRY_ID = "extra_entry_id"
    }
}

@Composable
private fun QuickUnlockSurface(
    title: String,
    errorMessage: String?,
    showBiometricButton: Boolean,
    onBiometricClick: () -> Unit,
    onUnlockWithPassword: (CharArray) -> Unit,
    onCancel: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall
                )
                Spacer(modifier = Modifier.height(20.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Master password") },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (password.isNotEmpty()) {
                                val chars = password.toCharArray()
                                password = ""
                                onUnlockWithPassword(chars)
                            }
                        }
                    ),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (visible) "Hide master password" else "Show master password"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("overlay_master_password_input")
                )

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        val chars = password.toCharArray()
                        password = ""
                        onUnlockWithPassword(chars)
                    },
                    enabled = password.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("overlay_unlock_button")
                ) {
                    Text("Unlock Vault")
                }

                if (showBiometricButton) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onBiometricClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.height(0.dp).padding(start = 8.dp))
                        Text("Use Biometrics")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}
