package com.fastets.mobile

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class EtsException(message: String) : Exception(message)

class DeviceBindRequired(message: String) : Exception(message)

data class Account(
    val id: String,
    val parentId: String,
    val name: String,
    val grade: String,
    val className: String,
    val classId: String,
    val status: String,
    val outOfDate: String,
    val mobileStatus: String
) {
    val usable: Boolean
        get() = status == "0" && outOfDate == "0" &&
            classId.isNotEmpty() && mobileStatus == "1"
}

class Homework(val raw: JSONObject) {
    val id: String get() = raw.optString("id")
    val name: String get() = raw.optString("name").ifEmpty { "未命名作业" }
    val firstColumnId: String get() = raw.optString("first_column_id")
    val resourceId: String get() = raw.optString("resource_id")
    val isWord: Boolean
        get() = firstColumnId == "127" || raw.optString("set_type") == "6"
    val contents: JSONArray
        get() {
            val direct = raw.optJSONArray("contents")
            if (direct != null && direct.length() > 0) return direct
            val structs = raw.optJSONArray("structs")
            if (structs != null && structs.length() > 0) {
                val flattened = JSONArray()
                for (index in 0 until structs.length()) {
                    val contents = structs.optJSONObject(index)?.optJSONArray("contents") ?: continue
                    for (item in 0 until contents.length()) {
                        contents.optJSONObject(item)?.let { flattened.put(it) }
                    }
                }
                if (flattened.length() > 0) return flattened
            }
            return raw.optJSONObject("struct")?.optJSONArray("contents") ?: JSONArray()
        }
}

object EtsClient {
    private val TEMPLATE_KEYS = listOf(
        "system",
        "is_zk_pad",
        "global_client_version",
        "use_https",
        "use_homework_privilege",
        "ets_app",
        "sign_response"
    )

    /** Params captured from a real ETS request, so we talk to the server the
     *  same way the official app does. */
    var paramTemplate: JSONObject? = null

    private const val BASE = "https://api.ets100.com"
    private const val PID = "grlx"
    private const val SECRET = "555ffbe95ccf4e9535a110170b445ab8"
    private const val CLIENT_VERSION = "7.0.71.2569(2569)"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun md5(text: String): String {
        val digest = MessageDigest.getInstance("MD5")
        return digest.digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun commonParams(token: String): JSONObject {
        val sn = System.currentTimeMillis().toString() +
            Random.nextInt(0, 10_000_000).toString().padStart(7, '0')
        val params = JSONObject()
            .put("system", 2)
            .put("is_zk_pad", 0)
            .put("global_client_version", CLIENT_VERSION)
            .put("use_https", 1)
            .put("use_homework_privilege", 1)
            .put("ets_app", 0)
            .put("sign_response", 2)
        val template = paramTemplate
        if (template != null) {
            for (key in TEMPLATE_KEYS) {
                if (template.has(key)) params.put(key, template.opt(key))
            }
        }
        return params.put("sn", sn).put("token", token)
    }

    suspend fun post(route: String, params: JSONObject): JSONObject =
        postRaw(route, params).optJSONObject("body") ?: JSONObject()

    private suspend fun postRaw(
        route: String,
        params: JSONObject,
        allowCodes: Set<Int> = setOf(0)
    ): JSONObject =
        withContext(Dispatchers.IO) {
            val timestamp = System.currentTimeMillis() / 1000
            val payload = JSONArray().put(
                JSONObject().put("r", route).put("params", params)
            )
            val body = Base64.encodeToString(
                payload.toString().toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )
            val sign = md5("$PID$timestamp$body$SECRET")
            val envelope = JSONObject()
                .put("body", body)
                .put(
                    "head",
                    JSONObject()
                        .put("version", "1.0")
                        .put("sign", sign)
                        .put("pid", PID)
                        .put("time", timestamp)
                )
                .toString()
            val request = Request.Builder()
                .url("$BASE/$route")
                .header("User-Agent", "libcurl-agent/1.0")
                .post(envelope.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw EtsException("HTTP ${response.code} /$route")
                }
                val text = response.body?.string().orEmpty()
                val root = if (text.trimStart().startsWith("[")) {
                    JSONArray(text).optJSONObject(0)
                } else {
                    JSONObject(text)
                } ?: throw EtsException("接口返回格式不正确")
                val code = root.optInt("code", 0)
                if (code != 0 && code !in allowCodes) {
                    throw EtsException(
                        root.optString("msg").ifEmpty { "code=$code" } + " ($route)"
                    )
                }
                root
            }
        }

