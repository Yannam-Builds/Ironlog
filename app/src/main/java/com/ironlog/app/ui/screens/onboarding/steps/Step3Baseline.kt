package com.ironlog.app.ui.screens.onboarding.steps

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.onboarding.InfiniteNumberWheelSheet
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingPrimaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.screens.onboarding.OnboardingSection
import com.ironlog.app.ui.screens.onboarding.OnboardingSegmented
import com.ironlog.app.ui.screens.onboarding.OnboardingTrainingProfilePreview
import com.ironlog.app.ui.screens.onboarding.baselinePickerFieldLayoutSpec
import com.ironlog.app.ui.screens.onboarding.onboardingRunBenchmarkLabel
import com.ironlog.app.ui.screens.onboarding.onboardingWeightLabel
import com.ironlog.app.ui.screens.onboarding.onboardingWeightPickerInitial
import com.ironlog.app.ui.screens.onboarding.rememberOnboardingMotion
import com.ironlog.app.ui.screens.settings.drawBottomBorder
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appCardSpacedBy
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import java.time.Year

private data class PickerSpec(
    val key: String,
    val title: String,
    val values: List<Int>,
    val selected: Int,
    val labelFor: (Int) -> String,
    val onSelect: (Int) -> Unit,
)

/** How a baseline value reached the form. Only [Entered] values are the athlete's own claim. */
private enum class FieldState { Entered, Default, Empty }

private const val DEFAULT_BIRTH_YEAR = 2000
private const val DEFAULT_TRAINING_DAYS = 3

