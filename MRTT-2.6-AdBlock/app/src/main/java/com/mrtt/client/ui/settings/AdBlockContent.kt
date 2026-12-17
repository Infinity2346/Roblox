package com.mrtt.client.ui

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mrtt.client.AdBlock
import com.mrtt.client.AdBlockVpnService
import com.mrtt.client.TunnelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun kindIcon(kind: AdBlock.Kind): ImageVector = when (kind) {
    AdBlock.Kind.ADS -> Icons.Filled.Campaign
    AdBlock.Kind.TRACKERS -> Icons.Filled.Visibility
    AdBlock.Kind.RUSSIAN -> Icons.Filled.Flag
    AdBlock.Kind.MALWARE -> Icons.Filled.BugReport
    AdBlock.Kind.CUSTOM -> Icons.Filled.Link
}

/** Полный интерфейс AdBlock: используется на отдельной вкладке и в диалоге настроек. */
@Composable
internal fun AdBlockContent(filter: AdBlock) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var status by remember { mutableStateOf<AdBlock.Status?>(null) }
    var custom by remember { mutableStateOf<List<String>>(emptyList()) }
    var allow by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var kindFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var newDomain by remember { mutableStateOf("") }
    var newAllow by remember { mutableStateOf("") }
    var listName by remember { mutableStateOf("") }
    var listUrl by remember { mutableStateOf("") }
    var testInput by remember { mutableStateOf("") }
    var verdict by remember { mutableStateOf<String?>(null) }

    val localRunning by AdBlockVpnService.running.collectAsStateWithLifecycle()
    val blockedCount by AdBlockVpnService.blocked.collectAsStateWithLifecycle()
    val tunnelRunning by TunnelManager.running.collectAsStateWithLifecycle()

    fun perform(action: () -> AdBlock.Status) {
        busy = true
        error = null
        scope.launch {
            try {
                status = withContext(Dispatchers.IO) { action() }
                custom = withContext(Dispatchers.IO) { filter.customDomains() }
                allow = withContext(Dispatchers.IO) { filter.allowDomains() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.localizedMessage ?: "Не удалось применить изменения"
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(filter) { perform { filter.status() } }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) AdBlockVpnService.start(context)
        else Toast.makeText(context, "Разрешение VPN не выдано", Toast.LENGTH_SHORT).show()
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        perform {
            val text = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
                ?: error("Не удалось прочитать файл")
            filter.importList(uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.').orEmpty(), text)
        }
    }

    fun toggleLocal(on: Boolean) {
        if (!on) {
            AdBlockVpnService.stop(context)
            return
        }
        scope.launch {
            try {
                if (status?.enabled != true) {
                    status = withContext(Dispatchers.IO) { filter.change(true) }
                }
                val intent = AdBlockVpnService.permissionIntent(context)
                if (intent != null) permission.launch(intent) else AdBlockVpnService.start(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.localizedMessage
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // ── Главная карточка ──
        AppSectionCard(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).background(
                        if (status?.enabled == true) colors.primary else colors.surfaceVariant,
                        RoundedCornerShape(14.dp),
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Shield, contentDescription = null,
                        tint = if (status?.enabled == true) colors.onPrimary else colors.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Реклама и трекеры", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (status?.enabled == true) "Фильтр включён" else "Фильтр выключен",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = status?.enabled == true,
                    enabled = !busy && status != null,
                    onCheckedChange = { value -> perform { filter.change(value) } },
                )
            }
            Text(status?.summary ?: "Проверка…", style = MaterialTheme.typography.bodyMedium)
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Без VPN-туннеля", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    Text(
                        when {
                            tunnelRunning -> "Недоступно, пока запущен VPN-туннель: он уже фильтрует DNS внутри себя"
                            localRunning -> "Работает: заблокировано запросов — $blockedCount. Остальной трафик идёт напрямую"
                            else -> "Локальный DNS-фильтр. Трафик идёт напрямую, блокируются только рекламные домены"
                        },
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
                Switch(checked = localRunning, enabled = !tunnelRunning, onCheckedChange = { toggleLocal(it) })
            }
            Text(
                "Режим каждого приложения задаётся в «Маршрут» → «Приложения» долгим нажатием. " +
                    "Приложения с собственным защищённым DNS могут обходить фильтр.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
        }

        TabRow(selectedTabIndex = tab, containerColor = androidx.compose.ui.graphics.Color.Transparent) {
            listOf("Списки", "Домены", "Настройки").forEachIndexed { index, title ->
                Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
            }
        }

        when (tab) {
            0 -> ListsTab(
                status = status, busy = busy, query = query, kindFilter = kindFilter,
                onQuery = { query = it }, onKind = { kindFilter = it },
                onToggle = { id, on -> perform { filter.setSource(id, on) } },
                onRefresh = { id -> perform { filter.refresh(id) } },
                onRemove = { id -> perform { filter.removeCustomList(id) } },
                onRefreshAll = { perform { filter.refreshAll() } },
            )
            1 -> DomainsTab(
                busy = busy, custom = custom, allow = allow,
                newDomain = newDomain, onNewDomain = { newDomain = it },
                newAllow = newAllow, onNewAllow = { newAllow = it },
                onAddCustom = { value -> newDomain = ""; perform { filter.addCustom(value) } },
                onRemoveCustom = { value -> perform { filter.removeCustom(value) } },
                onAddAllow = { value -> newAllow = ""; perform { filter.addAllow(value) } },
                onRemoveAllow = { value -> perform { filter.removeAllow(value) } },
                testInput = testInput, onTestInput = { testInput = it; verdict = null },
                verdict = verdict,
                onTest = {
                    verdict = try {
                        val v = filter.verdict(testInput)
                        when {
                            v.allowed -> "Разрешён: домен в исключениях"
                            v.blocked -> "Заблокирован правилом ${v.rule}"
                            else -> "Не заблокирован"
                        }
                    } catch (e: Exception) {
                        e.localizedMessage ?: "Некорректный домен"
                    }
                },
            )
            else -> SettingsPane(
                status = status, busy = busy,
                listName = listName, onListName = { listName = it },
                listUrl = listUrl, onListUrl = { listUrl = it },
                onAddUrl = {
                    val name = listName
                    val url = listUrl
                    listName = ""; listUrl = ""
                    perform { filter.addCustomList(name, url) }
                },
                onImport = { importer.launch("*/*") },
                onAutoUpdate = { hours -> perform { filter.setAutoUpdateHours(hours) } },
            )
        }
    }
}

@Composable
private fun ListsTab(
    status: AdBlock.Status?,
    busy: Boolean,
    query: String,
    kindFilter: String?,
    onQuery: (String) -> Unit,
    onKind: (String?) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onRefresh: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRefreshAll: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val sources = status?.sources.orEmpty()
    val shown = sources.filter { state ->
        (kindFilter == null || state.source.kind.name == kindFilter) &&
            (query.isBlank() || state.source.name.contains(query, ignoreCase = true) ||
                state.source.description.contains(query, ignoreCase = true))
    }
    AppSectionCard(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            label = { Text("Поиск по спискам") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = kindFilter == null, onClick = { onKind(null) }, label = { Text("Все") })
            AdBlock.Kind.entries.forEach { kind ->
                FilterChip(
                    selected = kindFilter == kind.name,
                    onClick = { onKind(if (kindFilter == kind.name) null else kind.name) },
                    leadingIcon = { Icon(kindIcon(kind), contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(kind.title) },
                )
            }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
        if (sources.isEmpty()) Text("Загрузка…", style = MaterialTheme.typography.bodySmall)
        else if (shown.isEmpty()) Text("Ничего не найдено", style = MaterialTheme.typography.bodySmall)
        shown.forEach { state ->
            SourceRow(state, busy, onToggle = { onToggle(state.source.id, it) },
                onRefresh = { onRefresh(state.source.id) }, onRemove = { onRemove(state.source.id) })
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.2f))
        }
        OutlinedButton(
            onClick = onRefreshAll,
            enabled = !busy && sources.any { it.enabled && it.source.urls.isNotEmpty() },
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        ) { Text("Обновить включённые списки") }
    }
}

@Composable
private fun DomainsTab(
    busy: Boolean,
    custom: List<String>,
    allow: List<String>,
    newDomain: String,
    onNewDomain: (String) -> Unit,
    newAllow: String,
    onNewAllow: (String) -> Unit,
    onAddCustom: (String) -> Unit,
    onRemoveCustom: (String) -> Unit,
    onAddAllow: (String) -> Unit,
    onRemoveAllow: (String) -> Unit,
    testInput: String,
    onTestInput: (String) -> Unit,
    verdict: String?,
    onTest: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AppSectionCard(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Проверить домен", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = testInput, onValueChange = onTestInput, label = { Text("example.com") },
                singleLine = true, modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onTest, enabled = testInput.isNotBlank()) {
                Icon(Icons.Filled.Search, contentDescription = "Проверить")
            }
        }
        verdict?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.primary) }
    }
    DomainEditor(
        title = "Свои домены", hint = "Блокируются вместе с поддоменами",
        items = custom, value = newDomain, onValue = onNewDomain, busy = busy,
        onAdd = onAddCustom, onRemove = onRemoveCustom,
    )
    DomainEditor(
        title = "Исключения", hint = "Никогда не блокируются, даже если есть в списках",
        items = allow, value = newAllow, onValue = onNewAllow, busy = busy,
        onAdd = onAddAllow, onRemove = onRemoveAllow,
    )
}

