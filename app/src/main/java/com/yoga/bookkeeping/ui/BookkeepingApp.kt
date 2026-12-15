package com.yoga.bookkeeping.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.Budgets
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.notify.NightlyKind
import com.yoga.bookkeeping.notify.NotificationRoute
import com.yoga.bookkeeping.notify.NotificationRouteKind
import com.yoga.bookkeeping.notify.NotificationSystemState
import java.time.LocalDate
import java.time.YearMonth

private enum class MainTab(val label: String, val icon: ImageVector) {
    HOME("首页", Icons.Default.Home),
    LEDGER("明细", Icons.AutoMirrored.Filled.List),
    STATS("统计", Icons.Default.BarChart),
    SETTINGS("设置", Icons.Default.Settings),
}

@Composable
fun BookkeepingApp(
    viewModel: AppViewModel,
    notificationAccessGranted: Boolean,
    notificationSystemState: NotificationSystemState,
    notificationRoute: NotificationRoute?,
    onNotificationRouteHandled: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onRequestPostNotificationPermission: (NightlyKind) -> Unit,
    onBeforeExternalActivity: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    var tab by remember { mutableStateOf(MainTab.HOME) }
    var showAdd by remember { mutableStateOf(false) }
    var selectedEntry by remember { mutableStateOf<EntryView?>(null) }
    var statusPreset by remember { mutableStateOf<EntryStatus?>(null) }
    var uncategorizedPreset by remember { mutableStateOf(false) }
    var attentionPreset by remember { mutableStateOf(false) }
    var datePreset by remember { mutableStateOf<String?>(null) }
    var presetNonce by remember { mutableIntStateOf(0) }
    var dailyPreset by remember { mutableStateOf<DailyReportPreset?>(null) }
    var budgetMonth by remember { mutableStateOf<YearMonth?>(null) }
    var showImportSetup by remember { mutableStateOf(false) }
    var pendingImportPassword by remember { mutableStateOf("") }
    var pendingImportSource by remember { mutableStateOf<EntrySource?>(null) }
    var showBackupPassword by remember { mutableStateOf(false) }
    var showCsvWarning by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*"),
    ) { uri -> viewModel.exportFinished(uri) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.previewBill(uri, pendingImportPassword, pendingImportSource)
        pendingImportPassword = ""
        pendingImportSource = null
    }
    val screenshotLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.captureScreenshot(uri)
    }
    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> viewModel.loadRestoreFile(uri) }
    fun openAttention(date: LocalDate) {
        statusPreset = null
        uncategorizedPreset = false
        attentionPreset = LedgerMath.outstanding(
            state.entries,
            date.startEpoch(),
            date.endExclusiveEpoch(),
        ).isNotEmpty()
        datePreset = date.toString()
        presetNonce++
        tab = MainTab.LEDGER
    }

    fun requestNightlyToggle(kind: NightlyKind, enabled: Boolean) {
        if (!enabled) {
            viewModel.setNightlyEnabled(kind, false)
            return
        }
        when {
            !notificationSystemState.postNotificationsGranted -> {
                onRequestPostNotificationPermission(kind)
            }
            !notificationSystemState.notificationsEnabled -> {
                viewModel.setNightlyEnabled(kind, true)
                onBeforeExternalActivity()
                onOpenAppNotificationSettings()
            }
            else -> {
                viewModel.setNightlyEnabled(kind, true)
                if (!notificationSystemState.exactAlarmAllowed) {
                    onBeforeExternalActivity()
                    onOpenExactAlarmSettings()
                }
            }
        }
    }

    LaunchedEffect(notificationRoute?.nonce) {
        val route = notificationRoute ?: return@LaunchedEffect
        when (route.kind) {
            NotificationRouteKind.REMINDER -> openAttention(route.date)
            NotificationRouteKind.SUMMARY -> {
                dailyPreset = DailyReportPreset(route.date, route.nonce)
                tab = MainTab.STATS
            }
        }
        onNotificationRouteHandled()
    }

    LaunchedEffect(state.exportRequest?.id) {
        val request = state.exportRequest ?: return@LaunchedEffect
        onBeforeExternalActivity()
        exportLauncher.launch(request.filename)
    }

    val snackbarHost = remember { SnackbarHostState() }
    LaunchedEffect(state.error, state.message) {
        val text = state.error ?: state.message ?: return@LaunchedEffect
        snackbarHost.showSnackbar(text)
        viewModel.clearMessage()
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHost) },
        bottomBar = {
            NavigationBar {
                MainTab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Icon(item.icon, item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab != MainTab.SETTINGS) {
                ExtendedFloatingActionButton(
                    onClick = { showAdd = true },
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("记一笔") },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                MainTab.HOME -> HomeScreen(
                    state = state,
                    notificationAccessGranted = notificationAccessGranted,
                    onOpenLedger = { status, uncategorized ->
                        statusPreset = status
                        uncategorizedPreset = uncategorized
                        attentionPreset = false
                        datePreset = null
                        presetNonce++
                        tab = MainTab.LEDGER
                    },
                    onEditEntry = { selectedEntry = it },
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onOpenBackup = { tab = MainTab.SETTINGS },
                    onOpenBudget = { budgetMonth = it },
                )
                MainTab.LEDGER -> LedgerScreen(
                    state = state,
                    statusPreset = statusPreset,
                    uncategorizedPreset = uncategorizedPreset,
                    attentionPreset = attentionPreset,
                    datePreset = datePreset,
                    presetNonce = presetNonce,
                    onEditEntry = { selectedEntry = it },
                )
                MainTab.STATS -> StatsScreen(
                    state = state,
                    dailyPreset = dailyPreset,
                    onEditEntry = { selectedEntry = it },
                    onOpenPending = ::openAttention,
                    onOpenBudget = { budgetMonth = it },
                )
                MainTab.SETTINGS -> SettingsScreen(
                    state = state,
                    notificationAccessGranted = notificationAccessGranted,
                    notificationSystemState = notificationSystemState,
                    onOpenNotifications = onOpenNotificationSettings,
                    onOpenAppNotificationSettings = onOpenAppNotificationSettings,
                    onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                    onToggleNightly = ::requestNightlyToggle,
                    onSetNightlyTime = viewModel::setNightlyTime,
                    onSetLockScreenDetails = viewModel::setLockScreenDetails,
                    onPickPaymentScreenshot = {
                        onBeforeExternalActivity()
                        screenshotLauncher.launch(
                            androidx.activity.result.PickVisualMediaRequest(
                                ActivityResultContracts.PickVisualMedia.ImageOnly,
                            ),
                        )
                    },
                    onImportBills = { showImportSetup = true },
                    onEncryptedBackup = { showBackupPassword = true },
                    onCsvExport = { showCsvWarning = true },
                    onRestore = {
                        onBeforeExternalActivity()
                        restoreLauncher.launch(arrayOf("application/octet-stream", "application/*", "*/*"))
                    },
                    onSetAppLock = viewModel::setAppLock,
                    onSetBackupReminder = viewModel::setBackupReminder,
                    onUndoImport = viewModel::undoImport,
                    onDeleteAll = viewModel::clearAllLedgerData,
                    onRestoreLatestSafety = viewModel::restoreLatestSafetySnapshot,
                    onAddChannel = viewModel::addChannel,
                    onUpdateChannel = viewModel::updateChannel,
                    onAddCategory = viewModel::addCategory,
                    onUpdateCategory = viewModel::updateCategory,
                    onSaveRule = viewModel::saveRule,
                    onToggleRule = viewModel::toggleRule,
                )
            }
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
            }
        }
    }

    if (showAdd) {
        AddEntryDialog(
            state = state,
            onDismiss = { showAdd = false },
            onSave = viewModel::submitManual,
        )
    }
    selectedEntry?.let { view ->
        val latest = state.entries.firstOrNull { it.entry.id == view.entry.id } ?: view
        EntryEditorDialog(
            view = latest,
            state = state,
            onDismiss = { selectedEntry = null },
            onConfirm = { category -> viewModel.confirmEntry(latest.entry.id, category) },
            onMarkTransfer = { target -> viewModel.markTransfer(latest.entry.id, target) },
            onVoid = { viewModel.voidEntry(latest.entry.id) },
            onRestore = { viewModel.restoreEntry(latest.entry.id) },
            onAdoptOfficial = viewModel::adoptOfficialEvidence,
            onKeepExisting = viewModel::keepExistingEntry,
            onLinkRefund = viewModel::linkRefund,
            onMergeEvidence = viewModel::mergeEvidence,
            onUpdate = { type, amount, time, channel, category, merchant, note, target, status, remember ->
                viewModel.updateEntry(
                    latest.entry.id, type, amount, time, channel, category, merchant, note, target, status, remember,
                )
            },
            loadAudit = viewModel::audit,
        )
    }
    budgetMonth?.let { month ->
        BudgetEditorDialog(
            month = month,
            budget = Budgets.forMonth(month.toString(), state.budgetPlans, state.budgetOverrides),
            canEditRecurring = month >= YearMonth.now(),
            onSaveOverride = { viewModel.saveMonthlyBudget(month, it) },
            onClearOverride = { viewModel.clearMonthlyBudget(month) },
            onSaveRecurring = { viewModel.saveRecurringBudget(month, it) },
            onDismiss = { budgetMonth = null },
        )
    }
    }
    state.duplicateDraft?.let {
        DuplicateWarningDialog(
            similar = state.similarEntries,
            onUseExisting = viewModel::useExistingForDuplicate,
            onSeparate = viewModel::saveAsSeparate,
            onDismiss = viewModel::dismissDuplicateDialog,
        )
    }
    if (showImportSetup) {
        BillImportSetupDialog(
            onDismiss = { showImportSetup = false },
            onContinue = { password, source ->
                pendingImportPassword = password
                pendingImportSource = source
                showImportSetup = false
                onBeforeExternalActivity()
                importLauncher.launch(arrayOf("text/csv", "text/plain", "application/zip", "application/octet-stream", "*/*"))
            },
        )
    }
    state.billPreview?.let { preview ->
        BillPreviewDialog(
            preview = preview,
            onToggle = viewModel::togglePreviewItem,
            onCommit = viewModel::commitBillPreview,
            onDismiss = viewModel::dismissBillPreview,
        )
    }
    if (showBackupPassword) {
        CreateBackupPasswordDialog(
            onDismiss = { showBackupPassword = false },
            onSubmit = {
                showBackupPassword = false
                viewModel.requestEncryptedBackup(it)
            },
        )
    }
    if (showCsvWarning) {
        CsvWarningDialog(
            onDismiss = { showCsvWarning = false },
            onConfirm = {
                showCsvWarning = false
                viewModel.requestCsvExport()
            },
        )
    }
    state.loadedRestore?.let { loaded ->
        RestorePasswordDialog(
            filename = loaded.filename,
            onDismiss = viewModel::dismissRestore,
            onSubmit = viewModel::decryptRestore,
        )
    }
    state.restoreConfirmation?.let { confirmation ->
        RestoreConfirmDialog(
            filename = confirmation.filename,
            preview = confirmation.preview,
            onDismiss = { viewModel.dismissRestore() },
            onConfirm = {
                viewModel.confirmRestore()
                viewModel.dismissRestore()
            },
        )
    }
}