    suspend fun login(phone: String, password: String, deviceCode: String): String {
        val params = JSONObject()
            .put("sn", "test")
            .put("phone", phone)
            .put("password", password)
            .put("device_code", deviceCode)
            .put("device_name", "DESKTOP")
            .put("version", "3")
            .put("local_ip", "127.0.0.1")
            .put("system", "4")
            .put("global_client_version", "5.4.5")
            .put("sign_response", 1)
        val root = postRaw("user/login", params, setOf(0, 30014))
        if (root.optInt("code", 0) == 30014) {
            throw DeviceBindRequired(root.optString("msg").ifEmpty { "设备需要绑定验证" })
        }
        return tokenFrom(root, "user/login")
    }

    suspend fun bindDevice(phone: String, password: String, deviceCode: String): String {
        val params = JSONObject()
            .put("sn", "test")
            .put("phone", phone)
            .put("email", "")
            .put("password", password)
            .put("code", "0")
            .put("version", "2")
            .put("device_name", "1337")
            .put("device_code", deviceCode)
            .put("local_ip", "127.0.0.1")
            .put("system", "4")
            .put("global_client_version", "5.4.5")
            .put("sign_response", 1)
        val root = postRaw("user/rebind-code", params)
        return tokenFrom(root, "user/rebind-code")
    }

    private fun tokenFrom(root: JSONObject, route: String): String {
        val body = root.optJSONObject("body") ?: JSONObject()
        val token = body.optString("token")
        if (token.isEmpty()) {
            throw EtsException("登录成功但服务端未返回 token ($route)")
        }
        return token
    }

    private val PARAM_VARIANTS = listOf(
        JSONObject().put("system", 2).put("ets_app", 0).put("sign_response", 2),
        JSONObject().put("system", 2).put("ets_app", 1).put("sign_response", 2),
        JSONObject().put("system", 1).put("ets_app", 1).put("sign_response", 2),
        JSONObject().put("system", 4).put("ets_app", 0).put("sign_response", 1)
    )

    /**
     * Reads the E-cards of a token. The official app sends its own parameter
     * set, and a token captured from the phone can be rejected when we send
     * the desktop flavour, so every known variant is tried until one works.
     */
    suspend fun accounts(token: String): List<Account> {
        val previous = paramTemplate
        val candidates = mutableListOf<JSONObject>()
        if (previous != null) candidates.add(previous)
        candidates.addAll(PARAM_VARIANTS)
        var lastError: Exception? = null
        for ((index, variant) in candidates.withIndex()) {
            paramTemplate = variant
            val desc = "system=${variant.opt("system")} ets_app=${variant.opt("ets_app")} " +
                "sign_response=${variant.opt("sign_response")} " +
                "client=${variant.opt("global_client_version")}"
            try {
                val body = post("m/ecard/list", commonParams(token).put("version", "3"))
                val parsed = parseAccounts(body)
                android.util.Log.w("FastETSX", "validate #$index [$desc] -> ok accounts=${parsed.size}")
                if (parsed.isNotEmpty()) return parsed
                lastError = EtsException("这个 Token 没有可用账号")
            } catch (error: Exception) {
                android.util.Log.w("FastETSX", "validate #$index [$desc] -> fail ${error.message}")
                lastError = error
            }
        }
        paramTemplate = previous
        throw lastError ?: EtsException("账号读取失败")
    }

    private fun parseAccounts(body: JSONObject): List<Account> {
        val keys = body.keys()
        val result = mutableListOf<Account>()
        while (keys.hasNext()) {
            val value = body.optJSONObject(keys.next()) ?: continue
            val id = value.optString("id")
            val parentId = value.optString("parent_id")
            if (id.isEmpty() || parentId.isEmpty()) continue
            result.add(
                Account(
                    id = id,
                    parentId = parentId,
                    name = value.optString("name"),
                    grade = value.optString("grade"),
                    className = value.optString("class_name"),
                    classId = value.optString("class_id"),
                    status = value.optString("status"),
                    outOfDate = value.optString("out_of_date"),
                    mobileStatus = value.optString("mobile_status")
                )
            )
        }
        return result
    }

