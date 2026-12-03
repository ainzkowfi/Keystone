package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.core.crypto.ScreenSecurityHelper
import com.example.core.vault.VaultUnlockState
import com.example.feature.generator.GeneratorScreen
import com.example.feature.onboarding.OnboardingScreen
import com.example.feature.settings.SettingsScreen
import com.example.feature.unlock.UnlockScreen
import com.example.feature.vault.AddEditEntryScreen
import com.example.feature.vault.EntryDetailScreen
import com.example.feature.vault.VaultListScreen
import com.example.feature.vault.VaultViewModel
import com.example.feature.vault.rememberReduceMotion
import com.example.ui.theme.KeystoneTheme
import com.example.ui.theme.MonospaceTerminalLabelStyle
import kotlinx.serialization.Serializable

@Serializable
data object RouteVaultList

@Serializable
data class RouteEntryDetail(val entryId: String)

@Serializable
data class RouteAddEditEntry(val entryId: String? = null)

@Serializable
data object RouteGenerator

@Serializable
data object RouteSettings

class MainActivity : FragmentActivity() {

    private val viewModel: VaultViewModel by viewModels {
        VaultViewModel.Factory((application as KeystoneApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenSecurityHelper.applyFlagSecure(
            this,
            ScreenSecurityHelper.shouldEnableFlagSecure(null)
        )
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        setContent {
            val slotMetadata by viewModel.slotMetadata.collectAsStateWithLifecycle()
            LaunchedEffect(slotMetadata?.screenSecurityOverride) {
                ScreenSecurityHelper.applyFlagSecure(
                    this@MainActivity,
                    ScreenSecurityHelper.shouldEnableFlagSecure(slotMetadata?.screenSecurityOverride)
                )
            }
            KeystoneTheme {
                KeystoneRootApp(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as KeystoneApp).container.autoLockManager.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        (application as KeystoneApp).container.autoLockManager.onAppBackgrounded()
    }
}

@Composable
fun KeystoneRootApp(viewModel: VaultViewModel) {
    val unlockState by viewModel.unlockState.collectAsStateWithLifecycle()
    val slotMetadata by viewModel.slotMetadata.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()

    when (unlockState) {
        VaultUnlockState.Loading -> {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        }

        VaultUnlockState.NeedsOnboarding -> {
            OnboardingScreen(
                viewModel = viewModel,
                isBusy = isBusy,
                errorMessage = authError,
                onFinished = { /* Reactive unlockState advances to Unlocked automatically */ }
            )
        }

        VaultUnlockState.Locked -> {
            UnlockScreen(
                viewModel = viewModel,
                metadata = slotMetadata,
                isBusy = isBusy,
                errorMessage = authError
            )
        }

        VaultUnlockState.Unlocked -> {
            UnlockedVaultShell(viewModel = viewModel)
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun UnlockedVaultShell(viewModel: VaultViewModel) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val reduceMotion = rememberReduceMotion()

    val entries by viewModel.filteredEntries.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.categoryFilter.collectAsStateWithLifecycle()
    val slotMetadata by viewModel.slotMetadata.collectAsStateWithLifecycle()
    val aliases by viewModel.aliases.collectAsStateWithLifecycle()
    val epochSeconds by viewModel.epochSeconds.collectAsStateWithLifecycle()
    val generatorOptions by viewModel.generatorOptions.collectAsStateWithLifecycle()
    val generatedPassword by viewModel.generatedPassword.collectAsStateWithLifecycle()
    val clipboardCountdown by viewModel.clipboardCountdown.collectAsStateWithLifecycle()
    val autoLockRemainingSeconds by viewModel.autoLockRemainingSeconds.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val benchmarkResult by viewModel.benchmarkResult.collectAsStateWithLifecycle()
    val requireBiometricForActions = slotMetadata?.requireBiometricForActions ?: true

    var triggerImportOnSettings by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val showChromeNavigation = currentDestination?.hasRoute<RouteVaultList>() == true ||
        currentDestination?.hasRoute<RouteGenerator>() == true ||
        currentDestination?.hasRoute<RouteSettings>() == true

    fun navigateTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        viewModel.resetAutoLockTimer()
                    }
                }
            }
    ) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val clip = clipboardCountdown
                    if (clip != null) {
                        val progress by animateFloatAsState(
                            targetValue = (clip.remainingSeconds / 30f).coerceIn(0f, 1f),
                            animationSpec = tween(durationMillis = if (reduceMotion) 0 else 250),
                            label = "clipboard_countdown_progress"
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(progress)
                                        .height(1.dp)
                                        .background(MaterialTheme.colorScheme.tertiary)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${clip.label} copied · clearing in ${clip.remainingSeconds}s",
                                        style = MonospaceTerminalLabelStyle,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                    TextButton(onClick = { viewModel.clearClipboardNow() }) {
                                        Text("Clear now")
                                    }
                                }
                            }
                        }
                    }

