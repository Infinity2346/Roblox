package com.mrtt.client.ui

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mrtt.client.AdBlock
import com.mrtt.client.RuDomainLists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Каталог готовых списков MetaCubeX: «Российские домены» и «Зарубежные домены» скачиваются
 * и добавляются в маршруты, «AdBlock» подключает рекламные списки к фильтру.
 */
@Composable
internal fun RuDomainsDialog(
    available: Int,
    onClose: () -> Unit,
    onAdd: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var category by remember { mutableStateOf(RuDomainLists.Category.RUSSIAN) }
    var presetId by remember { mutableStateOf(RuDomainLists.byCategory(RuDomainLists.Category.RUSSIAN).first().id) }
    var domains by remember { mutableStateOf<List<String>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var adBlockBusy by remember { mutableStateOf(false) }
    var refreshToken by remember { mutableStateOf(0) }

    val preset = RuDomainLists.presets.first { it.id == presetId }
    val isAdBlock = category == RuDomainLists.Category.ADBLOCK

    LaunchedEffect(presetId, refreshToken) {
        domains = emptyList()
        query = ""
        error = null
        if (preset.category == RuDomainLists.Category.ADBLOCK) {
            busy = false
            return@LaunchedEffect
        }
        busy = true
        try {
            domains = withContext(Dispatchers.IO) { RuDomainLists.download(presetId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Не удалось скачать список"
        } finally {
            busy = false
        }
    }

    val filtered = remember(domains, query) {
        if (query.isBlank()) domains else domains.filter { it.contains(query, ignoreCase = true) }
    }
    val toAdd = filtered.take(available.coerceAtLeast(0))

    MrttDialog(
        onDismissRequest = onClose,
        title = { Text("Каталог списков") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RuDomainLists.Category.entries.forEach { item ->
                        FilterChip(
                            selected = item == category,
                            onClick = {
                                if (item != category) {
                                    category = item
                                    presetId = RuDomainLists.byCategory(item).first().id
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    when (item) {
                                        RuDomainLists.Category.RUSSIAN -> Icons.Filled.Flag
                                        RuDomainLists.Category.FOREIGN -> Icons.Filled.Public
                                        RuDomainLists.Category.ADBLOCK -> Icons.Filled.Block
                                    },
                                    contentDescription = null, modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(item.title) },
                        )
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RuDomainLists.byCategory(category).forEach { item ->
                        FilterChip(
                            selected = item.id == presetId,
                            onClick = { if (item.id != presetId) presetId = item.id },
                            label = { Text(item.name) },
                        )
                    }
                }
                Text(
                    if (isAdBlock) preset.description + ". Список скачивается и включается в фильтре AdBlock."
                    else preset.description + ". Свободно слотов в маршрутах: $available",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!isAdBlock) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { if (!busy) refreshToken++ }, enabled = !busy) {
                            Text(if (category == RuDomainLists.Category.RUSSIAN) "Обновить список российских доменов" else "Обновить список")
                        }
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Поиск в списке") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (busy || adBlockBusy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("  Загрузка…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (!isAdBlock && !busy && error == null) {
                    Text(
                        "Найдено ${filtered.size} · будет добавлено ${toAdd.size}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    LazyColumn(Modifier.heightIn(max = 200.dp)) {
                        items(toAdd.take(60), key = { it }) { domain ->
                            Text(domain, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isAdBlock) {
                TextButton(
                    enabled = !adBlockBusy,
                    onClick = {
                        adBlockBusy = true
                        error = null
                        scope.launch {
                            try {
                                val (_, failures) = withContext(Dispatchers.IO) {
                                    AdBlock(context.filesDir).enableMany(listOf(preset.key))
                                }
                                if (failures.isEmpty()) {
                                    Toast.makeText(context, "«${preset.name}» подключён к AdBlock", Toast.LENGTH_SHORT).show()
                                    onClose()
                                } else {
                                    error = "Не удалось скачать: ${failures.joinToString()}"
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.localizedMessage ?: "Ошибка"
                            } finally {
                                adBlockBusy = false
                            }
                        }
                    },
                ) { Text("Подключить к AdBlock") }
            } else {
                TextButton(onClick = { onAdd(toAdd); onClose() }, enabled = !busy && error == null && toAdd.isNotEmpty()) {
                    Text("Добавить ${toAdd.size}")
                }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}