@Composable
fun Step3Baseline(
    yearOfBirth: Int,
    weightUnit: String,
    onWeightUnitChange: (String) -> Unit,
    bodyweightKg: Int,
    trainingAgeMonths: Int,
    historicalTrainingDaysPerWeek: Int,
    hasPastTraining: Boolean,
    hasGymAccess: Boolean,
    pushups: Int,
    pullups: Int,
    benchKg: Int,
    latPulldownKg: Int,
    mileRunSeconds: Int,
    onYearOfBirthChange: (Int) -> Unit,
    onBodyweightChange: (Int) -> Unit,
    onTrainingAgeChange: (Int) -> Unit,
    onHistoricalTrainingDaysPerWeekChange: (Int) -> Unit,
    onPastTrainingChange: (Boolean) -> Unit,
    onGymAccessChange: (Boolean) -> Unit,
    onPushupsChange: (Int) -> Unit,
    onPullupsChange: (Int) -> Unit,
    onBenchChange: (Int) -> Unit,
    onLatPulldownChange: (Int) -> Unit,
    onMileRunChange: (Int) -> Unit,
    profilePreview: OnboardingTrainingProfilePreview,
    onNext: () -> Unit,
) {
    var picker by remember { mutableStateOf<PickerSpec?>(null) }
    // Comma-joined keys of rows the athlete confirmed in a picker; display only, nothing here is saved.
    var touched by rememberSaveable { mutableStateOf("") }
    var showMovementChecks by rememberSaveable {
        mutableStateOf(pushups > 0 || pullups > 0 || benchKg > 0 || latPulldownKg > 0 || mileRunSeconds > 0)
    }
    fun isTouched(key: String) = key in touched.split(',')
    fun open(spec: PickerSpec) {
        picker = spec.copy(onSelect = { value ->
            if (!isTouched(spec.key)) touched = if (touched.isEmpty()) spec.key else "$touched,${spec.key}"
            spec.onSelect(value)
        })
    }

    OnboardingScrollablePage(footer = { OnboardingPrimaryButton("Continue", onNext) }) {
        OnboardingPageHeader(
            title = "Training baseline",
            body = "Used for your first weight and recovery suggestions. Everything here is optional, and your logged workouts refine these estimates.",
        )
        Spacer(Modifier.height(appGapDp(20.dp)))

        Column(verticalArrangement = appCardSpacedBy(12.dp)) {
            OnboardingSection(
                title = "About you",
                caption = "Tap a row to change it. Rows marked Default keep the suggested value.",
            ) {
                SegmentRow("Weight unit") {
                    OnboardingSegmented(
                        options = listOf("kg" to "KG", "lbs" to "LBS"),
                        selected = weightUnit,
                        onSelect = onWeightUnitChange,
                    )
                }
                PickerField(
                    label = "Birth year",
                    value = "$yearOfBirth · ${ageFromBirthYear(yearOfBirth)} yrs",
                    state = if (isTouched("year") || yearOfBirth != DEFAULT_BIRTH_YEAR) FieldState.Entered else FieldState.Default,
                ) {
                    open(PickerSpec(
                        key = "year",
                        title = "Birth year",
                        values = ((Year.now().value - 90)..(Year.now().value - 13)).toList().reversed(),
                        selected = yearOfBirth,
                        labelFor = { it.toString() },
                        onSelect = onYearOfBirthChange,
                    ))
                }
                PickerField(
                    label = "Body weight",
                    value = onboardingWeightLabel(bodyweightKg, weightUnit),
                    state = if (bodyweightKg > 0) FieldState.Entered else FieldState.Empty,
                ) {
                    open(PickerSpec(
                        key = "weight",
                        title = "Body weight",
                        values = (30..250).toList(),
                        selected = onboardingWeightPickerInitial(bodyweightKg, 70),
                        labelFor = { onboardingWeightLabel(it, weightUnit) },
                        onSelect = onBodyweightChange,
                    ))
                }
                PickerField(
                    label = "Training age",
                    value = formatTrainingAge(trainingAgeMonths),
                    state = if (isTouched("age") || trainingAgeMonths > 0) FieldState.Entered else FieldState.Default,
                ) {
                    open(PickerSpec(
                        key = "age",
                        title = "Training age",
                        values = trainingAgeValues(),
                        selected = onboardingWeightPickerInitial(trainingAgeMonths, 6),
                        labelFor = ::formatTrainingAge,
                        onSelect = onTrainingAgeChange,
                    ))
                }
                PickerField(
                    label = "Usual training days",
                    value = formatHistoricalTrainingDays(historicalTrainingDaysPerWeek),
                    state = if (isTouched("days") || historicalTrainingDaysPerWeek != DEFAULT_TRAINING_DAYS) FieldState.Entered else FieldState.Default,
                    divider = false,
                ) {
                    open(PickerSpec(
                        key = "days",
                        title = "Usual training days",
                        values = (1..7).toList(),
                        selected = historicalTrainingDaysPerWeek,
                        labelFor = ::formatHistoricalTrainingDays,
                        onSelect = onHistoricalTrainingDaysPerWeekChange,
                    ))
                }
            }

            OnboardingSection(title = "Training background") {
                SegmentRow("Logged workouts before") {
                    OnboardingSegmented(listOf(false to "No", true to "Yes"), hasPastTraining, onPastTrainingChange)
                }
                SegmentRow("Gym equipment access", divider = false) {
                    OnboardingSegmented(listOf(false to "No", true to "Yes"), hasGymAccess, onGymAccessChange)
                }
            }

            OnboardingSection(
                title = "Movement checks · optional",
                caption = "Recent best efforts give a more tailored start. Skip them and verified workouts calibrate you instead.",
            ) {
                ExpandRow(
                    label = if (showMovementChecks) "Hide movement checks" else "Add movement checks",
                    expanded = showMovementChecks,
                    onToggle = { showMovementChecks = !showMovementChecks },
                )
                Expandable(showMovementChecks) {
                    Column {
                        PickerField("Pushups", repsLabel(pushups), if (pushups > 0) FieldState.Entered else FieldState.Empty) {
                            open(PickerSpec("pushups", "Pushups", (0..120).toList(), pushups, ::repsLabel, onPushupsChange))
                        }
                        PickerField("Pullups", repsLabel(pullups), if (pullups > 0) FieldState.Entered else FieldState.Empty) {
                            open(PickerSpec("pullups", "Pullups", (0..40).toList(), pullups, ::repsLabel, onPullupsChange))
                        }
                        PickerField(
                            label = onboardingRunBenchmarkLabel(weightUnit),
                            value = formatMileRun(mileRunSeconds),
                            state = if (mileRunSeconds > 0) FieldState.Entered else FieldState.Empty,
                            divider = hasGymAccess,
                        ) {
                            open(PickerSpec(
                                key = "run",
                                title = onboardingRunBenchmarkLabel(weightUnit),
                                values = listOf(0) + (240..900 step 15).toList(),
                                selected = mileRunSeconds,
                                labelFor = ::formatMileRun,
                                onSelect = onMileRunChange,
                            ))
                        }
                        if (hasGymAccess) {
                            PickerField("Bench press", liftLabel(benchKg, weightUnit), if (benchKg > 0) FieldState.Entered else FieldState.Empty) {
                                open(PickerSpec("bench", "Bench press", (0..220 step 5).toList(), benchKg, { liftLabel(it, weightUnit) }, onBenchChange))
                            }
                            PickerField("Lat pulldown", liftLabel(latPulldownKg, weightUnit), if (latPulldownKg > 0) FieldState.Entered else FieldState.Empty, divider = false) {
                                open(PickerSpec("lat", "Lat pulldown", (0..220 step 5).toList(), latPulldownKg, { liftLabel(it, weightUnit) }, onLatPulldownChange))
                            }
                        }
                    }
                }
            }

            TrainingProfilePreviewCard(preview = profilePreview)
        }
    }

    picker?.let { active ->
        InfiniteNumberWheelSheet(
            title = active.title,
            values = active.values,
            selected = active.selected,
            labelFor = active.labelFor,
            onConfirm = active.onSelect,
            onDismiss = { picker = null },
        )
    }
}

