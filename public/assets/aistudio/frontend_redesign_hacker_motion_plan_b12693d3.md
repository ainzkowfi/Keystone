# Frontend Redesign Plan — Cyber-Minimalist Hacker UI & Morphing Motion

A standalone Jetpack Compose frontend redesign specification for the offline Kotlin password manager, combining a **dark terminal / hardware-security aesthetic** with **morphing transitions and tactile haptic feedback**, while staying 100% compliant with [erkamyaman/unslop-anything](https://github.com/erkamyaman/unslop-anything).

## 1. Visual Identity: Cyber-Minimalist Terminal (Zero AI Slop)

Instead of generic white cards or purple gradients, use a high-contrast, precision-tool dark theme inspired by hardware security keys and terminal monitors:

* **Color Tokens (`MaterialTheme.colorScheme` dark-first)**:
  * `background`: `#0B0E14` (deep obsidian)
  * `surface`: `#111827` (elevated slate, used only for sheets/dialogs/top bars)
  * `outlineVariant`: `#1E293B` (crisp `1.dp` structural hairlines—no drop shadows or glow effects)
  * `primary`: `#22C55E` (phosphor emerald for primary actions, unlocked state, and TOTP active ring)
  * `secondary`: `#38BDF8` (electric cyan for passkey badges, active filter chips, and focus rings)
  * `tertiary`: `#F59E0B` (amber for <5s TOTP expiry warning and clipboard-clear countdown)
  * `error`: `#EF4444` (crimson for wrong-password shake and destructive actions)
  * `onBackground` / `onSurface`: `#F1F5F9` (high-contrast text) and `#94A3B8` (muted metadata)
* **Typography (`MaterialTheme.typography`)**:
  * **UI & Headers**: `Plus Jakarta Sans` or `Inter` in `sp` units (respects 200% system font scaling).
  * **Credentials, TOTP, Entropy & Fingerprints**: `JetBrains Mono` with `fontFeatureSettings = "tnum"` (tabular numerals) so TOTP digits and counters never jitter.

## 2. `unslop-anything` Guardrails (Non-Negotiable)

* **Zero Purple Gradients & Zero Blobs**: No decorative blurred background blobs, no gradient text, and no neon glow shadows.
* **Zero Card-Soup**: Do not wrap every vault item in a bordered/shadowed `Card`. Render flat `ListItem` rows inside a virtualized `LazyColumn` separated by `1.dp` `#1E293B` `HorizontalDivider`s.
* **Zero Invented Metrics**: No fake "98% Security Score" stat tiles or decorative status dots beside labels.
* **Real Vector Icons Only**: Use `Icons.Rounded.*` with explicit `contentDescription` on every icon button—never emoji icons.
* **Honest Error & Empty States**: Never show `"Oops! Something went wrong"`. Show exact, actionable states (*"Incorrect master password — 0 attempts logged offline"*, *"Vault is empty — tap + to add a login or import an encrypted backup"*).

## 3. Morphing Animations & Tactile UI/UX Feedback

Wrap the root `NavHost` in a single [`SharedTransitionLayout`](https://developer.android.com/develop/ui/compose/animation/shared-elements/customize) so screens morph continuously instead of hard-cutting:

1. **Vault Row → Entry Detail Morph (`sharedBounds` + `sharedElement`)**:
   * Key each vault row's container with `Modifier.sharedBounds(rememberSharedContentState(key = "entry_${item.id}"), animatedVisibilityScope)` and the app/domain monogram + title with `Modifier.sharedElement(...)` + `Modifier.skipToLookaheadSize()` to prevent text reflow during the morph.
   * Use `tween(durationMillis = 280, easing = FastOutSlowInEasing)` for crisp, snappy motion.
2. **FAB → Generator Sheet Morph (`sharedBounds` + `AnimatedContent`)**:
   * Morph the `+` / Generator `FloatingActionButton` into the expanded Password Generator container (`ModalBottomSheet` or inline panel) using `Modifier.sharedBounds` with `ResizeMode.RemeasureToBounds`.
3. **Cipher Scramble-to-Reveal Text Effect**:
   * When the user taps **Reveal Password** (or completes biometric unlock), animate masked bullets (`••••••••••••`) into the plaintext password over **180 ms** using a `LaunchedEffect` that cycles random monospace ASCII glyphs left-to-right before settling on each true character.
   * Keep duration `<= 200 ms` so it feels instantaneous and never delays copying.
4. **Tactile Haptic & Spring Feedback (`LocalHapticFeedback`)**:
   * Use Jetpack Compose's [`HapticFeedbackType`](https://composables.com/jetpack-compose/androidx.compose.ui/ui/classes/HapticFeedbackType/api) constants:
     * `HapticFeedbackType.Confirm` on biometric/master-password unlock and copy-to-clipboard.
     * `HapticFeedbackType.Reject` + a damped horizontal `Animatable` spring shake (`±12.dp` over 250 ms) on wrong master password.
     * `HapticFeedbackType.SegmentTick` as the user drags the password-length `Slider` or switches diceware word count.
     * `HapticFeedbackType.ToggleOn` / `ToggleOff` on character-set and auto-lock switches.
5. **Live TOTP Ring & Clipboard Wipe Bar**:
   * Draw a crisp `2.dp` `Canvas` circular arc around the 6-digit `JetBrains Mono` TOTP code driven by `animateFloatAsState`, shifting color from `#22C55E` to `#F59E0B` in the final 5 seconds.
   * Show a custom `Snackbar` with a shrinking `1.dp` horizontal progress bar counting down the 30-second clipboard auto-clear.
6. **Reduced-Motion Compliance**:
   * Check `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` (or system reduce-motion preference) and fall back to instant `fadeIn`/`fadeOut` without scramble or spring shakes.

## 4. Screen-by-Screen Redesign Specs

1. **Unlock Screen (Terminal Gate)**:
   * Minimalist lock-state header (`VAULT // LOCKED` in `JetBrains Mono` `12.sp`, `#94A3B8`)—no hero banner.
   * Centered masked `OutlinedTextField` with `#38BDF8` focus border, reveal toggle, and `Modifier.imePadding()` so the keyboard never covers the **Unlock** button.
   * 1-tap **Biometric Unlock** icon button (`HapticFeedbackType.Confirm` on success).
2. **Vault Home (`LazyColumn`)**:
   * Pinned Material 3 `SearchBar` + horizontal `FilterChip` row (*All*, *Logins*, *Passkeys*, *TOTP*, *Notes*).
   * Flat `ListItem` rows: 40.dp square-rounded (`8.dp` radius) monogram badge, entry title, muted `JetBrains Mono` username, and trailing passkey/TOTP indicator icon.
3. **Entry Detail**:
   * Morphed header from Vault Home + flat hairline-separated rows for **Username**, **Password** (with cipher-decode reveal), **TOTP** (with live `Canvas` arc), **Linked App / Domain**, and **Notes**.
   * `48.dp` minimum touch targets on all Copy/Reveal buttons; copy triggers `HapticFeedbackType.Confirm` + 30s clipboard countdown bar.
4. **Generator Sheet (`ModalBottomSheet`)**:
   * Live `JetBrains Mono` password preview with entropy bits readout (e.g., `84 bits · Strong` computed from real character-set math—never fake metrics).
   * Length `Slider` (`HapticFeedbackType.SegmentTick`), uppercase/digits/symbols/diceware `Switch` rows, and 1-tap **Use Password** / **Copy**.
5. **Settings & System Integration**:
   * Flat grouped `ListItem` rows: **Default Autofill Status** (live check via `AutofillManager.hasEnabledAutofillServices()`), **Chrome Autofill Setup**, **Auto-Lock Timer**, **Biometric Slot B**, and **Encrypted Local Backup / Restore**.

## 5. Implementation & Verification Checklist

1. Wrap `NavHost` in a single `SharedTransitionLayout` and pass `SharedTransitionScope` + `AnimatedVisibilityScope` cleanly to Vault List, Entry Detail, and Generator screens.
2. Verify `Modifier.imePadding()` and `WindowInsets.ime` on Unlock, Search, and Add/Edit screens so the keyboard never overlaps inputs or primary buttons.
3. Keep `FLAG_SECURE` enabled on the host `ComponentActivity` window across all screens and transitions.
4. Run `npx unslop-anything detect --platform mobile app/src/` after building the UI to verify zero nested cards, zero unvirtualized lists, zero hardcoded `dp` text sizes, and full accessibility labels.
