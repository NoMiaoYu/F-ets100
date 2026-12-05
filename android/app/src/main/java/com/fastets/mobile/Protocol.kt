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
        get() = raw.optJSONObject("struct")?.optJSONArray("contents") ?: JSONArray()
}

object EtsClient {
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
        return JSONObject()
            .put("sn", sn)
            .put("token", token)
            .put("system", 2)
            .put("is_zk_pad", 0)
            .put("global_client_version", CLIENT_VERSION)
            .put("use_https", 1)
            .put("use_homework_privilege", 1)
            .put("ets_app", 0)
            .put("sign_response", 2)
    }

    suspend fun post(route: String, params: JSONObject): JSONObject =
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
                if (code != 0) {
                    throw EtsException(
                        root.optString("msg").ifEmpty { "code=$code" } + " ($route)"
                    )
                }
                root.optJSONObject("body") ?: JSONObject()
            }
        }

    suspend fun accounts(token: String): List<Account> {
        val params = commonParams(token).put("version", "3")
        val body = post("m/ecard/list", params)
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
