package com.mrtt.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

/**
 * Каталог готовых списков доменов MetaCubeX. Российские и зарубежные списки скачиваются и
 * добавляются в маршруты; рекламные подключаются к фильтру AdBlock.
 */
internal object RuDomainLists {
    enum class Category(val title: String) {
        RUSSIAN("Российские домены"),
        FOREIGN("Зарубежные домены"),
        ADBLOCK("AdBlock"),
    }

    data class Preset(
        val id: String,
        val name: String,
        val description: String,
        val category: Category,
        /** Имя списка geosite (для маршрутов) или id источника AdBlock. */
        val key: String,
    )

    val presets: List<Preset> = listOf(
        Preset("ru", "Российские сайты", "category-ru · сайты RU-сегмента", Category.RUSSIAN, "category-ru"),
        Preset("yandex", "Яндекс", "yandex · сервисы Яндекса", Category.RUSSIAN, "yandex"),
        Preset("vk", "VK", "vk · ВКонтакте", Category.RUSSIAN, "vk"),
        Preset("mailru", "Mail.ru Group", "mailru-group · Почта, Облако, Одноклассники", Category.RUSSIAN, "mailru-group"),
        Preset("sber", "Сбер", "sber · банк и сервисы", Category.RUSSIAN, "sber"),
        Preset("ru-bank", "Банки и финансы RU", "category-bank-ru", Category.RUSSIAN, "category-bank-ru"),
        Preset("kaspersky", "Лаборатория Касперского", "kaspersky", Category.RUSSIAN, "kaspersky"),
        Preset("avito", "Авито", "avito · объявления и сервисы", Category.RUSSIAN, "avito"),
        Preset("autoru", "Авто.ру", "autoru · автомобильный сайт", Category.RUSSIAN, "autoru"),
        Preset("4pda", "4PDA", "4pda · форум и сайт", Category.RUSSIAN, "4pda"),
        Preset("2gis", "2ГИС", "2gis · карты и справочник", Category.RUSSIAN, "2gis"),
        Preset("ozon", "Ozon", "ozon · маркетплейс", Category.RUSSIAN, "ozon"),
        Preset("wildberries", "Wildberries", "wildberries · маркетплейс", Category.RUSSIAN, "wildberries"),
        Preset("mvideo", "М.Видео", "mvideo · магазин электроники", Category.RUSSIAN, "mvideo"),
        Preset("rutube", "РуТуб", "rutube · видеосервис", Category.RUSSIAN, "rutube"),
        Preset("ok", "Одноклассники", "ok · соцсеть", Category.RUSSIAN, "ok"),
        Preset("kinopoisk", "Кинопоиск", "kinopoisk · фильмы и сериалы", Category.RUSSIAN, "kinopoisk"),
        Preset("megafon", "МегаФон", "megafon · оператор", Category.RUSSIAN, "megafon"),
        Preset("ai-ru", "Российский ИИ", "category-ai-ru · нейросети RU", Category.RUSSIAN, "category-ai-ru"),
        Preset("betting-ru", "Ставки RU", "category-betting-ru · букмекеры", Category.RUSSIAN, "category-betting-ru"),

        Preset("google", "Google", "google · поиск, Play, сервисы", Category.FOREIGN, "google"),
        Preset("youtube", "YouTube", "youtube", Category.FOREIGN, "youtube"),
        Preset("telegram", "Telegram", "telegram", Category.FOREIGN, "telegram"),
        Preset("meta", "Meta", "meta · Facebook, Instagram, WhatsApp", Category.FOREIGN, "meta"),
        Preset("twitter", "X (Twitter)", "twitter", Category.FOREIGN, "twitter"),
        Preset("discord", "Discord", "discord", Category.FOREIGN, "discord"),
        Preset("netflix", "Netflix", "netflix", Category.FOREIGN, "netflix"),
        Preset("spotify", "Spotify", "spotify", Category.FOREIGN, "spotify"),
        Preset("tiktok", "TikTok", "tiktok", Category.FOREIGN, "tiktok"),
        Preset("openai", "OpenAI", "openai · ChatGPT", Category.FOREIGN, "openai"),
        Preset("ai", "ИИ-сервисы", "category-ai-!cn · зарубежные нейросети", Category.FOREIGN, "category-ai-!cn"),
        Preset("github", "GitHub", "github", Category.FOREIGN, "github"),
        Preset("microsoft", "Microsoft", "microsoft", Category.FOREIGN, "microsoft"),
        Preset("steam", "Steam", "steam", Category.FOREIGN, "steam"),
        Preset("social", "Соцсети (зарубежные)", "category-social-media-!cn", Category.FOREIGN, "category-social-media-!cn"),
        Preset("foreign-all", "Все зарубежные сайты", "geolocation-!cn · очень большой список", Category.FOREIGN, "geolocation-!cn"),

        Preset("ads", "Реклама (весь мир)", "category-ads-all · MetaCubeX", Category.ADBLOCK, "ads"),
        Preset("trackers", "Трекеры и телеметрия", "category-ads-and-telemetry", Category.ADBLOCK, "trackers"),
        Preset("telemetry", "Телеметрия", "category-telemetry", Category.ADBLOCK, "telemetry"),
        Preset("ru-ads", "Российская реклама", "category-ru@ads", Category.ADBLOCK, "ru-ads"),
        Preset("ru-telemetry", "Российские трекеры", "category-ru@telemetry", Category.ADBLOCK, "ru-telemetry"),
        Preset("adguard-ru", "AdGuard Russian", "реклама и счётчики RU", Category.ADBLOCK, "adguard-ru"),
        Preset("adguard-dns", "AdGuard DNS filter", "крупный фильтр · ≈ 5 МБ", Category.ADBLOCK, "adguard-dns"),
        Preset("hagezi-pro", "HaGeZi Pro", "реклама, трекеры, мошенничество · ≈ 5 МБ", Category.ADBLOCK, "hagezi-pro"),
        Preset("stevenblack", "StevenBlack Unified", "hosts · реклама и вредоносные", Category.ADBLOCK, "stevenblack"),
        Preset("anudeep", "Anudeep's Blacklist", "hosts · рекламные серверы", Category.ADBLOCK, "anudeep"),
        Preset("ph00lt0", "ph00lt0 Blocklist", "аналитика и брокеры данных", Category.ADBLOCK, "ph00lt0"),
        Preset("smarttv", "Smart-TV телеметрия", "телевизоры и приставки", Category.ADBLOCK, "smarttv"),
        Preset("antimalware", "Anti-Malware", "вредоносные и мошеннические сайты", Category.ADBLOCK, "antimalware"),
    )

