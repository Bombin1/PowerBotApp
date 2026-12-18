package com.example.data.remote

import com.example.BuildConfig
import com.example.data.local.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class CitySource(
    val name: String,
    val oblenergo: String,
    val jsonUrl: String
)

data class CitySourcesRefreshResult(
    val cities: List<CitySource>,
    val updatedFromRemote: Boolean,
    val errorMessage: String? = null
)

object OutageSources {

    const val REMOTE_CITY_SOURCES_URL =
        "https://raw.githubusercontent.com/Bombin1/PowerBotApp/refs/heads/main/CITY_SOURCES.json"
    private const val REMOTE_CITY_SOURCES_FALLBACK_URL =
        "https://raw.githubusercontent.com/Bombin1/PowerBotApp/main/CITY_SOURCES.json"
    private const val REMOTE_CITY_SOURCES_API_URL =
        "https://api.github.com/repos/Bombin1/PowerBotApp/contents/CITY_SOURCES.json?ref=main"

    private val DEFAULT_CITY_SOURCES: Map<String, String> = linkedMapOf(
        "Київ" to "https://raw.githubusercontent.com/Baskerville42/outage-data-ua/main/data/kyiv.json",
        "Дніпро" to "https://raw.githubusercontent.com/Baskerville42/outage-data-ua/main/data/dnipro.json",
        "Одеса" to "https://raw.githubusercontent.com/Baskerville42/outage-data-ua/main/data/odesa.json",
        "Вінниця" to "https://raw.githubusercontent.com/olnet93/gpv-voe-vinnytsia/main/data/Vinnytsiaoblenerho.json",
        "Черкаси" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Cherkasyoblenergo.json",
        "Чернігів" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Chernihivoblenergo.json",
        "Харків" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Kharkivoblenerho.json",
        "Хмельницький" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Khmelnytskoblenerho.json",
        "Львів" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Lvivoblenerho.json",
        "Полтава" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Poltavaoblenergo.json",
        "Івано-Франківськ" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Prykarpattiaoblenerho.json",
        "Рівне" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Rivneoblenergo.json",
        "Тернопіль" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Ternopiloblenerho.json",
        "Ужгород" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Zakarpattiaoblenerho.json",
        "Запоріжжя" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Zaporizhzhiaoblenergo.json",
        "Житомир" to "https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Zhytomyroblenergo.json"
    )

    private val OBLENERGO_NAMES = mapOf(
        "Київ" to "ДТЕК Київські електромережі",
        "Дніпро" to "ДТЕК Дніпровські електромережі",
        "Одеса" to "ДТЕК Одеські електромережі",
        "Вінниця" to "Вінницяобленерго",
        "Черкаси" to "Черкасиобленерго",
        "Чернігів" to "Чернігівобленерго",
        "Чернівці" to "Чернівціобленерго",
        "Харків" to "Харківобленерго",
        "Хмельницький" to "Хмельницькобленерго",
        "Львів" to "Львівобленерго",
        "Луцьк" to "Волиньобленерго",
        "Полтава" to "Полтаваобленерго",
        "Івано-Франківськ" to "Прикарпаттяобленерго",
        "Рівне" to "Рівнеобленерго",
        "Тернопіль" to "Тернопільобленерго",
        "Ужгород" to "Закарпаттяобленерго",
        "Запоріжжя" to "Запоріжжяобленерго",
        "Житомир" to "Житомиробленерго",
        "Кропивницький" to "Кіровоградобленерго",
        "Миколаїв" to "Миколаївобленерго",
        "Суми" to "Сумиобленерго",
        "Херсон" to "Херсонобленерго"
    )

    private val DEFAULT_CITIES: List<CitySource> = DEFAULT_CITY_SOURCES.map { (cityName, url) ->
        CitySource(
            name = cityName,
            oblenergo = OBLENERGO_NAMES[cityName] ?: "${cityName}обленерго",
            jsonUrl = url
        )
    }

