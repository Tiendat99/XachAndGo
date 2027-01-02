package vn.xachandgo.adb.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import vn.xachandgo.adb.core.DiagnosticReportBuilder
import vn.xachandgo.adb.ui.AppErrorInfo
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.ErrorSuggestedAction
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.theme.LocalAppColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ErrorAlertBanner(
    error: AppErrorInfo,
    strings: AppStrings,
    onReportGithub: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onQuickFix: ((ErrorSuggestedAction) -> Unit)? = null
) {
    val ext = LocalAppColors.current
    var showDetailsDialog by remember(error.timestampMs, error.title) { mutableStateOf(false) }

    if (showDetailsDialog) {
        ErrorDetailsDialog(
            error = error,
            strings = strings,
            onDismiss = { showDetailsDialog = false },
            onReportGithub = {
                showDetailsDialog = false
                onReportGithub()
            }
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Assertive }
            .testTag("error_banner"),
        shape = MaterialTheme.shapes.medium,
        color = ext.errorContainer,
        border = BorderStroke(1.dp, ext.errorContent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = AppIcons.ErrorTriangle,
                    contentDescription = null,
                    tint = ext.errorContent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = error.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = ext.errorContent,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("btn_error_dismiss")
                ) {
                    Text(strings.errorDismiss, color = ext.errorContent, style = MaterialTheme.typography.labelLarge)
                }
            }
            val hasDetails = error.technicalDetails.isNotBlank() && error.technicalDetails != error.message
            Text(
                text = error.message,
                style = MaterialTheme.typography.bodySmall,
                color = ext.errorContent,
                maxLines = if (hasDetails) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (error.suggestedAction != ErrorSuggestedAction.NONE && onQuickFix != null) {
                    val fixLabel = when (error.suggestedAction) {
                        ErrorSuggestedAction.OPEN_DEV_OPTIONS -> strings.errorFixOpenDevOptions
                        ErrorSuggestedAction.OPEN_PAIRING -> strings.errorFixPairAdb
                        ErrorSuggestedAction.RELOAD_DRIVER -> strings.errorFixReloadDriver
                        ErrorSuggestedAction.NONE -> ""
                    }
                    Button(
                        onClick = { onQuickFix(error.suggestedAction) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("btn_error_quick_fix")
                    ) {
                        Text(fixLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (hasDetails) {
                    OutlinedButton(
                        onClick = { showDetailsDialog = true },
                        border = BorderStroke(1.dp, ext.errorContent.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.errorContent),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("btn_error_details")
                    ) {
                        Text(strings.errorViewDetails, style = MaterialTheme.typography.labelSmall)
                    }
                }
                OutlinedButton(
                    onClick = onReportGithub,
                    border = BorderStroke(1.dp, ext.errorContent.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.errorContent),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("btn_error_send_github")
                ) {
                    Text(strings.errorSendGithub, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun ErrorDetailsDialog(
    error: AppErrorInfo,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onReportGithub: () -> Unit
) {
    val ext = LocalAppColors.current
    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .widthIn(max = 440.dp)
            .testTag("error_details_dialog"),
        onDismissRequest = onDismiss,
        title = {
            Text(error.title, style = MaterialTheme.typography.titleMedium, color = ext.errorContent)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(error.message, style = MaterialTheme.typography.bodySmall)
                if (error.technicalDetails.isNotBlank()) {
                    Text(strings.errorDetailsDialogTitle, style = MaterialTheme.typography.labelLarge)
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = ext.terminalContainer,
                        border = BorderStroke(1.dp, ext.cardBorder)
                    ) {
                        Text(
                            text = error.technicalDetails,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = ext.terminalText,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onReportGithub) {
                Text(strings.errorSendGithub)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.errorDismiss)
            }
        }
    )
}

@Composable
fun SuccessToastBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("success_banner"),
        shape = MaterialTheme.shapes.medium,
        color = ext.successContainer,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, ext.successContent.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = AppIcons.CheckCircle,
                    contentDescription = null,
                    tint = ext.successContent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.successContent,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("OK", color = ext.successContent)
            }
        }
    }
}

@Composable
fun BugReportDialog(
    state: MainUiState,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onSubmitToGithub: (userNote: String, fullReport: String, issueUrl: String) -> Unit
) {
    var userNote by rememberSaveable { mutableStateOf("") }
    val previewReport = remember(
        state.device,
        state.driver?.id,
        state.logs.size,
        state.activeError?.title,
        userNote
    ) {
        DiagnosticReportBuilder.buildFullReport(state, userNote)
    }
    val ext = LocalAppColors.current
    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .widthIn(max = 440.dp)
            .testTag("bug_report_dialog"),
        onDismissRequest = onDismiss,
        title = {
            Text(strings.dialogBugTitle, style = MaterialTheme.typography.titleMedium)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.dialogBugSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = userNote,
                    onValueChange = { userNote = it },
                    label = { Text(strings.dialogBugDescLabel) },
                    placeholder = { Text(strings.dialogBugDescPlaceholder) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bug_report_input")
                )
                Text(strings.dialogBugPreviewLabel, style = MaterialTheme.typography.labelLarge)
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = ext.terminalContainer,
                    border = BorderStroke(1.dp, ext.cardBorder)
                ) {
                    Text(
                        text = previewReport.take(700) + if (previewReport.length > 700) "\n..." else "",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = ext.terminalText,
                        modifier = Modifier.padding(10.dp),
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val issueUrl = DiagnosticReportBuilder.buildGitHubIssueUrl(
                        state = state,
                        userNote = userNote
                    )
                    onSubmitToGithub(userNote, previewReport, issueUrl)
                },
                modifier = Modifier.testTag("btn_bug_submit_github")
            ) {
                Text(strings.dialogBugSubmitGithub)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.dialogCancel)
            }
        }
    )
}
