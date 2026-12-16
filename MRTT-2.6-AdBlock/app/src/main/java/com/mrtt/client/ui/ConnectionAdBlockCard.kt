package com.mrtt.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mrtt.client.AdBlock
import com.mrtt.client.AdBlockVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Быстрое включение AdBlock на экране «Подключение». Внутри VPN правила подхватываются на лету. */
@Composable
internal fun ConnectionAdBlockCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val filter = remember(context) { AdBlock(context.filesDir) }
    var status by remember { mutableStateOf<AdBlock.Status?>(null) }
    var busy by remember { mutableStateOf(false) }
    val localRunning by AdBlockVpnService.running.collectAsStateWithLifecycle()
    val shape = RoundedCornerShape(20.dp)

    LaunchedEffect(filter, localRunning) {
        status = withContext(Dispatchers.IO) { runCatching { filter.status() }.getOrNull() }
    }

    Surface(modifier = modifier.fillMaxWidth().mrttGlass(shape), shape = shape, color = Color.Transparent,
        contentColor = colors.onSurface) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.Shield, contentDescription = null,
                tint = if (status?.enabled == true) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text("AdBlock", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        status == null -> "Проверка…"
                        status?.enabled != true -> "Выключен"
                        localRunning -> "Работает без туннеля · правил: ${status?.rules}"
                        else -> "Включён · правил: ${status?.rules}"
                    },
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
            }
            Switch(
                checked = status?.enabled == true,
                enabled = !busy && status != null,
                onCheckedChange = { value ->
                    busy = true
                    scope.launch {
                        status = withContext(Dispatchers.IO) { runCatching { filter.change(value) }.getOrNull() ?: filter.status() }
                        busy = false
                    }
                },
            )
        }
    }
}
