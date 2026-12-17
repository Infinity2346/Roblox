package com.mrtt.client

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/**
 * Режим работы отдельного приложения, выбираемый долгим нажатием в списке приложений.
 *
 * | режим          | трафик через VPN-туннель | фильтр рекламы (DNS) |
 * |----------------|--------------------------|----------------------|
 * | TUNNEL_ADBLOCK | да                       | да                   |
 * | TUNNEL         | да                       | нет                  |
 * | ADBLOCK        | нет                      | да (локальный фильтр)|
 * | DIRECT         | нет                      | нет                  |
 */
internal object AppModes {
    const val TUNNEL_ADBLOCK = "tunnel_adblock"
    const val TUNNEL = "tunnel"
    const val ADBLOCK = "adblock"
    const val DIRECT = "direct"

    /** Идентификатор из прежних версий: «Без туннеля + вырезка рекламы». */
    private const val LEGACY_DIRECT_ADBLOCK = "direct_adblock"

    data class Option(
        val id: String,
        val title: String,
        val short: String,
        val description: String,
        val usesTunnel: Boolean,
        val usesAdBlock: Boolean,
    )

    val options = listOf(
        Option(
            TUNNEL_ADBLOCK, "VPN + AdBlock", "VPN + AD",
            "Трафик идёт через VPN, реклама и трекеры блокируются на уровне DNS.",
            usesTunnel = true, usesAdBlock = true,
        ),
        Option(
            TUNNEL, "Только VPN", "VPN",
            "Трафик идёт через VPN, DNS-запросы приложения не фильтруются.",
            usesTunnel = true, usesAdBlock = false,
        ),
        Option(
            ADBLOCK, "Только AdBlock (без VPN-туннеля)", "AD",
            "Трафик идёт напрямую, мимо туннеля. Реклама блокируется локальным DNS-фильтром (раздел AdBlock → «Без туннеля»).",
            usesTunnel = false, usesAdBlock = true,
        ),
        Option(
            DIRECT, "Напрямую (без VPN и AdBlock)", "Напрямую",
            "Приложение полностью обходит и VPN, и фильтр рекламы.",
            usesTunnel = false, usesAdBlock = false,
        ),
    )

    fun option(id: String): Option = options.firstOrNull { it.id == id } ?: options.first()

    fun title(id: String): String = option(id).title

    fun short(id: String): String = option(id).short

    fun usesTunnel(id: String): Boolean = option(id).usesTunnel

    fun usesAdBlock(id: String): Boolean = option(id).usesAdBlock

    fun parse(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val result = LinkedHashMap<String, String>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = json.optString(key, "").let { if (it == LEGACY_DIRECT_ADBLOCK) ADBLOCK else it }
            if (options.any { it.id == value }) result[key] = value
        }
        return result
    }

    fun pack(modes: Map<String, String>): String {
        val json = JSONObject()
        modes.forEach { (key, value) -> json.put(key, value) }
        return json.toString()
    }

    /**
     * Итоговый режим приложения. Явно выбранный режим главнее; иначе — по флажку в списке:
     * в чёрном списке отмеченное приложение обходит VPN, в белом — идёт через VPN.
     */
    fun effective(pkg: String, selected: Set<String>, whitelist: Boolean, modes: Map<String, String>): String? =
        modes[pkg] ?: when {
            pkg !in selected -> null
            whitelist -> TUNNEL_ADBLOCK
            else -> DIRECT
        }
}

/** Как фильтровать DNS внутри туннеля. */
internal enum class DnsPolicyKind { ALL, NONE, PER_APP }

/** Итог разбора режимов приложений для одного подключения. */
internal data class AppRoutingPlan(
    /** Приложения, которые нужно исключить из VPN (режим «чёрный список»). */
    val disallowed: Set<String>,
    /** Приложения, которые единственные идут в VPN (режим «белый список»); null — не используется. */
    val allowed: Set<String>?,
    val dnsPolicy: DnsPolicyKind,
    /** Пакеты, чьи DNS-запросы внутри туннеля не фильтруются («Только VPN»). */
    val dnsExempt: Set<String>,
)

internal object AppRouting {
    /** Строит план для основного VPN-туннеля. */
    suspend fun tunnelPlan(context: Context): AppRoutingPlan {
        val store = SettingsStore(context)
        store.migrateLegacyWhitelistMode()
        val selected = store.excludedApps.first().split(',').map(String::trim).filter(String::isNotEmpty).toSet()
        val whitelist = store.isWhitelist.first()
        val modes = AppModes.parse(store.appModes.first())
        return buildTunnelPlan(selected, whitelist, modes) { isInstalled(context.packageManager, it) }
    }

    internal fun buildTunnelPlan(
        selected: Set<String>,
        whitelist: Boolean,
        modes: Map<String, String>,
        installed: (String) -> Boolean,
    ): AppRoutingPlan {
        val known = (selected + modes.keys).filter(installed).toSet()
        val inTunnel = known.filter { pkg ->
            AppModes.effective(pkg, selected, whitelist, modes)?.let(AppModes::usesTunnel) == true
        }.toSet()
        val bypass = known.filter { pkg ->
            AppModes.effective(pkg, selected, whitelist, modes)?.let { !AppModes.usesTunnel(it) } == true
        }.toSet()
        val exempt = inTunnel.filter { modes[it] == AppModes.TUNNEL }.toSet()
        val filtered = inTunnel - exempt

        val policy = if (whitelist) {
            when {
                exempt.isEmpty() -> DnsPolicyKind.ALL
                filtered.isEmpty() -> DnsPolicyKind.NONE
                else -> DnsPolicyKind.PER_APP
            }
        } else {
            // Остальные приложения (не из списка) идут через VPN и фильтруются по умолчанию.
            if (exempt.isEmpty()) DnsPolicyKind.ALL else DnsPolicyKind.PER_APP
        }
        return AppRoutingPlan(
            disallowed = if (whitelist) emptySet() else bypass,
            allowed = if (whitelist) inTunnel else null,
            dnsPolicy = policy,
            dnsExempt = exempt,
        )
    }

    /** Пакеты, исключаемые из локального DNS-фильтра (режимы «Только VPN» и «Напрямую»). */
    suspend fun localExcluded(context: Context): Set<String> {
        val store = SettingsStore(context)
        val selected = store.excludedApps.first().split(',').map(String::trim).filter(String::isNotEmpty).toSet()
        val whitelist = store.isWhitelist.first()
        val modes = AppModes.parse(store.appModes.first())
        val pm = context.packageManager
        return (selected + modes.keys).filter { isInstalled(pm, it) }.filter { pkg ->
            val mode = if (whitelist) modes[pkg] else AppModes.effective(pkg, selected, false, modes)
            mode == AppModes.DIRECT || mode == AppModes.TUNNEL
        }.toSet()
    }

    private fun isInstalled(pm: PackageManager, pkg: String): Boolean = try {
        pm.getApplicationInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}
