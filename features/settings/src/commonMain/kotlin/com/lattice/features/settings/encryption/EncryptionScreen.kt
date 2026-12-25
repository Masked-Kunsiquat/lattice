package com.lattice.features.settings.encryption

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.ui.components.PinnedSaveBar
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.components.StatusLine
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.platform.PrivateScreen
import com.lattice.core.ui.platform.rememberSecretCopy
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.announced
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.encryption_again
import com.lattice.features.settings.resources.encryption_change
import com.lattice.features.settings.resources.encryption_change_explainer
import com.lattice.features.settings.resources.encryption_check
import com.lattice.features.settings.resources.encryption_check_button
import com.lattice.features.settings.resources.encryption_check_explainer
import com.lattice.features.settings.resources.encryption_checking
import com.lattice.features.settings.resources.encryption_choose_password
import com.lattice.features.settings.resources.encryption_code_explainer
import com.lattice.features.settings.resources.encryption_code_only_now
import com.lattice.features.settings.resources.encryption_code_title
import com.lattice.features.settings.resources.encryption_copied
import com.lattice.features.settings.resources.encryption_copy
import com.lattice.features.settings.resources.encryption_current_secret
import com.lattice.features.settings.resources.encryption_forgot_both
import com.lattice.features.settings.resources.encryption_good_to_go
import com.lattice.features.settings.resources.encryption_locking
import com.lattice.features.settings.resources.encryption_missing
import com.lattice.features.settings.resources.encryption_new_code
import com.lattice.features.settings.resources.encryption_new_code_explainer
import com.lattice.features.settings.resources.encryption_new_password
import com.lattice.features.settings.resources.encryption_next
import com.lattice.features.settings.resources.encryption_no_match
import com.lattice.features.settings.resources.encryption_no_reset
import com.lattice.features.settings.resources.encryption_no_reset_detail
import com.lattice.features.settings.resources.encryption_password
import com.lattice.features.settings.resources.encryption_password_hint
import com.lattice.features.settings.resources.encryption_secret
import com.lattice.features.settings.resources.encryption_step
import com.lattice.features.settings.resources.encryption_turn_on
import com.lattice.features.settings.resources.encryption_type_back
import com.lattice.features.settings.resources.encryption_type_back_wrong
import com.lattice.features.settings.resources.encryption_use_code
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What the pages' controls do. */
class EncryptionActions(
    val onSecret: (String) -> Unit,
    val onPassword: (String) -> Unit,
    val onAgain: (String) -> Unit,
    val onTypedBack: (String) -> Unit,
    val onCopy: (String) -> Unit,
    val onGoOn: () -> Unit,
    val onBack: () -> Unit,
)

/**
 * The encryption pages (#195): choosing a password and keeping the recovery code, or giving either to
 * check or change them. [onDone] gets the outcome, [onBack] leaves with nothing changed.
 */
@Composable
fun EncryptionScreen(viewModel: EncryptionViewModel, onDone: (EncryptionResult) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val copy = rememberSecretCopy()
    val autofill = LocalAutofillManager.current
    PrivateScreen()
    LaunchedEffect(state.result) { state.result?.let(onDone) }
    val back = { if (!viewModel.back()) onBack() }
    // Whether anything is typed or being locked decides nothing here: the view model does.
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = true,
        onBackCompleted = back,
    )
    EncryptionContent(
        state = state,
        actions = EncryptionActions(
            onSecret = viewModel::onSecret,
            onPassword = viewModel::onPassword,
            onAgain = viewModel::onAgain,
            onTypedBack = viewModel::onTypedBack,
            onCopy = copy,
            onGoOn = {
                // Only now is the password final: this is when a password manager is asked to save it.
                if (state.step == EncryptionStep.PASSWORD) autofill?.commit()
                viewModel.goOn()
            },
            onBack = back,
        ),
        modifier = modifier,
    )
}

@Composable
internal fun EncryptionContent(state: EncryptionUiState, actions: EncryptionActions, modifier: Modifier = Modifier) {
    when (state.step) {
        EncryptionStep.SECRET -> SecretPage(
            title = stringResource(
                when (state.purpose) {
                    EncryptionPurpose.CHANGE_PASSWORD -> Res.string.encryption_change
                    EncryptionPurpose.NEW_CODE -> Res.string.encryption_new_code
                    else -> Res.string.encryption_check
                },
            ),
            explainer = stringResource(
                when (state.purpose) {
                    EncryptionPurpose.CHANGE_PASSWORD -> Res.string.encryption_change_explainer
                    EncryptionPurpose.NEW_CODE -> Res.string.encryption_new_code_explainer
                    else -> Res.string.encryption_check_explainer
                },
            ),
            label = stringResource(
                when (state.purpose) {
                    EncryptionPurpose.CHANGE_PASSWORD -> Res.string.encryption_current_secret
                    EncryptionPurpose.NEW_CODE -> Res.string.encryption_password
                    else -> Res.string.encryption_secret
                },
            ),
            button = stringResource(if (state.purpose == EncryptionPurpose.CHECK) Res.string.encryption_check_button else Res.string.encryption_next),
            secret = state.secret,
            problem = state.problem?.text(),
            hint = stringResource(Res.string.encryption_forgot_both).takeIf { state.problem != null },
            busy = state.busy,
            onSecret = actions.onSecret,
            onGoOn = actions.onGoOn,
            onBack = actions.onBack,
            backEnabled = !state.busy,
            modifier = modifier,
        )

        EncryptionStep.PASSWORD -> PasswordPage(state, actions, modifier)

        EncryptionStep.CODE -> CodePage(state, actions, modifier)
    }
}