                    if (!useRail && showChromeNavigation) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                        ) {
                            NavigationBarItem(
                                selected = currentDestination?.hasRoute<RouteVaultList>() == true,
                                onClick = { navigateTopLevel(RouteVaultList) },
                                icon = {
                                    Icon(
                                        imageVector = if (currentDestination?.hasRoute<RouteVaultList>() == true) {
                                            Icons.Rounded.Key
                                        } else {
                                            Icons.Outlined.Key
                                        },
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_vault)) },
                                modifier = Modifier.testTag("nav_vault_tab")
                            )
                            NavigationBarItem(
                                selected = currentDestination?.hasRoute<RouteGenerator>() == true,
                                onClick = { navigateTopLevel(RouteGenerator) },
                                icon = {
                                    Icon(
                                        imageVector = if (currentDestination?.hasRoute<RouteGenerator>() == true) {
                                            Icons.Rounded.Password
                                        } else {
                                            Icons.Outlined.Password
                                        },
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_generator)) },
                                modifier = Modifier.testTag("nav_generator_tab")
                            )
                            NavigationBarItem(
                                selected = currentDestination?.hasRoute<RouteSettings>() == true,
                                onClick = { navigateTopLevel(RouteSettings) },
                                icon = {
                                    Icon(
                                        imageVector = if (currentDestination?.hasRoute<RouteSettings>() == true) {
                                            Icons.Rounded.Settings
                                        } else {
                                            Icons.Outlined.Settings
                                        },
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_settings)) },
                                modifier = Modifier.testTag("nav_settings_tab")
                            )
                        }
                    }
                }
            }
        ) { outerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(outerPadding)
            ) {
                if (useRail && showChromeNavigation) {
                    NavigationRail {
                        NavigationRailItem(
                            selected = currentDestination?.hasRoute<RouteVaultList>() == true,
                            onClick = { navigateTopLevel(RouteVaultList) },
                            icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_vault)) }
                        )
                        NavigationRailItem(
                            selected = currentDestination?.hasRoute<RouteGenerator>() == true,
                            onClick = { navigateTopLevel(RouteGenerator) },
                            icon = { Icon(Icons.Rounded.Password, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_generator)) }
                        )
                        NavigationRailItem(
                            selected = currentDestination?.hasRoute<RouteSettings>() == true,
                            onClick = { navigateTopLevel(RouteSettings) },
                            icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_settings)) }
                        )
                    }
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.TopCenter
                ) {
                    SharedTransitionLayout {
                        NavHost(
                            navController = navController,
                            startDestination = RouteVaultList
                        ) {
                            composable<RouteVaultList> {
                                VaultListScreen(
                                    entries = entries,
                                    searchQuery = searchQuery,
                                    selectedFilter = selectedFilter,
                                    autoLockRemainingSeconds = autoLockRemainingSeconds,
                                    requireBiometricForActions = requireBiometricForActions,
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = this@composable,
                                    onResetTimer = viewModel::resetAutoLockTimer,
                                    onVerifyMasterPassword = viewModel::verifyMasterPasswordForAction,
                                    onSearchQueryChange = viewModel::setSearchQuery,
                                    onFilterSelected = viewModel::setCategoryFilter,
                                    onEntryClick = { id ->
                                        navController.navigate(RouteEntryDetail(id))
                                    },
                                    onAddClick = {
                                        navController.navigate(RouteAddEditEntry(null))
                                    },
                                    onImportBackupClick = {
                                        triggerImportOnSettings = true
                                        navigateTopLevel(RouteSettings)
                                    },
                                    onLockClick = viewModel::lockVault
                                )
                            }

                            composable<RouteEntryDetail> { backStackEntry ->
                                val route = backStackEntry.toRoute<RouteEntryDetail>()
                                val entry = entries.firstOrNull { it.id == route.entryId }
                                    ?: viewModel.getEntrySnapshot(route.entryId)
                                EntryDetailScreen(
                                    entry = entry,
                                    epochSeconds = epochSeconds,
                                    autoLockRemainingSeconds = autoLockRemainingSeconds,
                                    requireBiometricForActions = requireBiometricForActions,
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = this@composable,
                                    onResetTimer = viewModel::resetAutoLockTimer,
                                    onVerifyMasterPassword = viewModel::verifyMasterPasswordForAction,
                                    onBack = { navController.popBackStack() },
                                    onEdit = { id -> navController.navigate(RouteAddEditEntry(id)) },
                                    onDelete = { id ->
                                        viewModel.deleteEntry(id) {
                                            navController.popBackStack()
                                        }
                                    },
                                    onCopySensitive = viewModel::copySensitive,
                                    onLinkDomainAlias = viewModel::addDomainAlias
                                )
                            }

                            composable<RouteAddEditEntry> { backStackEntry ->
                                val route = backStackEntry.toRoute<RouteAddEditEntry>()
                                val existing = route.entryId?.let { id ->
                                    entries.firstOrNull { it.id == id } ?: viewModel.getEntrySnapshot(id)
                                }
                                AddEditEntryScreen(
                                    existingEntry = existing,
                                    generatorOptions = generatorOptions,
                                    generatedPassword = generatedPassword,
                                    autoLockRemainingSeconds = autoLockRemainingSeconds,
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = this@composable,
                                    onResetTimer = viewModel::resetAutoLockTimer,
                                    onOptionsChange = viewModel::updateGeneratorOptions,
                                    onRegenerate = viewModel::regeneratePassword,
                                    onSave = { updated ->
                                        viewModel.upsertEntry(updated) {
                                            navController.popBackStack()
                                        }
                                    },
                                    onCancel = { navController.popBackStack() }
                                )
                            }

                            composable<RouteGenerator> {
                                GeneratorScreen(
                                    options = generatorOptions,
                                    generatedPassword = generatedPassword,
                                    autoLockRemainingSeconds = autoLockRemainingSeconds,
                                    onResetTimer = viewModel::resetAutoLockTimer,
                                    onOptionsChange = viewModel::updateGeneratorOptions,
                                    onRegenerate = viewModel::regeneratePassword,
                                    onCopy = { pwd -> viewModel.copySensitive("Generated password", pwd) }
                                )
                            }

                            composable<RouteSettings> {
                                SettingsScreen(
                                    viewModel = viewModel,
                                    metadata = slotMetadata,
                                    aliases = aliases,
                                    benchmarkResult = benchmarkResult,
                                    autoLockRemainingSeconds = autoLockRemainingSeconds,
                                    onResetTimer = viewModel::resetAutoLockTimer,
                                    triggerImportOnOpen = triggerImportOnSettings,
                                    onImportTriggerConsumed = { triggerImportOnSettings = false }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
