package work.jetsam.tv

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class MediaItem(
    val publicId: String,
    val title: String,
    val kind: String,
    val year: String,
    val poster: String,
    val overview: String
)
data class MediaSource(val id: String, val name: String)
data class ItemDetails(val item: MediaItem, val sources: List<MediaSource>)
data class StreamSession(val id: String, val token: String, val playlistUrl: String)

private object SessionCipher {
    private const val ALIAS = "jetsam_tv_session_key"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(value: String): String {
        if (value.isBlank()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    fun decrypt(value: String): String {
        if (value.isBlank()) return ""
        return try {
            val bytes = Base64.decode(value, Base64.NO_WRAP)
            if (bytes.size <= 12) return ""
            val iv = bytes.copyOfRange(0, 12)
            val encrypted = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }
}

class JetsamApi(context: Context) {
    private val prefs = context.getSharedPreferences("jetsam-tv", Context.MODE_PRIVATE)
    var baseUrl: String = prefs.getString("baseUrl", "https://jetsam.of.to")!!.trimEnd('/')
        private set
    private var sessionCookie = SessionCipher.decrypt(prefs.getString("sessionCookie", "") ?: "")
    private var kidsCookie = prefs.getString("kidsCookie", "0") ?: "0"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    fun setBaseUrl(value: String) {
        val normalized = value.trim().trimEnd('/')
        require(normalized.startsWith("https://")) { "Use an HTTPS Jetsam URL." }
        if (normalized != baseUrl) {
            // Never forward a session cookie to a different server origin.
            sessionCookie = ""
            kidsCookie = "0"
            prefs.edit().remove("sessionCookie").remove("kidsCookie").apply()
        }
        baseUrl = normalized
        prefs.edit().putString("baseUrl", normalized).apply()
    }

    fun cookieHeader(): String = buildList {
        if (sessionCookie.isNotBlank()) add("jetsam_session=" + sessionCookie)
        if (kidsCookie == "1") add("jetsam_kids_mode=1")
    }.joinToString("; ")

    private fun saveCookies(headers: okhttp3.Headers) {
        headers.values("Set-Cookie").forEach { header ->
            val pair = header.substringBefore(';')
            val name = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            when (name) {
                "jetsam_session" -> sessionCookie = value
                "jetsam_kids_mode" -> kidsCookie = value
            }
        }
        prefs.edit()
            .putString("sessionCookie", SessionCipher.encrypt(sessionCookie))
            .putString("kidsCookie", kidsCookie)
            .apply()
    }

    private suspend fun call(
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        streamToken: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(baseUrl + path)
            .header("Accept", "application/json")
            .header("User-Agent", "Jetsam-Android-TV/1.0")
        val cookie = cookieHeader()
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
        if (!streamToken.isNullOrBlank()) builder.header("x-stream-token", streamToken)
        if (method == "POST") {
            val payload = (body ?: JSONObject()).toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            builder.post(payload)
        } else if (method == "DELETE") {
            builder.delete()
        } else {
            builder.get()
        }
        client.newCall(builder.build()).execute().use { response ->
            saveCookies(response.headers)
            val raw = response.body?.string().orEmpty()
            val json = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    json.optString("error").ifBlank { "Jetsam request failed (" + response.code + ")" }
                )
            }
            json
        }
    }

    suspend fun isSignedIn(): Boolean = call("/api/auth/me").optJSONObject("user") != null

    suspend fun kidsMode(): Boolean = call("/api/kids-mode").optBoolean("enabled")

    suspend fun setKidsMode(enabled: Boolean): Boolean {
        val result = call("/api/kids-mode", "POST", JSONObject().put("enabled", enabled))
        return result.optBoolean("enabled", enabled)
    }

    suspend fun login(identifier: String, password: String): JSONObject =
        call("/api/auth/login", "POST", JSONObject()
            .put("identifier", identifier)
            .put("password", password))

    suspend fun verifyTwoFactor(challenge: String, code: String): JSONObject =
        call("/api/auth/2fa/verify", "POST", JSONObject()
            .put("challenge", challenge)
            .put("code", code))

    suspend fun logout() {
        call("/api/auth/logout", "POST")
        sessionCookie = ""
        prefs.edit().remove("sessionCookie").apply()
    }

    suspend fun home(): List<MediaItem> {
        val json = call("/api/catalog/home")
        val result = mutableListOf<MediaItem>()
        listOf("movies", "tv", "anime").forEach { result += parseItems(json.optJSONArray(it)) }
        val rows = json.optJSONArray("genreRows")
        if (rows != null) for (i in 0 until rows.length()) {
            result += parseItems(rows.optJSONObject(i)?.optJSONArray("items"))
        }
        return result.distinctBy { it.publicId }
    }

    suspend fun browse(kind: String): List<MediaItem> {
        val encoded = URLEncoder.encode(kind, "UTF-8")
        return parseItems(call("/api/catalog/browse?kind=" + encoded + "&page=1&limit=40").optJSONArray("items"))
    }

    suspend fun search(query: String): List<MediaItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val json = call("/api/search?q=" + encoded + "&kind=all")
        return buildList {
            addAll(parseItems(json.optJSONArray("movie")))
            addAll(parseItems(json.optJSONArray("tv")))
            addAll(parseItems(json.optJSONArray("anime")))
        }.distinctBy { it.publicId }
    }

    suspend fun details(publicId: String): ItemDetails {
        val json = call("/api/item/" + URLEncoder.encode(publicId, "UTF-8"))
        val itemJson = json.getJSONObject("item")
        val item = parseItem(itemJson)
        val sources = mutableListOf<MediaSource>()
        val sourceArray = itemJson.optJSONArray("sources")
        if (sourceArray != null) for (i in 0 until sourceArray.length()) {
            val source = sourceArray.optJSONObject(i) ?: continue
            val id = source.optString("id")
            if (id.isNotBlank()) sources += MediaSource(id, source.optString("name", "Source " + (i + 1)))
        }
        return ItemDetails(item, sources)
    }

    suspend fun startStream(item: MediaItem, source: MediaSource): StreamSession {
        val json = call("/api/stream", "POST", JSONObject()
            .put("itemKey", item.publicId)
            .put("sourceId", source.id)
            .put("title", item.title))
        return StreamSession(
            id = json.getString("sessionId"),
            token = json.getString("token"),
            playlistUrl = baseUrl + json.getString("playlistUrl")
        )
    }

    suspend fun heartbeat(stream: StreamSession) {
        call("/api/stream/" + stream.id + "/heartbeat", "POST", JSONObject().put("type", "alive"), stream.token)
    }

    suspend fun stopStream(stream: StreamSession) {
        call("/api/stream/" + stream.id, "DELETE", streamToken = stream.token)
    }

    private fun parseItems(array: JSONArray?): List<MediaItem> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val parsed = parseItem(item)
                if (parsed.publicId.isNotBlank()) add(parsed)
            }
        }
    }

    private fun parseItem(item: JSONObject): MediaItem {
        val posterPath = item.optString("poster")
        return MediaItem(
            publicId = item.optString("publicId"),
            title = item.optString("title", "Untitled"),
            kind = item.optString("kind"),
            year = item.optString("year"),
            poster = if (posterPath.isBlank()) "" else if (posterPath.startsWith("http")) posterPath else baseUrl + posterPath,
            overview = item.optString("overview")
        )
    }
}