@Composable
private fun PickerField(
    label: String,
    value: String,
    state: FieldState,
    divider: Boolean = true,
    onClick: () -> Unit,
) {
    val c = useTheme()
    val layout = remember { baselinePickerFieldLayoutSpec() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClickLabel = "Change $label", onClick = onClick)
            .semantics { stateDescription = state.spoken() }
            .padding(vertical = 8.dp)
            .then(if (divider) Modifier.drawBottomBorder(c.faint) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = c.text,
            fontSize = IronLogType.body.fontSize.sp,
            maxLines = layout.labelMaxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(layout.labelWeight),
        )
        Row(
            modifier = Modifier.weight(layout.valueWeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(
                    value,
                    color = if (state == FieldState.Entered) c.text else c.muted,
                    fontSize = IronLogType.body.fontSize.sp,
                    fontWeight = if (state == FieldState.Entered) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.End,
                    maxLines = layout.valueMaxLines,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state == FieldState.Default) {
                    Text("Default", color = c.muted, fontSize = IronLogType.meta.fontSize.sp, maxLines = 1)
                }
            }
            Spacer(Modifier.width(appGapDp(8.dp)))
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = c.muted)
        }
    }
}

private fun FieldState.spoken(): String = when (this) {
    FieldState.Entered -> "Entered"
    FieldState.Default -> "Default value"
    FieldState.Empty -> "Not provided"
}

@Composable
private fun SegmentRow(label: String, divider: Boolean = true, control: @Composable () -> Unit) {
    val c = useTheme()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(vertical = 6.dp)
            .then(if (divider) Modifier.drawBottomBorder(c.faint) else Modifier),
        horizontalArrangement = appSpacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = c.text, fontSize = IronLogType.body.fontSize.sp, modifier = Modifier.weight(1f))
        Row(Modifier.width(132.dp)) { control() }
    }
}

@Composable
private fun ExpandRow(label: String, expanded: Boolean, onToggle: () -> Unit) {
    val c = useTheme()
    val motion = rememberOnboardingMotion()
    val turn by animateFloatAsState(if (expanded) 180f else 0f,
        com.ironlog.app.ui.screens.onboarding.onboardingSpec(motion, 200), label = "expandChevron")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = c.accent, fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f))
        Icon(Icons.Filled.ExpandMore, contentDescription = null, tint = c.accent, modifier = Modifier.rotate(turn))
    }
}

@Composable
private fun Expandable(visible: Boolean, content: @Composable () -> Unit) {
    val motion = rememberOnboardingMotion()
    AnimatedVisibility(
        visible = visible,
        enter = if (motion) expandVertically() + fadeIn() else fadeIn(com.ironlog.app.ui.screens.onboarding.onboardingSpec(false)),
        exit = if (motion) shrinkVertically() + fadeOut() else fadeOut(com.ironlog.app.ui.screens.onboarding.onboardingSpec(false)),
    ) { content() }
}

