package vn.xachandgo.adb.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.theme.LocalAppColors

private val DarkAvatarPalette = listOf(
    Color(0xFF1B3B24) to Color(0xFF81C995),
    Color(0xFF233229) to Color(0xFFA8C7FA),
    Color(0xFF2D2E25) to Color(0xFFFDD663),
    Color(0xFF272C2A) to Color(0xFFC4EED0)
)

private val LightAvatarPalette = listOf(
    Color(0xFFE6F4EA) to Color(0xFF137333),
    Color(0xFFE8F0FE) to Color(0xFF1967D2),
    Color(0xFFFEF7E0) to Color(0xFF9A5B00),
    Color(0xFFEFF3F0) to Color(0xFF445448)
)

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
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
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