/** One box for a password or a recovery code: also what restoring an encrypted backup asks with. */
@Composable
internal fun SecretPage(
    title: String,
    explainer: String,
    label: String,
    button: String,
    secret: String,
    problem: String?,
    busy: Boolean,
    onSecret: (String) -> Unit,
    onGoOn: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    backEnabled: Boolean = true,
) {
    Page(title, button, enabled = secret.isNotBlank() && !busy, onGoOn, onBack, backEnabled, modifier) {
        Muted(explainer)
        SecretField(secret, onSecret, label, SecretKind.Current, enabled = !busy, onDone = onGoOn, tag = "secret")
        Problem(problem)
        if (hint != null) Muted(hint)
        if (busy) Working(stringResource(Res.string.encryption_checking))
    }
}

@Composable
private fun PasswordPage(state: EncryptionUiState, actions: EncryptionActions, modifier: Modifier) {
    val changing = state.purpose == EncryptionPurpose.CHANGE_PASSWORD
    Page(
        title = stringResource(if (changing) Res.string.encryption_new_password else Res.string.encryption_choose_password),
        button = stringResource(if (changing) Res.string.encryption_change else Res.string.encryption_next),
        enabled = state.canGoOn,
        onGoOn = actions.onGoOn,
        onBack = actions.onBack,
        backEnabled = !state.busy,
        modifier = modifier,
    ) {
        if (!changing) Muted(stringResource(Res.string.encryption_step, 1, 2))
        SecretField(state.password, actions.onPassword, stringResource(Res.string.encryption_password), SecretKind.New, enabled = !state.busy, tag = "password")
        SecretField(
            state.again,
            actions.onAgain,
            stringResource(Res.string.encryption_again),
            SecretKind.New,
            enabled = !state.busy,
            onDone = actions.onGoOn,
            tag = "password-again",
        )
        when {
            state.password.isEmpty() -> Muted(stringResource(Res.string.encryption_password_hint, MIN_PASSWORD))

            state.missing > 0 -> Muted(pluralStringResource(Res.plurals.encryption_missing, state.missing, state.missing), Modifier.announced())

            state.passwordsMatch -> StatusLine(StatusKind.Good, stringResource(Res.string.encryption_good_to_go), Modifier.announced())

            // Not while it is still being typed and right so far.
            !state.password.startsWith(state.again) -> StatusLine(StatusKind.Problem, stringResource(Res.string.encryption_no_match), Modifier.announced())
        }
        Problem(state.problem?.text())
        if (state.busy) Working(stringResource(Res.string.encryption_checking))
        if (!changing) {
            SectionCard(title = null) {
                StatusLine(StatusKind.Attention, stringResource(Res.string.encryption_no_reset))
                Muted(stringResource(Res.string.encryption_no_reset_detail))
            }
        }
    }
}

@Composable
private fun CodePage(state: EncryptionUiState, actions: EncryptionActions, modifier: Modifier) {
    val settingUp = state.purpose == EncryptionPurpose.SET_UP
    var copied by remember { mutableStateOf(false) }
    Page(
        title = stringResource(Res.string.encryption_code_title),
        button = stringResource(if (settingUp) Res.string.encryption_turn_on else Res.string.encryption_use_code),
        enabled = state.canGoOn,
        onGoOn = actions.onGoOn,
        onBack = actions.onBack,
        backEnabled = !state.busy,
        modifier = modifier,
    ) {
        if (settingUp) Muted(stringResource(Res.string.encryption_step, 2, 2))
        Muted(stringResource(Res.string.encryption_code_explainer))
        Text(stringResource(Res.string.encryption_code_only_now), style = MaterialTheme.typography.titleSmall)
        SectionCard(title = null) {
            Text(
                // Two even lines: broken anywhere else it is easy to copy down wrong.
                state.code.chunked(CODE_LINE).joinToString("\n") { it.trim('-') },
                Modifier.fillMaxWidth().testTag("recovery-code"),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Center,
            )
            OutlinedButton(
                onClick = {
                    actions.onCopy(state.code)
                    copied = true
                },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) { Text(stringResource(if (copied) Res.string.encryption_copied else Res.string.encryption_copy)) }
        }
        SecretField(
            state.typedBack,
            actions.onTypedBack,
            stringResource(Res.string.encryption_type_back, TYPED_BACK),
            SecretKind.Code,
            enabled = !state.busy,
            onDone = actions.onGoOn,
            tag = "typed-back",
        )
        if (state.typedBackWrong) StatusLine(StatusKind.Problem, stringResource(Res.string.encryption_type_back_wrong), Modifier.announced())
        Problem(state.problem?.text())
        if (state.busy) Working(stringResource(Res.string.encryption_locking))
    }
}

/** A page with one pinned button, that stays above the keyboard. */
@Composable
private fun Page(
    title: String,
    button: String,
    enabled: Boolean,
    onGoOn: () -> Unit,
    onBack: () -> Unit,
    backEnabled: Boolean,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    SubPageScaffold(
        title = title,
        onBack = onBack,
        backEnabled = backEnabled,
        modifier = modifier.imePadding(),
        bottomBar = { PinnedSaveBar(button, enabled, onGoOn, saveModifier = Modifier.testTag("encryption-go-on")) },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.screen),
            content = content,
        )
    }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Problem(text: String?) {
    if (text != null) StatusLine(StatusKind.Problem, text, Modifier.testTag("encryption-problem").announced())
}

@Composable
private fun Working(text: String) = StatusLine(StatusKind.Working, text, Modifier.announced())

/** Three groups of four and their dashes. */
private const val CODE_LINE = 15
