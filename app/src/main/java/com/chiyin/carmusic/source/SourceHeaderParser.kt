package com.chiyin.carmusic.source

/** 解析洛雪自定义源脚本头部注释元信息。 */
object SourceHeaderParser {
    private val headerBlock = Regex("^\\s*/\\*[!*]?(.*?)\\*/", RegexOption.DOT_MATCHES_ALL)
    private val tagLine = Regex("@([A-Za-z][A-Za-z0-9_]*)\\s+([^\\r\\n]*)")

    fun parse(script: String, fallbackName: String = ""): SourceMetadata {
        val header = headerBlock.find(script)?.groupValues?.getOrNull(1).orEmpty()
        val values = HashMap<String, String>()
        if (header.isNotBlank()) {
            header.lineSequence().forEach { rawLine ->
                val line = rawLine.trim().trimStart('*').trim()
                tagLine.findAll(line).forEach { match ->
                    val key = match.groupValues[1].lowercase()
                    val value = match.groupValues[2].trim()
                    if (value.isNotEmpty() && key !in values) values[key] = value
                }
            }
        }
        val name = values["name"]?.takeIf { it.isNotBlank() }
            ?: cleanSourceName(fallbackName)
        return SourceMetadata(
            name = name.take(24),
            version = values["version"].orEmpty().take(24),
            author = values["author"].orEmpty().take(36),
            description = values["description"].orEmpty().take(60),
            homepage = values["homepage"].orEmpty().take(200),
        )
    }
}
