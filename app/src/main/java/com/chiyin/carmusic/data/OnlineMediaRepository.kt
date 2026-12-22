package com.chiyin.carmusic.data

import com.chiyin.carmusic.util.LyricsEncoding
import com.chiyin.carmusic.util.isNetworkOnline
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** 在线歌词渠道；刷新时按顺序轮换，避免反复命中同一条错误歌词。 */
enum class LyricsChannel(val id: String, val label: String) {
    LRCLIB("lrclib", "LRCLIB"),
    NETEASE("netease", "网易云音乐");

    fun next(): LyricsChannel = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromId(id: String?): LyricsChannel? = entries.firstOrNull { it.id == id }
    }
}

data class LyricsReloadResult(val raw: String, val channel: LyricsChannel?)

/**
 * 在线歌词与封面匹配：
 * - 歌词：优先 LRCLIB（同步歌词），失败后用网易云音乐歌词兜底；
 * - 封面：优先 iTunes 香港/台湾区搜索，失败后用网易云专辑封面兜底；
 * - 结果缓存在应用私有目录，重复播放不再请求网络；只下载元数据，不写回或修改用户音频文件。
 */
object OnlineMediaRepository {

    private const val USER_AGENT = "Muysic/3.0 (Android local music player)"
    private const val NET_EASE_REFERER = "https://music.163.com/"
    private val TIME_TAG = Regex("\\[\\d{1,2}:\\d{1,2}(?:[.:]\\d{1,3})?]")
    private val ARTWORK_SIZE = Regex("/\\d+x\\d+bb\\.")
    private val locks = HashMap<String, Mutex>()

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private data class Query(val title: String, val artist: String, val durationMs: Long)

    /** 兼容老系统未能拆出歌手的情况：把“夜曲 - 周杰伦”这类标题拆成标题与歌手再匹配。 */
    private fun queryFor(track: Track): Query {
        val rawTitle = MediaMatch.cleanTitle(track.title)
        var artist = track.artist.trim()
        if (MediaMatch.isUnknownArtist(artist)) {
            val parts = rawTitle.split(Regex("\\s+[-–—]\\s+"), limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                return Query(parts[0].trim(), parts[1].trim(), track.durationMs)
            }
        }
        return Query(rawTitle, artist, track.durationMs)
    }

    private fun cacheKeyFor(track: Track): String {
        val q = queryFor(track)
        return MediaMatch.cacheKey(q.title, q.artist)
    }

