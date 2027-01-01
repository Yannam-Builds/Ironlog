package com.ironlog.app.ui.screens.onboarding.steps

import androidx.core.net.toUri
import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ironlog.app.R
import com.ironlog.app.data.health.HealthConnectRepository
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingPrimaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingRow
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.screens.onboarding.OnboardingSection
import com.ironlog.app.ui.screens.onboarding.onboardingPermissionSnapshot
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appGapDp
import kotlinx.coroutines.CancellationException

@Composable
fun Step7Permissions(
    healthConnectGranted: Boolean,
    notificationsGranted: Boolean,
    onHealthConnectGranted: (Boolean) -> Unit,
    onNotificationsGranted: (Boolean) -> Unit,
    onNext: () -> Unit,
) {
    val context = LocalContext.current
    val healthRepo = remember(context) { HealthConnectRepository(context.applicationContext) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshRevision by remember { mutableIntStateOf(0) }
    var healthGrantedCount by remember { mutableIntStateOf(0) }
    var allHealthGranted by remember { mutableStateOf(false) }
    var healthAvailable by remember { mutableStateOf(false) }
    var healthStatus by remember { mutableStateOf<String?>(null) }
    var healthSdkStatus by remember { mutableIntStateOf(HealthConnectClient.SDK_UNAVAILABLE) }

    fun openHealthConnectSettings() {
        val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            "android.health.connect.action.HEALTH_HOME_SETTINGS"
        } else {
            "androidx.health.ACTION_HEALTH_CONNECT_SETTINGS"
        }
        runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openHealthConnectInstallOrUpdate() {
        val hcPackage = "com.google.android.apps.healthdata"
        val marketIntent = Intent(Intent.ACTION_VIEW, "market://details?id=$hcPackage".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val webIntent = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$hcPackage".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(marketIntent) }
            .onFailure { context.startActivity(webIntent) }
    }

    val hcLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { _ -> refreshRevision++ }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> refreshRevision++ }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshRevision++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(healthRepo, refreshRevision) {
        val notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onNotificationsGranted(notificationsEnabled)
        healthSdkStatus = HealthConnectClient.getSdkStatus(context.applicationContext)
        healthAvailable = healthRepo.isAvailable()
        val grants = try {
            if (healthAvailable) healthRepo.grantedPermissions() else emptySet()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptySet()
        }
        val snapshot = onboardingPermissionSnapshot(notificationsEnabled, healthAvailable, grants, healthRepo.requiredPermissions)
        onNotificationsGranted(snapshot.notificationsGranted)
        onHealthConnectGranted(snapshot.healthConnected)
        healthGrantedCount = snapshot.healthGrantedCount
        allHealthGranted = snapshot.allHealthGranted
        healthStatus = when {
            !healthAvailable && healthSdkStatus == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                "Needs an install or update. Allow opens the Play Store."
            !healthAvailable -> "Not available on this phone."
            snapshot.allHealthGranted -> "Connected · read-only"
            snapshot.healthConnected -> "Partly connected ($healthGrantedCount of ${healthRepo.requiredPermissions.size}) · Allow adds the rest"
            else -> "Not connected"
        }
    }

    val c = useTheme()
    OnboardingScrollablePage(footer = { OnboardingPrimaryButton("Continue", onNext) }) {
        OnboardingPageHeader(
            title = "Optional access",
            body = "IronLog works fully without either. You can allow or remove access later in Settings.",
        )
        Spacer(Modifier.height(appGapDp(20.dp)))
        OnboardingSection(title = "Access") {
            OnboardingRow(
                title = stringResource(R.string.onb_perm_health_title),
                description = stringResource(R.string.onb_perm_health_desc),
                status = healthStatus,
                statusColor = if (healthConnectGranted) c.accent else c.muted,
                trailing = {
                    AccessButton(granted = healthConnectGranted, allowMore = !allHealthGranted) {
                        if (!healthAvailable) {
                            healthStatus = if (healthSdkStatus == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED) {
                                "Opening Health Connect in Play Store..."
                            } else {
                                "Opening Health Connect settings..."
                            }
                            if (healthSdkStatus == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED) {
                                openHealthConnectInstallOrUpdate()
                            } else {
                                openHealthConnectSettings()
                            }
                        } else {
                            hcLauncher.launch(healthRepo.requiredPermissions)
                        }
                    }
                },
            )
            OnboardingRow(
                title = stringResource(R.string.onb_perm_notif_title),
                description = stringResource(R.string.onb_perm_notif_desc),
                status = if (notificationsGranted) "Allowed" else "Not allowed yet",
                statusColor = if (notificationsGranted) c.accent else c.muted,
                divider = false,
                trailing = {
                    AccessButton(granted = notificationsGranted, allowMore = !notificationsGranted) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                },
            )
        }
    }
}

/** Allow is an action (accent outline); once everything is granted it settles into a quiet state label. */
@Composable
private fun AccessButton(granted: Boolean, allowMore: Boolean, onGrant: () -> Unit) {
    val c = useTheme()
    OutlinedButton(
        onClick = onGrant,
        enabled = allowMore,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (allowMore) c.accent else c.cardBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Transparent,
            contentColor = c.accent,
            disabledContentColor = c.subtext,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(
            if (granted && !allowMore) stringResource(R.string.onb_perm_granted) else stringResource(R.string.onb_perm_grant),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}
