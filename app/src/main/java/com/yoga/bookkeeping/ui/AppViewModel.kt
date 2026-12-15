package com.yoga.bookkeeping.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yoga.bookkeeping.BookkeepingApplication
import com.yoga.bookkeeping.backup.BackupCodec
import com.yoga.bookkeeping.backup.BackupPreview
import com.yoga.bookkeeping.domain.Category
import com.yoga.bookkeeping.domain.CategoryKind
import com.yoga.bookkeeping.domain.Channel
import com.yoga.bookkeeping.domain.ClassificationRule
import com.yoga.bookkeeping.domain.BudgetPlan
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.ImportSummary
import com.yoga.bookkeeping.domain.LedgerEntry
import com.yoga.bookkeeping.domain.MonthlyBudgetOverride
import com.yoga.bookkeeping.importer.BillCsvParser
import com.yoga.bookkeeping.importer.BillFileReader
import com.yoga.bookkeeping.importer.BillImportPreview
import com.yoga.bookkeeping.notify.NightlyKind
import com.yoga.bookkeeping.notify.NightlyNotifier
import com.yoga.bookkeeping.notify.NightlyTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

data class ManualDraft(
    val type: EntryType = EntryType.EXPENSE,
    val amountCents: Long,
    val occurredAt: Long = System.currentTimeMillis(),
    val channelId: Long,
    val categoryId: Long? = null,
    val merchant: String = "",
    val note: String = "",
    val targetChannelId: Long? = null,
    val relatedEntryId: Long? = null,
)

enum class ExportKind { ENCRYPTED_BACKUP, CSV }

data class ExportRequest(
    val id: String = UUID.randomUUID().toString(),
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray,
    val kind: ExportKind,
)

data class RestoreConfirmation(
    val filename: String,
    val preview: BackupPreview,
    val json: String,
)

