package vn.xachandgo.adb.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.core.AppReleaseInfo
import vn.xachandgo.adb.core.GitHubUpdateChecker
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.UpdateUiState
import vn.xachandgo.adb.ui.theme.LocalAppColors
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppUpdateBanner(
    updateState: UpdateUiState,
    strings: AppStrings,
    onDownload: (AppReleaseInfo) -> Unit,
    onInstall: (File) -> Unit,
    onDismiss: () -> Unit,
    onOpenBrowser: (String) -> Unit = {},
    onOpenAppInfo: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    when (updateState) {
        is UpdateUiState.Checking -> {
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("update_banner"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, ext.accentGreen.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = strings.updateChecking,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        is UpdateUiState.UpToDate -> {
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
                    .testTag("update_banner"),
                shape = MaterialTheme.shapes.medium,
                color = ext.successContainer,
                border = BorderStroke(1.dp, ext.successContent.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                        text = strings.updateUpToDate(updateState.latestVersion),
                        style = MaterialTheme.typography.labelLarge,
                        color = ext.successContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.textButtonColors(contentColor = ext.successContent),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(strings.updateDismiss, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        is UpdateUiState.Error -> {
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Assertive }
                    .testTag("update_banner"),
                shape = MaterialTheme.shapes.medium,
                color = ext.errorContainer,
                border = BorderStroke(1.dp, ext.errorContent.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                        text = updateState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.errorContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.textButtonColors(contentColor = ext.errorContent),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(strings.updateDismiss, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        is UpdateUiState.Available -> {
            val rel = updateState.release
            val sizeText = GitHubUpdateChecker.formatSizeMb(rel.apkSizeBytes)
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("update_banner"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, ext.accentGreen.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.UpdateDownload,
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
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Button(
                            onClick = { onDownload(rel) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("btn_update_download")
                        ) {
                            Text(strings.updateDownloadInstall, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        TextButton(
                            onClick = onDismiss,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(strings.updateDismiss, style = MaterialTheme.typography.labelSmall)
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
                border = BorderStroke(1.dp, ext.accentGreen.copy(alpha = 0.35f))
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
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        is UpdateUiState.ReadyToInstall -> {
            val mismatch = !updateState.signatureMatchesInstalled
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("update_banner"),
                shape = MaterialTheme.shapes.medium,
                color = if (mismatch) ext.errorContainer else ext.successContainer,
                border = BorderStroke(1.dp, if (mismatch) ext.errorContent else ext.successContent)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val accent = if (mismatch) ext.errorContent else ext.successContent
                    Text(
                        text = if (mismatch) strings.updateSignatureConflictTitle else strings.updateReadyInstall,
                        style = MaterialTheme.typography.titleSmall,
                        color = accent
                    )
                    if (mismatch) {
                        Text(
                            text = strings.updateSignatureConflictDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = accent
                        )
                        strings.updateCertPairLabel(
                            updateState.installedCertSha256,
                            updateState.downloadedCertSha256
                        )?.let { pairLabel ->
                            Text(pairLabel, style = MaterialTheme.typography.labelSmall, color = accent)
                        }
                    } else if (updateState.sha256Verified) {
                        Text(strings.updateShaVerifiedBadge, style = MaterialTheme.typography.bodySmall, color = accent)
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (mismatch) {
                            val releaseUrl = updateState.release.htmlUrl.ifBlank { updateState.release.apkDownloadUrl }
                            Button(
                                onClick = { onOpenBrowser(releaseUrl) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier.testTag("btn_update_open_release")
                            ) {
                                Text(strings.updateOpenBrowser)
                            }
                            OutlinedButton(
                                onClick = onOpenAppInfo,
                                border = BorderStroke(1.dp, ext.errorContent.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.errorContent),
                                modifier = Modifier.testTag("btn_update_app_info")
                            ) {
                                Text(strings.updateOpenAppInfo)
                            }
                        } else {
                            Button(
                                onClick = { onInstall(updateState.apkFile) },
                                modifier = Modifier.testTag("btn_update_install")
                            ) {
                                Text(strings.updateReadyInstall)
                            }
                        }
                        TextButton(
                            onClick = onDismiss,
                            colors = ButtonDefaults.textButtonColors(contentColor = accent)
                        ) {
                            Text(strings.updateDismiss)
                        }
                    }
                }
            }
        }
        UpdateUiState.Idle -> Unit
    }
}
