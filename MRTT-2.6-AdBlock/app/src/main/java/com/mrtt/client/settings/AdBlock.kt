package com.mrtt.client

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.text.DateFormat
import java.util.Date
import java.util.UUID

/**
 * Многоисточниковый фильтр рекламы и трекеров.
 *
 * Результат работы — единый файл [active], который читает Rust-движок
 * (переменная MRTT_ADBLOCK в TunnelManager) и локальный DNS-фильтр [AdBlockVpnService].
 * Включённые списки, пользовательские домены и исключения объединяются в этот файл;
 * при выключении файл удаляется.
 *
 * Поддерживаются списки в форматах: domain-set MetaCubeX («+.example.com»), hosts,
 * AdBlock («||example.com^»), Clash («DOMAIN-SUFFIX,…») и простой список доменов.
 */
internal class AdBlock(private val dir: File) {
    /** Файл, который читает нативный фильтр DNS. */
    val active = File(dir, "adblock.list")

    private val listsDir = File(dir, "adblock-lists")
    private val stateFile = File(dir, "adblock.state.json")

    enum class Kind(val title: String) {
        ADS("Реклама"),
        TRACKERS("Трекеры"),
        RUSSIAN("Россия"),
        MALWARE("Вредоносные"),
        CUSTOM("Свои"),
    }

    data class Source(
        val id: String,
        val name: String,
        val description: String,
        val kind: Kind,
        val urls: List<String>,
        val enabledByDefault: Boolean = false,
        val custom: Boolean = false,
        /** Голые домены в списке — это маски «домен + поддомены». */
        val wildcard: Boolean = false,
        val sizeHint: String = "",
    )

    data class SourceState(
        val source: Source,
        val enabled: Boolean,
        val downloaded: Boolean,
        val rules: Int,
        val updated: Long,
    )

