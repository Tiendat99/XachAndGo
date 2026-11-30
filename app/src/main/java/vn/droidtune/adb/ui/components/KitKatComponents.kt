package vn.droidtune.adb.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.droidtune.adb.core.DiagnosticReportBuilder
import vn.droidtune.adb.core.GitHubUpdateChecker
import vn.droidtune.adb.ui.AppErrorInfo
import vn.droidtune.adb.ui.AppStrings
import vn.droidtune.adb.ui.ApplyPhase
import vn.droidtune.adb.ui.FeatureStatus
import vn.droidtune.adb.ui.MainUiState
import vn.droidtune.adb.ui.UpdateUiState
import vn.droidtune.adb.ui.theme.LocalKitKatColors

@Composable
fun KitKatCard(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalKitKatColors.current
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accentColor?.copy(alpha = 0.55f) ?: ext.cardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        if (accentColor != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(accentColor)
            )
        }
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun FeatureStatusBadge(
    status: FeatureStatus,
    strings: AppStrings,
    modifier: Modifier = Modifier
) {
    val ext = LocalKitKatColors.current
    val (bg, fg, dot) = when (status.phase) {
        ApplyPhase.APPLIED -> Triple(ext.successContainer, ext.successContent, ext.successContent)
        ApplyPhase.APPLYING -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            ext.holoCyan
        )
        ApplyPhase.FAILED -> Triple(ext.errorContainer, ext.errorContent, ext.errorContent)
        ApplyPhase.UNAVAILABLE -> Triple(ext.warningContainer, ext.warningContent, ext.warningContent)
        ApplyPhase.NOT_APPLIED -> Triple(ext.neutralBadgeBg, ext.neutralBadgeText, ext.neutralBadgeText)
    }
    val label = if (status.detail.isNotBlank() && status.phase == ApplyPhase.APPLIED) {
        "${strings.phaseBadgeLabel(status.phase)} • ${status.detail}"
    } else {
        strings.phaseBadgeLabel(status.phase)
    }
    StatusPill(
        text = label,
        containerColor = bg,
        contentColor = fg,
        dotColor = dot,
        modifier = modifier
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ErrorAlertBanner(
    error: AppErrorInfo,
    strings: AppStrings,
    onReportGithub: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalKitKatColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("error_banner"),
        shape = MaterialTheme.shapes.medium,
        color = ext.errorContainer,
        border = BorderStroke(1.dp, ext.errorContent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = KitKatIcons.ErrorTriangle,
                    contentDescription = null,
                    tint = ext.errorContent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "${strings.errorCardTitle}: ${error.title}",
                    style = MaterialTheme.typography.titleSmall,
                    color = ext.errorContent,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = error.message,
                style = MaterialTheme.typography.bodySmall,
                color = ext.errorContent
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onReportGithub,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ext.errorContent,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("btn_error_send_github")
                ) {
                    Icon(
                        imageVector = KitKatIcons.BugReport,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(strings.errorSendGithub)
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("btn_error_dismiss")
                ) {
                    Text(strings.errorDismiss, color = ext.errorContent)
                }
            }
        }
    }
}

@Composable
fun SuccessToastBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalKitKatColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("success_banner"),
        shape = MaterialTheme.shapes.small,
        color = ext.successContainer,
        border = BorderStroke(1.dp, ext.successContent.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = KitKatIcons.CheckCircle,
                    contentDescription = null,
                    tint = ext.successContent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.successContent,
                    fontWeight = FontWeight.Medium
                )
            }
            TextButton(onClick = onDismiss) {
                Text("OK", color = ext.successContent)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppUpdateBanner(
    updateState: UpdateUiState,
    strings: AppStrings,
    onDownload: (vn.droidtune.adb.core.AppReleaseInfo) -> Unit,
    onInstall: (java.io.File) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalKitKatColors.current
    when (updateState) {
        is UpdateUiState.Available -> {
            val rel = updateState.release
            val sizeText = GitHubUpdateChecker.formatSizeMb(rel.apkSizeBytes)
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("update_banner"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, ext.holoCyan)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = KitKatIcons.UpdateDownload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = buildString {
                                append(strings.updateAvailableTitle(rel.versionTag))
                                if (sizeText.isNotBlank()) append(" ($sizeText)")
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    if (rel.releaseNotes.isNotBlank()) {
                        Text(
                            text = rel.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { onDownload(rel) },
                            modifier = Modifier.testTag("btn_update_download")
                        ) {
                            Text(strings.updateDownloadInstall)
                        }
                        if (rel.htmlUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = { onOpenBrowser(rel.htmlUrl) },
                                modifier = Modifier.testTag("btn_update_browser")
                            ) {
                                Text(strings.updateOpenBrowser)
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text(strings.updateDismiss)
                        }
                    }
                }
            }
        }
        is UpdateUiState.Downloading -> {
            val pct = (updateState.progress * 100).toInt().coerceIn(0, 100)
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("update_banner"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, ext.holoCyan)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.updateDownloading(pct),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    LinearProgressIndicator(
                        progress = { updateState.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        is UpdateUiState.ReadyToInstall -> {
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("update_banner"),
                shape = MaterialTheme.shapes.medium,
                color = ext.successContainer,
                border = BorderStroke(1.dp, ext.successContent)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.updateReadyInstall,
                        style = MaterialTheme.typography.titleSmall,
                        color = ext.successContent
                    )
                    if (updateState.sha256Verified) {
                        Text(
                            text = strings.updateShaVerifiedBadge,
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.successContent
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { onInstall(updateState.apkFile) },
                            modifier = Modifier.testTag("btn_update_install")
                        ) {
                            Text(strings.updateReadyInstall)
                        }
                        TextButton(onClick = onDismiss) {
                            Text(strings.updateDismiss)
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
fun SpecRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.58f)
        )
    }
}

@Composable
fun BugReportDialog(
    state: MainUiState,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onSubmitToGithub: (userNote: String, fullReport: String, issueUrl: String) -> Unit
) {
    var userNote by remember { mutableStateOf("") }
    val previewReport = remember(state, userNote) {
        DiagnosticReportBuilder.buildFullReport(state, userNote)
    }
    AlertDialog(
        modifier = Modifier.testTag("bug_report_dialog"),
        onDismissRequest = onDismiss,
        title = {
            Text(strings.dialogBugTitle, style = MaterialTheme.typography.titleMedium)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Text(
                    text = strings.dialogBugPreviewLabel,
                    style = MaterialTheme.typography.labelLarge
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = LocalKitKatColors.current.terminalContainer,
                    border = BorderStroke(1.dp, LocalKitKatColors.current.cardBorder)
                ) {
                    Text(
                        text = previewReport.take(700) + if (previewReport.length > 700) "\n..." else "",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = LocalKitKatColors.current.terminalText,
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
