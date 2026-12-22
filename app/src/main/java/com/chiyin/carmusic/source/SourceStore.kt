package com.chiyin.carmusic.source

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

private val Context.sourceDataStore by preferencesDataStore(name = "moyin_sources")

/** 自定义源脚本只保存在应用私有目录，索引（启用状态、状态、平台）保存在 DataStore。 */
class SourceStore(private val context: Context) {
    private val sourcesKey = stringPreferencesKey("sources_v1")
    private val scriptDir: File get() = File(context.filesDir, "sources").apply { mkdirs() }

    val sources: Flow<List<MusicSource>> = context.sourceDataStore.data.map { prefs ->
        decode(prefs[sourcesKey])
    }

    suspend fun current(): List<MusicSource> = sources.first()

    suspend fun importFromUri(uri: Uri): Result<MusicSource> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = readBounded(uri, MAX_SCRIPT_BYTES)
            val displayName = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "source.js"
            importScriptText(bytes.toString(Charsets.UTF_8), displayName).getOrThrow()
        }
    }

    /** 从在线链接、剪贴板或本地文件读到的脚本文本统一走这里校验并落盘。 */
    suspend fun importFromText(scriptText: String, displayName: String = "source.js"): Result<MusicSource> =
        withContext(Dispatchers.IO) {
            runCatching { importScriptText(scriptText, displayName).getOrThrow() }
        }

    private suspend fun importScriptText(rawScript: String, displayName: String): Result<MusicSource> {
        val script = rawScript.removePrefix("\uFEFF").trim()
        if (script.isBlank()) error("脚本内容为空")
        if (script.toByteArray(Charsets.UTF_8).size > MAX_SCRIPT_BYTES) {
            error("脚本文件超过 ${MAX_SCRIPT_BYTES / 1024}KB 限制")
        }
        if (!displayName.lowercase().endsWith(".js") && !script.contains("@name") && !script.contains("globalThis.lx")) {
            error("请使用洛雪兼容的 .js 自定义源脚本")
        }
        val id = sha256(script).take(16)
        val fileName = "$id.js"
        val file = File(scriptDir, fileName)
        val tmp = File(scriptDir, "$fileName.tmp")
        tmp.writeText(script, Charsets.UTF_8)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            file.writeText(script, Charsets.UTF_8)
            tmp.delete()
        }
        val meta = SourceHeaderParser.parse(script, displayName)
        val now = System.currentTimeMillis()
        val existing = current().firstOrNull { it.id == id }
        val record = MusicSource(
            id = id,
            name = meta.name,
            version = meta.version,
            author = meta.author,
            description = meta.description,
            homepage = meta.homepage,
            fileName = fileName,
            enabled = true,
            status = SourceStatus.INITIALIZING,
            error = null,
            importedAt = existing?.importedAt ?: now,
            platforms = existing?.platforms.orEmpty(),
        )
        upsert(record)
        return Result.success(record)
    }

    fun scriptFile(id: String): File = File(scriptDir, "$id.js")

    suspend fun readScript(id: String): String? = withContext(Dispatchers.IO) {
        val file = scriptFile(id)
        runCatching { if (file.isFile && file.length() <= MAX_SCRIPT_BYTES) file.readText(Charsets.UTF_8) else null }.getOrNull()
    }

    suspend fun update(id: String, transform: (MusicSource) -> MusicSource) {
        val list = current().toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        list[index] = transform(list[index])
        save(list)
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        update(id) { source ->
            source.copy(
                enabled = enabled,
                status = if (enabled) SourceStatus.INITIALIZING else SourceStatus.DISABLED,
                error = null,
            )
        }
    }

    suspend fun remove(id: String) {
        withContext(Dispatchers.IO) {
            runCatching { scriptFile(id).delete() }
        }
        save(current().filterNot { it.id == id })
    }

    private suspend fun upsert(record: MusicSource) {
        val list = current().filterNot { it.id == record.id } + record
        save(list)
    }

    private suspend fun save(list: List<MusicSource>) {
        context.sourceDataStore.edit { prefs ->
            prefs[sourcesKey] = encode(list)
        }
    }

    private fun readBounded(uri: Uri, maxBytes: Int): ByteArray {
        val input = context.contentResolver.openInputStream(uri) ?: error("无法读取脚本文件")
        input.use { stream ->
            val buffer = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) error("脚本文件超过 ${maxBytes / 1024}KB 限制")
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun encode(list: List<MusicSource>): String {
        val array = JSONArray()
        list.forEach { s ->
            val platforms = JSONArray()
            s.platforms.forEach { p ->
                platforms.put(
                    JSONObject()
                        .put("key", p.key)
                        .put("name", p.name)
                        .put("actions", JSONArray(p.actions))
                        .put("qualities", JSONArray(p.qualities))
                )
            }
            array.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("version", s.version)
                    .put("author", s.author)
                    .put("description", s.description)
                    .put("homepage", s.homepage)
                    .put("fileName", s.fileName)
                    .put("enabled", s.enabled)
                    .put("status", s.status.id)
                    .put("error", s.error ?: JSONObject.NULL)
                    .put("importedAt", s.importedAt)
                    .put("platforms", platforms)
            )
        }
        return array.toString()
    }

    private fun decode(raw: String?): List<MusicSource> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val out = ArrayList<MusicSource>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val pArray = o.optJSONArray("platforms") ?: JSONArray()
                val platforms = ArrayList<SourcePlatform>(pArray.length())
                for (j in 0 until pArray.length()) {
                    val p = pArray.optJSONObject(j) ?: continue
                    platforms.add(
                        SourcePlatform(
                            key = p.optString("key"),
                            name = p.optString("name"),
                            actions = p.optJSONArray("actions").toStringList(),
                            qualities = p.optJSONArray("qualities").toStringList(),
                        )
                    )
                }
                out.add(
                    MusicSource(
                        id = o.optString("id"),
                        name = o.optString("name").ifBlank { "未命名源" },
                        version = o.optString("version"),
                        author = o.optString("author"),
                        description = o.optString("description"),
                        homepage = o.optString("homepage"),
                        fileName = o.optString("fileName"),
                        enabled = o.optBoolean("enabled", true),
                        status = SourceStatus.fromId(o.optString("status")),
                        error = if (o.isNull("error")) null else o.optString("error").takeIf { it.isNotBlank() },
                        importedAt = o.optLong("importedAt"),
                        platforms = platforms,
                    )
                )
            }
            out.sortedBy { it.importedAt }
        }.getOrDefault(emptyList())
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val list = ArrayList<String>(length())
        for (i in 0 until length()) {
            val text = optString(i)
            if (text.isNotBlank()) list.add(text)
        }
        return list
    }

    companion object {
        const val MAX_SCRIPT_BYTES = 5 * 1024 * 1024
    }
}