    /** 按音频文件路径 / URI 生成稳定的本地歌词索引键，避免曲目标题变化或重扫后缓存失效。 */
    private fun trackLyricsKey(track: Track): String {
        val source = track.path?.takeIf { it.isNotBlank() } ?: track.uri.toString()
        val digest = MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun trackLyricsFile(context: Context, track: Track): File =
        cacheFile(context, "lyrics", "t_${trackLyricsKey(track)}.lrc")

    private fun lyricsMetaFile(context: Context, track: Track): File =
        cacheFile(context, "lyrics_meta", "${trackLyricsKey(track)}.json")

    private fun readLyricsMeta(context: Context, track: Track): JSONObject? = runCatching {
        val file = lyricsMetaFile(context, track)
        if (!file.isFile || file.length() <= 0L) null else JSONObject(file.readText(Charsets.UTF_8))
    }.getOrNull()

    private fun saveMatchedLyrics(
        context: Context,
        track: Track,
        channel: LyricsChannel,
        lyrics: String,
        manual: Boolean,
    ) {
        val bytes = lyrics.toByteArray(Charsets.UTF_8)
        // 同时写入“按文件索引”和“按歌名/歌手”两份缓存：前者保证同一文件必命中，后者兼容旧版缓存。
        writeCache(trackLyricsFile(context, track), bytes)
        writeCache(cacheFile(context, "lyrics", "${cacheKeyFor(track)}.lrc"), bytes)
        val meta = JSONObject()
            .put("channel", channel.id)
            .put("manual", manual)
            .put("updatedAt", System.currentTimeMillis())
        writeCache(lyricsMetaFile(context, track), meta.toString().toByteArray(Charsets.UTF_8))
    }

    private fun lyricsMetaBoolean(context: Context, track: Track, key: String): Boolean =
        readLyricsMeta(context, track)?.optBoolean(key, false) == true

    /** 用户手动换源得到歌词后，下次播放优先使用这份在线匹配，而不是再次回到可能有误的本地歌词。 */
    fun hasManualLyricsOverride(context: Context, track: Track): Boolean =
        lyricsMetaBoolean(context, track, "manual")

    fun cachedLyricsChannel(context: Context, track: Track): LyricsChannel? =
        readLyricsMeta(context, track)?.optString("channel")?.let { LyricsChannel.fromId(it) }

    private suspend fun fetchLyricsFromChannel(q: Query, channel: LyricsChannel): String? {
        val raw = when (channel) {
            LyricsChannel.LRCLIB -> findLrclib(q)
            LyricsChannel.NETEASE -> findNeteaseLyrics(q)
        } ?: return null
        return LyricsEncoding.repairMojibake(raw).takeIf { it.isNotBlank() }
    }

    suspend fun fetchLyrics(context: Context, track: Track): String? {
        val query = queryFor(track)
        if (query.title.isBlank() || query.title == "未知歌曲") return null
        readCachedLyrics(context, track)?.let { return it }
        if (!isNetworkAvailable(context)) return null

        val key = trackLyricsKey(track)
        val lock = lockFor("lyrics:$key")
        try {
            currentCoroutineContext().ensureActive()
            lock.withLock {
                readCachedLyrics(context, track)?.let { return it }
                for (channel in listOf(LyricsChannel.LRCLIB, LyricsChannel.NETEASE)) {
                    currentCoroutineContext().ensureActive()
                    val lyrics = fetchLyricsFromChannel(query, channel) ?: continue
                    saveMatchedLyrics(context, track, channel, lyrics, manual = false)
                    return lyrics
                }
                return null
            }
        } finally {
            releaseLock("lyrics:$key", lock)
        }
    }

    /**
     * 手动重新加载歌词：默认切换到“上一次命中渠道”的下一个在线渠道；
     * 如果该渠道没有结果，再尝试剩余渠道。成功结果会覆盖该曲目的本地歌词索引。
     */
    suspend fun refreshLyrics(context: Context, track: Track): LyricsReloadResult {
        val query = queryFor(track)
        if (query.title.isBlank() || query.title == "未知歌曲") return LyricsReloadResult("", null)
        if (!isNetworkAvailable(context)) return LyricsReloadResult("", null)

        val key = trackLyricsKey(track)
        val lock = lockFor("lyrics:$key")
        try {
            currentCoroutineContext().ensureActive()
            lock.withLock {
                val last = cachedLyricsChannel(context, track)
                val start = last?.next() ?: LyricsChannel.NETEASE
                for (channel in listOf(start, start.next())) {
                    currentCoroutineContext().ensureActive()
                    val lyrics = fetchLyricsFromChannel(query, channel) ?: continue
                    saveMatchedLyrics(context, track, channel, lyrics, manual = true)
                    return LyricsReloadResult(lyrics, channel)
                }
                return LyricsReloadResult("", null)
            }
        } finally {
            releaseLock("lyrics:$key", lock)
        }
    }

    suspend fun fetchCover(context: Context, track: Track): ByteArray? {
        val query = queryFor(track)
        if (query.title.isBlank() || query.title == "未知歌曲") return null
        val key = cacheKeyFor(track)
        val file = cacheFile(context, "covers", "$key.img")
        readCachedBytes(file)?.let { return it }
        if (!isNetworkAvailable(context)) return null

        val lock = lockFor("cover:$key")
        try {
            currentCoroutineContext().ensureActive()
            lock.withLock {
                readCachedBytes(file)?.let { return it }
                // 在线搜索接口直接给出的封面优先下载，其余平台再用 iTunes / 网易云按歌名歌手匹配兜底。
                val direct = track.artworkUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?.let { downloadImage(it) }
                val bytes = direct ?: findItunesCover(query) ?: findNeteaseCover(query)
                if (bytes != null) writeCache(file, bytes)
                return bytes
            }
        } finally {
            releaseLock("cover:$key", lock)
        }
    }

    fun readCachedLyrics(context: Context, track: Track): String? {
        readCachedText(trackLyricsFile(context, track))?.let { return it }
        val key = cacheKeyFor(track)
        return readCachedText(cacheFile(context, "lyrics", "$key.lrc"))
    }

    fun readCachedCover(context: Context, track: Track): ByteArray? {
        val key = cacheKeyFor(track)
        return readCachedBytes(cacheFile(context, "covers", "$key.img"))
    }

    /* ----------------------------- 歌词匹配 ----------------------------- */

    private fun findLrclib(q: Query): String? {
        val direct = runCatching {
            val url = buildString {
                append("https://lrclib.net/api/search?track_name=")
                append(encode(q.title))
                if (!MediaMatch.isUnknownArtist(q.artist)) {
                    append("&artist_name=")
                    append(encode(q.artist))
                }
            }
            parseLrclib(getText(url, mapOf("Accept" to "application/json")))
        }.getOrNull()
        MediaMatch.pickBest(q.title, q.artist, q.durationMs, direct.orEmpty())?.payload?.let { return it }

        val query = if (MediaMatch.isUnknownArtist(q.artist)) q.title else "${q.title} ${q.artist}"
        val fallback = runCatching {
            parseLrclib(getText("https://lrclib.net/api/search?q=${encode(query)}", mapOf("Accept" to "application/json")))
        }.getOrNull().orEmpty()
        return MediaMatch.pickBest(q.title, q.artist, q.durationMs, fallback)?.payload
    }

    private fun parseLrclib(text: String?): List<MediaMatch.Candidate> {
        if (text.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        val result = ArrayList<MediaMatch.Candidate>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val synced = item.optString("syncedLyrics")
            if (synced.isBlank() || !TIME_TAG.containsMatchIn(synced)) continue
            result.add(
                MediaMatch.Candidate(
                    title = item.optString("trackName"),
                    artist = item.optString("artistName"),
                    album = item.optString("albumName"),
                    durationMs = (item.optDouble("duration", 0.0) * 1000.0).toLong(),
                    hasTimedLyrics = true,
                    payload = synced,
                )
            )
        }
        return result
    }

    private suspend fun findNeteaseLyrics(q: Query): String? {
        val songs = neteaseSearch(q.title, q.artist) ?: return null
        val ranked = MediaMatch.rank(q.title, q.artist, q.durationMs, songs.map { it.asCandidate() })
        for (entry in ranked.take(3)) {
            currentCoroutineContext().ensureActive()
            val url = "https://music.163.com/api/song/lyric?id=${entry.candidate.payload}&lv=1&kv=1&tv=-1"
            val text = getText(url, neteaseHeaders()) ?: continue
            val lyric = runCatching {
                JSONObject(text).optJSONObject("lrc")?.optString("lyric").orEmpty()
            }.getOrNull().orEmpty()
            if (lyric.isNotBlank() && TIME_TAG.containsMatchIn(lyric)) return lyric
        }
        return null
    }

    /* ----------------------------- 封面匹配 ----------------------------- */

    private suspend fun findItunesCover(q: Query): ByteArray? {
        val term = if (MediaMatch.isUnknownArtist(q.artist)) q.title else "${q.title} ${q.artist}"
        for (country in listOf("HK", "TW")) {
            currentCoroutineContext().ensureActive()
            val url = "https://itunes.apple.com/search?term=${encode(term)}&entity=song&limit=12&country=$country"
            val text = getText(url, mapOf("Accept" to "application/json")) ?: continue
            val candidates = parseItunes(text)
            val best = MediaMatch.pickBest(q.title, q.artist, q.durationMs, candidates) ?: continue
            val art = best.payload?.replace(ARTWORK_SIZE, "/600x600bb.") ?: continue
            val bytes = downloadImage(art)
            if (bytes != null) return bytes
        }
        return null
    }

    private fun parseItunes(text: String): List<MediaMatch.Candidate> {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val array = root.optJSONArray("results") ?: return emptyList()
        val result = ArrayList<MediaMatch.Candidate>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val art = item.optString("artworkUrl100")
            if (art.isBlank()) continue
            result.add(
                MediaMatch.Candidate(
                    title = item.optString("trackName"),
                    artist = item.optString("artistName"),
                    album = item.optString("collectionName"),
                    durationMs = item.optLong("trackTimeMillis", 0L),
                    payload = art,
                )
            )
        }
        return result
    }

