# Offline Native Kotlin Password Manager — Architecture & Build Plan

A production-ready blueprint for building a **100% offline-only** native Android password manager (`minSdk 26+`, `targetSdk 35+`) in Kotlin and Jetpack Compose that acts as a system-wide replacement for the phone's default password manager.

## 1. Core Design Principles

* **Zero Network Surface**: Omit `android.permission.INTERNET` and `ACCESS_NETWORK_STATE` from `AndroidManifest.xml`. The OS enforces an air-gapped vault with no telemetry, cloud sync, or remote exfiltration path.
* **System-Level Autofill Replacement**: Register `AutofillService` (Android 8+) and `CredentialProviderService` (Android 14+) so the app replaces Google Password Manager across native apps, Chrome, and keyboard inline suggestion bars.
* **Dual-Slot Key Hierarchy**: Wrap a single 256-bit Data Encryption Key (DEK) independently under both the user's Master Password (Argon2id) and optional Biometrics (Android Keystore) so changing the master password never re-encrypts the database.
* **Strict Memory & Screen Hygiene**: Keep secrets out of immutable Kotlin `String` objects, sanitize SQLCipher memory, block screenshots with `FLAG_SECURE`, and auto-clear the clipboard.

## 2. Cryptography & Local Storage Stack

Because `androidx.security:security-crypto` (`EncryptedSharedPreferences`) was deprecated in `1.1.0`, use [Preferences DataStore paired with Google Tink](https://medium.com/@math.perroud/from-encryptedsharedpreferences-to-datastore-tink-and-keystore-in-a-kmp-credential-store-e4aef3b6149d) for wrapped key blobs and [SQLCipher for Android](https://www.zetetic.net/sqlcipher/documentation/) inside Room for the credential vault.

* **Slot A (Master Password)**: Derive an ephemeral Key Encryption Key (KEK) from the master password using [Argon2Kt](https://github.com/lambdapioneer/argon2kt) (direct-allocated `ByteBuffer`s outside the JVM heap for reliable wiping), tuned to [OWASP's Argon2id baseline](https://mojoauth.com/security-guides/argon2-in-kotlin) (minimum 19 MiB memory, 2 iterations, 1 lane; benchmarked to 300–600 ms on target hardware). AEAD-wrap the 256-bit DEK with Tink AES-256-GCM.
* **Slot B (Biometric Quick-Unlock, Optional)**: Create an Android Keystore AES-256-GCM key (`BIOMETRIC_STRONG`, `setUserAuthenticationRequired(true)`, `setInvalidatedByBiometricEnrollment(true)`) unlocked via [`BiometricPrompt`](https://developer.android.com/jetpack/androidx/releases/biometric) `CryptoObject` to wrap a second copy of the same DEK.
* **Encrypted Vault Database**: Pass the unwrapped DEK to Room via [`SQLCipherDriver` or `SupportOpenHelperFactory`](https://context7.com/sqlcipher/sqlcipher-android) as a `ByteArray`, enable [`PRAGMA cipher_memory_security = ON;`](https://www.zetetic.net/sqlcipher/sqlcipher-api/) so SQLCipher wipes internal allocations on free, and zeroize the DEK `ByteArray` immediately on lock.

## 3. Credential Input Awareness & System Replacement

Implement two complementary Android services so the app works everywhere on the device:

1. **System Autofill (`AutofillService`)**:
   * Declare `BIND_AUTOFILL_SERVICE` in `AndroidManifest.xml` and prompt users to set the app as preferred via `Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE` ([Build autofill services](https://developer.android.com/identity/autofill/autofill-services)).
   * **Credential Input Classifier**: In `onFillRequest()`, traverse `AssistStructure.ViewNode` trees using a deterministic priority pipeline:
     1. Explicit `autofillHints` (`username`, `emailAddress`, `password`, `newPassword`).
     2. Android `inputType` flags (`TYPE_TEXT_VARIATION_PASSWORD`, `TYPE_TEXT_VARIATION_WEB_PASSWORD`, `TYPE_TEXT_VARIATION_EMAIL_ADDRESS`).
     3. Web/HTML metadata (`htmlInfo` `type` and `autocomplete` attributes).
     4. Fallback heuristics on view IDs and placeholder hints, while explicitly filtering out search bars and chat inputs.
   * **Multi-Screen Login Stitching**: For two-step logins (username on screen 1, password on screen 2), store partial `AutofillId`s in [`FillResponse.Builder.setClientState(Bundle)`](https://developer.android.com/reference/android/service/autofill/FillResponse.Builder) with `SaveInfo.FLAG_DELAY_SAVE` / [`SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE`](https://android.googlesource.com/platform/frameworks/base/+/master/core/java/android/service/autofill/AutofillService.java) so `onSaveRequest()` captures both fields together.
   * **Inline Keyboard Chips (Android 11+)**: Set `android:supportsInlineSuggestions="true"` in the autofill XML config and handle [`FillRequest.getInlineSuggestionsRequest()`](https://developer.android.com/identity/autofill/ime-autofill) so Gboard and other IMEs display credential chips in the suggestion strip.
   * **Chrome Integration**: [Chrome 135+ natively supports third-party autofill services](https://developers.googleblog.com/chrome-3p-autofill-services/) when users enable *Autofill using another service* in Chrome Settings (link to this during onboarding).
   * **Offline Domain & App Verification**: Without network access to fetch `assetlinks.json`, verify native apps by exact `packageName` + signing certificate SHA-256 hash (recorded on save) and browsers by `webDomain` plus user-confirmed app-to-website aliases.

2. **Passkeys (`CredentialProviderService`)**:
   * Extend [`CredentialProviderService`](https://developer.android.com/identity/sign-in/credential-provider) from [Jetpack Credential Manager](https://developer.android.com/identity/credential-manager) (`androidx.credentials`) on Android 14+.
   * Passkey signing works **100% offline** inside the vault: the relying-party browser or app handles the network WebAuthn ceremony and delegates only local key creation and assertion signing to your service.

## 4. Architecture Path Comparison

| Architecture Dimension | Pure Android Native (Recommended v1.0) | Kotlin Multiplatform (Android + iOS) |
| :--- | :--- | :--- |
| UI Framework | 100% Jetpack Compose + Material 3 | Compose Multiplatform or native Compose + SwiftUI |
| Crypto & KDF Stack | Argon2Kt + Google Tink Android + Android Keystore | Shared domain interfaces + platform Tink / Apple CryptoKit |
| Local Vault Storage | Room + `sqlcipher-android` + Preferences DataStore | [Room KMP + platform SQLCipher drivers](https://desquared.notion.site/Encrypted-Room-Database-in-Kotlin-Multiplatform-KMP-for-Android-iOS-25b9aac7b816801b9067c627602335c6) |
| OS Credential APIs | Direct `AutofillService` & `CredentialProviderService` | Platform-only (Android Autofill vs. iOS ASCredentialProvider) |
| v1.0 Delivery Overhead | Baseline (12 weeks) | +4 to 6 weeks |

## 5. Gradle Module Structure & Hardening

* `:app` — Navigation, onboarding (default autofill + Chrome setting deep-links), `FLAG_SECURE` activity configuration.
* `:core:crypto` — Argon2id KDF (`argon2kt`), dual-slot Tink AEAD DEK wrapping, Android Keystore manager, `CharArray`/`ByteBuffer` zeroization helpers.
* `:core:vault` — Room entities/DAOs, SQLCipher (`cipher_memory_security = ON`), encrypted local export/import.
* `:core:biometric` — `BiometricPrompt` launcher, `BIOMETRIC_STRONG` checks, timed auto-lock session manager.
* `:core:autofill` — `AutofillService`, `AssistStructure` classifier, multi-screen `clientState` stitching, inline IME chips, `CredentialProviderService`.
* `:feature:vault-ui` & `:feature:generator` — Compose screens for vault list, item CRUD, RFC 6238 TOTP authenticator, and diceware/entropy password generator.

### Hardening & Local Recovery Rules

* **Memory**: Pass passwords as `CharArray` or direct `ByteBuffer` and wipe immediately after use; avoid immutable `String`.
* **Screen**: Apply `WindowManager.LayoutParams.FLAG_SECURE` on all vault, generator, and unlock screens.
* **Clipboard**: Tag copied secrets with `ClipDescription.EXTRA_IS_SENSITIVE` (Android 13+) and auto-clear after 30 seconds.
* **Backup**: Set `android:allowBackup="false"` and exclude `.db` from Auto Backup. Implement user-initiated AEAD-encrypted JSON or KDBX-compatible local file export/import via Storage Access Framework (`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`), paired with a weekly local WorkManager backup reminder.

## 6. End-to-End App Flow

1. **First-Launch Onboarding**:
   * **Offline Guarantee**: Intro screen explaining zero network permissions and on-device storage.
   * **Create Master Password**: Master password setup with live entropy meter and explicit no-cloud-reset notice.
   * **Optional Biometric Setup**: Prompt to enroll Slot B (`BiometricPrompt`) for fast daily unlock.
   * **System Replacement Wizard**: Direct buttons to set the app as Android's default Autofill Service (`ACTION_REQUEST_SET_AUTOFILL_SERVICE`) and deep-link to Chrome's *Autofill using another service* setting + Android 14+ Passkey provider settings.
2. **Unlock & Auto-Lock Lifecycle**:
   * Cold start triggers `BiometricPrompt` immediately (if Slot B is enabled) with a 1-tap fallback to Master Password (Slot A).
   * Biometric enrollment changes invalidate Slot B automatically, requiring Master Password once before re-binding.
   * Auto-lock wipes the DEK from memory on screen-off, configurable inactivity timeout (immediate, 1 min, 5 min), or manual **Lock Vault**.
3. **In-App Vault & Generator Flow**:
   * **Vault Home**: Instant local search + category filter chips (*All*, *Logins*, *Passkeys*, *TOTP*, *Notes*).
   * **Entry Detail**: Tap-to-copy username/password (30s clipboard auto-clear), reveal/mask toggle, live 30s TOTP countdown, and linked app/domain badges.
   * **Add / Edit + Generator**: Inline password/passphrase generator sheet and optional `otpauth://` QR scanner or manual TOTP secret entry.
4. **Background Autofill & Save Flow**:
   * **Locked Fill**: Keyboard strip / dropdown shows *"Unlock to autofill"* -> lightweight biometric overlay unlocks -> fills fields -> wipes buffer.
   * **Unlocked Fill**: Matching account chips appear directly in the keyboard suggestion bar for 1-tap fill.
   * **Save New Login**: Submitting an unrecognized form (including two-screen username-then-password flows) triggers Android's *"Save password?"* sheet and writes the entry + app signing hash/domain to SQLCipher.
5. **Local Backup & Restore Flow**:
   * Export AEAD-encrypted backup files to local storage, SD card, or USB via `ACTION_CREATE_DOCUMENT`, and restore/merge via `ACTION_OPEN_DOCUMENT`.

## 7. Frontend Architecture & UI Spec (`unslop-anything` + Material 3)

Follow [erkamyaman/unslop-anything](https://github.com/erkamyaman/unslop-anything) so the Compose UI looks and behaves like a crisp, native Android utility with zero AI-slop chrome:

* **No "Website in a Phone"**: No hero banners, hamburger menus, or decorative welcome headers. Open straight to the **Vault** (once unlocked) with a native Material 3 `SearchBar` and `FloatingActionButton`.
* **No Card-Soup or Fake Metrics**: Avoid nested cards, colored status dots next to labels, purple gradients, glow shadows, and invented "Security Score" stat tiles. Use flat `ListItem` rows inside a virtualized `LazyColumn` separated by subtle dividers.
* **Real Icons & Honest Copy**: Use standard Material vector icons (`Icons.Rounded.*`) with `contentDescription`—never emoji icons. Replace generic `"Oops! Something went wrong"` errors with actionable messages (*"Incorrect master password"*, *"No saved logins yet — add one or import a backup"*).
* **Native Navigation & Sheets**: Use `TopAppBar`, `NavigationBar` (**Vault**, **Generator**, **Settings**), `ModalBottomSheet` for the Password Generator and quick actions, and predictive back gesture support (`BackHandler`).
* **Core Screens**:
  * **Unlock Screen**: Centered masked `OutlinedTextField` with reveal toggle, `Modifier.imePadding()` so the keyboard never covers the **Unlock** button, and 1-tap **Use Biometrics** when Slot B is active.
  * **Vault List**: Virtualized `LazyColumn` with pinned `SearchBar`, `FilterChip` row, and `ListItem` rows (monogram + title + username).
  * **Entry Detail**: Flat grouped sections with 48dp+ copy/reveal targets and a 30s clipboard-clear countdown snackbar.
  * **Generator Sheet**: Monospace live preview, length `Slider`, character-set `Switch` rows, and 1-tap **Use Password** / **Copy**.
  * **Settings**: Direct rows for Default Autofill Status, Chrome Autofill Guide, Auto-Lock Timer, Biometric Unlock, and Encrypted Local Backup / Restore.
* **Accessibility & Insets**: Respect system font scaling (`sp` typography tokens, no clipped 200% text), apply `WindowInsets.ime` / `imePadding()` on every form screen, and enforce `FLAG_SECURE` on the Compose `ComponentActivity` window.

## 8. 12-Week Phased Roadmap

| Phase | Window | Core Deliverables | Exit Criteria |
| :--- | :--- | :--- | :--- |
| 1. Crypto & Vault Core | Weeks 1–3 | Argon2id KDF, dual-slot Tink DEK wrapping, Keystore, Room + SQLCipher | Unit tests verify wrong passphrase fails DB open; DEK & KEK buffers wiped |
| 2. Compose UI & TOTP | Weeks 4–6 | Unlock screen, vault search, entry CRUD, RFC 6238 TOTP, password generator | Full offline CRUD works with `FLAG_SECURE` and 30s clipboard clear |
| 3. OS Autofill & Passkeys | Weeks 7–9 | `AutofillService`, `AssistStructure` parser, multi-screen stitching, inline chips, `CredentialProviderService` | System autofill fills Chrome/apps; two-step logins save; passkeys sign offline |
| 4. Audit & Local Backup | Weeks 10–12 | Encrypted local export/import, Argon2id device benchmark, R8 & manifest audit | Zero `INTERNET` permission in merged manifest; zero plaintext leaks in heap/logcat |

## 9. Pre-Release Security Verification Checklist

1. **Audit merged manifest**: Inspect the release APK's merged `AndroidManifest.xml` to confirm no dependency injects `INTERNET` or `ACCESS_NETWORK_STATE`.
2. **Benchmark Argon2id**: Measure unlock latency on a mid-range device and tune `mCost`/`tCost` to 300–600 ms.
3. **Verify SQLCipher opacity**: Pull the `.db` file via `adb` and confirm `sqlite3` rejects it as non-plaintext without the DEK.
4. **Test BiometricPrompt invalidation**: Enroll a new fingerprint in Android Settings and confirm Slot B invalidates and falls back cleanly to Slot A master-password unlock.
5. **Validate offline Autofill matching**: Confirm `AutofillService` checks native signing certificate SHA-256 hashes and exact `webDomain` origins, and ignores search/chat inputs.
6. **Run `unslop-anything` detector**: Run `npx unslop-anything detect --platform mobile app/src/` to catch any unvirtualized lists, missing accessibility labels, nested cards, or IME inset issues before release.