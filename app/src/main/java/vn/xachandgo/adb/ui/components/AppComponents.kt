package vn.xachandgo.adb.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.ui.theme.LocalAppColors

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
