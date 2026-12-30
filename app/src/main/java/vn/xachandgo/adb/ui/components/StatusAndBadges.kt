package vn.xachandgo.adb.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.R
import vn.xachandgo.adb.ui.AdbConnectionPhase
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureStatus
import vn.xachandgo.adb.ui.OperationProgress
import vn.xachandgo.adb.ui.theme.LocalAppColors

@Composable
fun MinimalScoreRing(
    percent: Int,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    badgeTag: String? = null
) {
    val ext = LocalAppColors.current
    val clampedPercent = percent.coerceIn(0, 100)
    val sweep by animateFloatAsState(
        targetValue = (clampedPercent / 100f) * 360f,
        label = "score_ring_sweep"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val activeColor = if (clampedPercent >= 100) ext.successContent else ext.accentGreen

    Box(
        modifier = modifier
            .size(size)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(clampedPercent / 100f, 0f..1f)
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val strokePx = 5.5.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val arcTopLeft = Offset(inset, inset)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx)
            )
            drawArc(
                color = activeColor,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Text(
            text = "$clampedPercent%",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = if (badgeTag != null) Modifier.testTag(badgeTag) else Modifier
        )
    }
}

@Composable
fun BrandStateBadge(
    isConnected: Boolean,
    phase: AdbConnectionPhase,
    appliedPercent: Int,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp
) {
    val ext = LocalAppColors.current
    val isError = phase == AdbConnectionPhase.ERROR
    val isFullyOptimized = isConnected && appliedPercent >= 100
    val bgColor = when {
        isError -> ext.errorContainer
        ext.isDark -> ext.successContainer
        isFullyOptimized -> ext.successContent
        else -> MaterialTheme.colorScheme.primary
    }
    val border = when {
        isError -> BorderStroke(1.dp, ext.errorContent.copy(alpha = 0.5f))
        ext.isDark -> BorderStroke(1.dp, ext.accentGreen.copy(alpha = if (isFullyOptimized) 0.7f else 0.4f))
        else -> null
    }
    Surface(
        modifier = modifier.size(size),
        shape = MaterialTheme.shapes.small,
        color = bgColor,
        border = border
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isError) {
                Icon(
                    imageVector = AppIcons.ErrorTriangle,
                    contentDescription = null,
                    tint = ext.errorContent,
                    modifier = Modifier.size(size * 0.58f)
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.ic_app_brand),
                    contentDescription = null,
                    modifier = Modifier.size(size * 0.72f)
                )
            }
        }
    }
}

@Composable
fun OperationProgressBanner(
    progress: OperationProgress,
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("loading_progress_banner"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.dp, ext.accentGreen.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = progress.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                if (!progress.isIndeterminate && progress.totalSteps > 0) {
                    StatusPill(
                        text = "${progress.percent}%",
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("loading_progress_percent")
                    )
                }
            }
            if (progress.currentStepLabel.isNotBlank()) {
                Text(
                    text = progress.currentStepLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (progress.isIndeterminate || progress.totalSteps <= 0) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = ext.accentGreen,
                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)
                )
            } else {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = ext.accentGreen,
                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)
                )
            }
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    onClick: (() -> Unit)? = null
) {
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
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
    if (onClick != null) {
        Surface(
            modifier = modifier,
            onClick = onClick,
            shape = CircleShape,
            color = containerColor,
            content = content
        )
    } else {
        Surface(
            modifier = modifier,
            shape = CircleShape,
            color = containerColor,
            content = content
        )
    }
}

@Composable
fun FeatureStatusBadge(
    status: FeatureStatus,
    strings: AppStrings,
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    val (bg, fg, dot) = when (status.phase) {
        ApplyPhase.APPLIED -> Triple(ext.successContainer, ext.successContent, ext.successContent)
        ApplyPhase.APPLYING -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            ext.accentGreen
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
