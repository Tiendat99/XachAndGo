package vn.xachandgo.adb.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import vn.xachandgo.adb.R
import vn.xachandgo.adb.core.AppReleaseInfo
import vn.xachandgo.adb.core.DiagnosticReportBuilder
import vn.xachandgo.adb.core.GitHubUpdateChecker
import vn.xachandgo.adb.ui.AdbConnectionPhase
import vn.xachandgo.adb.ui.AppErrorInfo
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.ErrorSuggestedAction
import vn.xachandgo.adb.ui.FeatureStatus
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.OperationProgress
import vn.xachandgo.adb.ui.UpdateUiState
import vn.xachandgo.adb.ui.theme.LocalAppColors
import java.io.File

enum class GroupPosition {
    SINGLE,
    TOP,
    MIDDLE,
    BOTTOM
}

fun groupPositionFor(index: Int, count: Int): GroupPosition = when {
    count <= 1 -> GroupPosition.SINGLE
    index <= 0 -> GroupPosition.TOP
    index >= count - 1 -> GroupPosition.BOTTOM
    else -> GroupPosition.MIDDLE
}

private val GroupedCornerRadius = 20.dp

private val DarkAvatarPalette = listOf(
    Color(0xFF1B3B24) to Color(0xFF81C995),
    Color(0xFF233229) to Color(0xFFA8C7FA),
    Color(0xFF2D2E25) to Color(0xFFFDD663),
    Color(0xFF272C2A) to Color(0xFFC4EED0)
)

private val LightAvatarPalette = listOf(
    Color(0xFFE6F4EA) to Color(0xFF137333),
    Color(0xFFE8F0FE) to Color(0xFF1967D2),
    Color(0xFFFEF7E0) to Color(0xFFB06000),
    Color(0xFFEFF3F0) to Color(0xFF445448)
)

/**
 * Single-surface list row that stitches seamlessly inside a LazyColumn with outer 1.dp hairline
 * borders and inset horizontal dividers between rows.
 */
@Composable
fun GroupedRow(
    position: GroupPosition,
    modifier: Modifier = Modifier,
    showBottomDivider: Boolean = position == GroupPosition.TOP || position == GroupPosition.MIDDLE,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalAppColors.current
    val shape = when (position) {
        GroupPosition.SINGLE -> RoundedCornerShape(GroupedCornerRadius)
        GroupPosition.TOP -> RoundedCornerShape(topStart = GroupedCornerRadius, topEnd = GroupedCornerRadius)
        GroupPosition.MIDDLE -> RoundedCornerShape(0.dp)
        GroupPosition.BOTTOM -> RoundedCornerShape(bottomStart = GroupedCornerRadius, bottomEnd = GroupedCornerRadius)
    }
    val borderColor = ext.cardBorder
    val rowModifier = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(MaterialTheme.colorScheme.surface, shape)
        .drawWithCache {
            val strokePx = 1.dp.toPx()
            val half = strokePx / 2f
            val r = GroupedCornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
            val w = size.width
            val h = size.height
            val borderStroke = Stroke(width = strokePx)
            val cachedPath = when (position) {
                GroupPosition.TOP -> Path().apply {
                    moveTo(half, h)
                    lineTo(half, half + r)
                    arcTo(Rect(half, half, half + 2f * r, half + 2f * r), 180f, 90f, false)
                    lineTo(w - half - r, half)
                    arcTo(Rect(w - half - 2f * r, half, w - half, half + 2f * r), 270f, 90f, false)
                    lineTo(w - half, h)
                }
                GroupPosition.BOTTOM -> Path().apply {
                    moveTo(half, 0f)
                    lineTo(half, h - half - r)
                    arcTo(Rect(half, h - half - 2f * r, half + 2f * r, h - half), 180f, -90f, false)
                    lineTo(w - half - r, h - half)
                    arcTo(Rect(w - half - 2f * r, h - half - 2f * r, w - half, h - half), 90f, -90f, false)
                    lineTo(w - half, 0f)
                }
                else -> null
            }
            onDrawBehind {
                when (position) {
                    GroupPosition.SINGLE -> drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(half, half),
                        size = Size(w - strokePx, h - strokePx),
                        cornerRadius = CornerRadius(r, r),
                        style = borderStroke
                    )
                    GroupPosition.TOP, GroupPosition.BOTTOM -> {
                        if (cachedPath != null) {
                            drawPath(cachedPath, color = borderColor, style = borderStroke)
                        }
                    }
                    GroupPosition.MIDDLE -> {
                        drawLine(borderColor, Offset(half, 0f), Offset(half, h), strokePx)
                        drawLine(borderColor, Offset(w - half, 0f), Offset(w - half, h), strokePx)
                    }
                }
            }
        }
        .let { base ->
            if (onClick != null) base.clickable(role = Role.Button, onClick = onClick) else base
        }

    Column(modifier = rowModifier) {
        content()
        if (showBottomDivider) {
            HorizontalDivider(
                color = ext.sectionDivider,
                thickness = 1.dp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
fun GroupedSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalAppColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ext.cardBorder)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
fun PillActionButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    val ext = LocalAppColors.current
    val container = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        highlighted -> ext.successContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val content = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        highlighted -> ext.successContent
        else -> MaterialTheme.colorScheme.onSurface
    }
    val border = when {
        !enabled -> ext.cardBorder.copy(alpha = 0.6f)
        highlighted -> ext.successContent.copy(alpha = 0.35f)
        else -> ext.cardBorder
    }

    OutlinedButton(
        enabled = enabled,
        onClick = onClick,
        shape = CircleShape,
        border = BorderStroke(1.dp, border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        modifier = modifier.heightIn(min = 32.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun appFilterChipColors(): SelectableChipColors {
    val ext = LocalAppColors.current
    return FilterChipDefaults.filterChipColors(
        containerColor = MaterialTheme.colorScheme.surface,
        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor = ext.successContainer,
        selectedLabelColor = ext.successContent,
        selectedLeadingIconColor = ext.successContent
    )
}

@Composable
fun MinimalSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    fieldTag: String,
    clearTag: String,
    modifier: Modifier = Modifier,
    clearContentDescription: String = AppStrings.Vietnamese.clearSearchDesc
) {
    val ext = LocalAppColors.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = AppIcons.SearchGlass,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.testTag(clearTag)
                ) {
                    Icon(
                        imageVector = AppIcons.Close,
                        contentDescription = clearContentDescription,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        } else null,
        singleLine = true,
        shape = CircleShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            focusedBorderColor = ext.accentGreen.copy(alpha = 0.65f),
            unfocusedBorderColor = ext.cardBorder
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag(fieldTag)
    )
}

@Composable
fun MinimalToggleSwitch(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            checkedBorderColor = MaterialTheme.colorScheme.primary,
            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            uncheckedBorderColor = MaterialTheme.colorScheme.outline
        ),
        modifier = modifier
    )
}

