package com.ironlog.app.ui.screens.onboarding.steps

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.onboarding.OnboardingPageHeader
import com.ironlog.app.ui.screens.onboarding.OnboardingPrimaryButton
import com.ironlog.app.ui.screens.onboarding.OnboardingScrollablePage
import com.ironlog.app.ui.screens.onboarding.OnboardingSection
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appGapDp

private const val NICKNAME_MAX = 30

@Composable
fun Step2Registration(
    userName: String,
    onUserNameChange: (String) -> Unit,
    onNext: () -> Unit,
) {
    val c = useTheme()
    val focus = LocalFocusManager.current
    val continueSetup = { focus.clearFocus(); onNext() }
    OnboardingScrollablePage(
        modifier = Modifier.imePadding(),
        footer = {
            OnboardingPrimaryButton(
                text = if (userName.isBlank()) "Continue as Athlete" else "Continue",
                onClick = continueSetup,
            )
        },
    ) {
        OnboardingPageHeader(
            title = "What should we call you?",
            body = "Shown on Home and your training summaries. You can change it anytime in Settings.",
        )
        Spacer(Modifier.height(appGapDp(20.dp)))
        OnboardingSection(title = "Profile") {
            Spacer(Modifier.height(appGapDp(4.dp)))
            OutlinedTextField(
                value = userName,
                onValueChange = { if (it.length <= NICKNAME_MAX) onUserNameChange(it) },
                label = { Text("Nickname") },
                placeholder = { Text("Athlete", color = c.muted) },
                supportingText = {
                    Text(
                        if (userName.isBlank()) "Optional. Leave blank to use Athlete." else "${userName.length}/$NICKNAME_MAX",
                        color = c.subtext,
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.accent,
                    unfocusedBorderColor = c.cardBorder,
                    focusedLabelColor = c.accent,
                    unfocusedLabelColor = c.subtext,
                    cursorColor = c.accent,
                    focusedTextColor = c.text,
                    unfocusedTextColor = c.text,
                    focusedContainerColor = c.surface,
                    unfocusedContainerColor = c.surface,
                ),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { continueSetup() }),
                shape = RoundedCornerShape(IronLogRadius.md.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
