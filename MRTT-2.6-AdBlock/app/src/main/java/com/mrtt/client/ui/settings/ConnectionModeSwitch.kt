package com.mrtt.client.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow

/** Один сегмент переключателя режима. */
internal data class ConnectionModeOption(
    val mode: String,
    val label: String,
    val enabled: Boolean = true,
)

@Composable
internal fun ConnectionModeSwitch(
    options: List<ConnectionModeOption>,
    selected: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = CircleShape
    Row(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                val isSelected = option.mode == selected
                val optionEnabled = enabled && option.enabled
                val ink by animateColorAsState(if (isSelected) colors.onSurface else colors.onSurfaceVariant, label = "segment label")
                Surface(
                    modifier = Modifier
                        .weight(1f).heightIn(min = 48.dp).alpha(if (optionEnabled) 1f else .6f)
                        .mrttGlass(shape, isSelected).clip(shape)
                        .selectable(
                            selected = isSelected,
                            enabled = optionEnabled,
                            role = Role.RadioButton,
                            onClick = { if (optionEnabled && !isSelected) onSelect(option.mode) },
                        ),
                    shape = shape,
                    color = Color.Transparent,
                    contentColor = ink,
                ) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically) {
                    if (isSelected) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 2,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                    )
                    }
                }
            }
    }
}
