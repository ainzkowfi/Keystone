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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )

        setContent {
            val isDark = isSystemInDarkTheme()
            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        AndroidColor.TRANSPARENT,
                        AndroidColor.TRANSPARENT
                    ) { isDark },
                    navigationBarStyle = SystemBarStyle.auto(
                        AndroidColor.TRANSPARENT,
                        AndroidColor.TRANSPARENT
                    ) { isDark }
                )
                onDispose {}
            }

            val slotMetadata by viewModel.slotMetadata.collectAsStateWithLifecycle()
            LaunchedEffect(slotMetadata?.screenSecurityOverride) {
                ScreenSecurityHelper.applyFlagSecure(
                    this@MainActivity,
                    ScreenSecurityHelper.shouldEnableFlagSecure(slotMetadata?.screenSecurityOverride)
                )
            }
            KeystoneTheme(darkTheme = isDark) {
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
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        VaultUnlockState.NeedsOnboarding -> {
            OnboardingScreen(
                viewModel = viewModel,
                isBusy = isBusy,
                errorMessage = authError,
                onFinished = { }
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
    val autoLockPaused by viewModel.autoLockPaused.collectAsStateWithLifecycle()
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
        val showBottomNavBar = !useRail && showChromeNavigation

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = if (!showBottomNavBar && clipboardCountdown == null) {
                        Modifier.navigationBarsPadding().imePadding()
                    } else {
                        Modifier
                    }
                ) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.onBackground,
                        contentColor = MaterialTheme.colorScheme.background,
                        actionColor = MaterialTheme.colorScheme.tertiary,
                        shape = MaterialTheme.shapes.small
                    )
                }
            },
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
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (!showBottomNavBar) Modifier.navigationBarsPadding() else Modifier)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(progress)
                                            .height(4.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.tertiary)
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${clip.label} copied · clearing in ${clip.remainingSeconds}s",
                                        style = MonospaceTerminalLabelStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    TextButton(onClick = { viewModel.clearClipboardNow() }) {
                                        Text("Clear")
                                    }
                                }
                            }
                        }
                    }

                    if (showBottomNavBar) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            val navColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            NavigationBarItem(
                                selected = currentDestination?.hasRoute<RouteVaultList>() == true,
                                onClick = { navigateTopLevel(RouteVaultList) },
                                colors = navColors,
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
                                colors = navColors,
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
                                colors = navColors,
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
                    .consumeWindowInsets(outerPadding)
            ) {
                if (useRail && showChromeNavigation) {
                    val railColors = NavigationRailItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NavigationRailItem(
                            selected = currentDestination?.hasRoute<RouteVaultList>() == true,
                            onClick = { navigateTopLevel(RouteVaultList) },
                            colors = railColors,
                            icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_vault)) }
                        )
                        NavigationRailItem(
                            selected = currentDestination?.hasRoute<RouteGenerator>() == true,
                            onClick = { navigateTopLevel(RouteGenerator) },
                            colors = railColors,
                            icon = { Icon(Icons.Rounded.Password, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_generator)) }
                        )
                        NavigationRailItem(
                            selected = currentDestination?.hasRoute<RouteSettings>() == true,
                            onClick = { navigateTopLevel(RouteSettings) },
                            colors = railColors,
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
                                DisposableEffect(Unit) {
                                    viewModel.setAutoLockPaused(true)
                                    onDispose {
                                        viewModel.setAutoLockPaused(false)
                                    }
                                }
                                AddEditEntryScreen(
                                    existingEntry = existing,
                                    generatorOptions = generatorOptions,
                                    generatedPassword = generatedPassword,
                                    autoLockRemainingSeconds = autoLockRemainingSeconds,
                                    autoLockPaused = autoLockPaused,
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
