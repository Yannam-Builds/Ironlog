package com.ironlog.app.ui.screens.settings

import com.ironlog.app.ui.theme.appSpacedBy
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.ironlog.app.ui.theme.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.components.ScreenHeader
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogType

private val PRIVACY_POINTS = listOf(
    "Most training data stays local on this device. It leaves IronLog only when you export or share it, or when you enable and use a Cloud AI feature.",
    "Cloud AI sends a request and selected training context to the provider you configure. Depending on the feature, that can include profile goals, schedule and equipment, plan or exercise names, workout dates, set counts, volume, bodyweight, and readiness or recovery summaries. Some configured Cloud AI insights refresh when you open their screen. Your provider's terms and privacy policy apply.",
    "Your Cloud AI API key is encrypted on this device and sent to the provider endpoint you configure to authorize each request. It is not included in IronLog backup exports.",
    "Built-in program intelligence stays on device. Progress-photo image files and Health Connect data are not included in Cloud AI requests in this build.",
    "Automatic backups, exports, and encrypted snapshots include progress-photo metadata only. Before replacing data, IronLog creates a private recovery copy of photos it owns. That copy stays on this device.",
    "Outdoor recording uses precise location only after you enable GPS. A visible location service can keep recording with the screen off. Routes, timestamps and accuracy evidence are stored on this device; full backups include these sensitive location records.",
    "Maps download basemap tiles from OpenFreeMap, terrain tiles from Mapterhorn for terrain maps and 3D replay, and imagery from Esri when you select the Satellite layer. These providers receive network requests, including your IP address and requested map areas. Your recorded route is drawn locally rather than uploaded to the map providers.",
    "Activity sharing offers a summary without coordinates, a route with all passages near its start and finish removed, or an explicitly selected full route. Full-route GPX exports and backups can reveal your home or workplace. Delete an activity to remove its saved route; clearing completed history preserves active recordings.",
    "Advanced encrypted snapshots are protected by your passphrase before they leave the app.",
    "Google Drive sync is disabled in this build, so cloud storage is only used when you manually share an export there.",
    "IronLog never silently restores over live data. Every restore shows a preview first and creates a rollback snapshot when possible.",
    "Recovery, readiness, progression, and training suggestions are informational estimates. They are not medical advice and do not diagnose, treat, or prevent any condition.",
)

@Composable
fun PrivacyScreen(onBack: () -> Unit = {}) {
    val colors = useTheme()
    Column(Modifier.fillMaxSize().background(colors.bg).settingsToolInsets().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = appSpacedBy(16.dp)) {
        ScreenHeader(title = "Privacy", onBack = onBack)
        Column(Modifier.background(colors.card, RoundedCornerShape(14.dp)).border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp)).padding(settingsCardPadding), verticalArrangement = appSpacedBy(8.dp)) {
            Text("Local storage by default", color = colors.text, fontSize = IronLogType.title.fontSize.sp)
            Text("IronLog stores your training history locally first. Export, sharing, and optional Cloud AI are the clearly described exceptions below.", color = colors.subtext, fontSize = IronLogType.body.fontSize.sp, lineHeight = 20.sp)
        }
        PRIVACY_POINTS.forEach { point -> Text(point, color = colors.text, fontSize = IronLogType.body.fontSize.sp, lineHeight = 20.sp, modifier = Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(10.dp)).border(1.dp, colors.cardBorder, RoundedCornerShape(10.dp)).padding(16.dp)) }
    }
}


