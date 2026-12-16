package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.attemptAutoSignIn
import com.example.model.AccountMode
import com.example.model.ReminderTask
import com.example.model.SmartTemplate
import com.example.model.ThemeMode
import com.example.ui.NudgeViewModel
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StreaksScreen
import com.example.ui.screens.TaskEditorSheet
import com.example.ui.screens.TodayScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.NudgeLoopTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

private enum class MainTab(val labelRes: Int) {
    TODAY(R.string.nav_today),
    STREAKS(R.string.nav_streaks),
    SETTINGS(R.string.nav_settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NudgeAppRoot()
        }
    }
}

@Composable
private fun NudgeAppRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as NudgeLoopApplication
    val scope = rememberCoroutineScope()

    val accountMode by app.modeDataStore.accountMode.collectAsStateWithLifecycle(initialValue = AccountMode.UNSET)
    val themeMode by app.modeDataStore.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    val useDynamicColor by app.modeDataStore.useDynamicColor.collectAsStateWithLifecycle(initialValue = false)

    val isFirebaseAvailable = remember { app.isFirebaseAvailable }
    var firebaseUser by remember {
        mutableStateOf(if (isFirebaseAvailable) Firebase.auth.currentUser else null)
    }
    DisposableEffect(isFirebaseAvailable) {
        if (!isFirebaseAvailable) {
            onDispose {}
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                firebaseUser = auth.currentUser
            }
            Firebase.auth.addAuthStateListener(listener)
            onDispose { Firebase.auth.removeAuthStateListener(listener) }
        }
    }

    LaunchedEffect(accountMode, isFirebaseAvailable) {
        if (isFirebaseAvailable && accountMode == AccountMode.SIGNED_IN && firebaseUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = CredentialManager.create(context),
                onAuthSuccess = { firebaseUser = Firebase.auth.currentUser },
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    NudgeLoopTheme(themeMode = themeMode, useDynamicColor = useDynamicColor) {
        val activeUid = firebaseUser?.uid
        when {
            activeUid != null -> {
                key("cloud:$activeUid") {
                    NudgeMainShell(
                        userId = activeUid,
                        sessionKey = "cloud:$activeUid",
                        onSwitchedToOffline = {
                            scope.launch { app.modeDataStore.setAccountMode(AccountMode.OFFLINE) }
                        },
                        onSwitchedToCloud = {
                            scope.launch { app.modeDataStore.setAccountMode(AccountMode.SIGNED_IN) }
                        }
                    )
                }
            }
            accountMode == AccountMode.OFFLINE -> {
                key("offline") {
                    NudgeMainShell(
                        userId = null,
                        sessionKey = "offline",
                        onSwitchedToOffline = {
                            scope.launch { app.modeDataStore.setAccountMode(AccountMode.OFFLINE) }
                        },
                        onSwitchedToCloud = {
                            scope.launch { app.modeDataStore.setAccountMode(AccountMode.SIGNED_IN) }
                        }
                    )
                }
            }
            else -> {
                WelcomeScreen(
                    onContinueOffline = {
                        scope.launch { app.modeDataStore.setAccountMode(AccountMode.OFFLINE) }
                    },
                    onSignedIn = {
                        scope.launch { app.modeDataStore.setAccountMode(AccountMode.SIGNED_IN) }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NudgeMainShell(
    userId: String?,
    sessionKey: String,
    onSwitchedToOffline: () -> Unit,
    onSwitchedToCloud: () -> Unit
) {
    val viewModel: NudgeViewModel = viewModel(
        key = sessionKey,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) as NudgeLoopApplication
                NudgeViewModel(
                    appContext = app,
                    repository = app.repositoryForUser(userId),
                    modeDataStore = app.modeDataStore,
                    toneManager = app.toneManager,
                    sessionKey = sessionKey
                )
            }
        }
    )

    val tasksState by viewModel.tasksState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferencesState.collectAsStateWithLifecycle()
    val streakLogs by viewModel.streakLogsState.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val importPreview by viewModel.importPreview.collectAsStateWithLifecycle()
    val hasLocalMigrationOffer by viewModel.hasLocalMigrationOffer.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(MainTab.TODAY) }
    var editorVisible by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<ReminderTask?>(null) }
    var editingTemplate by remember { mutableStateOf<SmartTemplate?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    if (currentTab != MainTab.TODAY) {
        BackHandler {
            currentTab = MainTab.TODAY
        }
    }

    if (editorVisible) {
        TaskEditorSheet(
            initialTask = editingTask,
            initialTemplate = editingTemplate,
            preferences = preferences,
            onDismiss = { editorVisible = false },
            onSave = { task, isNew ->
                viewModel.saveTask(task, isNew)
                editorVisible = false
            },
            onPreviewTone = { source, uri -> viewModel.previewTone(source, uri) },
            onStopPreview = { viewModel.stopTonePreview() }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (currentTab) {
                                MainTab.TODAY -> stringResource(id = R.string.app_name)
                                MainTab.STREAKS -> stringResource(id = R.string.nav_streaks)
                                MainTab.SETTINGS -> stringResource(id = R.string.nav_settings)
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            floatingActionButton = {
                if (currentTab == MainTab.TODAY) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            editingTask = null
                            editingTemplate = null
                            editorVisible = true
                        },
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        text = { Text("New Loop") },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("add_task_fab")
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = stringResource(id = tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(id = tab.labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = stringResource(id = tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(id = tab.labelRes)) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                when (currentTab) {
                    MainTab.TODAY -> TodayScreen(
                        tasksState = tasksState,
                        preferences = preferences,
                        selectedFilter = selectedFilter,
                        isCloudMode = !userId.isNullOrBlank(),
                        hasLocalMigrationOffer = hasLocalMigrationOffer,
                        onSelectFilter = viewModel::setFilter,
                        onCreateFromTemplate = { tpl ->
                            editingTask = null
                            editingTemplate = tpl
                            editorVisible = true
                        },
                        onEditTask = { task ->
                            editingTask = task
                            editingTemplate = null
                            editorVisible = true
                        },
                        onMarkDone = viewModel::markDone,
                        onSnooze = viewModel::snoozeTask,
                        onToggleActive = viewModel::toggleTaskActive,
                        onDeleteTask = viewModel::deleteTask,
                        onTestAlert = viewModel::testAlertNow,
                        onMigrateLocalToCloud = viewModel::migrateLocalToCloud,
                        onDismissMigration = viewModel::dismissLocalMigration,
                        onCreateBlank = {
                            editingTask = null
                            editingTemplate = null
                            editorVisible = true
                        }
                    )
                    MainTab.STREAKS -> StreaksScreen(
                        tasksState = tasksState,
                        streakLogs = streakLogs,
                        preferences = preferences,
                        onRecoverMissedDay = viewModel::recoverMissedDay
                    )
                    MainTab.SETTINGS -> SettingsScreen(
                        preferences = preferences,
                        isCloudMode = !userId.isNullOrBlank(),
                        importPreview = importPreview,
                        onSavePreferences = viewModel::savePreferences,
                        onPreviewTone = viewModel::previewTone,
                        onBuildExportJson = viewModel::buildExportBackupJson,
                        onParseImportJson = viewModel::parseImportJson,
                        onConfirmImport = viewModel::applyImport,
                        onDismissImportPreview = viewModel::dismissImportPreview,
                        onSwitchedToCloud = onSwitchedToCloud,
                        onSwitchedToOffline = onSwitchedToOffline,
                        onShowMessage = { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    )
                }
            }
        }
    }
}

private fun tabIcon(tab: MainTab, selected: Boolean) = when (tab) {
    MainTab.TODAY -> if (selected) Icons.Rounded.Today else Icons.Outlined.Today
    MainTab.STREAKS -> if (selected) Icons.Rounded.LocalFireDepartment else Icons.Outlined.LocalFireDepartment
    MainTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
}
