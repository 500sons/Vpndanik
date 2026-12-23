package com.danik.vpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

/** Адрес и страна, которые сейчас видят сайты. */
data class ExitPoint(val ip: String, val country: String)

/** Спрашивает внешний адрес у Cloudflare. Заодно это проверка, что через туннель идёт интернет. */
suspend fun findExitPoint(): ExitPoint? {
    repeat(3) { attempt ->
        delay(attempt * 2_000L)
        runCatching { withContext(Dispatchers.IO) { requestExitPoint() } }.getOrNull()?.let { return it }
    }
    return null
}

private fun requestExitPoint(): ExitPoint? {
    val connection = URL("https://www.cloudflare.com/cdn-cgi/trace").openConnection() as HttpsURLConnection
    connection.connectTimeout = 6_000
    connection.readTimeout = 6_000
    connection.useCaches = false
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
    if (code.length != 2) "" else Locale.Builder().setRegion(code).build().getDisplayCountry(Locale(language))
