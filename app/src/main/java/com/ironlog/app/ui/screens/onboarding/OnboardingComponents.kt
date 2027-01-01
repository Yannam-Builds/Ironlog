package com.ironlog.app.ui.screens.onboarding

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.components.rememberWorkoutMotionAllowed
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.settings.drawBottomBorder
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import kotlin.math.roundToInt

/** Setup motion follows the system "Remove animations" switch; the static state carries the same meaning. */
@Composable
internal fun rememberOnboardingMotion(): Boolean = rememberWorkoutMotionAllowed(balancedRendering = true)

internal fun <T> onboardingSpec(motion: Boolean, durationMs: Int = 180): FiniteAnimationSpec<T> =
    if (motion) tween(durationMs) else snap()

/**
 * The one selected-option treatment used across setup, matching Appearance and the Settings chips:
 * a soft accent wash, an accent ring and accent content. Unselected options sit on the card colour.
 */
internal data class OnboardingSelection(
    val wash: Color,
    val border: Color,
    val content: Color,
    val borderWidth: Dp,
)

@Composable
internal fun onboardingSelection(selected: Boolean): OnboardingSelection {
    val c = useTheme()
    val motion = rememberOnboardingMotion()
    val wash by animateColorAsState(if (selected) c.accentSoft else Color.Transparent, onboardingSpec(motion), label = "selectionWash")
    val border by animateColorAsState(if (selected) c.accent else c.cardBorder, onboardingSpec(motion), label = "selectionBorder")
    val content by animateColorAsState(if (selected) c.accent else c.subtext, onboardingSpec(motion), label = "selectionContent")
    return OnboardingSelection(wash, border, content, if (selected) 1.5.dp else 1.dp)
}

internal fun Modifier.onboardingSelectionSurface(selection: OnboardingSelection, base: Color, shape: Shape): Modifier =
    clip(shape).background(base).background(selection.wash).border(selection.borderWidth, selection.border, shape)

@Composable
fun OnboardingScrollablePage(
    modifier: Modifier = Modifier,
    backgroundColor: Color = useTheme().bg,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor),
    ) {
        val layout = onboardingContentLayoutSpec(
            widthDp = maxWidth.value.roundToInt(),
            fontScale = LocalDensity.current.fontScale,
        )
        val inlineFooter = maxHeight < 340.dp || (LocalDensity.current.fontScale >= 1.7f && maxHeight < 480.dp)
        Column(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .appPadding(
                        start = layout.horizontalPaddingDp.dp,
                        top = layout.topPaddingDp.dp,
                        end = layout.horizontalPaddingDp.dp,
                        bottom = if (footer != null && !inlineFooter) 16.dp else layout.bottomPaddingDp.dp,
                    ),
                horizontalAlignment = horizontalAlignment,
                verticalArrangement = verticalArrangement,
            ) {
                content()
                if (inlineFooter && footer != null) {
                    Spacer(Modifier.height(appGapDp(16.dp)))
                    footer()
                }
            }
            if (!inlineFooter && footer != null) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(useTheme().bg)
                        .appPadding(horizontal = layout.horizontalPaddingDp.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    content = footer,
                )
            }
        }
    }
}

@Composable
fun OnboardingPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = useTheme()
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.textOnAccent),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
    }
}

/** The quieter footer action: same width and height as the primary pill, no fill. */
@Composable
fun OnboardingSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(text, color = useTheme().subtext, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * A radio option. The radio is centred on the title line, and the eyebrow, description and meta lines
 * share the title's left edge so every option on every page lines up the same way.
 */
@Composable
fun OnboardingChoiceCard(
    selected: Boolean,
    onClick: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    description: String? = null,
    meta: String? = null,
    enabled: Boolean = true,
) {
    val c = useTheme()
    val shape = RoundedCornerShape(IronLogRadius.lg.dp)
    val selection = onboardingSelection(selected)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .onboardingSelectionSurface(selection, c.card, shape)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .appPadding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = appSpacedBy(2.dp),
    ) {
        if (eyebrow != null) {
            OnboardingEyebrow(eyebrow, color = c.accent, modifier = Modifier.padding(start = ChoiceTextInset))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = selected,
                onClick = null,
                enabled = enabled,
                colors = RadioButtonDefaults.colors(selectedColor = c.accent, unselectedColor = c.muted),
                modifier = Modifier.size(ChoiceRadioSize),
            )
            Spacer(Modifier.width(ChoiceTextInset - ChoiceRadioSize))
            Text(
                title,
                color = c.text,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (description != null) {
            Text(description, color = c.subtext, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = ChoiceTextInset))
        }
        if (meta != null) {
            Text(meta, color = c.muted, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = ChoiceTextInset, top = 2.dp))
        }
    }
}

private val ChoiceRadioSize = 24.dp
private val ChoiceTextInset = 36.dp

