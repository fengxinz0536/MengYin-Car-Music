package com.chiyin.carmusic.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DownloadFolder(val uri: String, val label: String)

data class DownloadQualityOption(
    val quality: String,
    val label: String,
    val format: String,
    val bitrateKbps: Int,
    val estimatedBytes: Long,
) {
    val sizeText: String
        get() = if (estimatedBytes > 0L) "约 " + formatBytes(estimatedBytes) else "大小以实际文件为准"
    val summary: String get() = "$format · $sizeText"
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "未知"
    bytes >= 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

/**
 * 部分音源在试听受限、失效或需要登录时会以 HTTP 200 返回 HTML/JSON 错误页。
 * 下载前根据响应头和正文开头判断，避免把提示页保存成无法播放的 .mp3/.flac 文件。
 */
internal fun looksLikeErrorPayload(contentType: String, head: ByteArray): Boolean {
    val prefix = String(head, Charsets.ISO_8859_1)
        .trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        .lowercase(Locale.ROOT)
    if (prefix.startsWith("<!doctype") || prefix.startsWith("<html") || prefix.startsWith("<?xml")) {
        return true
    }
    val looksLikeJson = prefix.startsWith("{") || prefix.startsWith("[")
    if (looksLikeJson) return true
    val ct = contentType.lowercase(Locale.ROOT)
    return ct.startsWith("text/html") || ct.contains("application/json") || ct.contains("text/xml") || ct.contains("application/xml")
}

/** 根据源声明音质、歌曲时长与搜索接口给出的文件大小，生成下载码率选项。 */
object OnlineDownloadOptions {
    private val PREFERRED = listOf("128k", "320k", "flac", "hires", "master", "flac24bit")

    fun build(declared: List<String>, durationMs: Long, infoJson: String?): List<DownloadQualityOption> {
        val available = LinkedHashSet<String>()
        val normalized = declared.map { it.trim().lowercase() }.filter { it.isNotBlank() }
        if (normalized.isEmpty()) {
            available.add("128k")
            available.add("320k")
            available.add("flac")
        } else {
            PREFERRED.filter { it in normalized }.forEach { available.add(it) }
            if (available.isEmpty()) normalized.take(4).forEach { available.add(it) }
        }
        val sizes = runCatching { JSONObject(infoJson.orEmpty()).optJSONObject("_types") }.getOrNull()
        return available.take(5).map { quality ->
            val kbps = bitrateKbps(quality)
            val declaredSize = sizes?.optJSONObject(quality)?.let { obj ->
                if (obj.isNull("size")) 0L else obj.optLong("size", 0L)
            } ?: 0L
            val estimated = if (declaredSize > 0L) declaredSize else estimateBytes(durationMs, kbps)
            DownloadQualityOption(
                quality = quality,
                label = qualityLabel(quality),
                format = formatLabel(quality),
                bitrateKbps = kbps,
                estimatedBytes = estimated,
            )
        }
    }

    /** 弹窗默认只展示到无损 FLAC；Hi-Res、母带等更高档位收进「更多」按需展开。 */
    private val PRIMARY_QUALITIES = setOf("128k", "192k", "320k", "flac")

    fun splitForDialog(options: List<DownloadQualityOption>): Pair<List<DownloadQualityOption>, List<DownloadQualityOption>> {
        val primary = options.filter { it.quality in PRIMARY_QUALITIES }
        val extra = options.filter { it.quality !in PRIMARY_QUALITIES }
        return if (primary.isEmpty() && extra.size > 1) {
            listOf(extra.first()) to extra.drop(1)
        } else {
            primary to extra
        }
    }

    fun qualityLabel(quality: String): String = when (quality) {
        "128k" -> "标准 128kbps"
        "192k" -> "较高 192kbps"
        "320k" -> "高品质 320kbps"
        "flac" -> "无损 FLAC"
        "flac24bit" -> "无损 24bit FLAC"
        "hires" -> "Hi-Res 无损"
        "atmos", "atmos_plus" -> "沉浸声"
        "master", "jymaster" -> "臻品母带"
        else -> quality
    }

    fun formatLabel(quality: String): String = when (quality) {
        "flac", "flac24bit", "hires", "master", "jymaster" -> "FLAC"
        "atmos", "atmos_plus" -> "M4A"
        else -> "MP3"
    }

    fun bitrateKbps(quality: String): Int = when (quality) {
        "64k" -> 64
        "128k" -> 128
        "192k" -> 192
        "320k" -> 320
        "flac" -> 900
        "flac24bit" -> 1400
        "hires" -> 1800
        "atmos", "atmos_plus" -> 1200
        "master", "jymaster" -> 2200
        else -> 320
    }

    private fun estimateBytes(durationMs: Long, kbps: Int): Long {
        if (durationMs <= 0L) return -1L
        // 时长(秒) × 码率(kbps) × 1000 / 8
        return durationMs * kbps / 8L
    }
}

/** 在线歌曲下载：保存上次目录、通过 SAF 在用户选择的文件夹内创建本地音频文件。 */
class OnlineDownloadRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("moyin_online_download", Context.MODE_PRIVATE)

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    fun lastFolder(): DownloadFolder? {
        val uri = prefs.getString(KEY_URI, null)?.takeIf { it.isNotBlank() } ?: return null
        // 始终按当前 URI 重新计算标签，避免旧版本保存的原始目录名（如 downloads）继续显示。
        val computed = folderLabel(Uri.parse(uri))
        val label = computed.takeIf { it.isNotBlank() }
            ?: prefs.getString(KEY_LABEL, null)?.takeIf { it.isNotBlank() }
            ?: uri
        return DownloadFolder(uri, label)
    }

    fun saveFolder(uri: Uri): DownloadFolder {
        val folder = DownloadFolder(uri.toString(), folderLabel(uri))
        prefs.edit().putString(KEY_URI, folder.uri).putString(KEY_LABEL, folder.label).apply()
        return folder
    }

    fun folderLabel(uri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return uri.toString()
        val decoded = Uri.decode(docId)
        val lower = decoded.trim('/').lowercase()
        return when {
            lower == "downloads" || lower == "download" || lower.endsWith(":downloads") || lower.endsWith("/download") -> "内部存储/Download"
            decoded == "primary:" -> "内部存储"
            decoded.startsWith("primary:") -> "内部存储/" + decoded.removePrefix("primary:").trim('/')
            decoded.startsWith("primary") -> "内部存储"
            decoded.startsWith("raw:") -> {
                val path = decoded.removePrefix("raw:").trimEnd('/')
                when {
                    path.contains("/storage/emulated/0/") -> "内部存储/" + path.substringAfter("/storage/emulated/0/")
                    path.endsWith("/storage/emulated/0") -> "内部存储"
                    else -> path
                }
            }
            decoded.contains(":") -> decoded.replace(':', '/')
            else -> decoded
        }
    }

    suspend fun download(
        url: String,
        treeUri: Uri,
        baseName: String,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        var createdUri: Uri? = null
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Referer", "https://music.163.com/")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("下载失败：服务器返回 HTTP ${response.code}"))
                }
                val body = response.body ?: return@withContext Result.failure(IllegalStateException("下载失败：响应内容为空"))
                val finalUrl = response.request.url.toString()
                val contentType = body.contentType()?.toString().orEmpty()
                val input = BufferedInputStream(body.byteStream())
                input.mark(512)
                val head = ByteArray(64)
                val headRead = input.read(head).coerceAtLeast(0)
                input.reset()
                if (headRead <= 0) {
                    input.close()
                    return@withContext Result.failure(IllegalStateException("下载失败：服务器返回空内容"))
                }
                if (looksLikeErrorPayload(contentType, head.copyOf(headRead))) {
                    input.close()
                    return@withContext Result.failure(IllegalStateException("下载失败：音源返回的是提示页而非音频（可能受试听限制或已失效）"))
                }
                val mime = when {
                    contentType.contains("flac", true) || finalUrl.lowercase().contains(".flac") -> "audio/flac"
                    contentType.contains("mpeg", true) || finalUrl.lowercase().contains(".mp3") -> "audio/mpeg"
                    contentType.contains("mp4", true) || finalUrl.lowercase().contains(".m4a") -> "audio/mp4"
                    else -> "audio/mpeg"
                }
                val ext = guessExtension(finalUrl, contentType)
                val resolver = context.contentResolver
                val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val treeDocumentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
                val fileName = uniqueName(resolver, treeDocumentUri, "${sanitize(baseName)}.$ext")
                val docUri = DocumentsContract.createDocument(resolver, treeDocumentUri, mime, fileName)
                    ?: return@withContext Result.failure(IllegalStateException("无法在所选文件夹创建文件，请重新选择下载路径"))
                createdUri = docUri
                val total = body.contentLength()
                var downloaded = 0L
                var lastReport = 0L
                val output = resolver.openOutputStream(docUri, "w")
                    ?: return@withContext Result.failure(IllegalStateException("无法写入所选文件夹，请重新选择下载路径"))
                output.use { out ->
                    input.use { stream ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReport >= 120L) {
                                lastReport = now
                                onProgress(downloaded, total)
                            }
                        }
                        out.flush()
                    }
                }
                if (downloaded <= 0L) {
                    throw IllegalStateException("下载失败：文件内容为空，请重试或更换音源")
                }
                if (total > 0L && downloaded < total) {
                    throw IllegalStateException("下载中断：文件不完整，请检查网络后重试")
                }
                onProgress(downloaded, total)
                Result.success(fileName)
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            runCatching { createdUri?.let { DocumentsContract.deleteDocument(context.contentResolver, it) } }
            throw cancel
        } catch (e: Throwable) {
            runCatching { createdUri?.let { DocumentsContract.deleteDocument(context.contentResolver, it) } }
            Result.failure(IllegalStateException(e.message?.take(120) ?: "下载失败", e))
        }
    }

    private fun uniqueName(
        resolver: android.content.ContentResolver,
        treeDocumentUri: Uri,
        fileName: String,
    ): String {
        val existing = runCatching {
            val documentId = DocumentsContract.getDocumentId(treeDocumentUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeDocumentUri, documentId)
            resolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                val names = HashSet<String>()
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0)
                    if (!name.isNullOrBlank()) names.add(name)
                }
                names
            } ?: emptySet()
        }.getOrElse { emptySet() }
        if (fileName !in existing) return fileName
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = "${base}_$index$ext"
            if (candidate !in existing) return candidate
            index++
        }
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
            .ifBlank { "梦音下载" }

    private fun guessExtension(url: String, contentType: String): String {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        val byPath = listOf("flac", "mp3", "m4a", "wav", "ogg", "aac", "ape").firstOrNull { clean.endsWith(".$it") }
        if (byPath != null) return byPath
        return when {
            contentType.contains("flac", true) -> "flac"
            contentType.contains("mp4", true) || contentType.contains("m4a", true) -> "m4a"
            contentType.contains("wav", true) -> "wav"
            else -> "mp3"
        }
    }

    companion object {
        private const val KEY_URI = "last_tree_uri"
        private const val KEY_LABEL = "last_tree_label"
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}