    private suspend fun findNeteaseCover(q: Query): ByteArray? {
        val songs = neteaseSearch(q.title, q.artist) ?: return null
        val candidates = songs.filter { !it.picUrl.isNullOrBlank() }.map { it.asCandidate() }
        val best = MediaMatch.pickBest(q.title, q.artist, q.durationMs, candidates) ?: return null
        val pic = best.payload?.replaceFirst("http://", "https://") ?: return null
        return downloadImage(pic)
    }

    /* ----------------------------- 网易云搜索 ----------------------------- */

    private data class NetSong(
        val id: Long,
        val name: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val picUrl: String?,
    ) {
        fun asCandidate() = MediaMatch.Candidate(
            title = name,
            artist = artist,
            album = album,
            durationMs = durationMs,
            payload = id.toString(),
        )
    }

    private fun neteaseSearch(title: String, artist: String): List<NetSong>? {
        val query = if (MediaMatch.isUnknownArtist(artist)) title else "$title $artist"
        // /api/cloudsearch/pc 在移动网络下常返回空响应；改用公开网页搜索接口并用旧字段兼容解析。
        val url = "https://music.163.com/api/search/get/web?s=${encode(query)}&type=1&limit=10&offset=0"
        val text = getText(url, neteaseHeaders()) ?: return null
        val songs = runCatching {
            JSONObject(text).optJSONObject("result")?.optJSONArray("songs")
        }.getOrNull() ?: return emptyList()
        val result = ArrayList<NetSong>(songs.length())
        for (i in 0 until songs.length()) {
            val item = songs.optJSONObject(i) ?: continue
            val id = item.optLong("id", -1L)
            if (id <= 0L) continue
            val artistNames = buildList {
                val arr: JSONArray? = item.optJSONArray("artists") ?: item.optJSONArray("ar")
                if (arr != null) {
                    for (j in 0 until arr.length()) {
                        arr.optJSONObject(j)?.optString("name")?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }.joinToString("/")
            val albumObj = item.optJSONObject("album") ?: item.optJSONObject("al")
            result.add(
                NetSong(
                    id = id,
                    name = item.optString("name"),
                    artist = artistNames,
                    album = albumObj?.optString("name").orEmpty(),
                    durationMs = item.optLong("duration", item.optLong("dt", 0L)),
                    picUrl = albumObj?.optString("picUrl")?.takeIf { it.isNotBlank() },
                )
            )
        }
        return result
    }

    /* ----------------------------- 网络与缓存 ----------------------------- */

    private fun neteaseHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "Referer" to NET_EASE_REFERER,
        "User-Agent" to "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36",
    )

    private fun getText(url: String, headers: Map<String, String> = emptyMap()): String? {
        return runCatching {
            val builder = Request.Builder().url(url)
            var hasUserAgent = false
            headers.forEach { (k, v) ->
                if (k == "User-Agent" && v.isNotBlank()) hasUserAgent = true
                builder.header(k, v)
            }
            if (!hasUserAgent) builder.header("User-Agent", USER_AGENT)
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val bytes = response.body?.bytes() ?: return null
                // 不信服务端/OkHttp 的默认 charset，统一按 BOM/UTF-8/GB18030 识别，避免在线歌词乱码。
                LyricsEncoding.decode(bytes)
            }
        }.getOrNull()
    }