@Composable
fun AppAvatar(
    label: String,
    isHighlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "A"
    val palette = if (ext.isDark) DarkAvatarPalette else LightAvatarPalette
    val (bg, fg) = if (isHighlighted) {
        ext.successContainer to ext.successContent
    } else {
        palette[(initial.firstOrNull()?.code ?: 0) % palette.size]
    }
    Surface(
        modifier = modifier
            .size(36.dp)
            .clearAndSetSemantics {},
        shape = CircleShape,
        color = bg
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = initial,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailingText: String? = null
) {
    val ext = LocalAppColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            if (!trailingText.isNullOrBlank()) {
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ext.sectionDivider)
        )
    }
}

@Composable
fun <T> MinimalSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    itemTag: ((T) -> String)? = null
) {
    val ext = LocalAppColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.7f else 0.4f),
        border = BorderStroke(1.dp, ext.cardBorder.copy(alpha = if (enabled) 1f else 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                val textColor = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    isSelected -> ext.successContent
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    shape = CircleShape,
                    color = if (isSelected) MaterialTheme.colorScheme.surface.copy(alpha = if (enabled) 1f else 0.7f) else Color.Transparent,
                    shadowElevation = if (isSelected && enabled) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelect(value) }
                        )
                        .let { base ->
                            val tag = itemTag?.invoke(value)
                            if (tag != null) base.testTag(tag) else base
                        }
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AdbRequiredGate(
    title: String,
    description: String,
    buttonLabel: String,
    onGoConnect: () -> Unit,
    modifier: Modifier = Modifier,
    buttonTag: String = "btn_gate_go_connect"
) {
    val ext = LocalAppColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 28.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        GroupedSurface(modifier = Modifier.widthIn(max = 460.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = ext.neutralBadgeBg,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = AppIcons.LockClosed,
                            contentDescription = null,
                            tint = ext.neutralBadgeText,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(2.dp))
                PillActionButton(
                    text = buttonLabel,
                    enabled = true,
                    highlighted = true,
                    onClick = onGoConnect,
                    modifier = Modifier.testTag(buttonTag)
                )
            }
        }
    }
}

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
            textAlign = TextAlign.End,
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