    fun byCategory(category: Category): List<Preset> = presets.filter { it.category == category }

    /** Скачивает список geosite и возвращает чистые домены (без «+.»). Только для RUSSIAN/FOREIGN. */
    suspend fun download(id: String): List<String> = withContext(Dispatchers.IO) {
        val preset = requireNotNull(presets.firstOrNull { it.id == id }) { "Неизвестный список" }
        require(preset.category != Category.ADBLOCK) { "Рекламные списки подключаются к AdBlock" }
        val urls = listOf(
            "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/meta/geo/geosite/${preset.key}.list",
            "https://cdn.jsdelivr.net/gh/MetaCubeX/meta-rules-dat@meta/geo/geosite/${preset.key}.list",
        )
        var lastError: Exception? = null
        for (url in urls) {
            val connection = URI.create(url).toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 12_000
                connection.readTimeout = 45_000
                connection.useCaches = false
                if (connection.responseCode != 200) throw java.io.IOException("HTTP ${connection.responseCode}")
                val domains = linkedSetOf<String>()
                connection.inputStream.use { input ->
                    input.bufferedReader(Charsets.UTF_8).useLines { lines ->
                        lines.forEach { line ->
                            currentCoroutineContext().ensureActive()
                            ListParser.parse(line, wildcardPlain = true)?.removePrefix("+.")?.let { domain ->
                                // YouTube/видео-CDN не должны уходить в обход через RU-каталог.
                                if (!BypassRoutes.isYouTubeRule(domain)) domains.add(domain)
                            }
                        }
                    }
                }
                check(domains.isNotEmpty()) { "Список пуст" }
                return@withContext domains.sorted()
            } catch (e: java.io.IOException) {
                lastError = e
            } catch (e: IllegalStateException) {
                lastError = java.io.IOException(e.message, e)
            } finally {
                connection.disconnect()
            }
        }
        throw java.io.IOException("Не удалось скачать список: ${lastError?.message.orEmpty()}")
    }
}
