package com.fastets.desktop

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Talks to the local FastETS JSON API started by `app/run_api.py`. */
class Api(private val base: String = "http://127.0.0.1:8765") {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(600, TimeUnit.SECONDS)
        .build()
    private val json = "application/json; charset=utf-8".toMediaType()

    fun call(method: String, vararg args: Any?): JSONObject {
        val payload = JSONObject()
            .put("method", method)
            .put("args", JSONArray(args.toList()))
        val request = Request.Builder()
            .url("$base/call")
            .post(payload.toString().toRequestBody(json))
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (text.isBlank()) {
                return JSONObject().put("ok", false).put("message", "本地服务返回空响应")
            }
            return JSONObject(text)
        }
    }
}
