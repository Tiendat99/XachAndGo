package vn.xachandgo.adb.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.ui.components.GroupedSurface
import vn.xachandgo.adb.ui.theme.LocalAppColors

/**
 * Crisp inline vector chevron replacing raw Unicode triangle glyphs.
 */
@Composable
fun ChevronIcon(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    contentDescription: String? = null
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "chevron_rotation"
    )
    androidx.compose.foundation.layout.Spacer(
        modifier = modifier
            .size(size)
            .graphicsLayer { rotationZ = rotation }
            .let { base ->
                if (contentDescription != null) {
                    base.semantics { this.contentDescription = contentDescription }
                } else {
                    base
                }
            }
            .drawWithCache {
                val strokeWidth = 1.8.dp.toPx()
                val w = this.size.width
                val h = this.size.height
                val path = Path().apply {
                    moveTo(w * 0.24f, h * 0.36f)
                    lineTo(w * 0.50f, h * 0.64f)
                    lineTo(w * 0.76f, h * 0.36f)
                }
                val stroke = Stroke(
                    width = strokeWidth,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                onDrawBehind {
                    drawPath(path = path, color = tint, style = stroke)
                }
            }
    )
}

/**
 * Crisp inline vector close/remove icon replacing raw Unicode cross glyphs.
 */
@Composable
fun CloseIcon(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    contentDescription: String? = null
) {
    Canvas(
        modifier = modifier
            .size(size)
            .let { base ->
                if (contentDescription != null) {
                    base.semantics { this.contentDescription = contentDescription }
                } else {
                    base
                }
            }
    ) {
        val strokeWidth = 1.8.dp.toPx()
        val pad = this.size.width * 0.22f
        val end = this.size.width - pad
        drawLine(
            color = tint,
            start = Offset(pad, pad),
            end = Offset(end, end),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(end, pad),
            end = Offset(pad, end),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Unified expandable card used across screens so collapse/expand affordance and TalkBack state
 * stay consistent everywhere.
 */
@Composable
fun ExpandableSectionCard(
    title: String,
    subtitle: String? = null,
    expanded: Boolean,
    onToggle: () -> Unit,
    expandedStateLabel: String,
    collapsedStateLabel: String,
    modifier: Modifier = Modifier,
    headerTestTag: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalAppColors.current
    GroupedSurface(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onToggle)
                    .semantics {
                        stateDescription = if (expanded) expandedStateLabel else collapsedStateLabel
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .let { base -> if (headerTestTag != null) base.testTag(headerTestTag) else base },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                ChevronIcon(
                    expanded = expanded,
                    contentDescription = null
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = ext.sectionDivider)
                    content()
                }
            }
        }
    }
}