    private fun downloadImage(url: String): ByteArray? {
        return runCatching {
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bytes = response.body?.bytes() ?: return null
                if (bytes.size !in 100..(4 * 1024 * 1024)) return null
                if (!looksLikeImage(bytes)) return null
                bytes
            }
        }.getOrNull()
    }

    private fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val jpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val png = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte()
        val webp = bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[8] == 'W'.code.toByte()
        return jpeg || png || webp
    }

    private fun isNetworkAvailable(context: Context): Boolean = isNetworkOnline(context)

    private fun cacheFile(context: Context, kind: String, name: String): File {
        val dir = File(File(context.filesDir, "online_media"), kind)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, name)
    }

    private fun readCachedText(file: File): String? {
        if (!file.isFile || file.length() <= 0L) return null
        return runCatching {
            val decoded = LyricsEncoding.decode(file.readBytes())
            val repaired = LyricsEncoding.repairMojibake(decoded)
            if (repaired != decoded) {
                // 顺手把旧缓存改写成修复后的 UTF-8，避免每次播放重复修复。
                runCatching { writeCache(file, repaired.toByteArray(Charsets.UTF_8)) }
            }
            repaired.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun readCachedBytes(file: File): ByteArray? {
        if (!file.isFile || file.length() <= 0L) return null
        return runCatching { file.readBytes().takeIf { it.isNotEmpty() } }.getOrNull()
    }

    private fun writeCache(file: File, bytes: ByteArray) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
        }
    }

    private fun lockFor(key: String): Mutex = synchronized(locks) {
        locks.getOrPut(key) { Mutex() }
    }

    private fun releaseLock(key: String, lock: Mutex) {
        synchronized(locks) {
            if (locks[key] === lock) locks.remove(key)
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

/**
 * 本地曲目与在线候选的匹配评分：标题必须相符，再叠加歌手、时长与是否带时间轴歌词。
 * 抽出为纯 Kotlin，便于单元测试覆盖匹配规则。
 */
object MediaMatch {
    data class Candidate(
        val title: String,
        val artist: String,
        val album: String = "",
        val durationMs: Long = 0L,
        val hasTimedLyrics: Boolean = false,
        val payload: String? = null,
    )

    data class Ranked(val candidate: Candidate, val score: Int, val durationDiffMs: Long?)

    private val AUDIO_EXT = Regex("(?i)\\.(mp3|flac|wav|m4a|aac|ogg|oga|opus|ape|wma)$")
    private val QUALITY_TAG = Regex(
        "(?i)\\s*[\\[(【](flac|mp3|320k|320kbps|hq|无损|hi-?res|ape|wav|m4a)[\\])】]"
    )
    private val NOISE = Regex("[\\s\\p{P}\\p{S}]+")

    fun cleanTitle(title: String): String {
        return title.trim()
            .replace(AUDIO_EXT, "")
            .replace(QUALITY_TAG, "")
            .trim()
    }

    fun normalize(input: String): String =
        input.lowercase(Locale.ROOT).replace(NOISE, "")

    fun isUnknownArtist(artist: String): Boolean {
        val value = artist.trim().lowercase(Locale.ROOT)
        return value.isBlank() || value == "未知歌手" || value == "<unknown>" || value == "unknown"
    }

    fun cacheKey(title: String, artist: String): String {
        val source = "${normalize(cleanTitle(title))}|${if (isUnknownArtist(artist)) "" else normalize(artist)}"
        val digest = MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    fun rank(
        queryTitle: String,
        queryArtist: String,
        queryDurationMs: Long,
        candidates: List<Candidate>,
    ): List<Ranked> {
        return candidates.mapNotNull { candidate ->
            evaluate(queryTitle, queryArtist, queryDurationMs, candidate)
        }.sortedWith(compareByDescending<Ranked> { it.score }.thenBy { it.durationDiffMs ?: Long.MAX_VALUE })
    }

    fun pickBest(
        queryTitle: String,
        queryArtist: String,
        queryDurationMs: Long,
        candidates: List<Candidate>,
    ): Candidate? = rank(queryTitle, queryArtist, queryDurationMs, candidates).firstOrNull()?.candidate

    private fun evaluate(
        queryTitle: String,
        queryArtist: String,
        queryDurationMs: Long,
        candidate: Candidate,
    ): Ranked? {
        val qTitle = normalize(cleanTitle(queryTitle))
        val cTitle = normalize(cleanTitle(candidate.title))
        if (qTitle.isBlank() || cTitle.isBlank()) return null
        val exactTitle = cTitle == qTitle
        val titleScore = when {
            exactTitle -> 60
            cTitle.contains(qTitle) || qTitle.contains(cTitle) -> 35
            else -> return null
        }
        val artistUnknown = isUnknownArtist(queryArtist)
        val qArtist = normalize(queryArtist)
        val cArtist = normalize(candidate.artist)
        val artistMatched = !artistUnknown && qArtist.isNotEmpty() &&
            (cArtist == qArtist || cArtist.contains(qArtist) || qArtist.contains(cArtist))
        val artistScore = when {
            artistUnknown -> 18
            artistMatched -> 30
            qArtist.length >= 2 && cArtist.length >= 2 && qArtist.take(2) == cArtist.take(2) -> 12
            else -> 0
        }
        val diff = if (queryDurationMs > 0L && candidate.durationMs > 0L) {
            abs(queryDurationMs - candidate.durationMs)
        } else {
            null
        }
        val durationScore = when {
            diff == null -> 0
            diff <= 3_000L -> 20
            diff <= 8_000L -> 12
            diff <= 15_000L -> 4
            else -> -25
        }
        val timedScore = if (candidate.hasTimedLyrics) 10 else 0
        val score = titleScore + artistScore + durationScore + timedScore
        if (score < 70) return null

        if (!exactTitle) {
            // 标题只是包含关系时，必须歌手相符且时长接近，避免搜到钢琴版、伴奏或同名不同歌。
            if (!artistMatched || diff == null || diff > 8_000L) return null
        }
        if (!artistUnknown && !artistMatched && (diff == null || diff > 8_000L)) {
            // 允许“周杰倫/周杰伦”这类简繁写法差异通过标题+时长命中，但时长必须接近。
            return null
        }
        return Ranked(candidate, score, diff)
    }
}