    @Volatile
    var CITIES: List<CitySource> = DEFAULT_CITIES
        private set

    private val _citiesFlow = MutableStateFlow(DEFAULT_CITIES)
    val citiesFlow: StateFlow<List<CitySource>> = _citiesFlow.asStateFlow()

    val CITY_SOURCES: Map<String, String>
        get() = CITIES.associate { it.name to it.jsonUrl }

    fun initFromCache(preferences: AppPreferences) {
        val cached = preferences.cachedCitySourcesJson
        if (cached.isNotBlank()) {
            val parsed = parseCitySourcesJson(cached)
            if (parsed.isNotEmpty()) {
                applyCities(parsed)
            }
        }
    }

    suspend fun refreshFromGitHub(
        preferences: AppPreferences? = null,
        bypassCache: Boolean = true
    ): List<CitySource> {
        return refreshFromGitHubWithResult(preferences, bypassCache).cities
    }

    suspend fun refreshFromGitHubWithResult(
        preferences: AppPreferences? = null,
        bypassCache: Boolean = true
    ): CitySourcesRefreshResult = withContext(Dispatchers.IO) {
        if (preferences != null && CITIES === DEFAULT_CITIES) {
            initFromCache(preferences)
        }

        val endpoints = listOf(
            // GitHub Contents API raw avoids Fastly 5-minute CDN caching after commits
            Triple(REMOTE_CITY_SOURCES_API_URL, "application/vnd.github.raw+json", false),
            Triple(REMOTE_CITY_SOURCES_URL, "application/json, text/plain, */*", true),
            Triple(REMOTE_CITY_SOURCES_FALLBACK_URL, "application/json, text/plain, */*", true)
        )

        var lastError: String? = null
        for ((url, acceptHeader, appendTimestamp) in endpoints) {
            val (body, err) = fetchRawText(
                urlString = url,
                acceptHeader = acceptHeader,
                bypassCache = bypassCache,
                appendTimestamp = appendTimestamp
            )
            if (!body.isNullOrBlank()) {
                val parsed = parseCitySourcesJson(body)
                if (parsed.isNotEmpty()) {
                    applyCities(parsed)
                    preferences?.cachedCitySourcesJson = body
                    return@withContext CitySourcesRefreshResult(
                        cities = parsed,
                        updatedFromRemote = true,
                        errorMessage = null
                    )
                } else {
                    lastError = "не вдалося розпізнати формат CITY_SOURCES.json"
                }
            } else if (!err.isNullOrBlank()) {
                lastError = err
            }
        }

        CitySourcesRefreshResult(
            cities = CITIES,
            updatedFromRemote = false,
            errorMessage = lastError ?: "немає мережі"
        )
    }

    private fun fetchRawText(
        urlString: String,
        acceptHeader: String,
        bypassCache: Boolean,
        appendTimestamp: Boolean
    ): Pair<String?, String?> {
        val targetUrl = if (bypassCache && appendTimestamp) {
            ScheduleParser.buildFreshUrl(urlString, bypassCache = true)
        } else {
            urlString
        }
        val firstAttempt = executeRawRequest(targetUrl, acceptHeader, bypassCache)
        if (firstAttempt.first != null) return firstAttempt
        if (targetUrl != urlString) {
            return executeRawRequest(urlString, acceptHeader, bypassCache)
        }
        return firstAttempt
    }