@Composable
private fun TrainingProfilePreviewCard(preview: OnboardingTrainingProfilePreview) {
    val c = useTheme()
    var expanded by rememberSaveable { mutableStateOf(false) }
    OnboardingSection(title = "Training profile preview") {
        Spacer(Modifier.height(appGapDp(2.dp)))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("Provisional profile rank", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                Text(preview.provisionalRankLabel, color = c.text, fontSize = IronLogType.title.fontSize.sp,
                    fontWeight = FontWeight.SemiBold)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Self-reported estimate", color = c.muted, fontSize = IronLogType.micro.fontSize.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 0.sp, maxLines = 1)
                Text("Level ${preview.seededLevel}", color = c.subtext, fontSize = IronLogType.body.fontSize.sp,
                    fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(appGapDp(4.dp)))
        Text(
            "Estimated from ${preview.estimatedLifetimeSessions} lifetime sessions using your training age, weekly rhythm, and movement checks.",
            color = c.subtext,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(appGapDp(4.dp)))
        ExpandRow(
            label = if (expanded) "Hide estimate details" else "Show estimate details",
            expanded = expanded,
            onToggle = { expanded = !expanded },
        )
        Expandable(expanded) {
            Column(verticalArrangement = appSpacedBy(10.dp)) {
                Column {
                    ProfilePreviewRow("Training age", preview.experienceLabel)
                    ProfilePreviewRow("Usual rhythm", preview.weeklyRhythmLabel)
                    ProfilePreviewRow("History", preview.historyLabel)
                    ProfilePreviewRow("Equipment", preview.equipmentLabel)
                    ProfilePreviewRow("Calibration", preview.calibrationLabel)
                }
                preview.estimatedStats.entries.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label, value) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(c.surface, RoundedCornerShape(12.dp))
                                    .appPadding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(label, color = c.muted, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(value.toString(), color = c.text, fontSize = IronLogType.section.fontSize.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Column(verticalArrangement = appSpacedBy(4.dp)) {
                    Text("Baseline estimate", color = c.text, fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.Bold)
                    Text("Level ${preview.seededLevel} · ${preview.seededXp} XP", color = c.subtext,
                        fontSize = IronLogType.meta.fontSize.sp)
                    Text("Supported starting badges", color = c.muted, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp))
                    Text(
                        preview.supportedBadgeLabels.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                            ?: "No exposure milestone badges yet",
                        color = c.subtext,
                        fontSize = IronLogType.meta.fontSize.sp,
                        lineHeight = IronLogType.meta.lineHeight.sp,
                    )
                }
            }
        }
        Spacer(Modifier.height(appGapDp(8.dp)))
        Text(
            "Self-reported onboarding rewards use reduced trust. Verified workouts refine and build on every signal and add proof XP without duplicating this baseline; action badges still require matching evidence.",
            color = c.muted,
            fontSize = IronLogType.meta.fontSize.sp,
            lineHeight = IronLogType.meta.lineHeight.sp,
        )
    }
}

@Composable
private fun ProfilePreviewRow(label: String, value: String) {
    val c = useTheme()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, color = c.subtext, fontSize = IronLogType.meta.fontSize.sp, modifier = Modifier.weight(0.42f))
        Spacer(Modifier.width(appGapDp(12.dp)))
        Text(
            value,
            color = c.text,
            fontSize = IronLogType.meta.fontSize.sp,
            lineHeight = IronLogType.meta.lineHeight.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.58f),
        )
    }
}

private fun ageFromBirthYear(year: Int): Int = (Year.now().value - year).coerceIn(13, 90)

private fun trainingAgeValues(): List<Int> =
    (0..24).toList() + (30..120 step 6).toList() + (132..360 step 12).toList()

private fun formatTrainingAge(months: Int): String = when {
    months <= 0 -> "New"
    months < 12 -> "$months mo"
    months % 12 == 0 -> "${months / 12} yr"
    else -> "${months / 12}y ${months % 12}m"
}

private fun formatHistoricalTrainingDays(days: Int): String =
    if (days == 1) "1 day / week" else "$days days / week"

private fun repsLabel(reps: Int): String = if (reps <= 0) "Not tested" else "$reps reps"

private fun liftLabel(kg: Int, unit: String): String = if (kg <= 0) "Not tested" else onboardingWeightLabel(kg, unit)

private fun formatMileRun(seconds: Int): String {
    if (seconds <= 0) return "Not tested"
    val min = seconds / 60
    val sec = seconds % 60
    return "%d:%02d".format(min, sec)
}
