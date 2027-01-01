package com.ironlog.app.ui.screens.onboarding.steps

import androidx.core.net.toUri
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.domain.intelligence.CloudAiEngine
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.onboarding.OnboardingChoiceCard
import com.ironlog.app.ui.screens.onboarding.OnboardingConfig
import com.ironlog.app.ui.screens.onboarding.OnboardingEyebrow
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingPrimaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.screens.onboarding.OnboardingSecondaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingSection
import com.ironlog.app.ui.screens.onboarding.onboardingSpec
import com.ironlog.app.ui.screens.onboarding.rememberOnboardingMotion
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appCardSpacedBy
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coaching is a two-way choice. On-device is the default and needs nothing; the cloud form only appears
 * once the athlete picks it, so the local path never reads like an unfinished form.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Step6AiAbilities(
    cloudApiKey: String,
    cloudModelName: String,
    cloudProvider: String,
    cloudBaseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onProviderChange: (provider: String, defaultModel: String) -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    cloudActive: Boolean = false,
) {
    val c = useTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val motion = rememberOnboardingMotion()
    var useCloud by rememberSaveable { mutableStateOf(cloudActive || cloudApiKey.isNotBlank()) }
    var keyVisible by remember { mutableStateOf(false) }
    var showProviderSheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var loadingModels by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var remoteModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }

    val provider = OnboardingConfig.providerFor(cloudProvider)
    val effectiveBaseUrl = if (provider == OnboardingConfig.AiProvider.CUSTOM) cloudBaseUrl.trim() else provider.baseUrl
    val presetModels = OnboardingConfig.modelsFor(provider)
    val modelOptions = remember(provider, remoteModels) {
        (remoteModels + presetModels.map { it.modelId }).distinct()
    }
    val selectedModel = cloudModelName.ifBlank { OnboardingConfig.defaultModelFor(provider) }
    val latestConfig by rememberUpdatedState(listOf(cloudProvider, effectiveBaseUrl, selectedModel, cloudApiKey))
    LaunchedEffect(cloudProvider, effectiveBaseUrl, cloudApiKey) {
        remoteModels = emptyList()
        status = null
        loadingModels = false
        verifying = false
    }
    LaunchedEffect(selectedModel) { verifying = false; loadingModels = false; status = null }

    val cloudReady = cloudApiKey.isNotBlank() && effectiveBaseUrl.isNotBlank() && selectedModel.isNotBlank() &&
        !verifying && !loadingModels

    OnboardingScrollablePage(
        modifier = Modifier.imePadding(),
        footer = {
            if (useCloud) {
                OnboardingPrimaryButton(text = "Save cloud setup", onClick = onNext, enabled = cloudReady)
                OnboardingSecondaryButton(text = "Continue with on-device coaching", onClick = onSkip)
            } else {
                OnboardingPrimaryButton(text = "Continue with on-device coaching", onClick = onSkip)
            }
        },
    ) {
        OnboardingPageHeader(
            title = "Where should coaching run?",
            body = "Recovery checks and workout suggestions always run on this phone. A cloud provider is optional and only drafts or reviews plans.",
        )
        Spacer(Modifier.height(appGapDp(20.dp)))
        Column(Modifier.selectableGroup(), verticalArrangement = appCardSpacedBy(10.dp)) {
            OnboardingChoiceCard(
                selected = !useCloud,
                onClick = { useCloud = false },
                title = "On this device",
                description = "Works offline. Your training data stays on this phone.",
            )
            OnboardingChoiceCard(
                selected = useCloud,
                onClick = { useCloud = true },
                title = "Add a cloud provider",
                description = "Uses your own API key. Plan requests go to the provider you choose.",
            )
        }

        AnimatedVisibility(
            visible = useCloud,
            enter = if (motion) expandVertically() + fadeIn() else fadeIn(onboardingSpec(false)),
            exit = if (motion) shrinkVertically() + fadeOut() else fadeOut(onboardingSpec(false)),
        ) {
            Column {
                Spacer(Modifier.height(appGapDp(12.dp)))
                OnboardingSection(
                    title = "Cloud provider",
                    caption = "Pick a provider and model you already have access to. Your key is stored securely on this device.",
                ) {
                    Spacer(Modifier.height(appGapDp(6.dp)))
                    FieldLabel("Provider")
                    SelectorField(provider.displayName) { showProviderSheet = true }

                    Spacer(Modifier.height(appGapDp(12.dp)))
                    if (provider == OnboardingConfig.AiProvider.CUSTOM) {
                        OutlinedTextField(
                            value = cloudBaseUrl, onValueChange = onBaseUrlChange,
                            label = { Text("Base URL") }, placeholder = { Text("https://your-provider.example/v1") },
                            singleLine = true, colors = onboardingTextFieldColors(),
                            shape = RoundedCornerShape(IronLogRadius.md.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        FieldLabel("Base URL")
                        Surface(
                            color = c.surface,
                            shape = RoundedCornerShape(IronLogRadius.md.dp),
                            border = BorderStroke(1.dp, c.cardBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(effectiveBaseUrl, color = c.subtext, fontSize = IronLogType.body.fontSize.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(14.dp))
                        }
                    }

                    Spacer(Modifier.height(appGapDp(12.dp)))
                    FieldLabel("API key")
                    OutlinedTextField(
                        value = cloudApiKey,
                        onValueChange = onApiKeyChange,
                        placeholder = { Text("Paste your key here") },
                        singleLine = true,
                        visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { keyVisible = !keyVisible }) {
                                Icon(
                                    imageVector = if (keyVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (keyVisible) "Hide key" else "Show key",
                                    tint = c.subtext,
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = onboardingTextFieldColors(),
                        shape = RoundedCornerShape(IronLogRadius.md.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (provider == OnboardingConfig.AiProvider.GEMINI) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.Button) {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, OnboardingConfig.AI_STUDIO_URL.toUri()))
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = appSpacedBy(6.dp),
                        ) {
                            Text("Get a Gemini API key", color = c.accent, fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.Bold)
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                        }
                    }

                    Spacer(Modifier.height(appGapDp(12.dp)))
                    FieldLabel("Model")
                    if (provider == OnboardingConfig.AiProvider.CUSTOM) {
                        OutlinedTextField(
                            value = cloudModelName, onValueChange = onModelChange,
                            label = { Text("Model ID") }, singleLine = true, colors = onboardingTextFieldColors(),
                            shape = RoundedCornerShape(IronLogRadius.md.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        SelectorField(selectedModel) {
                            remoteModels = (remoteModels + presetModels.map { it.modelId }).distinct()
                            showModelSheet = true
                        }
                    }

                    Spacer(Modifier.height(appGapDp(12.dp)))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        PillButton(
                            text = "Load models",
                            busy = loadingModels,
                            enabled = cloudApiKey.isNotBlank() && effectiveBaseUrl.isNotBlank() && !loadingModels,
                            modifier = Modifier.weight(1f),
                        ) {
                            scope.launch {
                                loadingModels = true
                                status = null
                                val requestConfig = listOf(cloudProvider, effectiveBaseUrl, selectedModel, cloudApiKey)
                                val result = withContext(Dispatchers.IO) {
                                    CloudAiEngine.fetchModels(effectiveBaseUrl, cloudApiKey.trim(), provider.apiFormat)
                                }
                                if (latestConfig != requestConfig) return@launch
                                loadingModels = false
                                result.onSuccess {
                                    remoteModels = it
                                    showModelSheet = true
                                    status = "Loaded ${it.size} models."
                                }.onFailure {
                                    status = it.message ?: "Could not load models."
                                }
                            }
                        }
                        PillButton(
                            text = if (verifying) "Checking…" else "Verify",
                            busy = false,
                            enabled = cloudApiKey.isNotBlank() && selectedModel.isNotBlank() && effectiveBaseUrl.isNotBlank() && !verifying,
                            modifier = Modifier.weight(1f),
                        ) {
                            scope.launch {
                                verifying = true
                                status = null
                                val requestConfig = listOf(cloudProvider, effectiveBaseUrl, selectedModel, cloudApiKey)
                                val result = withContext(Dispatchers.IO) {
                                    CloudAiEngine.verify(effectiveBaseUrl, cloudApiKey.trim(), selectedModel, provider.apiFormat)
                                }
                                if (latestConfig != requestConfig) return@launch
                                verifying = false
                                status = result.fold(
                                    onSuccess = { "Verified. Cloud AI will be ready after onboarding." },
                                    onFailure = { it.message ?: "Verification failed." },
                                )
                            }
                        }
                    }
                    status?.let {
                        Spacer(Modifier.height(appGapDp(10.dp)))
                        Text(it, color = if (it.startsWith("Loaded") || it.startsWith("Verified")) c.success else c.danger,
                            fontSize = IronLogType.meta.fontSize.sp)
                    }
                    if (cloudApiKey.isBlank()) {
                        Spacer(Modifier.height(appGapDp(10.dp)))
                        Text("Add a key to save cloud setup.", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    }
                }
            }
        }
    }

    if (showModelSheet) {
        ChoiceSheet(
            title = "Choose model",
            options = modelOptions,
            selected = selectedModel,
            label = { it },
            onPick = { onModelChange(it); showModelSheet = false },
            onDismiss = { showModelSheet = false },
            lazy = true,
        )
    }
    if (showProviderSheet) {
        ChoiceSheet(
            title = "Choose provider",
            options = OnboardingConfig.AiProvider.entries.toList(),
            selected = provider,
            label = { it.displayName },
            onPick = { item ->
                onProviderChange(item.key, OnboardingConfig.defaultModelFor(item))
                remoteModels = emptyList()
                status = null
                showProviderSheet = false
            },
            onDismiss = { showProviderSheet = false },
            lazy = false,
        )
    }
}

@Composable
private fun FieldLabel(text: String) {
    OnboardingEyebrow(text, modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
private fun SelectorField(value: String, onClick: () -> Unit) {
    val c = useTheme()
    Surface(
        color = c.surface,
        shape = RoundedCornerShape(IronLogRadius.md.dp),
        border = BorderStroke(1.dp, c.cardBorder),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(value, color = c.text, fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(appGapDp(12.dp)))
            Text("Change", color = c.accent, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PillButton(text: String, busy: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = useTheme()
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = CircleShape,
        border = BorderStroke(1.dp, if (enabled) c.accentBorder else c.cardBorder),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.accent)
        else Text(text, color = if (enabled) c.accent else c.muted, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceSheet(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    lazy: Boolean,
) {
    val c = useTheme()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.card,
    ) {
        Text(title, color = c.text, fontSize = IronLogType.title.fontSize.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.appPadding(horizontal = 24.dp, vertical = 12.dp))
        val row: @Composable (T) -> Unit = { item ->
            val active = item == selected
            Surface(
                color = if (active) c.accentSoft else c.surface,
                shape = RoundedCornerShape(IronLogRadius.lg.dp),
                border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) c.accent else c.cardBorder),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.RadioButton) { onPick(item) },
            ) {
                Text(label(item), color = if (active) c.accent else c.text, fontSize = IronLogType.body.fontSize.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(16.dp))
            }
        }
        if (lazy) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(360.dp).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { items(options) { row(it) } }
        } else {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { row(it) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun onboardingTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = useTheme().accent,
    unfocusedBorderColor = useTheme().cardBorder,
    focusedTextColor = useTheme().text,
    unfocusedTextColor = useTheme().text,
    focusedContainerColor = useTheme().surface,
    unfocusedContainerColor = useTheme().surface,
    cursorColor = useTheme().accent,
    focusedPlaceholderColor = useTheme().muted,
    unfocusedPlaceholderColor = useTheme().muted,
    focusedLabelColor = useTheme().accent,
    unfocusedLabelColor = useTheme().subtext,
    errorBorderColor = MaterialTheme.colorScheme.error,
)