    suspend fun homeworkList(
        token: String,
        parentAccountId: String,
        status: String
    ): Pair<String, List<Homework>> {
        val params = commonParams(token)
        params.put("parent_account_id", parentAccountId)
        params.put("limit", 0)
        params.put("status", status)
        params.put("offset", 0)
        params.put("max_end_time", "")
        params.put("max_homework_id", "")
        params.put("min_end_time", "")
        params.put("min_homework_id", "")
        params.put("get_to_do_count", 1)
        params.put("show_old_homework", 1)
        params.put("parent_homework_id", "")
        params.put("get_all_count", 1)
        params.put("check_pass", 1)
        params.put("get_to_overtime_count", 1)
        params.put("show_offline", 1)
        params.put("only_parent", 1)
        params.put("get_audio_task", 1)
        params.put("version", 10)
        val body = post("g/homework/list", params)
        val baseUrl = body.optString("base_url")
        val data = body.optJSONArray("data") ?: JSONArray()
        val result = mutableListOf<Homework>()
        for (index in 0 until data.length()) {
            data.optJSONObject(index)?.let { result.add(Homework(it)) }
        }
        return baseUrl to result
    }

    suspend fun wordStruct(
        token: String,
        parentAccountId: String,
        row: JSONObject
    ): JSONObject {
        val params = commonParams(token)
        val keys = row.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            params.put(key, row.opt(key))
        }
        params.put("exam_id", JSONObject.NULL)
        params.put("homework_id", row.optString("id"))
        params.put("parent_account_id", parentAccountId)
        return post("g/homework/struct", params)
    }

    suspend fun submitWord(
        token: String,
        homeworkId: String,
        resourceId: String,
        detail: JSONArray,
        unitCode: String,
        useTime: Int,
        seqId: String,
        parentAccountId: String
    ): JSONObject {
        val params = commonParams(token)
        params.put("detail", detail)
        params.put("homework_id", homeworkId.toLongOrNull() ?: homeworkId)
        params.put("resource_id", resourceId)
        params.put("type", 6)
        params.put("use_time", useTime)
        params.put("mark_service", 1)
        params.put("seq_id", seqId)
        if (unitCode.isNotEmpty()) {
            params.put("source", 1)
            params.put("unit_code", unitCode)
        }
        if (parentAccountId.isNotEmpty()) {
            params.put("parent_account_id", parentAccountId)
        }
        return post("g/homework/score-sync", params)
    }

    suspend fun ossUploadConfig(token: String): JSONObject {
        val params = commonParams(token)
        params.put("use_https", 1)
        params.put("use_homework_privilege", 1)
        return post("p1/student/config/config/ossEvaluateUploadStsToken", params)
    }

    suspend fun wordScoreDetail(
        token: String,
        homeworkId: String,
        resourceId: String
    ): JSONObject {
        val params = commonParams(token)
        params.put("homework_id", homeworkId.toLongOrNull() ?: homeworkId)
        params.put("resource_id", resourceId)
        return post("g/homework/score-detail", params)
    }

    suspend fun submitAudio(
        token: String,
        context: JSONObject,
        score: String,
        scoreDetail: String,
        mp3Url: String,
        speexUrl: String,
        xmlUrl: String
    ): JSONObject {
        val params = commonParams(token)
        params.put("homework_id", context.optString("homework_id"))
        params.put("use_time", context.optInt("use_time", 0))
        params.put("resource_id", context.optString("resource_id").ifEmpty { "55" })
        params.put("serial_id", context.optString("serial_id").ifEmpty { "0" })
        params.put("set_id", context.optString("set_id"))
        params.put("entity_id", context.optString("entity_id"))
        params.put("order", context.optString("order"))
        params.put("score", score)
        params.put("correct", context.optInt("correct", 1))
        params.put("auto_submit", 1)
        params.put("client_time", nowText())
        params.put("version", 2)
        params.put("graduation", 0.125)
        params.put("upload_file_id", "")
        params.put("upload_file_url", mp3Url)
        params.put("detail_file_id", "")
        params.put("detail_file_url", xmlUrl)
        params.put("score_detail", scoreDetail)
        params.put("mark_service", 1)
        params.put("spx_file_url", speexUrl)
        params.put("mark_trace_id", "{\"engine\":\"\"}")
        params.put("use_https", 1)
        params.put("use_homework_privilege", 1)
        return post("m/audio/sync-v2", params)
    }

    suspend fun submitChoice(
        token: String,
        context: JSONObject,
        score: String,
        scoreDetail: String,
        correct: Int,
        choose: String
    ): JSONObject {
        val params = commonParams(token)
        params.put("homework_id", context.optString("homework_id"))
        params.put("use_time", context.optInt("use_time", 0))
        params.put("resource_id", context.optString("resource_id").ifEmpty { "55" })
        params.put("serial_id", context.optString("serial_id").ifEmpty { "0" })
        params.put("set_id", context.optString("set_id"))
        params.put("entity_id", context.optString("entity_id"))
        params.put("order", context.optString("order"))
        params.put("score", score)
        params.put("correct", correct)
        params.put("auto_submit", 1)
        params.put("client_time", nowText())
        params.put("version", 2)
        params.put("graduation", 0.125)
        params.put("upload_file_id", "0")
        params.put("upload_file_url", "")
        params.put("detail_file_id", "")
        params.put("detail_file_url", "")
        params.put("score_detail", scoreDetail)
        params.put("mark_service", 1)
        params.put("spx_file_url", "")
        params.put("mark_trace_id", "")
        params.put("use_https", 1)
        params.put("use_homework_privilege", 1)
        params.put("choose", choose)
        return post("m/audio/sync-v2", params)
    }

    suspend fun homeworkInfo(
        token: String,
        homeworkId: String,
        resourceId: String,
        parentAccountId: String
    ): JSONObject {
        val params = commonParams(token)
        params.put("version", "2")
        params.put("homework_id", homeworkId)
        params.put("resource_id", resourceId)
        if (parentAccountId.isNotEmpty()) params.put("parent_account_id", parentAccountId)
        return post("m/homework/info", params)
    }

    suspend fun setUseTime(
        token: String,
        homeworkId: String,
        resourceId: String,
        useTime: Int
    ): JSONObject {
        val params = commonParams(token)
        params.put("homework_id", homeworkId)
        params.put("resource_id", resourceId)
        params.put("use_time", useTime)
        params.put("reset", 0)
        params.put("end", 1)
        params.put("correct", 0)
        params.put("version", 2)
        return post("m/homework/set-use-time", params)
    }

    suspend fun reportScore(
        token: String,
        homeworkId: String,
        scoreRate: Int,
        completeRate: Int,
        useTime: Int,
        resourceId: String,
        parentAccountId: String
    ): JSONObject {
        val params = commonParams(token)
        params.put("homework_id", homeworkId)
        params.put("score_rate", scoreRate)
        params.put("complete_rate", completeRate)
        params.put("use_time", useTime)
        params.put("resource_id", resourceId)
        if (parentAccountId.isNotEmpty()) params.put("parent_account_id", parentAccountId)
        return post("g/homework/report-score", params)
    }

    suspend fun submitHomework(
        token: String,
        homeworkId: String,
        resourceId: String,
        useTime: Int
    ): JSONObject {
        val params = commonParams(token)
        params.put("homework_id", homeworkId)
        params.put("resource_id", resourceId)
        params.put("seq_id", "")
        params.put("use_time", useTime)
        return post("m/homework/submit", params)
    }

    suspend fun homeworkScoreDetail(
        token: String,
        homeworkId: String,
        resourceId: String,
        parentAccountId: String
    ): JSONObject {
        val params = commonParams(token)
        params.put("homework_id", homeworkId)
        params.put("resource_id", resourceId)
        if (parentAccountId.isNotEmpty()) params.put("parent_account_id", parentAccountId)
        return post("g/homework/score-detail", params)
    }

    private fun nowText(): String {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
        return format.format(java.util.Date())
    }

    suspend fun download(url: String, target: File) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "libcurl-agent/1.0")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw EtsException("下载资源包失败 HTTP ${response.code}")
            }
            val stream = response.body?.byteStream()
                ?: throw EtsException("下载资源包失败：无内容")
            target.parentFile?.mkdirs()
            stream.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }
}