@Composable
private fun DomainEditor(
    title: String,
    hint: String,
    items: List<String>,
    value: String,
    onValue: (String) -> Unit,
    busy: Boolean,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val shown = items.filter { search.isBlank() || it.contains(search, ignoreCase = true) }
    AppSectionCard(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (items.size > 6) {
            OutlinedTextField(
                value = search, onValueChange = { search = it }, label = { Text("Поиск") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        }
        Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
            shown.take(100).forEach { domain ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(domain, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = { onRemove(domain) }, enabled = !busy) {
                        Icon(Icons.Filled.Close, contentDescription = "Удалить", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = value,
                onValueChange = { onValue(it.filter { c -> c != '\n' && c != '\r' }) },
                label = { Text("Домен") }, singleLine = true, modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { if (value.isNotBlank()) onAdd(value.trim()) },
                enabled = !busy && value.isNotBlank(),
            ) { Icon(Icons.Filled.Add, contentDescription = "Добавить") }
        }
    }
}

@Composable
private fun SettingsPane(
    status: AdBlock.Status?,
    busy: Boolean,
    listName: String,
    onListName: (String) -> Unit,
    listUrl: String,
    onListUrl: (String) -> Unit,
    onAddUrl: () -> Unit,
    onImport: () -> Unit,
    onAutoUpdate: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AppSectionCard(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Свой список", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Поддерживаются hosts, AdBlock (||домен^), domain-set MetaCubeX и простые списки доменов.",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        )
        OutlinedTextField(
            value = listName, onValueChange = onListName, label = { Text("Название") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = listUrl, onValueChange = { onListUrl(it.trim()) }, label = { Text("https://…") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onAddUrl, enabled = !busy && listUrl.startsWith("https://")) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Скачать и добавить")
            }
            OutlinedButton(onClick = onImport, enabled = !busy) {
                Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Из файла")
            }
        }
    }
    AppSectionCard(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Автообновление", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Списки обновляются при открытии приложения, если прошло больше выбранного времени.",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Выкл", 12 to "12 ч", 24 to "Сутки", 168 to "Неделя").forEach { (hours, label) ->
                FilterChip(
                    selected = (status?.autoUpdateHours ?: 0) == hours,
                    enabled = !busy && status != null,
                    onClick = { onAutoUpdate(hours) },
                    label = { Text(label) },
                )
            }
        }
    }
    AppSectionCard(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Как это работает", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Выбранные списки объединяются в один файл правил. Заблокированные DNS-запросы получают ответ " +
                "NXDOMAIN — внутри VPN это делает Rust-движок, без VPN — локальный DNS-фильтр. " +
                "Фильтруются DNS-запросы по UDP/IPv4.",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun SourceRow(
    state: AdBlock.SourceState,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Box(
            Modifier.size(36.dp).background(
                if (state.enabled) colors.primary.copy(alpha = 0.16f) else colors.surfaceVariant.copy(alpha = 0.5f),
                RoundedCornerShape(12.dp),
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                kindIcon(state.source.kind), contentDescription = null,
                tint = if (state.enabled) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(state.source.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                buildString {
                    append(state.source.description)
                    if (state.downloaded) append(" · ${state.rules} правил")
                    else append(" · не загружен")
                    if (!state.downloaded && state.source.sizeHint.isNotEmpty()) append(" (${state.source.sizeHint})")
                },
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
        }
        if (state.source.custom) {
            IconButton(onClick = onRemove, enabled = !busy) {
                Icon(Icons.Filled.Delete, contentDescription = "Удалить список", modifier = Modifier.size(18.dp))
            }
        }
        if (state.source.urls.isNotEmpty()) {
            IconButton(onClick = onRefresh, enabled = !busy) {
                Icon(Icons.Filled.Refresh, contentDescription = "Обновить", modifier = Modifier.size(18.dp))
            }
        }
        Switch(checked = state.enabled, enabled = !busy, onCheckedChange = onToggle)
    }
}
