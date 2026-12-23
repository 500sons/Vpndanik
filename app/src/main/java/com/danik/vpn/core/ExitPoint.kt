package com.danik.vpn.core

import android.net.Network
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Адрес и страна, которые сейчас видят сайты. Пустые, если интернет есть, а узнать адрес не вышло. */
data class ExitPoint(val ip: String, val country: String)

/**
 * Открывает через туннель страницу Cloudflare, где написан внешний адрес, а если она молчит, страницу
 * Google. Null значит, что через сервер не открывается ничего: такое бывает и после удачного
 * рукопожатия, например когда у конфига истёк срок.
 *
 * Запросы идут строго через сеть VPN: обычное соединение могло открыться ещё до неё и показать
 * настоящий адрес человека вместо адреса сервера.
 */
suspend fun checkInternet(network: Network): ExitPoint? {
    val found = CompletableDeferred<ExitPoint>()
    // Сетевые вызовы нельзя прервать, поэтому по истечении времени они доживают сами по себе
    val requests = CoroutineScope(Dispatchers.IO)
    requests.launch {
        while (true) {
            runCatching { requestExitPoint(network) }.getOrNull()?.let { found.complete(it) }
            delay(500)
        }
    }
    requests.launch {
        delay(3_000)
        while (true) {
            runCatching { requestAnything(network) }.onSuccess { found.complete(ExitPoint("", "")) }
            delay(500)
        }
    }
    return withTimeoutOrNull(8_000) { found.await() }.also { requests.cancel() }
}

private fun requestExitPoint(network: Network): ExitPoint? {
    val exit = requestTrace(network, "www.cloudflare.com") ?: return null
    if (':' !in exit.ip) return exit
    // По IPv4 адрес короче и привычнее. Соединение уже проверено, так что неудача здесь не страшна
    return runCatching { requestTrace(network, "1.1.1.1") }.getOrNull() ?: exit
}

private fun requestTrace(network: Network, host: String) = open(network, "https://$host/cdn-cgi/trace") {
    val fields = inputStream.bufferedReader().readLines()
        .associate { it.substringBefore('=') to it.substringAfter('=', "") }
    fields["ip"]?.let { ExitPoint(it, fields["loc"].orEmpty()) }
}

private fun requestAnything(network: Network) = open(network, "https://www.google.com/generate_204") {
    check(responseCode == HttpURLConnection.HTTP_NO_CONTENT)
}

private fun <T> open(network: Network, url: String, read: HttpURLConnection.() -> T): T {
    val connection = network.openConnection(URL(url)) as HttpURLConnection
    connection.connectTimeout = 4_000
    connection.readTimeout = 4_000
    connection.useCaches = false
    connection.setRequestProperty("Connection", "close")
    try {
        return connection.read()
    } finally {
        connection.disconnect()
    }
}

fun countryName(code: String, language: String): String =
    if (code.length != 2) "" else Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.forLanguageTag(language))