    data class Status(
        val enabled: Boolean,
        val rules: Int,
        val updated: Long,
        val sources: List<SourceState>,
        val customRules: Int,
        val allowRules: Int = 0,
        val autoUpdateHours: Int = 0,
    ) {
        val summary: String
            get() = buildString {
                append("Правил — $rules")
                if (updated > 0) {
                    append("\nОбновлено ")
                    append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(updated)))
                }
            }
    }

    data class Verdict(val blocked: Boolean, val rule: String?, val allowed: Boolean)

    // ───────────── Состояние ─────────────

    fun status(): Status = synchronized(lock) {
        val state = readState()
        val sources = allSources(state).map { source ->
            val file = sourceFile(source)
            SourceState(
                source = source,
                enabled = source.id in state.enabled,
                downloaded = file.isFile,
                rules = if (file.isFile) countLines(file) else 0,
                updated = if (file.isFile) file.lastModified() else 0L,
            )
        }
        Status(
            enabled = state.master && active.isFile,
            rules = if (active.isFile) countLines(active) else 0,
            updated = if (active.isFile) active.lastModified() else 0L,
            sources = sources,
            customRules = state.custom.size,
            allowRules = state.allow.size,
            autoUpdateHours = state.autoUpdateHours,
        )
    }

    /** Включить/выключить весь фильтр. */
    fun change(enabled: Boolean? = null): Status {
        val snapshot = synchronized(lock) { readState() }
        val turnOn = enabled ?: !active.isFile
        if (turnOn) {
            // При первом включении скачиваем включённые списки, которых ещё нет.
            for (source in allSources(snapshot).filter { it.id in snapshot.enabled && !sourceFile(it).isFile }) {
                runCatching { fetch(source) }
            }
        }
        return synchronized(lock) {
            val state = readState()
            state.master = turnOn
            commit(state)
            status()
        }
    }

    /** Включить/выключить отдельный список. При включении скачивает его, если его ещё нет. */
    fun setSource(id: String, enabled: Boolean): Status {
        val source = requireNotNull(findSource(id)) { "Неизвестный список" }
        if (enabled && !sourceFile(source).isFile) fetch(source)
        return synchronized(lock) {
            val state = readState()
            if (enabled) {
                state.enabled.add(source.id)
                state.master = true
            } else {
                state.enabled.remove(source.id)
            }
            commit(state)
            status()
        }
    }

    /** Включить сразу несколько списков (каталог). Возвращает названия, которые не удалось скачать. */
    fun enableMany(ids: List<String>): Pair<Status, List<String>> {
        val failures = mutableListOf<String>()
        val ok = mutableListOf<String>()
        for (id in ids) {
            val source = findSource(id) ?: continue
            if (sourceFile(source).isFile || runCatching { fetch(source) }.isSuccess) ok += id
            else failures += source.name
        }
        val result = synchronized(lock) {
            val state = readState()
            state.enabled.addAll(ok)
            if (ok.isNotEmpty()) state.master = true
            commit(state)
            status()
        }
        return result to failures
    }

    /** Скачать список заново (обновить). */
    fun refresh(id: String): Status {
        val source = requireNotNull(findSource(id)) { "Неизвестный список" }
        check(source.urls.isNotEmpty()) { "У списка нет адреса — загрузите файл заново" }
        fetch(source)
        return synchronized(lock) {
            commit(readState())
            status()
        }
    }

    fun refreshAll(): Status {
        val snapshot = synchronized(lock) { readState() }
        val failures = mutableListOf<String>()
        for (source in allSources(snapshot).filter { it.id in snapshot.enabled && it.urls.isNotEmpty() }) {
            runCatching { fetch(source) }.exceptionOrNull()?.let { failures += source.name }
        }
        val result = synchronized(lock) {
            val state = readState()
            state.lastAuto = System.currentTimeMillis()
            commit(state)
            status()
        }
        if (failures.isNotEmpty()) throw java.io.IOException("Не обновлены: ${failures.joinToString()}")
        return result
    }

    /** Обновить списки, если с прошлого обновления прошло больше заданного числа часов. */
    fun autoUpdateIfStale(): Boolean {
        val state = synchronized(lock) { readState() }
        if (!state.master || state.autoUpdateHours <= 0) return false
        val age = System.currentTimeMillis() - state.lastAuto
        if (age < state.autoUpdateHours * 3_600_000L) return false
        return runCatching { refreshAll() }.isSuccess
    }

    fun setAutoUpdateHours(hours: Int): Status = synchronized(lock) {
        val state = readState()
        state.autoUpdateHours = hours.coerceIn(0, 24 * 30)
        writeState(state)
        status()
    }

    // ───────────── Свои домены и исключения ─────────────

    fun customDomains(): List<String> = synchronized(lock) { readState().custom.toList() }

    fun allowDomains(): List<String> = synchronized(lock) { readState().allow.toList() }

    fun addCustom(raw: String): Status = synchronized(lock) {
        val domain = ListParser.domainFromInput(raw)
        check(domain != null) { "Некорректный домен" }
        val state = readState()
        check(domain !in state.custom) { "Уже в списке" }
        check(state.custom.size < MAX_CUSTOM) { "Лимит пользовательских доменов — $MAX_CUSTOM" }
        state.custom.add(domain)
        state.allow.remove(domain)
        state.master = true
        commit(state)
        status()
    }

    fun removeCustom(raw: String): Status = synchronized(lock) {
        val state = readState()
        state.custom.remove(ListParser.domainFromInput(raw) ?: raw.trim())
        commit(state)
        status()
    }

    fun addAllow(raw: String): Status = synchronized(lock) {
        val domain = ListParser.domainFromInput(raw)
        check(domain != null) { "Некорректный домен" }
        val state = readState()
        check(domain !in state.allow) { "Уже в исключениях" }
        check(state.allow.size < MAX_CUSTOM) { "Лимит исключений — $MAX_CUSTOM" }
        state.allow.add(domain)
        state.custom.remove(domain)
        commit(state)
        status()
    }

    fun removeAllow(raw: String): Status = synchronized(lock) {
        val state = readState()
        state.allow.remove(ListParser.domainFromInput(raw) ?: raw.trim())
        commit(state)
        status()
    }

    /** Проверка домена по текущему объединённому фильтру. */
    fun verdict(raw: String): Verdict {
        val domain = ListParser.domainFromInput(raw) ?: throw IllegalStateException("Некорректный домен")
        val rules = DnsRules.load(active)
        val allowed = synchronized(lock) { readState() }.allow.let { allow ->
            var current = domain
            var hit = false
            while (true) {
                if (current in allow) { hit = true; break }
                val dot = current.indexOf('.')
                if (dot < 0) break
                current = current.substring(dot + 1)
            }
            hit
        }
        val rule = if (allowed) null else rules.explain(domain)
        return Verdict(blocked = rule != null, rule = rule, allowed = allowed)
    }

    // ───────────── Свои списки ─────────────

    /** Добавить список по ссылке и сразу скачать. */
    fun addCustomList(name: String, rawUrl: String): Status {
        val url = rawUrl.trim()
        val uri = runCatching { URI.create(url) }.getOrNull()
        check(uri != null && uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "Нужна ссылка вида https://…"
        }
        val source = Source(
            id = "c-" + UUID.randomUUID().toString().take(8),
            name = name.trim().ifEmpty { uri.host.orEmpty() }.take(60),
            description = uri.host.orEmpty() + uri.path.orEmpty().take(40),
            kind = Kind.CUSTOM,
            urls = listOf(url),
            custom = true,
            wildcard = true,
        )
        return registerCustom(source) { fetch(source) }
    }

    /** Добавить список из текста (импорт из файла). */
    fun importList(name: String, text: String): Status {
        val source = Source(
            id = "c-" + UUID.randomUUID().toString().take(8),
            name = name.trim().ifEmpty { "Свой список" }.take(60),
            description = "Импортировано из файла",
            kind = Kind.CUSTOM,
            urls = emptyList(),
            custom = true,
            wildcard = true,
        )
        return registerCustom(source) {
            val rules = linkedSetOf<String>()
            text.lineSequence().forEach { line -> ListParser.parse(line, source.wildcard)?.let(rules::add) }
            check(rules.isNotEmpty()) { "В файле нет доменов" }
            check(rules.size <= MAX_SOURCE_RULES) { "Слишком много правил — ${rules.size}" }
            save(source, rules)
        }
    }

    fun removeCustomList(id: String): Status = synchronized(lock) {
        val state = readState()
        val target = state.customLists.firstOrNull { it.id == id }
        if (target != null) {
            state.customLists.remove(target)
            state.enabled.remove(id)
            File(listsDir, "$id.list").delete()
        }
        commit(state)
        status()
    }

    private fun registerCustom(source: Source, load: () -> Unit): Status {
        load()
        return synchronized(lock) {
            val state = readState()
            check(state.customLists.size < MAX_CUSTOM_LISTS) { "Лимит своих списков — $MAX_CUSTOM_LISTS" }
            state.customLists.add(source)
            state.enabled.add(source.id)
            state.master = true
            try {
                commit(state)
            } catch (e: Exception) {
                File(listsDir, "${source.id}.list").delete()
                throw e
            }
            status()
        }
    }

    // ───────────── Внутренности ─────────────

    private fun allSources(state: State): List<Source> = CATALOG + state.customLists

    private fun findSource(id: String): Source? =
        CATALOG.firstOrNull { it.id == id } ?: synchronized(lock) { readState() }.customLists.firstOrNull { it.id == id }

    private fun sourceFile(source: Source) = File(listsDir, "${source.id}.list")

    private fun countLines(file: File): Int {
        val key = file.absolutePath
        val stamp = file.lastModified() xor file.length()
        countCache[key]?.let { (cachedStamp, count) -> if (cachedStamp == stamp) return count }
        val count = file.useLines { it.count() }
        countCache[key] = stamp to count
        return count
    }

    /** Пересобрать объединённый файл и только после успеха записать состояние. */
    private fun commit(state: State) {
        rebuild(state)
        writeState(state)
    }

    private fun rebuild(state: State) {
        if (!state.master) {
            active.delete()
            return
        }
        val rules = linkedSetOf<String>()
        for (source in allSources(state)) {
            if (source.id !in state.enabled) continue
            val file = sourceFile(source)
            if (file.isFile) file.useLines { lines -> lines.forEach { line -> if (line.isNotBlank()) rules.add(line.trim()) } }
        }
        state.custom.forEach { rules.add("+.$it") }
        check(rules.size <= MAX_RULES) {
            "Слишком много правил (${rules.size} из $MAX_RULES) — отключите часть списков"
        }
        state.allow.forEach { rules.add("@@$it") }
        dir.mkdirs()
        val temp = File.createTempFile("adblock-merge-", ".tmp", dir)
        try {
            temp.writeText(rules.joinToString("\n") + if (rules.isEmpty()) "" else "\n")
            check(temp.renameTo(active)) { "Не удалось сохранить список фильтра" }
        } finally {
            temp.delete()
        }
    }

    /** Скачивает список, нормализует его и атомарно сохраняет. Выполняется без общей блокировки. */
    private fun fetch(source: Source) {
        listsDir.mkdirs()
        var lastError: Exception? = null
        for (url in source.urls) {
            val connection = URI.create(url).toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 12_000
                connection.readTimeout = 60_000
                connection.useCaches = false
                connection.setRequestProperty("User-Agent", "MRTT-AdBlock")
                if (connection.responseCode != 200) throw java.io.IOException("HTTP ${connection.responseCode}")
                val rules = linkedSetOf<String>()
                var bytes = 0L
                connection.inputStream.use { input ->
                    input.bufferedReader(Charsets.UTF_8).useLines { lines ->
                        lines.forEach { line ->
                            bytes += line.length + 1
                            check(bytes <= MAX_DOWNLOAD_BYTES) { "Список слишком большой" }
                            ListParser.parse(line, source.wildcard)?.let(rules::add)
                        }
                    }
                }
                check(rules.size >= MIN_SOURCE_RULES) { "Список ${source.name} неполный (${rules.size} правил)" }
                check(rules.size <= MAX_SOURCE_RULES) { "Список ${source.name} слишком большой (${rules.size} правил)" }
                save(source, rules)
                return
            } catch (e: java.io.IOException) {
                lastError = e
            } catch (e: IllegalStateException) {
                lastError = java.io.IOException(e.message, e)
            } finally {
                connection.disconnect()
            }
        }
        throw java.io.IOException("Не удалось загрузить ${source.name}: ${lastError?.message.orEmpty()}")
    }

    private fun save(source: Source, rules: Set<String>) {
        listsDir.mkdirs()
        val temp = File.createTempFile("adblock-download-", ".tmp", listsDir)
        try {
            temp.writeText(rules.joinToString("\n") + "\n")
            check(temp.renameTo(sourceFile(source))) { "Не удалось сохранить список ${source.name}" }
        } finally {
            temp.delete()
        }
    }

    private fun readState(): State {
        val text = runCatching { stateFile.readText() }.getOrDefault("{}")
        val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        val customLists = json.optJSONArray("customLists")?.let { arr ->
            (0 until arr.length()).mapNotNull { index ->
                val item = arr.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id")
                if (!id.startsWith("c-")) return@mapNotNull null
                val url = item.optString("url")
                Source(
                    id = id,
                    name = item.optString("name", id),
                    description = item.optString("description"),
                    kind = Kind.CUSTOM,
                    urls = if (url.isBlank()) emptyList() else listOf(url),
                    custom = true,
                    wildcard = true,
                )
            }.toMutableList()
        } ?: mutableListOf()
        val known = (CATALOG.map { it.id } + customLists.map { it.id }).toSet()
        val defaults = CATALOG.filter { it.enabledByDefault }.map { it.id }.toSet()
        val enabled = json.optJSONArray("enabled")?.let { arr ->
            (0 until arr.length()).mapNotNull { runCatching { arr.getString(it) }.getOrNull() }
                .filter { it in known }.toMutableSet()
        } ?: defaults.toMutableSet()
        // Новые источники по умолчанию должны подхватываться старым конфигом,
        // иначе список остаётся «урезанным» после обновления приложения.
        enabled.addAll(defaults)
        return State(
            master = json.optBoolean("master", false),
            enabled = enabled,
            custom = readStrings(json.optJSONArray("custom")),
            allow = readStrings(json.optJSONArray("allow")),
            customLists = customLists,
            autoUpdateHours = json.optInt("autoUpdateHours", 0),
            lastAuto = json.optLong("lastAuto", 0L),
        )
    }

    private fun readStrings(arr: JSONArray?): MutableList<String> =
        arr?.let { a -> (0 until a.length()).mapNotNull { runCatching { a.getString(it) }.getOrNull() }.toMutableList() }
            ?: mutableListOf()

    private fun writeState(state: State) {
        val json = JSONObject()
            .put("master", state.master)
            .put("enabled", JSONArray(state.enabled.toList()))
            .put("custom", JSONArray(state.custom))
            .put("allow", JSONArray(state.allow))
            .put("autoUpdateHours", state.autoUpdateHours)
            .put("lastAuto", state.lastAuto)
            .put(
                "customLists",
                JSONArray(state.customLists.map {
                    JSONObject().put("id", it.id).put("name", it.name).put("description", it.description)
                        .put("url", it.urls.firstOrNull().orEmpty())
                }),
            )
        dir.mkdirs()
        val temp = File.createTempFile("adblock-state-", ".tmp", dir)
        try {
            temp.writeText(json.toString())
            check(temp.renameTo(stateFile)) { "Не удалось сохранить состояние фильтра" }
        } finally {
            temp.delete()
        }
    }

    private data class State(
        var master: Boolean,
        val enabled: MutableSet<String>,
        val custom: MutableList<String>,
        val allow: MutableList<String>,
        val customLists: MutableList<Source>,
        var autoUpdateHours: Int,
        var lastAuto: Long,
    )

    companion object {
        private val lock = Any()
        private val countCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Int>>()
        private const val MIN_SOURCE_RULES = 10
        private const val MAX_SOURCE_RULES = 250_000
        private const val MAX_RULES = 400_000
        private const val MAX_CUSTOM = 500
        private const val MAX_CUSTOM_LISTS = 20
        private const val MAX_DOWNLOAD_BYTES = 24L * 1024 * 1024

        private const val RAW = "https://raw.githubusercontent.com"

        private fun geosite(name: String) = listOf(
            "$RAW/MetaCubeX/meta-rules-dat/meta/geo/geosite/$name.list",
            "https://cdn.jsdelivr.net/gh/MetaCubeX/meta-rules-dat@meta/geo/geosite/$name.list",
        )

        private fun github(path: String, vararg mirrors: String) = listOf("$RAW/$path") + mirrors.toList()

        /** Встроенный каталог. Идентификаторы первых пяти списков совпадают с прежними версиями. */
        val CATALOG: List<Source> = listOf(
            Source("ads", "Реклама · MetaCubeX", "category-ads-all — зарубежные рекламные домены",
                Kind.ADS, geosite("category-ads-all"), enabledByDefault = true, sizeHint = "≈ 0,9 тыс."),
            Source("trackers", "Трекеры и телеметрия", "category-ads-and-telemetry — реклама + трекеры worldwide",
                Kind.TRACKERS, geosite("category-ads-and-telemetry"), enabledByDefault = true, sizeHint = "≈ 24 тыс."),
            Source("telemetry", "Телеметрия", "category-telemetry — домены аналитики и телеметрии",
                Kind.TRACKERS, geosite("category-telemetry"), sizeHint = "≈ 7 тыс."),
            Source("ru-ads", "Российская реклама", "category-ru@ads — рекламные домены RU-сегмента",
                Kind.RUSSIAN, geosite("category-ru@ads"), enabledByDefault = true, sizeHint = "≈ 3 тыс."),
            Source("ru-telemetry", "Российские трекеры", "category-ru@telemetry — метрики и трекеры RU-сайтов",
                Kind.RUSSIAN, geosite("category-ru@telemetry"), enabledByDefault = true, sizeHint = "≈ 1 тыс."),
            Source("adguard-ru", "AdGuard Russian", "Российские рекламные и счётчиковые домены (правила ||домен^)",
                Kind.RUSSIAN,
                github("AdguardTeam/FiltersRegistry/master/filters/filter_1_Russian/filter.txt"),
                sizeHint = "≈ 1 МБ"),
            Source("adguard-dns", "AdGuard DNS filter", "Крупный фильтр рекламы, трекеров и фишинга для DNS",
                Kind.ADS,
                github("AdguardTeam/FiltersRegistry/master/filters/filter_15_DnsFilter/filter.txt"),
                enabledByDefault = true, sizeHint = "≈ 205 тыс."),
            Source("hagezi-pro", "HaGeZi Pro", "Реклама, трекеры, аналитика, мошенничество (маски доменов)",
                Kind.ADS,
                github("hagezi/dns-blocklists/main/wildcard/pro-onlydomains.txt"),
                wildcard = true, sizeHint = "≈ 5 МБ"),
            Source("stevenblack", "StevenBlack Unified", "Реклама и вредоносные домены (hosts)",
                Kind.ADS, github("StevenBlack/hosts/master/hosts"), sizeHint = "≈ 3 МБ"),
            Source("anudeep", "Anudeep's Blacklist", "Рекламные серверы и трекеры (hosts)",
                Kind.ADS, github("anudeepND/blacklist/master/adservers.txt"), sizeHint = "≈ 1,3 МБ"),
            Source("ph00lt0", "ph00lt0 Blocklist", "Статистика, аналитика, брокеры данных, баннеры согласия",
                Kind.TRACKERS, github("ph00lt0/blocklist/master/blocklist.txt"), sizeHint = "≈ 0,8 МБ"),
            Source("win-spy", "Телеметрия Windows · MetaCubeX", "win-spy — домены слежки Windows (для ПК за точкой доступа)",
                Kind.TRACKERS, geosite("win-spy"), sizeHint = "≈ 0,3 тыс."),
            Source("spy-hosts", "WindowsSpyBlocker", "Слежка Windows и Microsoft (hosts)",
                Kind.TRACKERS, github("crazy-max/WindowsSpyBlocker/master/data/hosts/spy.txt"), sizeHint = "≈ 350"),
            Source("smarttv", "Smart-TV телеметрия", "Домены, через которые ТВ отправляют данные и рекламу",
                Kind.TRACKERS, github("Perflyst/PiHoleBlocklist/master/SmartTV.txt"), sizeHint = "≈ 500"),
            Source("antimalware", "Anti-Malware (Dandelion Sprout)", "Домены вредоносных и мошеннических сайтов (hosts)",
                Kind.MALWARE,
                github("DandelionSprout/adfilt/master/Alternate%20versions%20Anti-Malware%20List/AntiMalwareHosts.txt"),
                sizeHint = "≈ 0,4 МБ"),
        )
    }
}