object WordAnswers {
    fun build(body: JSONObject): String {
        val questions = body.optJSONArray("word_question") ?: return "没有词汇题目"
        val sb = StringBuilder()
        var lastType = ""
        for (index in 0 until questions.length()) {
            val question = questions.optJSONObject(index) ?: continue
            val typeName = question.optString("type_name")
            if (typeName != lastType) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append("【").append(typeName.ifEmpty { "词汇" }).append("】\n")
                lastType = typeName
            }
            val content = question.optString("content")
            if (question.optInt("question_type") == 6) {
                val answer = question.optString("answer")
                val option = optionText(question.optString("option"), answer)
                sb.append(index + 1).append(". ").append(content)
                sb.append("  →  ").append(answer)
                if (option.isNotEmpty()) sb.append(". ").append(option)
                sb.append('\n')
            } else {
                sb.append(index + 1).append(". ").append(content)
                    .append("  →  跟读\n")
            }
        }
        return sb.toString().trim()
    }

    private fun optionText(raw: String, label: String): String {
        if (raw.isEmpty() || label.isEmpty()) return ""
        return try {
            val options = JSONArray(raw)
            for (index in 0 until options.length()) {
                val option = options.optJSONObject(index) ?: continue
                if (option.optString("option_name") == label) {
                    return option.optString("option_value")
                }
            }
            ""
        } catch (error: Exception) {
            ""
        }
    }
}
