package com.danik.vpn.core

import org.amnezia.awg.config.Config
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.StringReader
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Сервер из встроенного набора. Параметры подключения наружу не отдаются, видны только название и место. */
class Server(
    val id: String,
    val icon: String,
    private val names: Map<String, String>,
    private val places: Map<String, String>,
    private val conf: String,
) {
    fun name(language: String) = names[language] ?: names.getValue("ru")
    fun place(language: String) = places[language] ?: places.getValue("ru")
    internal fun config(): Config = Config.parse(BufferedReader(StringReader(conf)))
}

/** Читает servers.bin, который собирает tools/servers.py: 12 байт nonce, дальше AES-256-GCM. */
object Vault {
    fun key(a: String, b: String): ByteArray {
        val left = a.chunked(2)
        val right = b.chunked(2)
        return ByteArray(left.size) { (left[it].toInt(16) xor right[it].toInt(16)).toByte() }
    }

    fun open(bundle: ByteArray, key: ByteArray): List<Server> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, bundle, 0, 12))
        val servers = JSONArray(String(cipher.doFinal(bundle, 12, bundle.size - 12), Charsets.UTF_8))
        return List(servers.length()) { index ->
            val item = servers.getJSONObject(index)
            Server(
                id = item.getString("id"),
                icon = item.getString("icon"),
                names = item.getJSONObject("name").strings(),
                places = item.getJSONObject("place").strings(),
                conf = item.getString("conf"),
            )
        }
    }

    private fun JSONObject.strings() = keys().asSequence().associateWith { getString(it) }
}