data class UiState(
    val busy: Boolean = true,
    val entries: List<EntryView> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val categories: List<Category> = emptyList(),
    val rules: List<ClassificationRule> = emptyList(),
    val imports: List<ImportSummary> = emptyList(),
    val safetySnapshots: List<SafetySnapshotInfo> = emptyList(),
    val similarEntries: List<EntryView> = emptyList(),
    val duplicateDraft: ManualDraft? = null,
    val billPreview: BillImportPreview? = null,
    val exportRequest: ExportRequest? = null,
    val loadedRestore: LoadedRestore? = null,
    val restoreConfirmation: RestoreConfirmation? = null,
    val appLockEnabled: Boolean = false,
    val backupReminderEnabled: Boolean = true,
    val backupReminderDays: Int = 7,
    val lastBackupAt: Long? = null,
    val budgetPlans: List<BudgetPlan> = emptyList(),
    val budgetOverrides: List<MonthlyBudgetOverride> = emptyList(),
    val nightlyReminderEnabled: Boolean = false,
    val nightlySummaryEnabled: Boolean = false,
    val nightlyReminderTime: NightlyTime = NightlyTime.DEFAULT_REMINDER,
    val nightlySummaryTime: NightlyTime = NightlyTime.DEFAULT_SUMMARY,
    val showDetailsOnLockScreen: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

data class LoadedRestore(val filename: String, val bytes: ByteArray)
data class SafetySnapshotInfo(val path: String, val modifiedAt: Long)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BookkeepingApplication
    private val repository = app.repository
    private val preferences = application.getSharedPreferences("ui_settings", Application.MODE_PRIVATE)
    private val _state = MutableStateFlow(readInitialState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            runCatching {
                withContext(Dispatchers.IO) {
                    Snapshot(
                        entries = repository.allEntryViews(),
                        channels = repository.channels(),
                        categories = repository.categories(),
                        rules = repository.rules(),
                        imports = repository.imports(),
                        safetySnapshots = repository.safetySnapshots().map {
                            SafetySnapshotInfo(it.absolutePath, it.lastModified())
                        },
                        budgetPlans = repository.budgetPlans(),
                        budgetOverrides = repository.budgetOverrides(),
                    )
                }
            }.onSuccess { applySnapshot(it) }
                .onFailure { showError("读取账本失败", it) }
            _state.value = _state.value.copy(busy = false)
        }
    }

    fun submitManual(draft: ManualDraft, allowSimilar: Boolean = false) {
        viewModelScope.launch {
            val unit = runCatching {
                withContext(Dispatchers.IO) {
                    if (!allowSimilar && draft.type != EntryType.TRANSFER) {
                        repository.findSimilarEntries(
                            draft.channelId,
                            draft.amountCents,
                            draft.occurredAt,
                        )
                    } else emptyList()
                }
            }
            unit.onFailure {
                showError("无法检查相似记录", it)
                return@launch
            }
            val similar = unit.getOrDefault(emptyList())
            if (similar.isNotEmpty() && !allowSimilar) {
                _state.value = _state.value.copy(duplicateDraft = draft, similarEntries = similar)
                return@launch
            }
            perform("保存账目失败") {
                val suggestedCategory = if (draft.type == EntryType.EXPENSE && draft.categoryId == null) {
                    repository.suggestCategory(draft.merchant)?.id
                } else null
                repository.insertEntry(
                    LedgerEntry(
                        type = draft.type,
                        status = EntryStatus.CONFIRMED,
                        amountCents = draft.amountCents,
                        occurredAt = draft.occurredAt,
                        channelId = draft.channelId,
                        categoryId = draft.categoryId ?: suggestedCategory,
                        merchant = draft.merchant,
                        note = draft.note,
                        source = EntrySource.MANUAL,
                        transferTargetChannelId = draft.targetChannelId,
                        relatedEntryId = draft.relatedEntryId,
                        confirmedAt = System.currentTimeMillis(),
                    ),
                )
            }
            _state.value = _state.value.copy(message = "已保存")
        }
    }

    fun useExistingForDuplicate() {
        val draft = _state.value.duplicateDraft ?: return
        val existing = _state.value.similarEntries.firstOrNull() ?: return
        perform("合并手工记录失败") {
            repository.completeUsingExistingDraft(
                existing.entry.id,
                LedgerEntry(
                    type = draft.type,
                    status = EntryStatus.CONFIRMED,
                    amountCents = draft.amountCents,
                    occurredAt = draft.occurredAt,
                    channelId = draft.channelId,
                    categoryId = draft.categoryId,
                    merchant = draft.merchant,
                    note = draft.note,
                    source = EntrySource.MANUAL,
                ),
            )
        }
        _state.value = _state.value.copy(
            duplicateDraft = null,
            similarEntries = emptyList(),
            message = "已确认为同一笔，并保留原通知来源",
        )
    }

    fun saveAsSeparate() {
        val draft = _state.value.duplicateDraft ?: return
        _state.value = _state.value.copy(duplicateDraft = null, similarEntries = emptyList())
        submitManual(draft, allowSimilar = true)
    }

    fun dismissDuplicateDialog() {
        _state.value = _state.value.copy(duplicateDraft = null, similarEntries = emptyList())
    }

    fun confirmEntry(id: Long, categoryId: Long?) {
        perform("确认账目失败") { repository.confirmEntry(id, categoryId) }
    }

    fun markTransfer(id: Long, targetChannelId: Long) {
        perform("标记转账失败") { repository.markAsTransfer(id, targetChannelId) }
    }

    fun voidEntry(id: Long) {
        perform("作废账目失败") { repository.voidEntry(id) }
    }

    fun restoreEntry(id: Long) {
        perform("恢复账目失败") { repository.restoreVoidedEntry(id) }
    }

    fun updateEntry(
        id: Long,
        type: EntryType,
        amountCents: Long,
        occurredAt: Long,
        channelId: Long,
        categoryId: Long?,
        merchant: String,
        note: String,
        targetChannelId: Long?,
        status: EntryStatus,
        rememberRule: Boolean,
    ) {
        perform("修改账目失败") {
            repository.updateEntry(
                id,
                type,
                amountCents,
                occurredAt,
                channelId,
                categoryId,
                merchant,
                note,
                targetChannelId,
                status,
            )
            if (rememberRule && type == EntryType.EXPENSE && categoryId != null && merchant.isNotBlank()) {
                repository.saveRule(ClassificationRule(merchantPattern = merchant, categoryId = categoryId))
            }
        }
    }

    fun addChannel(name: String) {
        perform("新增渠道失败") { repository.addChannel(name) }
    }

    fun updateChannel(channel: Channel, name: String, active: Boolean) {
        perform("修改渠道失败") { repository.updateChannel(channel.id, name, active) }
    }

    fun addCategory(name: String, kind: CategoryKind, parentId: Long?) {
        perform("新增分类失败") { repository.addCategory(name, kind, parentId) }
    }

    fun updateCategory(category: Category, name: String, active: Boolean) {
        perform("修改分类失败") { repository.updateCategory(category.id, name, active) }
    }

    fun saveRule(pattern: String, categoryId: Long, ruleId: Long = 0) {
        perform("保存商户规则失败") {
            repository.saveRule(
                ClassificationRule(
                    id = ruleId,
                    merchantPattern = pattern,
                    categoryId = categoryId,
                ),
            )
        }
    }

    fun toggleRule(id: Long, active: Boolean) {
        perform("切换规则失败") { repository.toggleRule(id, active) }
    }

    fun previewBill(uri: Uri, password: String, sourceHint: EntrySource?) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, error = null, message = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取所选账单")
                    val filename = uri.lastPathSegment?.substringAfterLast('/') ?: "账单文件"
                    val files = BillFileReader.read(bytes, filename, password)
                    val records = mutableListOf<com.yoga.bookkeeping.importer.BillRecord>()
                    val parseWarnings = mutableListOf<String>()
                    var detected: EntrySource? = sourceHint
                    files.forEach { (name, content) ->
                        val parsed = BillCsvParser.parse(content, name, sourceHint)
                        if (detected != null && detected != parsed.source) {
                            error("压缩包中似乎包含不同来源的账单，请分开导入")
                        }
                        detected = parsed.source
                        records += parsed.records
                        parseWarnings += parsed.warnings.map { "$name：$it" }
                    }
                    val source = detected ?: error("无法识别账单来源")
                    val built = repository.previewBill(source, filename, records)
                    built.copy(
                        warnings = parseWarnings +
                            (if (records.isEmpty()) listOf("没有解析出任何可用记录，请检查导出格式") else emptyList()) +
                            built.warnings,
                    )
                }
            }.onSuccess {
                _state.value = _state.value.copy(
                    billPreview = it,
                    message = "已解析 ${it.items.size} 条，请核对后导入",
                )
            }.onFailure { showError("预览账单失败", it) }
            _state.value = _state.value.copy(busy = false)
        }
    }

    fun togglePreviewItem(key: String) {
        val preview = _state.value.billPreview ?: return
        _state.value = _state.value.copy(
            billPreview = preview.copy(
                items = preview.items.map {
                    if (it.key == key) it.copy(included = !it.included) else it
                },
            ),
        )
    }

    fun commitBillPreview() {
        val preview = _state.value.billPreview ?: return
        perform("导入账单失败") {
            val id = repository.commitBillImport(preview)
            repository.imports().firstOrNull { it.id == id }
        }
        _state.value = _state.value.copy(
            billPreview = null,
            message = "账单已导入；可在设置中的导入记录整批撤销",
        )
    }

    fun dismissBillPreview() {
        _state.value = _state.value.copy(billPreview = null)
    }

    fun undoImport(id: Long) {
        perform("撤销导入失败") { repository.undoImport(id) }
        _state.value = _state.value.copy(message = "该批次已撤销")
    }

    fun requestEncryptedBackup(password: String) {
        if (password.length < 8) {
            showError("备份密码太短", IllegalArgumentException("备份密码至少需要 8 个字符"))
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    val json = repository.exportBackupJson()
                    val bytes = BackupCodec.encrypt(json, password.toCharArray())
                    ExportRequest(
                        filename = "记账本-完整备份-${fileDate()}.ledgerbackup",
                        mimeType = "application/octet-stream",
                        bytes = bytes,
                        kind = ExportKind.ENCRYPTED_BACKUP,
                    )
                }
            }.onSuccess { _state.value = _state.value.copy(exportRequest = it) }
                .onFailure { showError("生成完整备份失败", it) }
            _state.value = _state.value.copy(busy = false)
        }
    }

    fun requestCsvExport() {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = ("\uFEFF" + repository.exportCsv()).toByteArray(Charsets.UTF_8)
                    ExportRequest(
                        filename = "记账本-明文账目-${fileDate()}.csv",
                        mimeType = "text/csv",
                        bytes = bytes,
                        kind = ExportKind.CSV,
                    )
                }
            }.onSuccess { _state.value = _state.value.copy(exportRequest = it) }
                .onFailure { showError("生成 CSV 失败", it) }
            _state.value = _state.value.copy(busy = false)
        }
    }

    fun exportFinished(uri: Uri?) {
        val request = _state.value.exportRequest ?: return
        if (uri == null) {
            _state.value = _state.value.copy(exportRequest = null)
            return
        }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri, "w")?.use { it.write(request.bytes) }
                        ?: error("无法写入所选位置")
                }
            }.onSuccess {
                if (request.kind == ExportKind.ENCRYPTED_BACKUP) {
                    val now = System.currentTimeMillis()
                    preferences.edit().putLong("last_backup_at", now).apply()
                    _state.value = _state.value.copy(lastBackupAt = now, message = "完整备份已保存")
                } else {
                    _state.value = _state.value.copy(message = "明文 CSV 已保存；请妥善保管")
                }
            }.onFailure { showError("保存文件失败", it) }
            _state.value = _state.value.copy(exportRequest = null)
        }
    }

    fun loadRestoreFile(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取所选文件")
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "备份文件"
                    LoadedRestore(name, bytes)
                }
            }.onSuccess {
                _state.value = _state.value.copy(loadedRestore = it)
            }.onFailure { showError("读取备份失败", it) }
            _state.value = _state.value.copy(busy = false)
        }
    }

    fun decryptRestore(password: String) {
        val loaded = _state.value.loadedRestore ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    val json = BackupCodec.decrypt(loaded.bytes, password.toCharArray())
                    val preview = BackupCodec.preview(json)
                    RestoreConfirmation(loaded.filename, preview, json)
                }
            }.onSuccess {
                _state.value = _state.value.copy(
                    loadedRestore = null,
                    restoreConfirmation = it,
                )
            }.onFailure { showError("解锁备份失败", it) }
            _state.value = _state.value.copy(busy = false)
        }
    }

    fun confirmRestore() {
        val confirmation = _state.value.restoreConfirmation ?: return
        perform("恢复备份失败") {
            repository.createSafetySnapshot()
            repository.restoreBackupJson(confirmation.json)
            NightlyNotifier.sync(app)
            _state.value = _state.value.copy(
                appLockEnabled = preferences.getBoolean("app_lock_enabled", false),
                backupReminderEnabled = preferences.getBoolean("backup_reminder_enabled", true),
                backupReminderDays = preferences.getInt("backup_reminder_days", 7),
                lastBackupAt = preferences.getLong("last_backup_at", 0L).takeIf { it > 0 },
                nightlyReminderEnabled = NightlyNotifier.isEnabled(app, NightlyKind.REMINDER),
                nightlySummaryEnabled = NightlyNotifier.isEnabled(app, NightlyKind.SUMMARY),
                nightlyReminderTime = NightlyNotifier.scheduledTime(app, NightlyKind.REMINDER),
                nightlySummaryTime = NightlyNotifier.scheduledTime(app, NightlyKind.SUMMARY),
                showDetailsOnLockScreen = NightlyNotifier.showDetailsOnLockScreen(app),
            )
        }
        _state.value = _state.value.copy(
            restoreConfirmation = null,
            message = "备份已恢复；替换前账本已保存在本机安全快照中",
        )
    }

    fun dismissRestore() {
        _state.value = _state.value.copy(loadedRestore = null, restoreConfirmation = null)
    }

    fun setAppLock(enabled: Boolean) {
        preferences.edit().putBoolean("app_lock_enabled", enabled).apply()
        _state.value = _state.value.copy(appLockEnabled = enabled)
    }

    fun setBackupReminder(enabled: Boolean, days: Int = _state.value.backupReminderDays) {
        preferences.edit()
            .putBoolean("backup_reminder_enabled", enabled)
            .putInt("backup_reminder_days", days.coerceIn(1, 90))
            .apply()
        _state.value = _state.value.copy(
            backupReminderEnabled = enabled,
            backupReminderDays = days.coerceIn(1, 90),
        )
    }

    fun saveMonthlyBudget(month: java.time.YearMonth, amountCents: Long) {
        perform("保存本月额度失败") { repository.saveMonthlyOverride(month, amountCents) }
    }

    fun clearMonthlyBudget(month: java.time.YearMonth) {
        perform("清除单月额度失败") { repository.clearMonthlyOverride(month) }
    }

    fun saveRecurringBudget(effectiveMonth: java.time.YearMonth, amountCents: Long?) {
        perform("保存经常性额度失败") { repository.saveRecurringBudget(effectiveMonth, amountCents) }
    }

    fun setNightlyEnabled(kind: NightlyKind, enabled: Boolean) {
        NightlyNotifier.setEnabled(app, kind, enabled)
        _state.value = _state.value.copy(
            nightlyReminderEnabled = NightlyNotifier.isEnabled(app, NightlyKind.REMINDER),
            nightlySummaryEnabled = NightlyNotifier.isEnabled(app, NightlyKind.SUMMARY),
        )
    }

    fun setNightlyTime(kind: NightlyKind, time: NightlyTime) {
        NightlyNotifier.setTime(app, kind, time)
        _state.value = _state.value.copy(
            nightlyReminderTime = NightlyNotifier.scheduledTime(app, NightlyKind.REMINDER),
            nightlySummaryTime = NightlyNotifier.scheduledTime(app, NightlyKind.SUMMARY),
        )
    }

    fun setLockScreenDetails(enabled: Boolean) {
        NightlyNotifier.setShowDetailsOnLockScreen(app, enabled)
        _state.value = _state.value.copy(showDetailsOnLockScreen = enabled)
    }

    fun showMessage(text: String) {
        _state.value = _state.value.copy(message = text)
    }

    fun clearAllLedgerData() {
        perform("清空账本失败") { repository.deleteAllData() }
        preferences.edit().remove("last_backup_at").apply()
        _state.value = _state.value.copy(
            lastBackupAt = null,
            message = "全部账目、规则、额度和导入记录已清空；分类、渠道和通知偏好保留",
        )
    }

    fun restoreLatestSafetySnapshot() {
        val snapshot = _state.value.safetySnapshots.firstOrNull() ?: return
        perform("恢复本机安全快照失败") {
            repository.restoreSafetySnapshot(java.io.File(snapshot.path))
        }
        _state.value = _state.value.copy(message = "已恢复最近的本机安全快照")
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null, error = null)
    }

    fun audit(entryId: Long): List<com.yoga.bookkeeping.domain.AuditRecord> =
        repository.auditFor(entryId)

    private fun perform(prefix: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) { block() }
                withContext(Dispatchers.IO) {
                    Snapshot(
                        entries = repository.allEntryViews(),
                        channels = repository.channels(),
                        categories = repository.categories(),
                        rules = repository.rules(),
                        imports = repository.imports(),
                        safetySnapshots = repository.safetySnapshots().map {
                            SafetySnapshotInfo(it.absolutePath, it.lastModified())
                        },
                        budgetPlans = repository.budgetPlans(),
                        budgetOverrides = repository.budgetOverrides(),
                    )
                }
            }.onSuccess { applySnapshot(it) }
                .onFailure { showError(prefix, it) }
            _state.value = _state.value.copy(busy = false)
        }
    }

    private fun applySnapshot(snapshot: Snapshot) {
        _state.value = _state.value.copy(
            entries = snapshot.entries,
            channels = snapshot.channels,
            categories = snapshot.categories,
            rules = snapshot.rules,
            imports = snapshot.imports,
            safetySnapshots = snapshot.safetySnapshots,
            budgetPlans = snapshot.budgetPlans,
            budgetOverrides = snapshot.budgetOverrides,
        )
    }

    private fun showError(prefix: String, throwable: Throwable) {
        _state.value = _state.value.copy(error = "$prefix：${throwable.message ?: "未知错误"}")
    }

    private fun readInitialState() = UiState(
        appLockEnabled = preferences.getBoolean("app_lock_enabled", false),
        backupReminderEnabled = preferences.getBoolean("backup_reminder_enabled", true),
        backupReminderDays = preferences.getInt("backup_reminder_days", 7),
        lastBackupAt = preferences.getLong("last_backup_at", 0L).takeIf { it > 0 },
        nightlyReminderEnabled = preferences.getBoolean("nightly_reminder_enabled", false),
        nightlySummaryEnabled = preferences.getBoolean("nightly_summary_enabled", false),
        nightlyReminderTime = NightlyNotifier.scheduledTime(app, NightlyKind.REMINDER),
        nightlySummaryTime = NightlyNotifier.scheduledTime(app, NightlyKind.SUMMARY),
        showDetailsOnLockScreen = preferences.getBoolean("lock_screen_details", false),
    )

    private fun fileDate(): String =
        java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")
            .withZone(java.time.ZoneId.systemDefault())
            .format(Instant.now())

    private data class Snapshot(
        val entries: List<EntryView>,
        val channels: List<Channel>,
        val categories: List<Category>,
        val rules: List<ClassificationRule>,
        val imports: List<ImportSummary>,
        val safetySnapshots: List<SafetySnapshotInfo>,
        val budgetPlans: List<BudgetPlan>,
        val budgetOverrides: List<MonthlyBudgetOverride>,
    )
}