@Composable
fun OnboardingPageHeader(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    alignment: TextAlign = TextAlign.Start,
) {
    val c = useTheme()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = appSpacedBy(6.dp)) {
        Text(
            title,
            color = c.text,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = alignment,
            modifier = Modifier.fillMaxWidth().semantics { heading() },
        )
        Text(
            body,
            color = c.subtext,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = alignment,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Settings' section label: small, tracked, uppercase. */
@Composable
fun OnboardingEyebrow(text: String, modifier: Modifier = Modifier, color: Color = useTheme().muted) {
    Text(
        text.uppercase(),
        color = color,
        fontSize = IronLogType.eyebrow.fontSize.sp,
        fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
        letterSpacing = 0.sp,
        modifier = modifier,
    )
}

/** A Settings section card: tracked label, optional caption, then rows separated by hairlines. */
@Composable
fun OnboardingSection(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = useTheme()
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = c.card,
        shape = RoundedCornerShape(IronLogRadius.xl.dp),
        border = BorderStroke(1.dp, c.cardBorder),
    ) {
        Column(Modifier.appPadding(16.dp)) {
            OnboardingEyebrow(title, modifier = Modifier.semantics { heading() })
            if (!caption.isNullOrBlank()) {
                Spacer(Modifier.height(appGapDp(4.dp)))
                Text(caption, color = c.subtext, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(appGapDp(6.dp)))
            content()
        }
    }
}

/**
 * A Settings row: title, optional plain-language description, optional status, and a trailing value or
 * chevron. Rows inside a section are separated by the same hairline Settings uses.
 */
@Composable
fun OnboardingRow(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    status: String? = null,
    statusColor: Color = useTheme().accent,
    value: String? = null,
    valueColor: Color = useTheme().text,
    divider: Boolean = true,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = useTheme()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(
                if (onClick != null) Modifier.clickable(enabled = enabled, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
                else Modifier
            )
            .appPadding(vertical = 10.dp)
            .then(if (divider) Modifier.drawBottomBorder(c.faint) else Modifier),
        horizontalArrangement = appSpacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = appSpacedBy(2.dp)) {
            Text(title, color = if (enabled) c.text else c.muted,
                fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.Bold)
            if (description != null) {
                Text(description, color = c.subtext,
                    fontSize = IronLogType.meta.fontSize.sp, lineHeight = IronLogType.meta.lineHeight.sp)
            }
            if (!status.isNullOrBlank()) {
                Text(status, color = statusColor, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (value != null) {
            Text(value, color = valueColor, fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis,
                // Half the row, right-aligned: the label keeps its line at large text and chevrons stay in one column.
                modifier = Modifier.weight(1f))
        }
        when {
            trailing != null -> trailing()
            onClick != null -> Icon(Icons.Filled.ChevronRight, contentDescription = null,
                tint = if (enabled) c.muted else c.faint)
        }
    }
}

/** A two-or-three way choice drawn as segments, using the shared selection treatment. */
@Composable
fun <T> OnboardingSegmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = useTheme()
    val shape = RoundedCornerShape(IronLogRadius.md.dp)
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val active = value == selected
            val selection = onboardingSelection(active)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .onboardingSelectionSurface(selection, c.surface, shape)
                    .selectable(active, role = Role.RadioButton, onClick = { onSelect(value) })
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            ) {
                Text(label, color = selection.content, style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
fun OnboardingInfoBanner(text: String, modifier: Modifier = Modifier) {
    val c = useTheme()
    Surface(modifier = modifier, color = c.surface, shape = MaterialTheme.shapes.medium) {
        Text(text, modifier = Modifier.appPadding(12.dp), color = c.subtext,
            style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * The shared setup header: Back, the stage name, a plain "Step 2 of 9", and one segment per step.
 * Finished steps are filled, the current one fills in as you arrive, later ones stay as track.
 */
@Composable
fun OnboardingFlowHeader(
    title: String,
    step: Int,
    totalSteps: Int,
    backEnabled: Boolean,
    motion: Boolean,
    onBack: () -> Unit,
) {
    val c = useTheme()
    Column(
        Modifier
            .fillMaxWidth()
            .appPadding(start = 4.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.IconButton(onClick = onBack, enabled = backEnabled) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Previous setup step",
                    tint = if (backEnabled) c.accent else c.faint,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = c.text,
                    fontSize = IronLogType.section.fontSize.sp,
                    fontWeight = FontWeight(IronLogType.section.fontWeight),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                Text("Step $step of $totalSteps", color = c.muted, fontSize = IronLogType.meta.fontSize.sp, maxLines = 1)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 6.dp)
                .semantics {
                    contentDescription = "Setup progress"
                    progressBarRangeInfo = ProgressBarRangeInfo(step.toFloat(), 0f..totalSteps.toFloat(), totalSteps)
                },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(totalSteps) { index ->
                val fill by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (index < step) 1f else 0f,
                    animationSpec = onboardingSpec(motion, 260),
                    label = "progressSegment$index",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(c.cardBorder),
                ) {
                    Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(c.accent))
                }
            }
        }
    }
}
