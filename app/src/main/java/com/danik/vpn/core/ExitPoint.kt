package com.danik.vpn.core

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

/** Адрес и страна, которые сейчас видят сайты. */
data class ExitPoint(val ip: String, val country: String)

/**
 * Спрашивает внешний адрес у Cloudflare. Заодно это проверка, что через туннель идёт интернет.
 * Запрос идёт строго через сеть VPN: обычное соединение могло открыться ещё до неё и показать
 * настоящий адрес человека вместо адреса сервера.
 */
suspend fun findExitPoint(): ExitPoint? {
    repeat(3) { attempt ->
        delay(attempt * 2_000L)
        val network = Vpn.network.value ?: return@repeat
        runCatching { withContext(Dispatchers.IO) { requestExitPoint(network) } }.getOrNull()?.let { return it }
    }
    return null
}

private fun requestExitPoint(network: Network): ExitPoint? {
    val connection = network.openConnection(URL("https://www.cloudflare.com/cdn-cgi/trace")) as HttpsURLConnection
    connection.connectTimeout = 6_000
    connection.readTimeout = 6_000
    connection.useCaches = false
    connection.setRequestProperty("Connection", "close")
    try {
        val fields = connection.inputStream.bufferedReader().readLines()
            .associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val ip = fields["ip"].orEmpty()
        return if (ip.isEmpty()) null else ExitPoint(ip, fields["loc"].orEmpty())
    } finally {
        connection.disconnect()
    }
}

fun countryName(code: String, language: String): String =
    if (code.length != 2) "" else Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.forLanguageTag(language))