    private fun executeRawRequest(
        urlString: String,
        acceptHeader: String,
        bypassCache: Boolean
    ): Pair<String?, String?> {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 12000
                requestMethod = "GET"
                instanceFollowRedirects = true
                if (bypassCache) {
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate")
                    setRequestProperty("Pragma", "no-cache")
                }
                setRequestProperty("User-Agent", "PowerBot-Android/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", acceptHeader)
            }
            val code = connection.responseCode
            if (code in 200..299) {
                val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                Pair(text, null)
            } else {
                Pair(null, "HTTP $code")
            }
        } catch (e: Exception) {
            Pair(null, e.message ?: "помилка мережі")
        } finally {
            connection?.disconnect()
        }
    }

    private fun applyCities(cities: List<CitySource>) {
        CITIES = cities
        _citiesFlow.value = cities
    }

    fun getCitySource(name: String): CitySource? {
        return CITIES.find { it.name.equals(name, ignoreCase = true) }
    }

    fun parseCitySourcesJson(jsonString: String): List<CitySource> {
        val cleaned = cleanBomAndWhitespace(jsonString)
        if (cleaned.isBlank()) return emptyList()

        val candidates = buildList {
            add(cleaned)
            val relaxed = stripCommentsAndTrailingCommas(cleaned)
            if (relaxed != cleaned) add(relaxed)
            // Handle files written as bare `"City": "https://..."` lines without outer `{ }` braces
            if (!cleaned.startsWith("{") && !cleaned.startsWith("[")) {
                val wrapped = "{\n$cleaned\n}"
                add(wrapped)
                val wrappedRelaxed = stripCommentsAndTrailingCommas(wrapped)
                if (wrappedRelaxed != wrapped) add(wrappedRelaxed)
            }
        }

        for (candidate in candidates) {
            parseJsonCore(candidate)?.let { parsed ->
                if (parsed.isNotEmpty()) {
                    return parsed
                        .distinctBy { it.name.lowercase() }
                        .sortedBy { city ->
                            val idx = candidate.indexOf("\"${city.name}\"")
                            if (idx >= 0) idx else Int.MAX_VALUE
                        }
                }
            }
        }

        // 3. Fallback line-by-line regex for `"City": "https://..."` pairs
        val regexParsed = parseKeyValuePairsRegex(cleaned)
        if (regexParsed.isNotEmpty()) {
            return regexParsed.distinctBy { it.name.lowercase() }
        }

        return emptyList()
    }

    private fun parseKeyValuePairsRegex(text: String): List<CitySource> {
        val regex = Regex(""""([^"\r\n]+)"\s*:\s*"(https?://[^"\r\n]+)"""")
        val list = mutableListOf<CitySource>()
        for (match in regex.findAll(text)) {
            val city = match.groupValues[1].trim()
            val url = normalizeCityUrl(match.groupValues[2])
            if (city.isNotBlank() && isValidUrl(url)) {
                list.add(
                    CitySource(
                        name = city,
                        oblenergo = resolveOblenergoName(city, null, emptyMap()),
                        jsonUrl = url
                    )
                )
            }
        }
        return list
    }

    private fun parseJsonCore(text: String): List<CitySource>? {
        return try {
            when {
                text.startsWith("[") -> parseArray(JSONArray(text), emptyMap())
                text.startsWith("{") -> {
                    val root = JSONObject(text)
                    // Handle GitHub Contents API JSON if raw Accept header was ignored
                    if (root.optString("encoding", "").equals("base64", ignoreCase = true) &&
                        root.has("content")
                    ) {
                        val decoded = decodeBase64Utf8(root.optString("content", ""))
                        if (decoded.isNotBlank()) {
                            return parseCitySourcesJson(decoded)
                        }
                    }
                    parseObject(root)
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun cleanBomAndWhitespace(input: String): String {
        return input
            .trim()
            .trimStart('\uFEFF', '\u200B', '\u00A0')
            .trim()
    }

    private fun stripCommentsAndTrailingCommas(input: String): String {
        val sb = StringBuilder(input.length)
        var inString = false
        var escaped = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (inString) {
                sb.append(c)
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                i++
                continue
            }

            if (c == '"') {
                inString = true
                sb.append(c)
                i++
                continue
            }

            // Line comment //
            if (c == '/' && i + 1 < input.length && input[i + 1] == '/') {
                i += 2
                while (i < input.length && input[i] != '\n') i++
                continue
            }

            // Block comment /* ... */
            if (c == '/' && i + 1 < input.length && input[i + 1] == '*') {
                i += 2
                while (i + 1 < input.length && !(input[i] == '*' && input[i + 1] == '/')) i++
                i += 2
                continue
            }

            // Trailing comma before } or ]
            if (c == ',') {
                var j = i + 1
                while (j < input.length && input[j].isWhitespace()) j++
                if (j < input.length && (input[j] == '}' || input[j] == ']')) {
                    i++
                    continue
                }
            }

            sb.append(c)
            i++
        }
        return cleanBomAndWhitespace(sb.toString())
    }

    private fun decodeBase64Utf8(base64Raw: String): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val bytes = mutableListOf<Byte>()
        var buffer = 0
        var bits = 0
        for (ch in base64Raw) {
            if (ch == '=' || ch.isWhitespace()) continue
            val idx = alphabet.indexOf(ch)
            if (idx < 0) continue
            buffer = (buffer shl 6) or idx
            bits += 6
            if (bits >= 8) {
                bits -= 8
                bytes.add(((buffer shr bits) and 0xFF).toByte())
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun parseObject(root: JSONObject): List<CitySource> {
        val extraOblenergoNames = mutableMapOf<String, String>()
        val oblObj = root.optJSONObject("oblenergo")
            ?: root.optJSONObject("OBLENERGO_NAMES")
            ?: root.optJSONObject("oblenergo_names")
            ?: root.optJSONObject("oblenergoNames")
        if (oblObj != null) {
            val oKeys = oblObj.keys()
            while (oKeys.hasNext()) {
                val k = oKeys.next().trim()
                val v = oblObj.optString(k, "").trim()
                if (k.isNotBlank() && v.isNotBlank()) {
                    extraOblenergoNames[k] = v
                }
            }
        }

        val wrapperKeys = listOf(
            "cities", "CITIES", "CITY_SOURCES", "city_sources", "citySources",
            "sources", "regions", "parsers", "data", "items", "list"
        )
        for (wrapperKey in wrapperKeys) {
            if (root.has(wrapperKey)) {
                val arr = root.optJSONArray(wrapperKey)
                if (arr != null) {
                    val parsed = parseArray(arr, extraOblenergoNames)
                    if (parsed.isNotEmpty()) return parsed
                }
                val obj = root.optJSONObject(wrapperKey)
                if (obj != null) {
                    val parsed = parseFlatOrNestedObject(obj, extraOblenergoNames)
                    if (parsed.isNotEmpty()) return parsed
                }
            }
        }

        val direct = parseFlatOrNestedObject(root, extraOblenergoNames)
        if (direct.isNotEmpty()) return direct

        // Fallback: scan any nested JSONArray or JSONObject child
        val rootKeys = root.keys()
        while (rootKeys.hasNext()) {
            val k = rootKeys.next()
            if (k.equals("oblenergo", true) ||
                k.equals("OBLENERGO_NAMES", true) ||
                k.equals("oblenergo_names", true) ||
                k.equals("oblenergoNames", true)
            ) {
                continue
            }
            when (val child = root.opt(k)) {
                is JSONArray -> {
                    val parsed = parseArray(child, extraOblenergoNames)
                    if (parsed.isNotEmpty()) return parsed
                }
                is JSONObject -> {
                    val parsed = parseFlatOrNestedObject(child, extraOblenergoNames)
                    if (parsed.isNotEmpty()) return parsed
                }
            }
        }

        return emptyList()
    }

    private fun parseFlatOrNestedObject(
        obj: JSONObject,
        extraOblenergoNames: Map<String, String>
    ): List<CitySource> {
        val list = mutableListOf<CitySource>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next().trim()
            if (key.isBlank()) continue
            if (key.equals("oblenergo", true) ||
                key.equals("OBLENERGO_NAMES", true) ||
                key.equals("oblenergo_names", true) ||
                key.equals("oblenergoNames", true)
            ) {
                continue
            }

            when (val value = obj.opt(key)) {
                is String -> {
                    val url = normalizeCityUrl(value)
                    if (isValidUrl(url)) {
                        list.add(
                            CitySource(
                                name = key,
                                oblenergo = resolveOblenergoName(key, null, extraOblenergoNames),
                                jsonUrl = url
                            )
                        )
                    }
                }
                is JSONObject -> {
                    val url = normalizeCityUrl(extractUrl(value))
                    val explicitName = extractName(value).ifBlank { key }
                    val explicitObl = extractOblenergo(value)
                    if (isValidUrl(url)) {
                        list.add(
                            CitySource(
                                name = explicitName,
                                oblenergo = resolveOblenergoName(explicitName, explicitObl, extraOblenergoNames),
                                jsonUrl = url
                            )
                        )
                    }
                }
            }
        }
        return list
    }

    private fun parseArray(
        arr: JSONArray,
        extraOblenergoNames: Map<String, String>
    ): List<CitySource> {
        val list = mutableListOf<CitySource>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val name = extractName(item)
            val url = normalizeCityUrl(extractUrl(item))
            val explicitObl = extractOblenergo(item)
            if (name.isNotBlank() && isValidUrl(url)) {
                list.add(
                    CitySource(
                        name = name,
                        oblenergo = resolveOblenergoName(name, explicitObl, extraOblenergoNames),
                        jsonUrl = url
                    )
                )
            }
        }
        return list
    }

    private fun extractName(obj: JSONObject): String {
        return obj.optString("name", "")
            .ifBlank { obj.optString("city", "") }
            .ifBlank { obj.optString("cityName", "") }
            .ifBlank { obj.optString("city_name", "") }
            .ifBlank { obj.optString("region", "") }
            .ifBlank { obj.optString("title", "") }
            .ifBlank { obj.optString("label", "") }
            .trim()
    }

    private fun extractUrl(obj: JSONObject): String {
        return obj.optString("jsonUrl", "")
            .ifBlank { obj.optString("url", "") }
            .ifBlank { obj.optString("json_url", "") }
            .ifBlank { obj.optString("link", "") }
            .ifBlank { obj.optString("href", "") }
            .ifBlank { obj.optString("src", "") }
            .ifBlank { obj.optString("source", "") }
            .ifBlank { obj.optString("file", "") }
            .ifBlank { obj.optString("json", "") }
            .ifBlank { obj.optString("path", "") }
            .trim()
    }

    private fun extractOblenergo(obj: JSONObject): String? {
        return obj.optString("oblenergo", "")
            .ifBlank { obj.optString("operator", "") }
            .ifBlank { obj.optString("company", "") }
            .ifBlank { obj.optString("provider", "") }
            .ifBlank { obj.optString("dso", "") }
            .ifBlank { obj.optString("subtitle", "") }
            .ifBlank { obj.optString("description", "") }
            .ifBlank { obj.optString("обленерго", "") }
            .trim()
            .takeIf { it.isNotBlank() }
    }

    private fun normalizeCityUrl(rawUrl: String): String {
        val url = rawUrl.trim()
        val blobRegex = Regex("""^https?://github\.com/([^/]+)/([^/]+)/blob/(.+)$""", RegexOption.IGNORE_CASE)
        val match = blobRegex.find(url)
        if (match != null) {
            val owner = match.groupValues[1]
            val repo = match.groupValues[2]
            val rest = match.groupValues[3]
            return "https://raw.githubusercontent.com/$owner/$repo/$rest"
        }
        return url
    }

    private fun resolveOblenergoName(
        cityName: String,
        explicit: String?,
        extraMap: Map<String, String>
    ): String {
        if (!explicit.isNullOrBlank()) return explicit
        return extraMap[cityName]
            ?: extraMap.entries.find { it.key.equals(cityName, ignoreCase = true) }?.value
            ?: OBLENERGO_NAMES[cityName]
            ?: OBLENERGO_NAMES.entries.find { it.key.equals(cityName, ignoreCase = true) }?.value
            ?: "${cityName}обленерго"
    }

    private fun isValidUrl(url: String): Boolean {
        return url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true)
    }
}


