package com.mrtt.client

import java.io.File
import java.net.URI

/**
 * Набор правил DNS-фильтра: точные домены, суффиксы («+.example.com» — домен и все поддомены)
 * и исключения («@@example.com»). Формат совпадает с файлом, который читает Rust-движок.
 */
internal class DnsRules(
    private val exact: Set<String>,
    private val suffix: Set<String>,
    private val allow: Set<String>,
) {
    val size: Int get() = exact.size + suffix.size

    /** true — домен нужно заблокировать. */
    fun matches(rawDomain: String): Boolean {
        val domain = rawDomain.trim().trimEnd('.').lowercase()
        if (domain.isEmpty()) return false
        if (allow.isNotEmpty() && inSuffixSet(allow, domain)) return false
        return domain in exact || inSuffixSet(suffix, domain)
    }

    /** Какое правило сработало — для проверки домена в интерфейсе. */
    fun explain(rawDomain: String): String? {
        val domain = rawDomain.trim().trimEnd('.').lowercase()
        if (domain.isEmpty()) return null
        if (allow.isNotEmpty() && inSuffixSet(allow, domain)) return null
        if (domain in exact) return domain
        var current = domain
        while (true) {
            if (current in suffix) return "+.$current"
            val dot = current.indexOf('.')
            if (dot < 0) return null
            current = current.substring(dot + 1)
        }
    }

    private fun inSuffixSet(set: Set<String>, domain: String): Boolean {
        var current = domain
        while (true) {
            if (current in set) return true
            val dot = current.indexOf('.')
            if (dot < 0) return false
            current = current.substring(dot + 1)
        }
    }

    companion object {
        val EMPTY = DnsRules(emptySet(), emptySet(), emptySet())

        fun load(file: File): DnsRules {
            if (!file.isFile) return EMPTY
            val exact = HashSet<String>()
            val suffix = HashSet<String>()
            val allow = HashSet<String>()
            file.useLines { lines ->
                lines.forEach { raw ->
                    val line = raw.trim()
                    when {
                        line.isEmpty() -> Unit
                        line.startsWith("@@") -> allow.add(line.substring(2).lowercase())
                        line.startsWith("+.") -> suffix.add(line.substring(2).lowercase())
                        else -> exact.add(line.lowercase())
                    }
                }
            }
            return DnsRules(exact, suffix, allow)
        }
    }
}

/** Разбор строк разных форматов списков в правила фильтра. */
internal object ListParser {
    private val DOMAIN = Regex("([a-z0-9_-]{1,63}\\.)+[a-z0-9_-]{1,63}")
    private val HOST_IPS = setOf("0.0.0.0", "127.0.0.1", "::", "::1", "0", "255.255.255.255", "127.0.1.1")
    private val LOCAL_NAMES = setOf(
        "localhost", "localhost.localdomain", "local", "broadcasthost", "ip6-localhost", "ip6-loopback",
        "ip6-localnet", "ip6-mcastprefix", "ip6-allnodes", "ip6-allrouters", "ip6-allhosts", "0.0.0.0",
    )
    private val SAFE_OPTIONS = setOf("important", "all", "third-party", "3p", "doc", "document", "popup")

    /**
     * Приводит строку списка к правилу «example.com» (точный домен) или «+.example.com»
     * (домен и поддомены). null — строка не содержит применимого DNS-правила.
     * [wildcardPlain] — голые домены считать суффиксами (списки вида «onlydomains»).
     */
    fun parse(raw: String, wildcardPlain: Boolean = false): String? {
        var line = raw.trim().removePrefix("\uFEFF")
        if (line.isEmpty() || line.length > 300) return null
        val first = line[0]
        if (first == '#' || first == '!' || first == '[' || first == '/' || line.startsWith("@@")) return null
        if (first == '-') line = line.removePrefix("-").trim().trim('\'', '"')
        if (line.startsWith("payload:")) return null

        // Clash / mihomo: DOMAIN-SUFFIX,example.com  /  DOMAIN,example.com
        if (line.startsWith("DOMAIN-SUFFIX,", ignoreCase = true)) {
            return normalize(line.substringAfter(',').substringBefore(','), suffix = true)
        }
        if (line.startsWith("DOMAIN,", ignoreCase = true)) {
            return normalize(line.substringAfter(',').substringBefore(','), suffix = false)
        }
        if (line.contains(',') && line.substringBefore(',').all { it.isUpperCase() || it == '-' }) return null

        // AdBlock: ||example.com^ (с безопасными опциями)
        if (line.startsWith("||")) {
            val body = line.substring(2)
            val caret = body.indexOf('^')
            if (caret <= 0) return null
            val options = body.substring(caret + 1)
            if (options.isNotEmpty()) {
                if (!options.startsWith("$")) return null
                val parts = options.substring(1).split(',')
                if (parts.any { it !in SAFE_OPTIONS }) return null
            }
            return normalize(body.substring(0, caret), suffix = true)
        }

        // Комментарий после правила
        val hash = line.indexOf('#')
        if (hash > 0) line = line.substring(0, hash).trim()

        // hosts: «0.0.0.0 example.com»
        val tokens = line.split(' ', '\t').filter { it.isNotEmpty() }
        if (tokens.size >= 2 && (tokens[0] in HOST_IPS)) {
            return normalize(tokens[1], suffix = false)
        }
        if (tokens.size != 1) return null
        val token = tokens[0].trim('\'', '"', ',')
        if (token.contains('/') || token.contains('*') && !token.startsWith("*.")) return null

        // domain-set: «+.example.com», «.example.com», «*.example.com»
        return when {
            token.startsWith("+.") -> normalize(token.substring(2), suffix = true)
            token.startsWith("*.") -> normalize(token.substring(2), suffix = true)
            token.startsWith(".") -> normalize(token.substring(1), suffix = true)
            else -> normalize(token, suffix = wildcardPlain)
        }
    }

    fun isDomain(value: String): Boolean {
        val v = value.trim().lowercase().trimEnd('.')
        if (v.isEmpty() || v.length > 253 || !DOMAIN.matches(v)) return false
        val tld = v.substringAfterLast('.')
        return tld.any { it in 'a'..'z' } && v !in LOCAL_NAMES
    }

    /** Домен из произвольного ввода пользователя (домен, URL, «*.домен»). */
    fun domainFromInput(raw: String): String? {
        var value = raw.trim().lowercase()
        if (value.startsWith("http://") || value.startsWith("https://")) {
            value = runCatching { URI.create(value).host.orEmpty() }.getOrDefault("")
        }
        value = value.removePrefix("||").substringBefore('^').removePrefix("*.").removePrefix("+.").removePrefix(".")
            .substringBefore('/').trimEnd('.')
        return value.takeIf(::isDomain)
    }

    private fun normalize(domain: String, suffix: Boolean): String? {
        val value = domain.trim().lowercase().trimEnd('.')
        if (!isDomain(value)) return null
        return if (suffix) "+.$value" else value
    }
}
