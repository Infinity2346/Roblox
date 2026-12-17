package com.mrtt.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mrtt.client.AppModes

/** Иконка режима приложения. */
internal fun appModeIcon(id: String): ImageVector = when (id) {
    AppModes.TUNNEL_ADBLOCK -> Icons.Filled.Shield
    AppModes.TUNNEL -> Icons.Filled.VpnKey
    AppModes.ADBLOCK -> Icons.Filled.Block
    else -> Icons.Filled.Public
}

/** Мини-окно по долгому нажатию на приложение. */
@Composable
internal fun AppModeDialog(
    appName: String,
    current: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    MrttDialog(
        onDismissRequest = onClose,
        title = { Text(appName, fontWeight = FontWeight.SemiBold, maxLines = 1) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AppModes.options.forEach { option ->
                    val selected = option.id == current
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                if (selected) colors.primary.copy(alpha = 0.12f) else colors.surfaceVariant.copy(alpha = 0.35f),
                                RoundedCornerShape(16.dp),
                            )
                            .clickable {
                                onSelect(option.id)
                                onClose()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(36.dp).background(
                                if (selected) colors.primary else colors.surfaceVariant,
                                RoundedCornerShape(12.dp),
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                appModeIcon(option.id), contentDescription = null,
                                tint = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(option.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                option.description, style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = colors.primary)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}
