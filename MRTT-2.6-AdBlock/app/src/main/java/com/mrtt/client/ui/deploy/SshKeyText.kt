package com.mrtt.client.ui

private val pemBlock = Regex("(-----BEGIN [A-Z0-9 ]+-----)(.*?)(-----END [A-Z0-9 ]+-----)", RegexOption.DOT_MATCHES_ALL)

/**
 * Приводит вставленный ключ к виду, который читает JSch: переводы строк \n,
 * а если ключ вставлен одной строкой (переносы превратились в пробелы),
 * тело PEM снова режется на строки.
 */
internal fun normalizePrivateKey(raw: String): String {
    val text = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
    val block = pemBlock.find(text) ?: return text + "\n"
    val body = block.groupValues[2].trim()
    if ('\n' in body || ':' in body) return text + "\n"
    val base64 = body.split(Regex("\\s+")).joinToString("")
    return block.groupValues[1] + "\n" + base64.chunked(70).joinToString("\n") + "\n" + block.groupValues[3] + "\n"
}
