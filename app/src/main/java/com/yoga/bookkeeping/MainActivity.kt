package com.yoga.bookkeeping

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import com.yoga.bookkeeping.capture.PaymentNotificationListener
import com.yoga.bookkeeping.notify.NightlyNotifier
import com.yoga.bookkeeping.notify.NightlyKind
import com.yoga.bookkeeping.notify.NotificationRoute
import com.yoga.bookkeeping.notify.NotificationRouteKind
import com.yoga.bookkeeping.notify.NotificationSystemState
import com.yoga.bookkeeping.ui.AppViewModel
import com.yoga.bookkeeping.ui.BookkeepingApp
import com.yoga.bookkeeping.ui.theme.BookkeepingTheme
import java.time.LocalDate

class MainActivity : FragmentActivity() {
    private val prefs by lazy { getSharedPreferences("ui_settings", MODE_PRIVATE) }
    private var locked by mutableStateOf(false)
    private var notificationAccessGranted by mutableStateOf(false)
    private var notificationSystemState by mutableStateOf(NotificationSystemState())
    private var notificationRoute by mutableStateOf<NotificationRoute?>(null)
    private var pendingSharedText by mutableStateOf<String?>(null)
    private var pendingSharedImage by mutableStateOf<Uri?>(null)
    private var backgroundAt: Long? = null
    private var suppressNextLock = false
    private var appLockEnabled = false
    private var authInProgress = false
    private var pendingNotificationKind: NightlyKind? = null
    private lateinit var viewModel: AppViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingNotificationKind = savedInstanceState
            ?.getString("pending_notification_kind")
            ?.let { runCatching { NightlyKind.valueOf(it) }.getOrNull() }
        handleNotificationIntent(intent)
        appLockEnabled = prefs.getBoolean("app_lock_enabled", false)
        locked = appLockEnabled
        viewModel = ViewModelProvider(this)[AppViewModel::class.java]
        receiveSharedEvidence(intent)

        setContent {
            BookkeepingTheme {
                if (locked) {
                    LockScreen(
                        onUnlock = { authenticate() },
                    )
                    LaunchedEffect(Unit) { authenticate() }
                } else {
                    BookkeepingApp(
                        viewModel = viewModel,
                        notificationAccessGranted = notificationAccessGranted,
                        notificationSystemState = notificationSystemState,
                        notificationRoute = notificationRoute,
                        onNotificationRouteHandled = {
                            notificationRoute = null
                            intent?.action = null
                            intent?.removeExtra(NightlyNotifier.EXTRA_DATE)
                        },
                        onOpenNotificationSettings = {
                            suppressNextLock = true
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        onOpenAppNotificationSettings = {
                            suppressNextLock = true
                            openAppNotificationSettings()
                        },
                        onOpenExactAlarmSettings = {
                            suppressNextLock = true
                            openExactAlarmSettings()
                        },
                        onRequestPostNotificationPermission = ::requestPostNotificationPermission,
                        onBeforeExternalActivity = { suppressNextLock = true },
                    )
                }
                LaunchedEffect(locked, pendingSharedText, pendingSharedImage) {
                    if (!locked) {
                        pendingSharedImage?.let(viewModel::captureScreenshot)
                        pendingSharedImage = null
                        pendingSharedText?.let(viewModel::captureSharedText)
                        pendingSharedText = null
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        notificationAccessGranted = isNotificationAccessGranted()
        notificationSystemState = NightlyNotifier.systemState(this)
        Thread { NightlyNotifier.sync(applicationContext) }.start()
        val currentEnabled = prefs.getBoolean("app_lock_enabled", false)
        if (!currentEnabled) {
            locked = false
            appLockEnabled = false
        } else if (!appLockEnabled) {
            appLockEnabled = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
        receiveSharedEvidence(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingNotificationKind?.let { outState.putString("pending_notification_kind", it.name) }
        super.onSaveInstanceState(outState)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_POST_NOTIFICATIONS) return
        val kind = pendingNotificationKind
        pendingNotificationKind = null
        notificationSystemState = NightlyNotifier.systemState(this)
        if (kind == null) return
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        viewModel.setNightlyEnabled(kind, true)
        if (granted) {
            if (!notificationSystemState.exactAlarmAllowed) {
                suppressNextLock = true
                openExactAlarmSettings()
            }
        } else {
            viewModel.showMessage("未授予通知权限：应用已记录开启意愿，但系统会阻止通知；可稍后在提醒设置中授权")
        }
    }

    private fun requestPostNotificationPermission(kind: NightlyKind) {
        pendingNotificationKind = kind
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQUEST_POST_NOTIFICATIONS)
    }

    private fun openAppNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            },
        )
    }

    private fun openExactAlarmSettings() {
        startActivity(
            Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                "package:$packageName".toUri(),
            ),
        )
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val date = intent?.getStringExtra(NightlyNotifier.EXTRA_DATE)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: return
        val kind = when (intent.action) {
            NightlyNotifier.ACTION_OPEN_REMINDER -> NotificationRouteKind.REMINDER
            NightlyNotifier.ACTION_OPEN_SUMMARY -> NotificationRouteKind.SUMMARY
            else -> return
        }
        notificationRoute = NotificationRoute(kind, date)
    }

    private fun receiveSharedEvidence(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mimeType = intent.type.orEmpty()
        if (mimeType.startsWith("image/")) {
            val clipCount = intent.clipData?.itemCount ?: 0
            if (clipCount > 1) {
                viewModel.showMessage("一次只能识别一张付款截图；多笔账单请使用官方账单文件")
                intent.action = null
                return
            }
            val shared = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            if (shared != null) pendingSharedImage = shared
            else viewModel.showMessage("没有收到可读取的付款截图")
        } else {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            if (text.isNotBlank()) pendingSharedText = text
            else viewModel.showMessage("没有收到可识别的付款文字详情")
        }
        intent.action = null
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            appLockEnabled = prefs.getBoolean("app_lock_enabled", false)
            backgroundAt = System.currentTimeMillis()
        }
    }

    override fun onStart() {
        super.onStart()
        val elapsed = backgroundAt?.let { System.currentTimeMillis() - it }
        backgroundAt = null
        if (appLockEnabled && !suppressNextLock && elapsed != null && elapsed > 60_000L) {
            locked = true
        }
        suppressNextLock = false
    }

    private fun isNotificationAccessGranted(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        val component = ComponentName(this, PaymentNotificationListener::class.java)
        return enabled.split(':').any {
            it == component.flattenToString() || it == component.flattenToShortString()
        }
    }

    private fun authenticate() {
        if (authInProgress || !locked) return
        authInProgress = true
        val allowed = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val prompt = BiometricPrompt(
            this,
            mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authInProgress = false
                    locked = false
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authInProgress = false
                    locked = true
                }
            },
        )
        runCatching {
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("解锁记账本")
                .setSubtitle("使用手机已有的锁屏凭证")
                .setAllowedAuthenticators(allowed)
                .build()
            prompt.authenticate(info)
        }.onFailure {
            authInProgress = false
            locked = true
        }
    }

    companion object {
        private const val REQUEST_POST_NOTIFICATIONS = 4101
    }
}

@androidx.compose.runtime.Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("账本已锁定", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "使用手机已有的指纹、面容或锁屏凭证继续。",
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onUnlock) { Text("解锁") }
        }
    }
}
