package com.chiyin.carmusic.source

import android.content.Context
import android.util.Base64
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.QuickJSContext
import com.whl.quickjs.wrapper.QuickJSException
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.Closeable
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min

class SourceTimeoutException(message: String) : RuntimeException(message)

/**
 * 单个自定义源的 QuickJS 运行时。
 * 所有 QuickJS 调用都固定在独立单线程执行器上，互相隔离；调用方只通过挂起方法拿 Result。
 */
class QuickJsSourceRuntime(
    private val context: Context,
    private val source: MusicSource,
    private val script: String,
    private val http: SourceHttp = SourceHttp(),
) : Closeable {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "moyin-source-${source.id.take(6)}").apply { isDaemon = true }
    }
    private val httpExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "moyin-http-${source.id.take(6)}").apply { isDaemon = true }
    }
    private val httpResults = ConcurrentHashMap<String, String>()
    private val httpFutures = ConcurrentHashMap<String, Future<*>>()
    private val cancelledHttp = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var closed = false
    private var ctx: QuickJSContext? = null
    @Volatile private var loadedPlatforms: List<SourcePlatform> = emptyList()
    @Volatile private var updateAlert: String? = null
    private var preloadText: String? = null

    fun platforms(): List<SourcePlatform> = loadedPlatforms

    fun isClosed(): Boolean = closed

    fun updateAlertJson(): String? = updateAlert

    suspend fun initialize(timeoutMs: Long = DEFAULT_TIMEOUT_MS): Result<List<SourcePlatform>> =
        runOnSource(timeoutMs) { doInitialize() }

    suspend fun resolveMusicUrl(
        sourceKey: String,
        infoJson: String,
        quality: String? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result<String> = runOnSource(timeoutMs) {
        val platform = doInitialize().firstOrNull { it.key == sourceKey }
        val chosen = quality?.takeIf { q -> platform == null || platform.qualities.isEmpty() || q in platform.qualities }
            ?: platform?.qualities?.firstOrNull()
            ?: "128k"
        val info = JSONObject()
            .put("type", chosen)
            .put("musicInfo", parseInfoObject(infoJson))
        val raw = doInvoke("musicUrl", sourceKey, info.toString(), timeoutMs)
        extractUrl(raw) ?: error("源返回了空播放地址")
    }

    suspend fun resolveLyric(
        sourceKey: String,
        infoJson: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result<String> = runOnSource(timeoutMs) {
        doInitialize()
        val info = JSONObject().put("musicInfo", parseInfoObject(infoJson))
        val raw = doInvoke("lyric", sourceKey, info.toString(), timeoutMs) ?: return@runOnSource ""
        extractLyric(raw)
    }

    suspend fun resolvePic(
        sourceKey: String,
        infoJson: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result<String> = runOnSource(timeoutMs) {
        doInitialize()
        val info = JSONObject().put("musicInfo", parseInfoObject(infoJson))
        val raw = doInvoke("pic", sourceKey, info.toString(), timeoutMs) ?: return@runOnSource ""
        extractUrl(raw).orEmpty()
    }

    /** 可选扩展：若脚本主动实现 action=search，则直接把 JSON 结果返回给上层解析。 */
    suspend fun search(
        sourceKey: String,
        keyword: String,
        limit: Int = 30,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result<String> = runOnSource(timeoutMs) {
        doInitialize()
        val info = JSONObject()
            .put("keyword", keyword)
            .put("query", keyword)
            .put("page", 1)
            .put("limit", limit)
        doInvoke("search", sourceKey, info.toString(), timeoutMs).orEmpty()
    }

    private fun doInitialize(): List<SourcePlatform> {
        if (loadedPlatforms.isNotEmpty()) return loadedPlatforms
        ctx?.let { existing ->
            val state = readState(existing)
            val inited = state.opt("inited") as? JSONObject
            if (inited != null) {
                loadedPlatforms = parsePlatforms(inited)
                return loadedPlatforms
            }
        }
        if (closed) error("源已关闭")
        ensureQuickJsLoaded()
        val engine = QuickJSContext.create()
        ctx = engine
        engine.setMemoryLimit(32 * 1024 * 1024)
        engine.setMaxStackSize(512 * 1024)
        engine.setConsole(NoopConsole)
        val global = engine.getGlobalObject()
        val infoJson = JSONObject().apply {
            put("name", source.name)
            put("description", source.description)
            put("version", source.version)
            put("author", source.author)
            put("homepage", source.homepage)
            put("rawScript", script)
        }.toString()
        global.setProperty("__moyin_script_info_json", infoJson)

        global.setProperty("__moyin_http", jsFun { args -> handleHttp(args) })
        global.setProperty("__moyin_http_async", jsFun { args -> handleHttpAsync(args) })
        global.setProperty("__moyin_http_cancel", jsFun { args -> cancelHttp(args) })
        global.setProperty("__moyin_md5", jsFun { args -> md5(stringArg(args, 0)) })
        global.setProperty("__moyin_random", jsFun { args -> randomText(intArg(args, 0)) })
        global.setProperty("__moyin_buf_from", jsFun { args -> bufferFrom(stringArg(args, 0), stringArg(args, 1)) })
        global.setProperty("__moyin_buf_to_string", jsFun { args -> bufferToString(stringArg(args, 0), stringArg(args, 1)) })
        global.setProperty("__moyin_aes_encrypt", jsFun { args ->
            aesEncrypt(
                stringArg(args, 0),
                stringArg(args, 1),
                stringArg(args, 2),
                stringArg(args, 3),
            )
        })

        val preload = context.assets.open("source_preload.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        preloadText = preload
        try {
            engine.evaluate(preload, "__moyin_preload.js")
            engine.evaluate(script, source.fileName.ifBlank { "source.js" })
        } catch (e: QuickJSException) {
            throw IllegalStateException("脚本执行失败：${e.message?.lineSequence()?.firstOrNull().orEmpty().take(100)}")
        }

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
        var inited: JSONObject? = null
        while (System.nanoTime() < deadline) {
            val state = readState(engine)
            updateAlert = (state.opt("updateAlert") as? JSONObject)?.toString()
            val candidate = state.opt("inited") as? JSONObject
            if (candidate != null) {
                inited = candidate
                break
            }
            Thread.sleep(20L)
        }
        if (inited == null) {
            throw IllegalStateException("脚本未发送 inited 事件")
        }
        val hasRequest = readState(engine).optBoolean("hasRequest", false)
        if (!hasRequest) {
            throw IllegalStateException("脚本未注册 request 事件")
        }
        val parsed = parsePlatforms(inited)
        if (parsed.isEmpty()) {
            throw IllegalStateException("源未声明可用平台")
        }
        loadedPlatforms = parsed
        return parsed
    }

    private fun parsePlatforms(inited: JSONObject): List<SourcePlatform> {
        val sources = inited.optJSONObject("sources") ?: return emptyList()
        val out = ArrayList<SourcePlatform>()
        val keys = sources.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val obj = sources.optJSONObject(key) ?: continue
            val actions = obj.optJSONArray("actions").toStringList().ifEmpty { listOf("musicUrl") }
            val qualities = obj.optJSONArray("qualitys").toStringList().ifEmpty { listOf("128k") }
            out.add(
                SourcePlatform(
                    key = key,
                    name = obj.optString("name").ifBlank { key },
                    actions = actions,
                    qualities = qualities,
                )
            )
        }
        return out
    }

    private fun doInvoke(action: String, sourceKey: String, infoJson: String, timeoutMs: Long): String? {
        val engine = ctx ?: error("源未初始化")
        val actionArg = jsQuote(action)
        val sourceArg = jsQuote(sourceKey)
        val infoArg = jsQuote(infoJson)
        try {
            engine.evaluate("__moyin_invoke($actionArg, $sourceArg, $infoArg)", "__moyin_invoke.js")
        } catch (e: QuickJSException) {
            throw IllegalStateException("脚本调用失败：${e.message?.lineSequence()?.firstOrNull().orEmpty().take(100)}")
        }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            val state = readState(engine)
            updateAlert = (state.opt("updateAlert") as? JSONObject)?.toString()
            val pending = state.optJSONObject("pending")
            if (pending != null && pending.optBoolean("done", false)) {
                val error = pending.optString("error")
                if (!pending.isNull("error") && error.isNotBlank()) {
                    throw IllegalStateException(error.take(120))
                }
                return if (pending.isNull("valueJson")) null else pending.optString("valueJson")
            }
            Thread.sleep(15L)
        }
        throw SourceTimeoutException("请求超时")
    }

    private fun readState(engine: QuickJSContext): JSONObject {
        deliverHttpResults(engine)
        val raw = try {
            engine.evaluate("__moyin_tick()", "__moyin_tick.js")
        } catch (e: QuickJSException) {
            throw IllegalStateException("脚本执行异常：${e.message?.lineSequence()?.firstOrNull().orEmpty().take(100)}")
        }
        val text = raw?.toString().orEmpty()
        return runCatching { JSONObject(text) }.getOrElse { JSONObject() }
    }

    /** 把后台线程完成的 lx.request 结果回传给预加载层，触发对应回调/Promise。 */
    private fun deliverHttpResults(engine: QuickJSContext) {
        if (httpResults.isEmpty()) return
        for (id in httpResults.keys.toList()) {
            val result = httpResults.remove(id) ?: continue
            if (id.isEmpty() || id.any { !it.isDigit() }) continue
            runCatching {
                engine.evaluate(
                    "__moyin_deliver_http(${jsQuote(id)}, ${jsQuote(result)})",
                    "__moyin_deliver_http.js",
                )
            }
        }
    }

    private fun handleHttp(args: Array<out Any?>): String {
        val url = stringArg(args, 0)
        val optionsText = stringArg(args, 1)
        return runCatching { http.requestJson(url, optionsText) }
            .getOrElse { error ->
                JSONObject()
                    .put("error", error.toSourceMessage("网络请求失败"))
                    .put("status", 0)
                    .put("headers", JSONObject())
                    .put("body", "")
                    .toString()
            }
    }

    /** lx.request 的异步入口：OkHttp 请求放到独立线程池，多个源/子源可真正并发。 */
    private fun handleHttpAsync(args: Array<out Any?>): String {
        val id = stringArg(args, 0)
        val url = stringArg(args, 1)
        val optionsText = stringArg(args, 2)
        if (id.isBlank()) return "error"
        if (closed) {
            httpResults[id] = httpErrorJson("源已关闭")
            return "ok"
        }
        val future = httpExecutor.submit {
            val result = runCatching { http.requestJson(url, optionsText) }
                .getOrElse { error -> httpErrorJson(error.toSourceMessage("网络请求失败")) }
            if (!cancelledHttp.remove(id)) {
                httpResults[id] = result
            }
        }
        httpFutures[id] = future
        return "ok"
    }

    private fun cancelHttp(args: Array<out Any?>): String {
        val id = stringArg(args, 0)
        if (id.isBlank()) return "ok"
        val future = httpFutures.remove(id)
        val pending = httpResults.remove(id)
        if (future != null || pending != null) {
            cancelledHttp.add(id)
            runCatching { future?.cancel(true) }
        }
        return "ok"
    }

    private fun httpErrorJson(message: String): String = JSONObject()
        .put("error", message)
        .put("status", 0)
        .put("headers", JSONObject())
        .put("body", "")
        .toString()

    private fun bufferFrom(value: String, format: String): String {
        val fmt = format.lowercase()
        return when (fmt) {
            "base64" -> runCatching { Base64.encodeToString(Base64.decode(value, Base64.DEFAULT), Base64.NO_WRAP) }
                .getOrElse { "" }
            "hex" -> runCatching {
                val clean = value.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
                val bytes = ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            }.getOrElse { "" }
            "array" -> runCatching {
                val arr = JSONArray(value)
                val bytes = ByteArray(arr.length()) { i -> (arr.optInt(i) and 0xFF).toByte() }
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            }.getOrElse { "" }
            else -> Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
    }

    private fun bufferToString(base64: String, format: String): String {
        val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
        return when (format.lowercase()) {
            "base64" -> base64
            "hex" -> bytes.joinToString("") { "%02x".format(it) }
            else -> runCatching { bytes.toString(Charsets.UTF_8) }.getOrDefault("")
        }
    }

    private fun aesEncrypt(dataBase64: String, mode: String, keyText: String, ivText: String): String {
        return runCatching {
            val data = Base64.decode(dataBase64, Base64.DEFAULT)
            val keyBytes = keyText.toByteArray(Charsets.UTF_8)
            val transformation = when (mode.lowercase()) {
                "aes-128-ecb" -> "AES/ECB/PKCS5Padding"
                else -> "AES/CBC/PKCS5Padding"
            }
            val cipher = Cipher.getInstance(transformation)
            val keySpec = SecretKeySpec(keyBytes.copyOf(16).also { if (keyBytes.size >= 16) keyBytes.copyInto(it, 0, 0, 16) }, "AES")
            if (transformation.contains("/CBC/")) {
                val ivBytes = ivText.toByteArray(Charsets.UTF_8)
                val iv = ByteArray(16)
                ivBytes.copyInto(iv, 0, 0, min(16, ivBytes.size))
                cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(iv))
            } else {
                cipher.init(Cipher.ENCRYPT_MODE, keySpec)
            }
            Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP)
        }.getOrDefault("")
    }

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun randomText(size: Int): String {
        val n = size.coerceIn(0, 512)
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val random = SecureRandom()
        return buildString(n) { repeat(n) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    private fun parseInfoObject(infoJson: String): JSONObject =
        runCatching { JSONObject(infoJson) }.getOrElse { JSONObject() }

    private fun extractUrl(rawJson: String?): String? {
        if (rawJson.isNullOrBlank()) return null
        val value = runCatching { JSONTokener(rawJson).nextValue() }.getOrNull() ?: return null
        return when (value) {
            is String -> value.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
            is JSONObject -> sequenceOf("url", "musicUrl", "data", "src")
                .mapNotNull { key -> value.optString(key).takeIf { it.isNotBlank() } }
                .firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
            else -> null
        }
    }

    private fun extractLyric(rawJson: String): String {
        if (rawJson.isBlank()) return ""
        val value = runCatching { JSONTokener(rawJson).nextValue() }.getOrNull() ?: return ""
        return when (value) {
            is String -> value
            is JSONObject -> {
                val main = sequenceOf("lyric", "lryic", "lrc", "raw")
                    .map { value.optString(it) }
                    .firstOrNull { it.isNotBlank() }
                    .orEmpty()
                main
            }
            else -> ""
        }
    }

    private fun <T> runOnSource(timeoutMs: Long, block: () -> T): Result<T> {
        if (closed) return Result.failure(IllegalStateException("源已释放"))
        val future = try {
            executor.submit(Callable { block() })
        } catch (e: Throwable) {
            return Result.failure(IllegalStateException("源执行器不可用"))
        }
        return try {
            Result.success(future.get(timeoutMs.coerceIn(1000L, 30_000L), TimeUnit.MILLISECONDS))
        } catch (e: TimeoutException) {
            future.cancel(true)
            Result.failure(SourceTimeoutException("请求超时"))
        } catch (e: ExecutionException) {
            Result.failure(e.cause ?: e)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        httpFutures.values.forEach { runCatching { it.cancel(true) } }
        httpFutures.clear()
        httpResults.clear()
        cancelledHttp.clear()
        runCatching { httpExecutor.shutdownNow() }
        runCatching {
            val future = executor.submit {
                runCatching { ctx?.destroy() }
                ctx = null
            }
            future.get(1500L, TimeUnit.MILLISECONDS)
        }
        runCatching { executor.shutdownNow() }
    }

    private fun jsFun(block: (Array<out Any?>) -> Any?): JSCallFunction = object : JSCallFunction {
        override fun call(vararg args: Any?): Any? =
            runCatching { block(args) }.getOrElse { "" }
    }

    private fun stringArg(args: Array<out Any?>, index: Int): String =
        when (val value = args.getOrNull(index)) {
            null -> ""
            is String -> value
            is Number, is Boolean -> value.toString()
            else -> value.toString()
        }

    private fun intArg(args: Array<out Any?>, index: Int): Int =
        when (val value = args.getOrNull(index)) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull() ?: 0
            else -> 0
        }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) {
            val text = optString(i)
            if (text.isNotBlank()) out.add(text)
        }
        return out
    }

    private object NoopConsole : QuickJSContext.Console {
        override fun log(msg: String) = Unit
        override fun info(msg: String) = Unit
        override fun warn(msg: String) = Unit
        override fun error(msg: String) = Unit
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000L

        @Volatile private var quickJsLoaded = false

        @Synchronized
        private fun ensureQuickJsLoaded() {
            if (quickJsLoaded) return
            QuickJSLoader.init()
            quickJsLoaded = true
        }

        fun jsQuote(value: String): String = JSONObject.quote(value)
    }
}

/** lx.request 的原生 HTTP 桥接：只允许 http/https，统一超时与 2MB 文本上限。 */
class SourceHttp(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build(),
) {
    companion object {
        const val MAX_TEXT_BYTES = 2 * 1024 * 1024
        const val MAX_BINARY_BYTES = 4 * 1024 * 1024
    }

    fun requestJson(url: String, optionsJson: String): String {
        requireUrl(url)
        val options = runCatching { JSONObject(optionsJson) }.getOrDefault(JSONObject())
        val method = options.optString("method", "GET").ifBlank { "GET" }.uppercase()
        val headers = options.optJSONObject("headers")
        val requestBuilder = Request.Builder().url(url)
        if (headers != null) {
            val keys = headers.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = headers.optString(key)
                if (key.isNotBlank() && value.isNotBlank()) {
                    runCatching { requestBuilder.header(key, value) }
                }
            }
        }
        if (headers == null || headers.optString("User-Agent").isBlank()) {
            requestBuilder.header("User-Agent", "Mozilla/5.0 (Linux; Android) Muysic/3.0")
        }
        val timeoutMs = options.optLong("timeout", 5_000L).coerceIn(1_000L, 8_000L)
        val form = options.optJSONObject("form")
        val bodyText = options.optString("body")
        val requestBody = when {
            method == "GET" || method == "HEAD" -> null
            form != null -> {
                val builder = FormBody.Builder()
                val keys = form.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    builder.add(key, form.optString(key))
                }
                builder.build()
            }
            bodyText.isNotEmpty() -> bodyText.toRequestBody("application/json; charset=utf-8".toMediaType())
            else -> ByteArray(0).toRequestBody(null)
        }
        requestBuilder.method(method, requestBody)
        val response = client.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
            .newCall(requestBuilder.build()).execute()
        response.use { resp ->
            val body = resp.body
            val source = body?.source()
            val buffer = Buffer()
            if (source != null) {
                while (buffer.size <= MAX_TEXT_BYTES) {
                    val read = source.read(buffer, 8192L)
                    if (read <= 0L) break
                }
            }
            if (buffer.size > MAX_TEXT_BYTES) {
                return JSONObject()
                    .put("error", "响应体超过 2MB 限制")
                    .put("status", resp.code)
                    .put("headers", headersJson(resp))
                    .put("body", "")
                    .toString()
            }
            val charset = body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            val text = buffer.readString(charset)
            return JSONObject()
                .put("status", resp.code)
                .put("headers", headersJson(resp))
                .put("body", text)
                .toString()
        }
    }

    fun fetchBytes(url: String, maxBytes: Int = MAX_BINARY_BYTES, referer: String? = null): ByteArray? {
        requireUrl(url)
        val builder = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android) Muysic/3.0")
        if (!referer.isNullOrBlank()) builder.header("Referer", referer)
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body ?: return null
            val source = body.source()
            val buffer = Buffer()
            while (buffer.size <= maxBytes) {
                val read = source.read(buffer, 8192L)
                if (read <= 0L) break
            }
            if (buffer.size > maxBytes) return null
            return buffer.readByteArray()
        }
    }

    /** 下载脚本等纯文本资源；超过 maxBytes 或非 2xx 时返回 null。 */
    fun fetchText(url: String, maxBytes: Int = MAX_TEXT_BYTES): String? {
        requireUrl(url)
        val builder = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android) Muysic/3.0")
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body ?: return null
            val source = body.source()
            val buffer = Buffer()
            while (buffer.size <= maxBytes) {
                val read = source.read(buffer, 8192L)
                if (read <= 0L) break
            }
            if (buffer.size > maxBytes) return null
            val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            return buffer.readString(charset)
        }
    }

    private fun headersJson(resp: okhttp3.Response): JSONObject {
        val obj = JSONObject()
        for ((name, values) in resp.headers.toMultimap()) {
            if (values.isNotEmpty()) obj.put(name, values.first())
        }
        return obj
    }

    private fun requireUrl(url: String) {
        val lower = url.trim().lowercase()
        require(lower.startsWith("http://") || lower.startsWith("https://")) { "仅允许 http/https 地址" }
    }
}
