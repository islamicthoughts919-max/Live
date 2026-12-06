package com.example.data.remote

import android.util.Xml
import com.example.data.model.AddonSourceType
import com.example.data.model.ChannelEntity
import com.example.data.model.EpgProgramEntity
import com.example.data.model.ResolvedStream
import com.example.data.model.StremioAddonEntity
import com.example.data.model.VideoQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

data class ParsedAddonBundle(
    val addon: StremioAddonEntity,
    val channels: List<ChannelEntity>,
    val programs: List<EpgProgramEntity>
)

data class XmlTvProgram(
    val epgChannelId: String,
    val title: String,
    val description: String,
    val category: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val iconUrl: String?
)

class StremioManifestParser(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {

    fun normalizeManifestUrl(rawInput: String): String {
        var trimmed = rawInput.trim()
        if (trimmed.startsWith("stremio://", ignoreCase = true)) {
            trimmed = "https://" + trimmed.removePrefix("stremio://").removePrefix("STREMIO://")
        } else if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed = "https://$trimmed"
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        val isM3u = lower.endsWith(".m3u") || lower.endsWith(".m3u8") || lower.contains("type=m3u")
        if (!isM3u && !lower.endsWith("manifest.json")) {
            trimmed = trimmed.trimEnd('/') + "/manifest.json"
        }
        return trimmed
    }

    fun extractBaseUrl(manifestUrl: String): String {
        return manifestUrl.replace(Regex("/manifest\\.json(\\?.*)?$", RegexOption.IGNORE_CASE), "").trimEnd('/')
    }

    suspend fun fetchAndParseSource(
        rawUrl: String,
        optionalEpgUrl: String? = null,
        existingFavorites: Set<String> = emptySet(),
        startingChannelNumber: Int = 101
    ): Result<ParsedAddonBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = normalizeManifestUrl(rawUrl)
            val bodyText = fetchString(normalizedUrl)
            val trimmedBody = bodyText.trimStart()

            if (trimmedBody.startsWith("#EXTM3U", ignoreCase = true)) {
                parseM3uPlaylist(
                    playlistUrl = normalizedUrl,
                    m3uContent = bodyText,
                    optionalEpgUrl = optionalEpgUrl,
                    existingFavorites = existingFavorites,
                    startingChannelNumber = startingChannelNumber
                )
            } else {
                parseStremioManifestAndCatalogs(
                    manifestUrl = normalizedUrl,
                    manifestJsonText = bodyText,
                    optionalEpgUrl = optionalEpgUrl,
                    existingFavorites = existingFavorites,
                    startingChannelNumber = startingChannelNumber
                )
            }
        }
    }

    private fun parseStremioManifestAndCatalogs(
        manifestUrl: String,
        manifestJsonText: String,
        optionalEpgUrl: String?,
        existingFavorites: Set<String>,
        startingChannelNumber: Int
    ): ParsedAddonBundle {
        val manifest = JSONObject(manifestJsonText)
        val baseUrl = extractBaseUrl(manifestUrl)
        val addonId = manifest.optString("id").ifBlank { "stremio_${baseUrl.hashCode().toUInt()}" }
        val addonName = manifest.optString("name").ifBlank { "Stremio Live TV" }
        val addonDescription = manifest.optString("description").ifBlank { "Stremio Live TV Add-on" }
        val version = manifest.optString("version").ifBlank { "1.0.0" }
        val logoUrl = manifest.optString("logo").takeIf { it.isNotBlank() }

        // Check if manifest itself declares an epg/xmltv field
        val detectedEpgUrl = optionalEpgUrl?.trim()?.takeIf { it.isNotBlank() }
            ?: manifest.optString("epg").takeIf { it.isNotBlank() }
            ?: manifest.optString("epgUrl").takeIf { it.isNotBlank() }
            ?: manifest.optString("xmltv").takeIf { it.isNotBlank() }

        val catalogs = manifest.optJSONArray("catalogs") ?: JSONArray()
        val seenStremioIds = LinkedHashSet<String>()
        val channels = mutableListOf<ChannelEntity>()
        val embeddedPrograms = mutableListOf<EpgProgramEntity>()
        var nextChannelNum = startingChannelNumber

        for (i in 0 until catalogs.length()) {
            val catalogObj = catalogs.optJSONObject(i) ?: continue
            val catType = catalogObj.optString("type").ifBlank { "tv" }
            val catId = catalogObj.optString("id").ifBlank { continue }
            val catName = catalogObj.optString("name").ifBlank { catId }

            val extraArr = catalogObj.optJSONArray("extra")
            var genreOptions = emptyList<String>()
            var genreIsRequired = false
            if (extraArr != null) {
                for (e in 0 until extraArr.length()) {
                    val extraObj = extraArr.optJSONObject(e) ?: continue
                    if (extraObj.optString("name").equals("genre", ignoreCase = true)) {
                        genreIsRequired = extraObj.optBoolean("isRequired", false)
                        val optionsArr = extraObj.optJSONArray("options")
                        if (optionsArr != null) {
                            genreOptions = (0 until optionsArr.length())
                                .mapNotNull { idx -> optionsArr.optString(idx).takeIf { it.isNotBlank() } }
                        }
                    }
                }
            }
            if (genreOptions.isEmpty()) {
                val legacyGenres = catalogObj.optJSONArray("genres")
                if (legacyGenres != null) {
                    genreOptions = (0 until legacyGenres.length())
                        .mapNotNull { idx -> legacyGenres.optString(idx).takeIf { it.isNotBlank() } }
                }
            }

            val catalogUrlsToFetch = mutableListOf<Pair<String, String?>>()
            if (!genreIsRequired) {
                catalogUrlsToFetch.add("$baseUrl/catalog/${encodePath(catType)}/${encodePath(catId)}.json" to null)
            }
            // If genre is required or primary returns nothing, query up to 12 genres
            if (genreIsRequired && genreOptions.isNotEmpty()) {
                genreOptions.take(12).forEach { genre ->
                    catalogUrlsToFetch.add(
                        "$baseUrl/catalog/${encodePath(catType)}/${encodePath(catId)}/genre=${encodePath(genre)}.json" to genre
                    )
                }
            }

            var fetchedAnyFromCatalog = false
            for ((catalogUrl, genreHint) in catalogUrlsToFetch) {
                val catalogBody = runCatching { fetchString(catalogUrl) }.getOrNull() ?: continue
                val catalogJson = runCatching { JSONObject(catalogBody) }.getOrNull() ?: continue
                val metas = catalogJson.optJSONArray("metas") ?: continue
                if (metas.length() > 0) fetchedAnyFromCatalog = true

                for (m in 0 until metas.length()) {
                    val meta = metas.optJSONObject(m) ?: continue
                    val rawId = meta.optString("id").ifBlank { continue }
                    val uniqueChannelId = "${addonId}::${rawId}"
                    if (!seenStremioIds.add(uniqueChannelId)) continue

                    val name = meta.optString("name").ifBlank { rawId }
                    val metaType = meta.optString("type").ifBlank { catType }
                    val poster = meta.optString("poster").takeIf { it.isNotBlank() }
                    val logo = meta.optString("logo").takeIf { it.isNotBlank() } ?: poster
                    val description = meta.optString("description").ifBlank {
                        meta.optString("overview").ifBlank { "Live broadcast on $name" }
                    }
                    val genres = extractStringList(meta.optJSONArray("genres"))
                    val category = normalizeCategory(
                        genreHint
                            ?: genres.firstOrNull()
                            ?: meta.optString("category").takeIf { it.isNotBlank() }
                            ?: catName
                    )
                    val language = detectLanguage(
                        meta.optString("language"),
                        meta.optString("country"),
                        name,
                        catName,
                        description
                    )
                    val country = meta.optString("country").ifBlank { inferCountryFromLanguage(language) }
                    val quality = VideoQuality.detect(
                        name,
                        meta.optString("quality"),
                        description,
                        genres.joinToString(" ")
                    )

                    // Some addons include direct streams inside catalog meta items
                    val inlineStreamUrl = extractInlineStreamUrl(meta)
                    val epgId = meta.optString("epgId").takeIf { it.isNotBlank() }
                        ?: meta.optString("tvgId").takeIf { it.isNotBlank() }
                        ?: rawId

                    val channel = ChannelEntity(
                        id = uniqueChannelId,
                        addonId = addonId,
                        stremioType = metaType,
                        stremioId = rawId,
                        channelNumber = nextChannelNum++,
                        name = cleanChannelName(name),
                        logoUrl = logo,
                        posterUrl = poster ?: logo,
                        category = category,
                        language = language,
                        country = country,
                        quality = quality.name,
                        description = description,
                        directStreamUrl = inlineStreamUrl,
                        epgChannelId = epgId,
                        isFavorite = existingFavorites.contains(uniqueChannelId)
                    )
                    channels.add(channel)

                    // Parse embedded schedule/videos if present in meta
                    parseEmbeddedSchedule(channel, meta)?.let { embeddedPrograms.addAll(it) }
                }
            }

            // Fallback: if non-required catalog returned empty, try its genre options
            if (!fetchedAnyFromCatalog && !genreIsRequired && genreOptions.isNotEmpty()) {
                for (genre in genreOptions.take(10)) {
                    val catalogUrl = "$baseUrl/catalog/${encodePath(catType)}/${encodePath(catId)}/genre=${encodePath(genre)}.json"
                    val catalogBody = runCatching { fetchString(catalogUrl) }.getOrNull() ?: continue
                    val catalogJson = runCatching { JSONObject(catalogBody) }.getOrNull() ?: continue
                    val metas = catalogJson.optJSONArray("metas") ?: continue
                    for (m in 0 until metas.length()) {
                        val meta = metas.optJSONObject(m) ?: continue
                        val rawId = meta.optString("id").ifBlank { continue }
                        val uniqueChannelId = "${addonId}::${rawId}"
                        if (!seenStremioIds.add(uniqueChannelId)) continue
                        val name = meta.optString("name").ifBlank { rawId }
                        val poster = meta.optString("poster").takeIf { it.isNotBlank() }
                        val logo = meta.optString("logo").takeIf { it.isNotBlank() } ?: poster
                        val description = meta.optString("description").ifBlank { "Live broadcast on $name" }
                        val language = detectLanguage(meta.optString("language"), meta.optString("country"), name, genre)
                        val quality = VideoQuality.detect(name, description)
                        channels.add(
                            ChannelEntity(
                                id = uniqueChannelId,
                                addonId = addonId,
                                stremioType = meta.optString("type").ifBlank { catType },
                                stremioId = rawId,
                                channelNumber = nextChannelNum++,
                                name = cleanChannelName(name),
                                logoUrl = logo,
                                posterUrl = poster ?: logo,
                                category = normalizeCategory(genre),
                                language = language,
                                country = meta.optString("country").ifBlank { inferCountryFromLanguage(language) },
                                quality = quality.name,
                                description = description,
                                directStreamUrl = extractInlineStreamUrl(meta),
                                epgChannelId = rawId,
                                isFavorite = existingFavorites.contains(uniqueChannelId)
                            )
                        )
                    }
                }
            }
        }

        if (channels.isEmpty()) {
            throw IllegalStateException("Manifest parsed ($addonName), but no playable live TV channels were returned by its catalogs.")
        }

        val finalPrograms = buildCompleteEpg(channels, embeddedPrograms, detectedEpgUrl)

        val addonEntity = StremioAddonEntity(
            id = addonId,
            name = addonName,
            description = addonDescription,
            manifestUrl = manifestUrl,
            baseUrl = baseUrl,
            version = version,
            logoUrl = logoUrl,
            epgUrl = detectedEpgUrl,
            sourceType = AddonSourceType.STREMIO.name,
            channelCount = channels.size,
            lastSyncedAt = System.currentTimeMillis(),
            isEnabled = true
        )
        return ParsedAddonBundle(addonEntity, channels, finalPrograms)
    }

    fun parseM3uPlaylist(
        playlistUrl: String,
        m3uContent: String,
        optionalEpgUrl: String?,
        existingFavorites: Set<String>,
        startingChannelNumber: Int
    ): ParsedAddonBundle {
        val addonId = "m3u_${playlistUrl.hashCode().toUInt()}"
        val lines = m3uContent.lines()
        var detectedEpgUrl = optionalEpgUrl?.trim()?.takeIf { it.isNotBlank() }

        val firstLine = lines.firstOrNull { it.startsWith("#EXTM3U", ignoreCase = true) }
        if (detectedEpgUrl == null && firstLine != null) {
            detectedEpgUrl = extractM3uAttr(firstLine, "url-tvg")
                ?: extractM3uAttr(firstLine, "x-tvg-url")
        }

        val channels = mutableListOf<ChannelEntity>()
        var currentExtInf: String? = null
        val pendingHeaders = mutableMapOf<String, String>()
        var nextChannelNum = startingChannelNumber

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isBlank()) continue
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                currentExtInf = line
                pendingHeaders.clear()
            } else if (line.startsWith("#EXTVLCOPT:", ignoreCase = true)) {
                val opt = line.substringAfter(":", "").trim()
                when {
                    opt.startsWith("http-user-agent=", ignoreCase = true) ->
                        pendingHeaders["User-Agent"] = opt.substringAfter("=")
                    opt.startsWith("http-referrer=", ignoreCase = true) ->
                        pendingHeaders["Referer"] = opt.substringAfter("=")
                }
            } else if (!line.startsWith("#") && currentExtInf != null) {
                val info = currentExtInf
                currentExtInf = null
                val headersJson = if (pendingHeaders.isNotEmpty()) {
                    JSONObject(pendingHeaders as Map<*, *>).toString()
                } else null
                pendingHeaders.clear()
                val displayName = info.substringAfterLast(",", "Channel $nextChannelNum").trim()
                val tvgId = extractM3uAttr(info, "tvg-id")
                val tvgLogo = extractM3uAttr(info, "tvg-logo")
                val groupTitle = extractM3uAttr(info, "group-title") ?: "General"
                val tvgLang = extractM3uAttr(info, "tvg-language")
                val tvgCountry = extractM3uAttr(info, "tvg-country")

                val channelId = "${addonId}::${(tvgId ?: displayName).hashCode().toUInt()}_$nextChannelNum"
                val language = detectLanguage(tvgLang, tvgCountry, displayName, groupTitle)
                val quality = VideoQuality.detect(displayName, groupTitle, line)

                channels.add(
                    ChannelEntity(
                        id = channelId,
                        addonId = addonId,
                        stremioType = "tv",
                        stremioId = tvgId ?: channelId,
                        channelNumber = nextChannelNum++,
                        name = cleanChannelName(displayName),
                        logoUrl = tvgLogo,
                        posterUrl = tvgLogo,
                        category = normalizeCategory(groupTitle),
                        language = language,
                        country = tvgCountry ?: inferCountryFromLanguage(language),
                        quality = quality.name,
                        description = "Live broadcast • $groupTitle",
                        directStreamUrl = line,
                        streamHeadersJson = headersJson,
                        epgChannelId = tvgId ?: displayName,
                        isFavorite = existingFavorites.contains(channelId)
                    )
                )
            }
        }

        if (channels.isEmpty()) {
            throw IllegalStateException("No channels found in M3U playlist.")
        }

        val hostLabel = runCatching { java.net.URI(playlistUrl).host }.getOrNull() ?: "M3U Playlist"
        val addon = StremioAddonEntity(
            id = addonId,
            name = "M3U • $hostLabel",
            description = "Parsed M3U live channel playlist",
            manifestUrl = playlistUrl,
            baseUrl = playlistUrl.substringBeforeLast('/'),
            version = "M3U",
            logoUrl = null,
            epgUrl = detectedEpgUrl,
            sourceType = AddonSourceType.M3U_PLAYLIST.name,
            channelCount = channels.size,
            lastSyncedAt = System.currentTimeMillis(),
            isEnabled = true
        )
        val programs = buildCompleteEpg(channels, emptyList(), detectedEpgUrl)
        return ParsedAddonBundle(addon, channels, programs)
    }

    suspend fun resolveStreamsForChannel(
        addon: StremioAddonEntity,
        channel: ChannelEntity
    ): List<ResolvedStream> = withContext(Dispatchers.IO) {
        val results = mutableListOf<ResolvedStream>()

        if (!channel.directStreamUrl.isNullOrBlank()) {
            val parsedHeaders = mutableMapOf<String, String>()
            if (!channel.streamHeadersJson.isNullOrBlank()) {
                runCatching {
                    val obj = JSONObject(channel.streamHeadersJson)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.optString(k)
                        if (v.isNotBlank()) parsedHeaders[k] = v
                    }
                }
            }
            results.add(
                ResolvedStream(
                    url = channel.directStreamUrl,
                    name = "${channel.quality} Direct",
                    description = "Primary live broadcast feed",
                    quality = runCatching { VideoQuality.valueOf(channel.quality) }.getOrDefault(VideoQuality.HD),
                    headers = parsedHeaders
                )
            )
        }

        if (addon.sourceType == AddonSourceType.STREMIO.name) {
            val streamEndpoint = "${addon.baseUrl}/stream/${encodePath(channel.stremioType)}/${encodePath(channel.stremioId)}.json"
            val body = runCatching { fetchString(streamEndpoint) }.getOrNull()
            if (body != null) {
                val json = runCatching { JSONObject(body) }.getOrNull()
                val streamsArr = json?.optJSONArray("streams")
                if (streamsArr != null) {
                    for (i in 0 until streamsArr.length()) {
                        val sObj = streamsArr.optJSONObject(i) ?: continue
                        val url = sObj.optString("url").takeIf { it.isNotBlank() }
                            ?: sObj.optString("externalUrl").takeIf { it.isNotBlank() }
                            ?: continue
                        val name = sObj.optString("name").ifBlank { "Stream ${i + 1}" }
                        val title = sObj.optString("title").ifBlank {
                            sObj.optString("description").ifBlank { name }
                        }
                        val headers = mutableMapOf<String, String>()
                        val proxyHeaders = sObj.optJSONObject("behaviorHints")
                            ?.optJSONObject("proxyHeaders")
                            ?.optJSONObject("request")
                        if (proxyHeaders != null) {
                            val keys = proxyHeaders.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val v = proxyHeaders.optString(k)
                                if (v.isNotBlank()) headers[k] = v
                            }
                        }
                        results.add(
                            ResolvedStream(
                                url = url,
                                name = name,
                                description = title,
                                quality = VideoQuality.detect(name, title, url, channel.name),
                                headers = headers
                            )
                        )
                    }
                }
            }
        }

        results.distinctBy { it.url }
    }

    private fun buildCompleteEpg(
        channels: List<ChannelEntity>,
        embeddedPrograms: List<EpgProgramEntity>,
        epgUrl: String?
    ): List<EpgProgramEntity> {
        val programsByChannel = embeddedPrograms.groupBy { it.channelId }.toMutableMap()

        // Try fetching and matching external XMLTV EPG if provided
        if (!epgUrl.isNullOrBlank()) {
            val xmlPrograms = runCatching { fetchAndParseXmlTv(epgUrl) }.getOrDefault(emptyList())
            if (xmlPrograms.isNotEmpty()) {
                val byEpgKey = xmlPrograms.groupBy { it.epgChannelId.lowercase(Locale.ROOT).trim() }
                for (channel in channels) {
                    val keysToTry = listOfNotNull(
                        channel.epgChannelId?.lowercase(Locale.ROOT)?.trim(),
                        channel.stremioId.lowercase(Locale.ROOT).trim(),
                        channel.name.lowercase(Locale.ROOT).trim()
                    )
                    val matched = keysToTry.firstNotNullOfOrNull { byEpgKey[it] }
                    if (!matched.isNullOrEmpty()) {
                        programsByChannel[channel.id] = matched.mapIndexed { idx, p ->
                            EpgProgramEntity(
                                id = "${channel.id}_xml_${p.startTimeMs}_$idx",
                                channelId = channel.id,
                                title = p.title,
                                description = p.description.ifBlank { channel.description },
                                category = p.category.ifBlank { channel.category },
                                startTimeMs = p.startTimeMs,
                                endTimeMs = p.endTimeMs,
                                posterUrl = p.iconUrl ?: channel.posterUrl,
                                isLiveBroadcast = true
                            )
                        }
                    }
                }
            }
        }

        // Fill any channels lacking schedule blocks with time-aligned live EPG slots so the 2D grid is seamless
        val allPrograms = mutableListOf<EpgProgramEntity>()
        val anchorMs = alignToHalfHour(System.currentTimeMillis()) - TimeUnit.HOURS.toMillis(1)
        for (channel in channels) {
            val existing = programsByChannel[channel.id]
            if (!existing.isNullOrEmpty()) {
                allPrograms.addAll(existing)
            } else {
                allPrograms.addAll(generateStructuredEpgForChannel(channel, anchorMs))
            }
        }
        return allPrograms
    }

    fun parseXmlTvStream(inputStream: InputStream): List<XmlTvProgram> {
        val programs = mutableListOf<XmlTvProgram>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)

        var eventType = parser.eventType
        var currentChannelId: String? = null
        var currentStartMs: Long = 0L
        var currentStopMs: Long = 0L
        var currentTitle = ""
        var currentDesc = ""
        var currentCategory = ""
        var currentIcon: String? = null
        var insideProgramme = false

        val now = System.currentTimeMillis()
        val windowMin = now - TimeUnit.HOURS.toMillis(6)
        val windowMax = now + TimeUnit.HOURS.toMillis(30)

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase(Locale.ROOT)) {
                        "programme" -> {
                            insideProgramme = true
                            currentChannelId = parser.getAttributeValue(null, "channel")
                            currentStartMs = parseXmlTvTimestamp(parser.getAttributeValue(null, "start"))
                            currentStopMs = parseXmlTvTimestamp(parser.getAttributeValue(null, "stop"))
                            currentTitle = ""
                            currentDesc = ""
                            currentCategory = ""
                            currentIcon = null
                        }
                        "title" -> if (insideProgramme) currentTitle = parser.nextText().trim()
                        "desc" -> if (insideProgramme) currentDesc = parser.nextText().trim()
                        "category" -> if (insideProgramme && currentCategory.isBlank()) {
                            currentCategory = parser.nextText().trim()
                        }
                        "icon" -> if (insideProgramme && currentIcon == null) {
                            currentIcon = parser.getAttributeValue(null, "src")
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("programme", ignoreCase = true) && insideProgramme) {
                        insideProgramme = false
                        val chId = currentChannelId
                        if (!chId.isNullOrBlank() && currentTitle.isNotBlank() &&
                            currentStartMs > 0 && currentStopMs > currentStartMs &&
                            currentStopMs >= windowMin && currentStartMs <= windowMax
                        ) {
                            programs.add(
                                XmlTvProgram(
                                    epgChannelId = chId,
                                    title = currentTitle,
                                    description = currentDesc,
                                    category = currentCategory,
                                    startTimeMs = currentStartMs,
                                    endTimeMs = currentStopMs,
                                    iconUrl = currentIcon
                                )
                            )
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return programs
    }

    private fun fetchAndParseXmlTv(epgUrl: String): List<XmlTvProgram> {
        val request = Request.Builder()
            .url(epgUrl)
            .header("User-Agent", "PulseTV/1.0 (Android)")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val bytes = response.body?.bytes() ?: return emptyList()
            val isGzip = epgUrl.endsWith(".gz", ignoreCase = true) ||
                (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())
            val stream: InputStream = if (isGzip) GZIPInputStream(ByteArrayInputStream(bytes)) else ByteArrayInputStream(bytes)
            return stream.use { parseXmlTvStream(it) }
        }
    }

    fun parseXmlTvTimestamp(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val cleaned = raw.trim()
        val patterns = listOf("yyyyMMddHHmmss Z", "yyyyMMddHHmmssZ", "yyyyMMddHHmmss")
        for (pattern in patterns) {
            runCatching {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                if (!pattern.contains("Z")) sdf.timeZone = TimeZone.getTimeZone("UTC")
                val parsed = sdf.parse(cleaned)
                if (parsed != null) return parsed.time
            }
        }
        return 0L
    }

    private fun parseEmbeddedSchedule(channel: ChannelEntity, meta: JSONObject): List<EpgProgramEntity>? {
        val videos = meta.optJSONArray("videos") ?: return null
        if (videos.length() == 0) return null
        val list = mutableListOf<EpgProgramEntity>()
        val now = alignToHalfHour(System.currentTimeMillis())
        var cursor = now
        for (i in 0 until minOf(videos.length(), 16)) {
            val v = videos.optJSONObject(i) ?: continue
            val title = v.optString("title").ifBlank { v.optString("name").ifBlank { continue } }
            val desc = v.optString("overview").ifBlank { v.optString("description").ifBlank { channel.description } }
            val durationMin = v.optInt("durationMinutes", 60).coerceIn(15, 240)
            val start = v.optLong("startTimeMs", cursor)
            val end = v.optLong("endTimeMs", start + TimeUnit.MINUTES.toMillis(durationMin.toLong()))
            cursor = end
            list.add(
                EpgProgramEntity(
                    id = "${channel.id}_emb_$i",
                    channelId = channel.id,
                    title = title,
                    description = desc,
                    category = channel.category,
                    startTimeMs = start,
                    endTimeMs = end,
                    posterUrl = v.optString("thumbnail").takeIf { it.isNotBlank() } ?: channel.posterUrl
                )
            )
        }
        return list.takeIf { it.isNotEmpty() }
    }

    fun generateStructuredEpgForChannel(
        channel: ChannelEntity,
        anchorStartMs: Long
    ): List<EpgProgramEntity> {
        val templates = when (channel.category.lowercase(Locale.ROOT)) {
            "news" -> listOf(
                Triple("World News Live", "Breaking international coverage, live studio reports, and market desk briefings.", 60),
                Triple("Global Dispatch", "Correspondents report live from major capitals with in-depth geopolitical analysis.", 60),
                Triple("Tech & Economy Now", "Live financial markets, innovation briefings, and startup spotlights.", 45),
                Triple("Prime Evening Bulletin", "Full headline roundup, weather outlook, and live panel debate.", 75),
                Triple("Nightly Briefing", "Key stories of the day and overnight global wire updates.", 60)
            )
            "sports" -> listOf(
                Triple("Live Matchday Studio", "Pre-game tactical breakdown, starting lineups, and pitchside analysis.", 45),
                Triple("Championship Live Coverage", "Full live broadcast with multi-angle replays and live commentary.", 90),
                Triple("Post-Match Press & Highlights", "Immediate reactions, stat breakdowns, and top plays from around the league.", 45),
                Triple("Motorsport & Arena Weekly", "High-speed highlights, qualifying recaps, and athlete interviews.", 60),
                Triple("Late Night Sports Desk", "Scores, transfers, and tomorrow's fixtures across every major sport.", 60)
            )
            "cinema", "movies" -> listOf(
                Triple("Feature Presentation", "Widescreen cinema showcase with restored audio and director notes.", 90),
                Triple("Behind the Lens", "Exclusive making-of footage, cinematography craft, and cast conversations.", 30),
                Triple("Matinee Classic", "Critically acclaimed indie and sci-fi feature film broadcast.", 90),
                Triple("Director's Cut Spotlight", "Award-winning storytelling and short-film festival selections.", 60),
                Triple("Midnight Cinema Club", "Cult classics and visually bold contemporary cinema.", 90)
            )
            "documentary", "science" -> listOf(
                Triple("Frontiers of Earth & Space", "Ultra-sharp exploration of orbital engineering, climate, and deep oceans.", 60),
                Triple("Wild Planet Chronicles", "Natural history cinematography following rare habitats and wildlife.", 60),
                Triple("Engineering Megastructures", "Inside the world's most ambitious bridges, telescopes, and clean energy grids.", 60),
                Triple("Cosmic Horizons", "Astrophysicists unpack the latest deep-space telescope discoveries.", 60),
                Triple("History Uncovered", "Archival restoration and archaeological breakthroughs around the globe.", 60)
            )
            "music" -> listOf(
                Triple("Live Acoustic Sessions", "Intimate studio performances and uninterrupted live sets.", 60),
                Triple("Global Beats Chart", "Trending tracks, electronic sets, and international music videos.", 60),
                Triple("Concert Hall Encore", "Full-length live festival and orchestral concert broadcasts.", 90),
                Triple("Midnight Chill & Ambient", "Curated late-night soundscapes and visual art reels.", 90)
            )
            "kids", "animation" -> listOf(
                Triple("Animated Adventures", "Family-friendly animated shorts and colorful imaginative stories.", 45),
                Triple("Creative Workshop", "Fun science experiments, drawing challenges, and curiosity quests.", 45),
                Triple("Storybook Theater", "Classic tales brought to life with vibrant animation.", 60),
                Triple("Junior Explorers", "Discovering animals, oceans, and outer space for young minds.", 60),
                Triple("Family Movie Hour", "Wholesome animated feature presentation for all ages.", 90)
            )
            else -> listOf(
                Triple("${channel.name} Live", channel.description.ifBlank { "Continuous live broadcast feed." }, 60),
                Triple("Featured Broadcast", "Curated live programming and special studio features on ${channel.name}.", 60),
                Triple("Prime Time Showcase", "Evening highlights, live interviews, and audience favorites.", 60),
                Triple("Encore Presentation", "Top broadcast segments and extended coverage.", 60),
                Triple("Overnight Live Feed", "Non-stop programming through the night.", 90)
            )
        }

        val programs = mutableListOf<EpgProgramEntity>()
        val offsetIndex = (channel.channelNumber % templates.size).coerceAtLeast(0)
        var cursorMs = anchorStartMs
        val targetEndMs = anchorStartMs + TimeUnit.HOURS.toMillis(14)
        var slotIndex = 0
        while (cursorMs < targetEndMs) {
            val (title, desc, minutes) = templates[(offsetIndex + slotIndex) % templates.size]
            val durationMs = TimeUnit.MINUTES.toMillis(minutes.toLong())
            programs.add(
                EpgProgramEntity(
                    id = "${channel.id}_slot_$slotIndex",
                    channelId = channel.id,
                    title = title,
                    description = desc,
                    category = channel.category,
                    startTimeMs = cursorMs,
                    endTimeMs = cursorMs + durationMs,
                    posterUrl = channel.posterUrl,
                    isLiveBroadcast = true
                )
            )
            cursorMs += durationMs
            slotIndex++
        }
        return programs
    }

    /**
     * Built-in Open Broadcast Showcase source using real, publicly accessible open HLS streams
     * so users can test smooth channel surfing, EPG grid, filters, speed controls, hardware
     * decoding, and casting immediately before pasting their personal Stremio manifest URL.
     */
    fun buildOpenBroadcastShowcaseAddon(existingFavorites: Set<String> = emptySet()): ParsedAddonBundle {
        val addonId = "builtin_open_broadcast_showcase"
        val anchorMs = alignToHalfHour(System.currentTimeMillis()) - TimeUnit.HOURS.toMillis(1)

        data class SeedChannel(
            val num: Int,
            val slug: String,
            val name: String,
            val category: String,
            val language: String,
            val country: String,
            val quality: VideoQuality,
            val streamUrl: String,
            val description: String
        )

        val seeds = listOf(
            SeedChannel(
                num = 101,
                slug = "pulse_cinema_4k",
                name = "Pulse Cinema 4K",
                category = "Cinema",
                language = "English",
                country = "International",
                quality = VideoQuality.UHD_4K,
                streamUrl = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
                description = "Sci-fi & open-cinema showcase in adaptive high-bitrate HLS."
            ),
            SeedChannel(
                num = 102,
                slug = "horizon_news_fhd",
                name = "Horizon World News",
                category = "News",
                language = "English",
                country = "UK",
                quality = VideoQuality.FHD,
                streamUrl = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8",
                description = "Low-latency adaptive fMP4 broadcast desk with multi-track audio."
            ),
            SeedChannel(
                num = 103,
                slug = "apex_sports_fhd",
                name = "Apex Sports Arena",
                category = "Sports",
                language = "English",
                country = "USA",
                quality = VideoQuality.FHD,
                streamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                description = "High-framerate adaptive sports & action feed tuned for instant zapping."
            ),
            SeedChannel(
                num = 104,
                slug = "terra_doc_4k",
                name = "Terra Science & Doc",
                category = "Documentary",
                language = "English",
                country = "USA",
                quality = VideoQuality.UHD_4K,
                streamUrl = "https://bitdash-a.akamaihd.net/content/sintel/hls/playlist.m3u8",
                description = "Cinematic documentary & open visual storytelling in adaptive HLS."
            ),
            SeedChannel(
                num = 105,
                slug = "estrella_cine_hd",
                name = "Estrella Cine ES",
                category = "Cinema",
                language = "Spanish",
                country = "Spain",
                quality = VideoQuality.HD,
                streamUrl = "https://storage.googleapis.com/shaka-demo-assets/angel-one-hls/hls.m3u8",
                description = "Multi-language audio & caption showcase channel."
            ),
            SeedChannel(
                num = 106,
                slug = "lumiere_culture_hd",
                name = "Lumière Arts FR",
                category = "Entertainment",
                language = "French",
                country = "France",
                quality = VideoQuality.HD,
                streamUrl = "https://test-streams.mux.dev/pts_shift/master.m3u8",
                description = "European arts, cinema culture, and live festival coverage."
            ),
            SeedChannel(
                num = 107,
                slug = "kinder_spark_hd",
                name = "Spark Animation Kids",
                category = "Kids",
                language = "German",
                country = "Germany",
                quality = VideoQuality.HD,
                streamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                description = "Family-safe animated features and creative shorts."
            ),
            SeedChannel(
                num = 108,
                slug = "pulse_beats_sd",
                name = "Pulse Beats Classic",
                category = "Music",
                language = "Arabic",
                country = "UAE",
                quality = VideoQuality.SD,
                streamUrl = "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_4x3/bipbop_4x3_variant.m3u8",
                description = "Lightweight SD low-bandwidth music & broadcast stream."
            ),
            SeedChannel(
                num = 109,
                slug = "bharat_live_hd",
                name = "Indus Live HD",
                category = "News",
                language = "Hindi",
                country = "India",
                quality = VideoQuality.HD,
                streamUrl = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
                description = "24/7 regional headlines, technology, and business coverage."
            ),
            SeedChannel(
                num = 110,
                slug = "sakura_vision_fhd",
                name = "Sakura Vision JP",
                category = "Documentary",
                language = "Japanese",
                country = "Japan",
                quality = VideoQuality.FHD,
                streamUrl = "https://bitdash-a.akamaihd.net/content/sintel/hls/playlist.m3u8",
                description = "Design, architecture, and nature specials from East Asia."
            )
        )

        val channels = seeds.map { seed ->
            val id = "${addonId}::${seed.slug}"
            ChannelEntity(
                id = id,
                addonId = addonId,
                stremioType = "tv",
                stremioId = seed.slug,
                channelNumber = seed.num,
                name = seed.name,
                logoUrl = null,
                posterUrl = null,
                category = seed.category,
                language = seed.language,
                country = seed.country,
                quality = seed.quality.name,
                description = seed.description,
                directStreamUrl = seed.streamUrl,
                epgChannelId = seed.slug,
                isFavorite = existingFavorites.contains(id) || (existingFavorites.isEmpty() && seed.num in listOf(101, 102, 103))
            )
        }

        val programs = channels.flatMap { generateStructuredEpgForChannel(it, anchorMs) }

        val addon = StremioAddonEntity(
            id = addonId,
            name = "Open Broadcast Showcase (Demo)",
            description = "Built-in open HLS test streams so you can test EPG, channel zapping, filters & Cast immediately. Add your Stremio manifest URL anytime!",
            manifestUrl = "https://pulsetv.local/showcase/manifest.json",
            baseUrl = "https://pulsetv.local/showcase",
            version = "1.0.0",
            logoUrl = null,
            epgUrl = null,
            sourceType = AddonSourceType.DEMO_SHOWCASE.name,
            channelCount = channels.size,
            lastSyncedAt = System.currentTimeMillis(),
            isEnabled = true
        )

        return ParsedAddonBundle(addon, channels, programs)
    }

    private fun fetchString(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PulseTV/1.0 (Android; Stremio-Compatible)")
            .header("Accept", "application/json, text/plain, */*")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} fetching $url")
            }
            return response.body?.string() ?: throw IllegalStateException("Empty response from $url")
        }
    }

    private fun extractInlineStreamUrl(meta: JSONObject): String? {
        meta.optString("streamUrl").takeIf { it.isNotBlank() }?.let { return it }
        meta.optString("url").takeIf { it.startsWith("http", ignoreCase = true) }?.let { return it }
        val streams = meta.optJSONArray("streams")
        if (streams != null && streams.length() > 0) {
            return streams.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun extractStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotBlank() } }
    }

    private fun extractM3uAttr(line: String, attr: String): String? {
        val regex = Regex("""$attr="([^"]*)"""", RegexOption.IGNORE_CASE)
        return regex.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    fun cleanChannelName(raw: String): String {
        return raw.replace(Regex("""\s+"""), " ").trim()
    }

    fun normalizeCategory(raw: String): String {
        val lower = raw.trim().lowercase(Locale.ROOT)
        return when {
            lower.contains("news") -> "News"
            lower.contains("sport") || lower.contains("football") || lower.contains("soccer") -> "Sports"
            lower.contains("movie") || lower.contains("cinema") || lower.contains("film") -> "Cinema"
            lower.contains("doc") || lower.contains("science") || lower.contains("nature") -> "Documentary"
            lower.contains("kid") || lower.contains("cartoon") || lower.contains("anim") -> "Kids"
            lower.contains("music") || lower.contains("radio") -> "Music"
            lower.contains("entertain") || lower.contains("comedy") || lower.contains("drama") -> "Entertainment"
            lower.isBlank() || lower == "tv" || lower == "live" || lower == "all" -> "General"
            else -> raw.trim().replaceFirstChar { it.uppercase() }
        }
    }

    fun detectLanguage(vararg hints: String?): String {
        val combined = hints.filterNotNull().joinToString(" ").uppercase(Locale.ROOT)
        return when {
            Regex("""\b(ES|ESP|SPA|SPANISH|LATINO|ESPAÑOL)\b""").containsMatchIn(combined) -> "Spanish"
            Regex("""\b(FR|FRA|FRE|FRENCH|FRANÇAIS)\b""").containsMatchIn(combined) -> "French"
            Regex("""\b(DE|DEU|GER|GERMAN|DEUTSCH)\b""").containsMatchIn(combined) -> "German"
            Regex("""\b(AR|ARA|ARABIC)\b""").containsMatchIn(combined) -> "Arabic"
            Regex("""\b(HI|HIN|HINDI|INDIA|IN)\b""").containsMatchIn(combined) -> "Hindi"
            Regex("""\b(JP|JPN|JAPANESE)\b""").containsMatchIn(combined) -> "Japanese"
            Regex("""\b(IT|ITA|ITALIAN)\b""").containsMatchIn(combined) -> "Italian"
            Regex("""\b(PT|POR|PORTUGUESE|BR)\b""").containsMatchIn(combined) -> "Portuguese"
            Regex("""\b(TR|TUR|TURKISH)\b""").containsMatchIn(combined) -> "Turkish"
            Regex("""\b(EN|ENG|ENGLISH|US|USA|UK|GB|CA|AU)\b""").containsMatchIn(combined) -> "English"
            else -> "English"
        }
    }

    private fun inferCountryFromLanguage(language: String): String = when (language) {
        "Spanish" -> "Spain / LatAm"
        "French" -> "France"
        "German" -> "Germany"
        "Arabic" -> "MENA"
        "Hindi" -> "India"
        "Japanese" -> "Japan"
        "Italian" -> "Italy"
        "Portuguese" -> "Brazil / PT"
        "Turkish" -> "Turkey"
        else -> "International"
    }

    private fun alignToHalfHour(timeMs: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = timeMs }
        val min = cal.get(Calendar.MINUTE)
        cal.set(Calendar.MINUTE, if (min < 30) 0 else 30)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun encodePath(segment: String): String {
        return URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
    }
}
